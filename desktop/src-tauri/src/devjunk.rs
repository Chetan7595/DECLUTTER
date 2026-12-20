//! Leftovers found in the last storage scan: build output of developer
//! projects (rebuilt by the project's own tools) and empty folders.
//!
//! Every remove call checks each path again on disk, so the UI can't talk the
//! backend into deleting anything else.

use crate::safety;
use crate::scanner::{now_secs, unix_secs, ScanData};
use serde::Serialize;
use std::path::{Path, PathBuf};

/// A folder that a build tool or package manager recreates.
struct Kind {
    folder: &'static str,
    /// A file next to the folder that proves it belongs to a project.
    /// `*.ext` matches any file with that extension.
    markers: &'static [&'static str],
    tool: &'static str,
    restore: &'static str,
}

const GRADLE: &[&str] = &["build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts"];
const DOTNET: &[&str] = &["*.csproj", "*.fsproj", "*.vbproj"];

const KINDS: &[Kind] = &[
    Kind { folder: "node_modules", markers: &["package.json"], tool: "Node.js", restore: "npm install" },
    Kind { folder: ".next", markers: &["package.json"], tool: "Next.js", restore: "npm run build" },
    Kind { folder: ".angular", markers: &["angular.json"], tool: "Angular", restore: "ng build" },
    Kind { folder: "target", markers: &["Cargo.toml"], tool: "Rust", restore: "cargo build" },
    Kind { folder: "build", markers: GRADLE, tool: "Gradle", restore: "a Gradle build" },
    Kind { folder: ".gradle", markers: GRADLE, tool: "Gradle", restore: "a Gradle build" },
    Kind { folder: "bin", markers: DOTNET, tool: ".NET", restore: "dotnet build" },
    Kind { folder: "obj", markers: DOTNET, tool: ".NET", restore: "dotnet build" },
];

/// Build folders smaller than this are not worth listing.
const MIN_DEV_FOLDER_SIZE: u64 = 1024 * 1024;

/// Folders Windows or the user expects to exist even when empty.
const KEEP_EMPTY: &[&str] = &[
    "desktop", "documents", "downloads", "music", "pictures", "videos", "favorites", "links",
    "contacts", "searches", "saved games", "3d objects", "onedrive", "camera roll", "saved pictures",
    "screenshots", "templates", "start menu", "startup", "public",
];

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct DevFolder {
    pub path: String,
    pub project: String,
    pub project_name: String,
    pub tool: String,
    pub restore: String,
    pub size: u64,
    pub files: u64,
    /// Newest change to the project's own files (not its build output), Unix seconds.
    pub last_activity: i64,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct EmptyFolder {
    pub path: String,
    pub name: String,
    pub modified: i64,
}

fn name_of(path: &Path) -> String {
    path.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default()
}

fn has_marker(project: &Path, markers: &[&str]) -> bool {
    markers.iter().any(|m| match m.strip_prefix("*.") {
        None => project.join(m).is_file(),
        Some(ext) => std::fs::read_dir(project).map_or(false, |rd| {
            rd.flatten().any(|e| {
                let p = e.path();
                p.is_file() && p.extension().is_some_and(|x| x.to_string_lossy().eq_ignore_ascii_case(ext))
            })
        }),
    })
}

/// True when the project lives inside an installed tool rather than being the
/// user's own: VS Code extensions (`.vscode`), tool caches (`.cache`, `.cargo`),
/// Python packages, browser profiles and so on.
fn is_installed_tool(project: &Path) -> bool {
    project.components().any(|c| {
        let seg = c.as_os_str().to_string_lossy().to_lowercase();
        seg.starts_with('.') || seg == "site-packages"
    }) || inside_app_data(&project.join("x"))
}

/// The kind of build folder `path` is, if its project file sits next to it
/// and the project is the user's own.
fn kind_of(path: &Path) -> Option<&'static Kind> {
    let name = name_of(path).to_lowercase();
    let parent = path.parent()?;
    if is_installed_tool(parent) {
        return None;
    }
    KINDS.iter().find(|k| k.folder == name && has_marker(parent, k.markers))
}

