//! Known places where Windows and apps leave throw-away files.
//! Temporary files and caches are deleted directly (apps recreate them);
//! old installers in Downloads are the user's files, so they go to the Recycle Bin.

use crate::safety;
use crate::scanner::{now_secs, unix_secs};
use serde::Serialize;
use std::path::{Path, PathBuf};

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct JunkCategory {
    pub id: String,
    pub name: String,
    pub description: String,
    pub size: u64,
    pub files: u64,
    /// true: files go to the Recycle Bin. false: deleted directly (regenerable).
    pub recycle: bool,
    pub needs_admin: bool,
    pub recommended: bool,
}

pub(crate) struct Def {
    pub(crate) id: &'static str,
    name: &'static str,
    description: &'static str,
    recycle: bool,
    needs_admin: bool,
    recommended: bool,
    /// Only files untouched for at least this many days.
    min_age_days: i64,
    /// Only these extensions (lower-case); empty means all files.
    exts: &'static [&'static str],
    /// Only look at the top level of each root (don't recurse).
    shallow: bool,
}

pub(crate) const DEFS: &[Def] = &[
    Def {
        id: "user-temp",
        name: "Temporary files",
        description: "Leftovers that apps put in your Temp folder. Files used in the last 24 hours are kept.",
        recycle: false,
        needs_admin: false,
        recommended: true,
        min_age_days: 1,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "browser-cache",
        name: "Browser cache",
        description: "Cached web pages and images from Chrome, Edge and Brave. Sites may load a little slower the first time afterwards. Close your browser first for the best result.",
        recycle: false,
        needs_admin: false,
        recommended: true,
        min_age_days: 0,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "crash-dumps",
        name: "Crash reports",
        description: "Memory dumps and error reports saved when apps crashed.",
        recycle: false,
        needs_admin: false,
        recommended: true,
        min_age_days: 0,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "windows-temp",
        name: "Windows temporary files",
        description: "Temporary files Windows keeps in C:\\Windows\\Temp. Some need administrator rights and will be skipped.",
        recycle: false,
        needs_admin: true,
        recommended: true,
        min_age_days: 1,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "update-cache",
        name: "Windows Update downloads",
        description: "Update packages that were already installed. Needs administrator rights.",
        recycle: false,
        needs_admin: true,
        recommended: false,
        min_age_days: 3,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "dev-caches",
        name: "Developer caches",
        description: "Packages downloaded by npm, pip, Yarn, NuGet, Cargo and Go, and Go's build cache. They are downloaded again the next time a project needs them. Files used in the last 7 days are kept.",
        recycle: false,
        needs_admin: false,
        recommended: false,
        min_age_days: 7,
        exts: &[],
        shallow: false,
    },
    Def {
        id: "old-installers",
        name: "Old installers in Downloads",
        description: "Setup files and archives in Downloads older than 30 days. These go to the Recycle Bin so you can get them back.",
        recycle: true,
        needs_admin: false,
        recommended: false,
        min_age_days: 30,
        exts: &["exe", "msi", "msix", "zip", "rar", "7z", "iso"],
        shallow: true,
    },
];

