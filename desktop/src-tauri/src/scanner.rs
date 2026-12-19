//! Walks a drive or folder once and keeps everything the UI needs:
//! folder sizes for the space map, per-category totals, and the list of
//! files big enough (>= 1 MB) to be worth cleaning up.

use crate::safety;
use serde::Serialize;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Instant, SystemTime, UNIX_EPOCH};

pub const MIN_CANDIDATE_SIZE: u64 = 1024 * 1024;

pub const CATEGORY_NAMES: [&str; 9] = [
    "Videos",
    "Pictures",
    "Music",
    "Documents",
    "Archives & disk images",
    "Installers & apps",
    "Code & developer files",
    "Apps & system files",
    "Other",
];
const CAT_SYSTEM: u8 = 7;
const CAT_OTHER: u8 = 8;

pub fn category_for(path: &Path) -> u8 {
    let ext = path
        .extension()
        .map(|e| e.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    match ext.as_str() {
        "mp4" | "mkv" | "avi" | "mov" | "wmv" | "flv" | "webm" | "m4v" | "mpg" | "mpeg" | "3gp" => 0,
        "jpg" | "jpeg" | "png" | "gif" | "bmp" | "webp" | "heic" | "heif" | "tif" | "tiff" | "raw" | "cr2"
        | "nef" | "arw" | "dng" | "svg" | "psd" | "ico" => 1,
        "mp3" | "wav" | "flac" | "aac" | "ogg" | "m4a" | "wma" | "opus" | "aiff" => 2,
        "pdf" | "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "txt" | "rtf" | "odt" | "ods" | "odp"
        | "csv" | "md" | "epub" | "one" => 3,
        "zip" | "rar" | "7z" | "tar" | "gz" | "bz2" | "xz" | "iso" | "img" | "cab" | "vhd" | "vhdx" | "vmdk"
        | "vdi" => 4,
        "exe" | "msi" | "msix" | "appx" | "dll" | "apk" | "dmg" => 5,
        "rs" | "js" | "ts" | "tsx" | "jsx" | "py" | "java" | "c" | "cpp" | "h" | "cs" | "go" | "json" | "xml"
        | "html" | "css" | "ipynb" | "jar" | "class" | "o" | "obj" | "pdb" | "lib" | "whl" | "pyc" | "rlib"
        | "rmeta" | "node" | "pack" | "idx" | "nupkg" => 6,
        _ => CAT_OTHER,
    }
}

pub fn unix_secs(t: std::io::Result<SystemTime>) -> i64 {
    t.ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

pub fn now_secs() -> i64 {
    unix_secs(Ok(SystemTime::now()))
}

#[derive(Clone)]
pub struct FileRec {
    pub path: String,
    pub size: u64,
    pub modified: i64,
    pub accessed: i64,
    pub category: u8,
    pub dir: usize,
}

pub struct DirNode {
    pub path: String,
    pub parent: Option<usize>,
    pub children: Vec<usize>,
    pub own_size: u64,
    pub own_files: u64,
    pub total_size: u64,
    pub total_files: u64,
}

#[derive(Serialize, Clone, Default)]
pub struct CategoryStat {
    pub id: u8,
    pub name: String,
    pub size: u64,
    pub files: u64,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ScanSummary {
    pub root: String,
    pub total_size: u64,
    pub total_files: u64,
    pub total_dirs: u64,
    pub skipped_dirs: u64,
    pub duration_ms: u64,
    pub finished_at: i64,
    pub categories: Vec<CategoryStat>,
    pub candidate_files: u64,
    /// Space in files not changed or opened for 6+ months (excluding protected).
    pub unused_6m_size: u64,
    pub unused_6m_files: u64,
    pub cancelled: bool,
}

pub struct ScanData {
    pub summary: ScanSummary,
    pub dirs: Vec<DirNode>,
    pub dir_index: HashMap<String, usize>,
    pub files: Vec<FileRec>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ScanProgress {
    pub files: u64,
    pub bytes: u64,
    pub dirs: u64,
    pub current: String,
}

pub fn key(path: &str) -> String {
    path.to_lowercase()
}

pub fn scan(root: &Path, cancel: &AtomicBool, mut progress: impl FnMut(ScanProgress)) -> ScanData {
    let started = Instant::now();
    let mut last_emit = Instant::now();
    let mut dirs: Vec<DirNode> = Vec::new();
    let mut protected_flags: Vec<bool> = Vec::new();
    let mut files: Vec<FileRec> = Vec::new();
    let mut cats: Vec<CategoryStat> = CATEGORY_NAMES
        .iter()
        .enumerate()
        .map(|(i, n)| CategoryStat { id: i as u8, name: n.to_string(), ..Default::default() })
        .collect();
    let (mut total_files, mut total_size, mut skipped) = (0u64, 0u64, 0u64);

    let root_str = root.to_string_lossy().to_string();
    dirs.push(DirNode {
        path: root_str.clone(),
        parent: None,
        children: vec![],
        own_size: 0,
        own_files: 0,
        total_size: 0,
        total_files: 0,
    });
    // A drive root counts as "protected" for itself, but its children are judged on their own.
    protected_flags.push(false);

    let mut stack = vec![0usize];
    let mut cancelled = false;

    while let Some(di) = stack.pop() {
        if cancel.load(Ordering::Relaxed) {
            cancelled = true;
            break;
        }
        let dir_path = PathBuf::from(&dirs[di].path);
        let dir_protected = protected_flags[di];
        let rd = match std::fs::read_dir(&dir_path) {
            Ok(rd) => rd,
            Err(_) => {
                skipped += 1;
                continue;
            }
        };
        for entry in rd.flatten() {
            let ft = match entry.file_type() {
                Ok(ft) => ft,
                Err(_) => continue,
            };
            if ft.is_symlink() {
                continue; // junctions & links: would double count or loop
            }
            let path = entry.path();
            if ft.is_dir() {
                let idx = dirs.len();
                let p = path.to_string_lossy().to_string();
                let prot = dir_protected || safety::is_protected(&path);
                dirs.push(DirNode {
                    path: p,
                    parent: Some(di),
                    children: vec![],
                    own_size: 0,
                    own_files: 0,
                    total_size: 0,
                    total_files: 0,
                });
                protected_flags.push(prot);
                dirs[di].children.push(idx);
                stack.push(idx);
                continue;
            }
            // On Windows this metadata comes from the directory listing: no extra disk hit.
            let meta = match entry.metadata() {
                Ok(m) => m,
                Err(_) => continue,
            };
            let attrs = safety::attributes(&meta);
            if safety::is_cloud_placeholder(attrs) {
                continue;
            }
            let size = meta.len();
            let cat = if dir_protected { CAT_SYSTEM } else { category_for(&path) };
            cats[cat as usize].size += size;
            cats[cat as usize].files += 1;
            total_files += 1;
            total_size += size;
            dirs[di].own_size += size;
            dirs[di].own_files += 1;

            if size >= MIN_CANDIDATE_SIZE
                && !dir_protected
                && !safety::is_hidden_or_system(attrs)
                && !safety::is_protected(&path)
            {
                files.push(FileRec {
                    path: path.to_string_lossy().to_string(),
                    size,
                    modified: unix_secs(meta.modified()),
                    accessed: unix_secs(meta.accessed()),
                    category: cat,
                    dir: di,
                });
            }
        }
        if last_emit.elapsed().as_millis() > 120 {
            last_emit = Instant::now();
            progress(ScanProgress {
                files: total_files,
                bytes: total_size,
                dirs: dirs.len() as u64,
                current: dirs[di].path.clone(),
            });
        }
    }

    // Children are always discovered after their parent, so walking the list
    // backwards rolls sizes up from the leaves.
    for i in (0..dirs.len()).rev() {
        dirs[i].total_size += dirs[i].own_size;
        dirs[i].total_files += dirs[i].own_files;
        if let Some(p) = dirs[i].parent {
            let (s, f) = (dirs[i].total_size, dirs[i].total_files);
            dirs[p].total_size += s;
            dirs[p].total_files += f;
        }
    }

    let dir_index = dirs.iter().enumerate().map(|(i, d)| (key(&d.path), i)).collect();
    files.sort_by(|a, b| b.size.cmp(&a.size));

    let six_months_ago = now_secs() - 182 * 86_400;
    let (mut u_size, mut u_files) = (0, 0);
    for f in &files {
        if f.modified.max(f.accessed) < six_months_ago {
            u_size += f.size;
            u_files += 1;
        }
    }

    let summary = ScanSummary {
        root: root_str,
        total_size,
        total_files,
        total_dirs: dirs.len() as u64,
        skipped_dirs: skipped,
        duration_ms: started.elapsed().as_millis() as u64,
        finished_at: now_secs(),
        categories: cats,
        candidate_files: files.len() as u64,
        unused_6m_size: u_size,
        unused_6m_files: u_files,
        cancelled,
    };
    ScanData { summary, dirs, dir_index, files }
}

impl ScanData {
    /// Keeps the in-memory picture right after whole folders were deleted.
    pub fn forget_dirs(&mut self, removed: &[String]) {
        for path in removed {
            let Some(&idx) = self.dir_index.get(&key(path)) else { continue };
            let (size, files) = (self.dirs[idx].total_size, self.dirs[idx].total_files);
            let mut d = self.dirs[idx].parent;
            while let Some(i) = d {
                self.dirs[i].total_size = self.dirs[i].total_size.saturating_sub(size);
                self.dirs[i].total_files = self.dirs[i].total_files.saturating_sub(files);
                d = self.dirs[i].parent;
            }
            if let Some(p) = self.dirs[idx].parent {
                self.dirs[p].children.retain(|&c| c != idx);
            }
            self.dirs[idx].total_size = 0;
            self.dirs[idx].total_files = 0;
            self.dir_index.remove(&key(path));

            // Big files are tracked one by one; the rest were build output.
            let prefix = key(path) + "\\";
            let mut known = 0u64;
            let cats = &mut self.summary.categories;
            self.files.retain(|f| {
                if !key(&f.path).starts_with(&prefix) {
                    return true;
                }
                known += f.size;
                let c = &mut cats[f.category as usize];
                c.size = c.size.saturating_sub(f.size);
                c.files = c.files.saturating_sub(1);
                false
            });
            let code = &mut cats[6];
            code.size = code.size.saturating_sub(size.saturating_sub(known));
            self.summary.total_size = self.summary.total_size.saturating_sub(size);
            self.summary.total_files = self.summary.total_files.saturating_sub(files);
            self.summary.total_dirs = self.summary.total_dirs.saturating_sub(1);
        }
        self.refresh_counts();
    }

    fn refresh_counts(&mut self) {
        self.summary.candidate_files = self.files.len() as u64;
        let six_months_ago = now_secs() - 182 * 86_400;
        let unused = self.files.iter().filter(|f| f.modified.max(f.accessed) < six_months_ago);
        self.summary.unused_6m_files = unused.clone().count() as u64;
        self.summary.unused_6m_size = unused.map(|f| f.size).sum();
    }

    /// Keeps the in-memory picture right after files go to the Recycle Bin.
    pub fn forget_files(&mut self, removed: &[String]) {
        let removed: std::collections::HashSet<String> = removed.iter().map(|p| key(p)).collect();
        let mut kept = Vec::with_capacity(self.files.len());
        for f in self.files.drain(..) {
            if removed.contains(&key(&f.path)) {
                let mut d = Some(f.dir);
                while let Some(i) = d {
                    self.dirs[i].total_size = self.dirs[i].total_size.saturating_sub(f.size);
                    self.dirs[i].total_files = self.dirs[i].total_files.saturating_sub(1);
                    d = self.dirs[i].parent;
                }
                self.dirs[f.dir].own_size = self.dirs[f.dir].own_size.saturating_sub(f.size);
                self.dirs[f.dir].own_files = self.dirs[f.dir].own_files.saturating_sub(1);
                let c = &mut self.summary.categories[f.category as usize];
                c.size = c.size.saturating_sub(f.size);
                c.files = c.files.saturating_sub(1);
                self.summary.total_size = self.summary.total_size.saturating_sub(f.size);
                self.summary.total_files = self.summary.total_files.saturating_sub(1);
            } else {
                kept.push(f);
            }
        }
        self.files = kept;
        self.refresh_counts();
    }
}