fn is_build_folder_name(name: &str) -> bool {
    KINDS.iter().any(|k| k.folder.eq_ignore_ascii_case(name))
}

/// A real folder: not a link, junction or cloud placeholder.
fn is_plain_dir(meta: &std::fs::Metadata) -> bool {
    const ATTR_REPARSE_POINT: u32 = 0x400;
    meta.is_dir()
        && !meta.file_type().is_symlink()
        && safety::attributes(meta) & ATTR_REPARSE_POINT == 0
        && !safety::is_cloud_placeholder(safety::attributes(meta))
}

/// Newest modification time among the project's own files, skipping build
/// output and hidden folders such as `.git`. Bounded so huge projects stay fast.
fn last_activity(project: &Path) -> i64 {
    const MAX_DEPTH: usize = 4;
    const MAX_ENTRIES: usize = 5_000;
    let mut newest = 0;
    let mut seen = 0;
    let mut stack = vec![(project.to_path_buf(), 0usize)];
    while let Some((dir, depth)) = stack.pop() {
        let Ok(rd) = std::fs::read_dir(&dir) else { continue };
        for e in rd.flatten() {
            seen += 1;
            if seen > MAX_ENTRIES {
                return newest;
            }
            let Ok(ft) = e.file_type() else { continue };
            if ft.is_symlink() {
                continue;
            }
            let name = e.file_name().to_string_lossy().to_string();
            if ft.is_dir() {
                if depth < MAX_DEPTH && !name.starts_with('.') && !is_build_folder_name(&name) {
                    stack.push((e.path(), depth + 1));
                }
                continue;
            }
            if let Ok(meta) = e.metadata() {
                newest = newest.max(unix_secs(meta.modified()));
            }
        }
    }
    newest
}

/// Build folders in the scanned tree, biggest first. Nested ones (a
/// `node_modules` inside another) are counted in their outermost folder.
pub fn find_dev_folders(data: &ScanData) -> Vec<DevFolder> {
    let mut inside = vec![false; data.dirs.len()];
    let mut out = vec![];
    for (i, d) in data.dirs.iter().enumerate() {
        if let Some(p) = d.parent {
            if inside[p] {
                inside[i] = true;
                continue;
            }
        }
        if d.parent.is_none() || d.total_size < MIN_DEV_FOLDER_SIZE {
            continue;
        }
        let path = Path::new(&d.path);
        if !is_build_folder_name(&name_of(path)) || safety::is_protected(path) {
            continue;
        }
        let Some(kind) = kind_of(path) else { continue };
        inside[i] = true;
        let project = path.parent().unwrap_or(path);
        out.push(DevFolder {
            path: d.path.clone(),
            project: project.to_string_lossy().to_string(),
            project_name: name_of(project),
            tool: kind.tool.into(),
            restore: kind.restore.into(),
            size: d.total_size,
            files: d.total_files,
            last_activity: last_activity(project),
        });
    }
    out.sort_by(|a, b| b.size.cmp(&a.size));
    out
}

/// True when the folder holds nothing but (recursively) empty real folders.
/// Checked on disk: the scan skips links and online-only cloud files.
fn is_really_empty(dir: &Path) -> bool {
    let Ok(rd) = std::fs::read_dir(dir) else { return false };
    rd.flatten().all(|e| {
        let Ok(meta) = std::fs::symlink_metadata(e.path()) else { return false };
        is_plain_dir(&meta) && is_really_empty(&e.path())
    })
}

/// Folders whose insides belong to a tool (git, Gradle, Python, a build), even when empty.
const TOOL_FOLDERS: &[&str] = &["site-packages", "__pycache__", "venv", "env", "lib", "include", "scripts"];

fn inside_tool_folder(path: &Path) -> bool {
    path.components().any(|c| {
        let seg = c.as_os_str().to_string_lossy().to_lowercase();
        seg.starts_with('.') || seg.starts_with('$') || is_build_folder_name(&seg) || TOOL_FOLDERS.contains(&seg.as_str())
    })
}