fn roots(id: &str) -> Vec<PathBuf> {
    let local = dirs::data_local_dir();
    let mut out = vec![];
    match id {
        "user-temp" => out.push(std::env::temp_dir()),
        "windows-temp" => {
            let win = std::env::var("SystemRoot").unwrap_or_else(|_| "C:\\Windows".into());
            out.push(PathBuf::from(win).join("Temp"));
        }
        "update-cache" => {
            let win = std::env::var("SystemRoot").unwrap_or_else(|_| "C:\\Windows".into());
            out.push(PathBuf::from(win).join("SoftwareDistribution").join("Download"));
        }
        "crash-dumps" => {
            if let Some(l) = &local {
                out.push(l.join("CrashDumps"));
                out.push(l.join("Microsoft\\Windows\\WER\\ReportArchive"));
                out.push(l.join("Microsoft\\Windows\\WER\\ReportQueue"));
            }
        }
        "browser-cache" => {
            if let Some(l) = &local {
                for browser in [
                    "Google\\Chrome\\User Data",
                    "Microsoft\\Edge\\User Data",
                    "BraveSoftware\\Brave-Browser\\User Data",
                ] {
                    let base = l.join(browser);
                    let Ok(rd) = std::fs::read_dir(&base) else { continue };
                    for profile in rd.flatten() {
                        let p = profile.path();
                        if !p.is_dir() {
                            continue;
                        }
                        for sub in ["Cache\\Cache_Data", "Code Cache", "GPUCache", "Service Worker\\CacheStorage"] {
                            let c = p.join(sub);
                            if c.is_dir() {
                                out.push(c);
                            }
                        }
                    }
                }
            }
        }
        "dev-caches" => {
            if let Some(l) = &local {
                for sub in ["npm-cache\\_cacache", "pip\\cache", "Yarn\\Cache", "NuGet\\v3-cache", "go-build"] {
                    out.push(l.join(sub));
                }
            }
            let cargo_home = std::env::var_os("CARGO_HOME")
                .map(PathBuf::from)
                .or_else(|| dirs::home_dir().map(|h| h.join(".cargo")));
            if let Some(c) = cargo_home {
                // Only the downloaded .crate archives; the unpacked sources are used by builds.
                out.push(c.join("registry").join("cache"));
            }
        }
        "old-installers" => {
            if let Some(d) = dirs::download_dir() {
                out.push(d);
            }
        }
        _ => {}
    }
    out
}

pub(crate) fn collect(def: &Def) -> Vec<(PathBuf, u64)> {
    let cutoff = now_secs() - def.min_age_days * 86_400;
    let keep = |path: &Path, meta: &std::fs::Metadata| {
        if safety::is_cloud_placeholder(safety::attributes(meta)) {
            return false;
        }
        if !def.exts.is_empty() {
            let ext = path.extension().map(|x| x.to_string_lossy().to_lowercase()).unwrap_or_default();
            if !def.exts.contains(&ext.as_str()) {
                return false;
            }
        }
        def.min_age_days == 0 || unix_secs(meta.modified()).max(unix_secs(meta.accessed())) <= cutoff
    };
    walk(roots(def.id), !def.shallow, keep)
}

/// Lists every file under `roots` (and their subfolders when `deep`), a few
/// folders at a time, keeping those `keep` accepts. Links are not followed.
fn walk(roots: Vec<PathBuf>, deep: bool, keep: impl Fn(&Path, &std::fs::Metadata) -> bool + Sync) -> Vec<(PathBuf, u64)> {
    use std::sync::{mpsc, Mutex};
    let (job_tx, job_rx) = mpsc::channel::<PathBuf>();
    let job_rx = Mutex::new(job_rx);
    let (out_tx, out_rx) = mpsc::channel::<(Vec<PathBuf>, Vec<(PathBuf, u64)>)>();
    let mut out = vec![];
    std::thread::scope(|scope| {
        for _ in 0..4 {
            let (job_rx, out_tx, keep) = (&job_rx, out_tx.clone(), &keep);
            scope.spawn(move || loop {
                let Ok(dir) = job_rx.lock().unwrap().recv() else { return };
                let (mut dirs, mut files) = (vec![], vec![]);
                if let Ok(rd) = std::fs::read_dir(&dir) {
                    for e in rd.flatten() {
                        let Ok(ft) = e.file_type() else { continue };
                        if ft.is_symlink() {
                            continue;
                        }
                        if ft.is_dir() {
                            if deep {
                                dirs.push(e.path());
                            }
                            continue;
                        }
                        let Ok(meta) = e.metadata() else { continue };
                        let path = e.path();
                        if keep(&path, &meta) {
                            files.push((path, meta.len()));
                        }
                    }
                }
                if out_tx.send((dirs, files)).is_err() {
                    return;
                }
            });
        }
        drop(out_tx);
        let mut pending = 0usize;
        for r in roots {
            if job_tx.send(r).is_ok() {
                pending += 1;
            }
        }
        while pending > 0 {
            let Ok((dirs, files)) = out_rx.recv() else { break };
            pending -= 1;
            out.extend(files);
            for d in dirs {
                if job_tx.send(d).is_ok() {
                    pending += 1;
                }
            }
        }
        drop(job_tx);
    });
    out
}