/// Files that mark a folder as an app's own data (a browser profile, a Python
/// environment): empty folders anywhere inside it are left alone.
const APP_DATA_MARKERS: &[&str] = &["Local State", "prefs.js", "pyvenv.cfg", "conda-meta"];

fn inside_app_data(path: &Path) -> bool {
    path.ancestors().skip(1).any(|a| APP_DATA_MARKERS.iter().any(|m| a.join(m).exists()))
}

fn may_remove_empty(path: &Path) -> bool {
    let name = name_of(path);
    if name.is_empty() || KEEP_EMPTY.contains(&name.to_lowercase().as_str()) || inside_tool_folder(path) {
        return false;
    }
    if safety::is_protected(path) {
        return false;
    }
    // Never a drive's top-level folder, anything at the top of a user profile
    // (apps create those), or anything in OneDrive.
    let lower = path.to_string_lossy().to_lowercase().replace('/', "\\");
    let depth = lower.trim_start_matches("\\\\?\\").split('\\').filter(|s| !s.is_empty()).count();
    // On Linux that's `/home/<user>/<folder>`, and `/media/<user>/<drive>`.
    let unix_top = if lower.starts_with("\\run\\media\\") {
        4
    } else if lower.starts_with("\\home\\") || lower.starts_with("\\media\\") {
        3
    } else {
        0
    };
    if depth <= 2 || (lower.contains("\\users\\") && depth <= 4) || depth <= unix_top || lower.contains("\\onedrive") {
        return false;
    }
    let Ok(meta) = std::fs::symlink_metadata(path) else { return false };
    is_plain_dir(&meta) && !safety::is_hidden_or_system(safety::attributes(&meta)) && !inside_app_data(path)
}

/// Outermost empty folders in the scanned tree.
pub fn find_empty_folders(data: &ScanData) -> Vec<EmptyFolder> {
    let mut out = vec![];
    for d in &data.dirs {
        if d.total_files != 0 {
            continue;
        }
        if let Some(p) = d.parent {
            if data.dirs[p].total_files == 0 && data.dirs[p].parent.is_some() {
                continue; // reported through its empty parent
            }
        } else {
            continue; // the scan root itself
        }
        let path = Path::new(&d.path);
        if !may_remove_empty(path) || !is_really_empty(path) {
            continue;
        }
        let modified = std::fs::metadata(path).map(|m| unix_secs(m.modified())).unwrap_or(0);
        out.push(EmptyFolder { path: d.path.clone(), name: name_of(path), modified });
    }
    out.sort_by(|a, b| a.path.to_lowercase().cmp(&b.path.to_lowercase()));
    out
}

#[derive(Serialize, Default, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct RemoveResult {
    pub removed: u64,
    pub failed: u64,
    pub freed: u64,
    pub files: u64,
    pub removed_paths: Vec<String>,
}

pub(crate) fn tree_size(dir: &Path) -> (u64, u64) {
    let (mut size, mut files) = (0, 0);
    let mut stack = vec![dir.to_path_buf()];
    while let Some(d) = stack.pop() {
        let Ok(rd) = std::fs::read_dir(&d) else { continue };
        for e in rd.flatten() {
            let Ok(ft) = e.file_type() else { continue };
            if ft.is_symlink() {
                continue;
            }
            if ft.is_dir() {
                stack.push(e.path());
            } else if let Ok(m) = e.metadata() {
                size += m.len();
                files += 1;
            }
        }
    }
    (size, files)
}