/// Every category is listed on its own thread; they look in different folders.
pub fn scan_all() -> Vec<JunkCategory> {
    let found: Vec<Vec<(PathBuf, u64)>> = std::thread::scope(|scope| {
        let handles: Vec<_> = DEFS.iter().map(|d| scope.spawn(move || collect(d))).collect();
        handles.into_iter().map(|h| h.join().unwrap_or_default()).collect()
    });
    DEFS.iter()
        .zip(found)
        .map(|(d, files)| {
            JunkCategory {
                id: d.id.into(),
                name: d.name.into(),
                description: d.description.into(),
                size: files.iter().map(|f| f.1).sum(),
                files: files.len() as u64,
                recycle: d.recycle,
                needs_admin: d.needs_admin,
                recommended: d.recommended,
            }
        })
        .collect()
}

#[derive(Serialize, Default, Clone)]
#[serde(rename_all = "camelCase")]
pub struct CleanResult {
    pub removed: u64,
    pub failed: u64,
    pub freed: u64,
    pub removed_paths: Vec<String>,
}

/// Sends files to the Recycle Bin in batches, falling back to one-by-one so a
/// single locked file doesn't stop the rest.
pub fn recycle(paths: &[(PathBuf, u64)]) -> CleanResult {
    let mut r = CleanResult::default();
    for chunk in paths.chunks(200) {
        let list: Vec<&Path> = chunk.iter().map(|p| p.0.as_path()).collect();
        if trash::delete_all(&list).is_ok() {
            for (p, s) in chunk {
                r.removed += 1;
                r.freed += s;
                r.removed_paths.push(p.to_string_lossy().to_string());
            }
            continue;
        }
        for (p, s) in chunk {
            if !p.exists() {
                // Already handled by the failed batch call.
                r.removed += 1;
                r.freed += s;
                r.removed_paths.push(p.to_string_lossy().to_string());
            } else if trash::delete(p).is_ok() {
                r.removed += 1;
                r.freed += s;
                r.removed_paths.push(p.to_string_lossy().to_string());
            } else {
                r.failed += 1;
            }
        }
    }
    r
}

pub fn clean(ids: &[String]) -> CleanResult {
    let mut total = CleanResult::default();
    for def in DEFS.iter().filter(|d| ids.iter().any(|i| i == d.id)) {
        let files = collect(def);
        if def.recycle {
            let r = recycle(&files);
            total.removed += r.removed;
            total.failed += r.failed;
            total.freed += r.freed;
            continue;
        }
        for (p, s) in &files {
            if std::fs::remove_file(p).is_ok() {
                total.removed += 1;
                total.freed += s;
            } else {
                total.failed += 1; // usually in use by a running app
            }
        }
        // Tidy now-empty sub-folders, never the roots themselves.
        for root in roots(def.id) {
            remove_empty_dirs(&root, true);
        }
    }
    total
}

fn remove_empty_dirs(dir: &Path, is_root: bool) {
    let Ok(rd) = std::fs::read_dir(dir) else { return };
    for e in rd.flatten() {
        if e.file_type().map(|t| t.is_dir() && !t.is_symlink()).unwrap_or(false) {
            remove_empty_dirs(&e.path(), false);
        }
    }
    if !is_root {
        let _ = std::fs::remove_dir(dir); // fails harmlessly if not empty
    }
}