/// Deletes build folders for good: the project's tools rebuild them, and the
/// Recycle Bin can't hold hundreds of thousands of small files.
pub fn remove_dev_folders(paths: &[String]) -> RemoveResult {
    let mut r = RemoveResult::default();
    for p in paths {
        let path = PathBuf::from(p);
        let ok = !safety::is_protected(&path)
            && std::fs::symlink_metadata(&path).is_ok_and(|m| is_plain_dir(&m))
            && kind_of(&path).is_some();
        if !ok {
            r.failed += 1;
            continue;
        }
        let (size, files) = tree_size(&path);
        // Links inside (pnpm, npm link) are removed, never followed.
        match std::fs::remove_dir_all(&path) {
            Ok(()) => {
                r.removed += 1;
                r.freed += size;
                r.files += files;
                r.removed_paths.push(p.clone());
            }
            Err(_) => {
                // Usually a file held open by a running dev server.
                let (left, left_files) = tree_size(&path);
                r.failed += 1;
                r.freed += size.saturating_sub(left);
                r.files += files.saturating_sub(left_files);
            }
        }
    }
    r
}

/// Sends empty folders to the Recycle Bin, re-checking each one first.
pub fn remove_empty_folders(paths: &[String]) -> RemoveResult {
    let mut r = RemoveResult::default();
    for p in paths {
        let path = PathBuf::from(p);
        if may_remove_empty(&path) && is_really_empty(&path) && trash::delete(&path).is_ok() {
            r.removed += 1;
            r.removed_paths.push(p.clone());
        } else {
            r.failed += 1;
        }
    }
    r
}

/// Days since the project was last changed.
pub fn idle_days(f: &DevFolder) -> i64 {
    (now_secs() - f.last_activity) / 86_400
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::scanner;
    use std::fs;
    use std::sync::atomic::AtomicBool;

    struct TempDir(PathBuf);
    impl TempDir {
        fn new(name: &str) -> Self {
            // Not the system temp folder (under AppData, protected) nor `target`
            // (a build folder name), so the safety rules see a normal user folder.
            // desktop/test-tmp, written without `..`: Linux safety rules refuse such paths.
            let p = Path::new(env!("CARGO_MANIFEST_DIR")).parent().unwrap().join("test-tmp").join(format!("{name}-{}", std::process::id()));
            let p = std::path::absolute(&p).unwrap();
            let _ = fs::remove_dir_all(&p);
            fs::create_dir_all(&p).unwrap();
            TempDir(p)
        }
        fn file(&self, rel: &str, bytes: usize) -> PathBuf {
            let p = self.0.join(rel);
            fs::create_dir_all(p.parent().unwrap()).unwrap();
            fs::write(&p, vec![1u8; bytes]).unwrap();
            p
        }
        fn dir(&self, rel: &str) -> PathBuf {
            let p = self.0.join(rel);
            fs::create_dir_all(&p).unwrap();
            p
        }
        fn scan(&self) -> ScanData {
            scanner::scan(&self.0, &AtomicBool::new(false), |_| {})
        }
    }
    impl Drop for TempDir {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
            let _ = fs::remove_dir(self.0.parent().unwrap()); // only if no other test still uses it
        }
    }

    const MB: usize = 1024 * 1024;

    #[test]
    fn finds_build_folders_only_next_to_their_project_file() {
        let t = TempDir::new("dev-find");
        t.file("web/package.json", 10);
        t.file("web/src/index.js", 10);
        t.file("web/node_modules/react/index.js", 2 * MB);
        t.file("web/node_modules/a/node_modules/b/x.js", MB);
        t.file("rusty/Cargo.toml", 10);
        t.file("rusty/target/debug/app.exe", 2 * MB + MB / 2);
        t.file("app/build.gradle.kts", 10);
        t.file("app/build/outputs/app.apk", 2 * MB);
        t.file("photos/build/holiday.jpg", 5 * MB); // no project file: user data
        t.file("notes/target/plan.docx", 5 * MB);
        t.file("tiny/package.json", 10);
        t.file("tiny/node_modules/x.js", 100);
        t.file(".vscode/extensions/ext-1.0/package.json", 10); // an installed extension
        t.file(".vscode/extensions/ext-1.0/node_modules/lib/x.js", 2 * MB);
        t.file("py/venv/Lib/site-packages/tool/package.json", 10);
        t.file("py/venv/Lib/site-packages/tool/node_modules/x.js", 2 * MB);

        let found = find_dev_folders(&t.scan());
        let names: Vec<(String, String)> = found.iter().map(|f| (f.project_name.clone(), f.tool.clone())).collect();
        assert_eq!(
            names,
            vec![
                ("web".to_string(), "Node.js".to_string()),
                ("rusty".to_string(), "Rust".to_string()),
                ("app".to_string(), "Gradle".to_string()),
            ]
        );
        assert_eq!(found[0].size, 3 * MB as u64);
        assert!(found[0].last_activity > 0);
    }

    #[test]
    fn last_activity_ignores_build_output() {
        let t = TempDir::new("dev-activity");
        let src = t.file("p/src/main.rs", 10);
        t.file("p/Cargo.toml", 10);
        let old = std::time::SystemTime::now() - std::time::Duration::from_secs(200 * 86_400);
        fs::File::options().write(true).open(&src).unwrap().set_modified(old).unwrap();
        fs::File::options().write(true).open(t.0.join("p/Cargo.toml")).unwrap().set_modified(old).unwrap();
        t.file("p/target/debug/fresh.o", MB); // just built: must not count
        let f = find_dev_folders(&t.scan());
        assert_eq!(f.len(), 1);
        assert!(idle_days(&f[0]) >= 199, "idle {}", idle_days(&f[0]));
    }

    #[test]
    fn removes_only_real_build_folders() {
        let t = TempDir::new("dev-remove");
        t.file("web/package.json", 10);
        t.file("web/node_modules/a/b.js", 1000);
        t.file("docs/node_modules/keep.txt", 1000); // no package.json
        let r = remove_dev_folders(&[
            t.0.join("web/node_modules").to_string_lossy().to_string(),
            t.0.join("docs/node_modules").to_string_lossy().to_string(),
            t.0.join("web").to_string_lossy().to_string(),
        ]);
        assert_eq!((r.removed, r.failed, r.freed, r.files), (1, 2, 1000, 1));
        assert!(!t.0.join("web/node_modules").exists());
        assert!(t.0.join("web/package.json").exists());
        assert!(t.0.join("docs/node_modules/keep.txt").exists());
    }

    #[test]
    fn finds_outermost_empty_folders_and_skips_special_ones() {
        let t = TempDir::new("empty-find");
        t.dir("projects/old/a/b");
        t.dir("projects/alone");
        t.dir("projects/Downloads");
        t.dir("projects/.cache");
        t.file("projects/full/x.txt", 1);
        t.dir("projects/repo/.git/objects/pack");
        t.file("projects/repo/.git/HEAD", 1);
        t.dir("projects/web/node_modules/.cache/empty");
        t.file("projects/web/node_modules/a.js", 1);
        t.dir("projects/py/venv/Lib/site-packages/empty");
        t.file("projects/py/venv/pyvenv.cfg", 1);
        t.file("projects/browser/Local State", 1);
        t.dir("projects/browser/Default/blob_storage");
        let found = find_empty_folders(&t.scan());
        let names: Vec<&str> = found.iter().map(|f| f.name.as_str()).collect();
        assert_eq!(names, vec!["alone", "old"]);
    }

    #[test]
    fn a_folder_with_only_a_link_is_not_empty() {
        let t = TempDir::new("empty-link");
        let target = t.dir("data/target");
        t.file("data/target/x.txt", 1);
        let holder = t.dir("data/holder");
        // Directory symlinks need a privilege on Windows; junctions don't, but
        // creating one needs extra code, so skip the check when links can't be made.
        #[cfg(windows)]
        let made = std::os::windows::fs::symlink_dir(&target, holder.join("link")).is_ok();
        #[cfg(not(windows))]
        let made = std::os::unix::fs::symlink(&target, holder.join("link")).is_ok();
        if made {
            assert!(!is_really_empty(&holder));
        }
        assert!(is_really_empty(&t.dir("data/really-empty")));
    }
}
