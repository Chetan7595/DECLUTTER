//! OneDrive awareness. Files in a OneDrive folder can be made "online-only":
//! OneDrive keeps them in the cloud and frees the space on this PC, and opening
//! one downloads it again. That's the safe way to get space back from synced
//! files, because deleting one also deletes it from OneDrive and every other
//! device.

use crate::safety;
use crate::scanner::{key, unix_secs, MIN_CANDIDATE_SIZE};
use serde::Serialize;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::OnceLock;

/// "Always keep on this device".
pub const ATTR_PINNED: u32 = 0x80000;

/// How many of the biggest local files to list.
const MAX_FILES: usize = 300;

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CloudRoot {
    /// "OneDrive" or "OneDrive (work or school)".
    pub name: String,
    pub path: String,
}

#[derive(Serialize, Default, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct RootStats {
    pub name: String,
    pub path: String,
    /// Downloaded to this PC, so using disk space.
    pub local_size: u64,
    pub local_files: u64,
    /// In the cloud only: no space used here.
    pub online_size: u64,
    pub online_files: u64,
    /// Marked "Always keep on this device".
    pub pinned_size: u64,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct CloudFile {
    pub path: String,
    pub name: String,
    pub folder: String,
    pub size: u64,
    pub last_used: i64,
    /// "Always keep on this device"; Declutter doesn't pick these by default.
    pub pinned: bool,
}

#[derive(Serialize, Default, Debug)]
#[serde(rename_all = "camelCase")]
pub struct CloudOverview {
    pub roots: Vec<RootStats>,
    /// The biggest files stored on this PC, biggest first.
    pub files: Vec<CloudFile>,
}

#[derive(Serialize, Default, Debug)]
#[serde(rename_all = "camelCase")]
pub struct OnlineOnlyResult {
    pub done: u64,
    pub bytes: u64,
    pub failed: u64,
    pub done_paths: Vec<String>,
}

/// The OneDrive folders of this user, from the variables OneDrive sets.
pub fn roots() -> &'static [CloudRoot] {
    static ROOTS: OnceLock<Vec<CloudRoot>> = OnceLock::new();
    ROOTS.get_or_init(|| {
        let vars = [
            ("OneDriveConsumer", "OneDrive"),
            ("OneDriveCommercial", "OneDrive (work or school)"),
            ("OneDrive", "OneDrive"),
        ];
        roots_from(vars.iter().map(|(var, name)| (std::env::var(var).ok(), *name)))
    })
}

fn roots_from(found: impl Iterator<Item = (Option<String>, &'static str)>) -> Vec<CloudRoot> {
    let mut out: Vec<CloudRoot> = vec![];
    for (path, name) in found {
        let Some(path) = path.map(|p| p.trim_end_matches(['\\', '/']).to_string()) else { continue };
        if path.is_empty() || out.iter().any(|r| key(&r.path) == key(&path)) || !Path::new(&path).is_dir() {
            continue;
        }
        out.push(CloudRoot { name: name.into(), path });
    }
    out
}

/// The OneDrive folder `path` is in, if any.
pub fn root_of<'a>(roots: &'a [CloudRoot], path: &str) -> Option<&'a CloudRoot> {
    let p = key(path);
    roots.iter().find(|r| {
        let root = key(&r.path);
        p.len() > root.len() && p.starts_with(&root) && p[root.len()..].starts_with('\\')
    })
}

pub fn in_cloud_folder(path: &str) -> bool {
    root_of(roots(), path).is_some()
}

/// Adds up each OneDrive folder and lists its biggest downloaded files. Only
/// reads what the folder listing already says, so nothing gets downloaded.
pub fn overview(roots: &[CloudRoot], cancel: &AtomicBool) -> CloudOverview {
    let mut out = CloudOverview::default();
    for root in roots {
        let mut stats = RootStats { name: root.name.clone(), path: root.path.clone(), ..Default::default() };
        let mut stack = vec![PathBuf::from(&root.path)];
        while let Some(dir) = stack.pop() {
            if cancel.load(Ordering::Relaxed) {
                break;
            }
            let Ok(rd) = std::fs::read_dir(&dir) else { continue };
            for entry in rd.flatten() {
                let Ok(ft) = entry.file_type() else { continue };
                if ft.is_symlink() {
                    continue;
                }
                if ft.is_dir() {
                    stack.push(entry.path());
                    continue;
                }
                let Ok(meta) = entry.metadata() else { continue };
                let attrs = safety::attributes(&meta);
                let size = meta.len();
                if safety::is_cloud_placeholder(attrs) {
                    stats.online_size += size;
                    stats.online_files += 1;
                    continue;
                }
                stats.local_size += size;
                stats.local_files += 1;
                let pinned = attrs & ATTR_PINNED != 0;
                if pinned {
                    stats.pinned_size += size;
                }
                if size >= MIN_CANDIDATE_SIZE && !safety::is_hidden_or_system(attrs) {
                    let path = entry.path();
                    out.files.push(CloudFile {
                        name: entry.file_name().to_string_lossy().to_string(),
                        folder: dir.to_string_lossy().to_string(),
                        path: path.to_string_lossy().to_string(),
                        size,
                        last_used: unix_secs(meta.modified()).max(unix_secs(meta.accessed())),
                        pinned,
                    });
                }
            }
        }
        out.roots.push(stats);
    }
    out.files.sort_by(|a, b| b.size.cmp(&a.size));
    out.files.truncate(MAX_FILES);
    out
}

/// Asks OneDrive to keep `paths` in the cloud only. Each must be a downloaded
/// file inside a OneDrive folder; anything else is skipped. OneDrive frees
/// the space within a few seconds, and the files stay in OneDrive.
pub fn make_online_only(roots: &[CloudRoot], paths: &[String]) -> OnlineOnlyResult {
    let mut r = OnlineOnlyResult::default();
    for p in paths {
        let size = match check(roots, p) {
            Ok(size) => size,
            Err(_) => {
                r.failed += 1;
                continue;
            }
        };
        match attrib(&["-P", "+U", p]) {
            Ok(()) => {
                r.done += 1;
                r.bytes += size;
                r.done_paths.push(p.clone());
            }
            Err(_) => r.failed += 1,
        }
    }
    r
}

/// The file's size if it may be made online-only.
fn check(roots: &[CloudRoot], path: &str) -> Result<u64, String> {
    if root_of(roots, path).is_none() {
        return Err("Not in a OneDrive folder".into());
    }
    if path.contains(['"', '\n', '\r']) || path.split(['\\', '/']).any(|s| s == "..") {
        return Err("Unexpected path".into());
    }
    let meta = std::fs::metadata(path).map_err(|e| e.to_string())?;
    if !meta.is_file() {
        return Err("Not a file".into());
    }
    if safety::is_cloud_placeholder(safety::attributes(&meta)) {
        return Err("Already online-only".into());
    }
    Ok(meta.len())
}

#[cfg(windows)]
fn attrib(args: &[&str]) -> Result<(), String> {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    let out = std::process::Command::new("attrib")
        .args(args)
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .map_err(|e| e.to_string())?;
    // attrib prints its errors to stdout and still exits with 0.
    let text = String::from_utf8_lossy(&out.stdout).trim().to_string();
    if out.status.success() && text.is_empty() {
        Ok(())
    } else {
        Err(text)
    }
}

#[cfg(not(windows))]
fn attrib(_args: &[&str]) -> Result<(), String> {
    Err("Only available on Windows".into())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A folder of its own per test, since tests run at the same time.
    fn temp_root(test: &str) -> (PathBuf, Vec<CloudRoot>) {
        let dir = std::env::temp_dir().join(format!("declutter-cloud-{test}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("Pictures")).unwrap();
        let roots = vec![CloudRoot { name: "OneDrive".into(), path: dir.to_string_lossy().to_string() }];
        (dir, roots)
    }

    #[test]
    fn finds_roots_once_and_skips_missing_ones() {
        let (dir, _) = temp_root("finds_roots_");
        let p = dir.to_string_lossy().to_string();
        let found = roots_from(
            [
                (Some(format!("{p}\\")), "OneDrive"),
                (Some(p.to_uppercase()), "OneDrive"),
                (Some("Z:\\does-not-exist".into()), "OneDrive (work or school)"),
                (None, "OneDrive"),
            ]
            .into_iter(),
        );
        assert_eq!(found, vec![CloudRoot { name: "OneDrive".into(), path: p }]);
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn knows_which_paths_are_inside() {
        let roots = vec![CloudRoot { name: "OneDrive".into(), path: "C:\\Users\\a\\OneDrive".into() }];
        assert!(root_of(&roots, "C:\\Users\\a\\OneDrive\\Pictures\\x.jpg").is_some());
        if cfg!(windows) {
            assert!(root_of(&roots, "c:\\users\\A\\onedrive\\x.jpg").is_some(), "Windows paths ignore case");
        }
        assert!(root_of(&roots, "C:\\Users\\a\\OneDrive").is_none(), "the folder itself is not a file in it");
        assert!(root_of(&roots, "C:\\Users\\a\\OneDrive - Work\\x.jpg").is_none());
        assert!(root_of(&roots, "C:\\Users\\a\\Documents\\x.jpg").is_none());
    }

    #[test]
    fn overview_adds_up_and_lists_big_files() {
        let (dir, roots) = temp_root("overview_add");
        std::fs::write(dir.join("Pictures").join("big.jpg"), vec![0u8; 2 * 1024 * 1024]).unwrap();
        std::fs::write(dir.join("small.txt"), b"hi").unwrap();
        let o = overview(&roots, &AtomicBool::new(false));
        assert_eq!(o.roots[0].local_files, 2);
        assert_eq!(o.roots[0].local_size, 2 * 1024 * 1024 + 2);
        assert_eq!(o.files.len(), 1, "only files of 1 MB or more are listed");
        assert_eq!(o.files[0].name, "big.jpg");
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn refuses_files_outside_onedrive_and_odd_paths() {
        let (dir, roots) = temp_root("refuses_file");
        let outside = std::env::temp_dir().join(format!("declutter-outside-{}.txt", std::process::id()));
        std::fs::write(&outside, b"x").unwrap();
        let r = make_online_only(
            &roots,
            &[
                outside.to_string_lossy().to_string(),
                format!("{}\\Pictures\\..\\..\\x.txt", dir.to_string_lossy()),
                format!("{}\\missing.jpg", dir.to_string_lossy()),
                format!("{}\\Pictures", dir.to_string_lossy()),
            ],
        );
        assert_eq!((r.done, r.failed), (0, 4));
        std::fs::remove_file(outside).unwrap();
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    #[ignore = "reads this PC's real OneDrive folder; run with cargo test -- --ignored"]
    fn live_overview_read_only() {
        let started = std::time::Instant::now();
        let o = overview(roots(), &AtomicBool::new(false));
        println!("{} ms", started.elapsed().as_millis());
        for r in &o.roots {
            println!("{}: local {} MB / {} files, online-only {} MB / {} files, pinned {} MB",
                r.name, r.local_size >> 20, r.local_files, r.online_size >> 20, r.online_files, r.pinned_size >> 20);
        }
        println!("{} big local files, biggest {} MB", o.files.len(), o.files.first().map_or(0, |f| f.size >> 20));
    }

    /// Changes a real file: makes the one file in DECLUTTER_ONLINE_ONLY_TEST
    /// online-only. Undo with `attrib -U "<file>"` and opening the file.
    #[test]
    #[ignore = "changes a real OneDrive file; set DECLUTTER_ONLINE_ONLY_TEST and run with -- --ignored"]
    fn live_make_one_file_online_only() {
        let Ok(path) = std::env::var("DECLUTTER_ONLINE_ONLY_TEST") else { return };
        let r = make_online_only(roots(), &[path]);
        println!("done {} ({} bytes), failed {}", r.done, r.bytes, r.failed);
        assert_eq!((r.done, r.failed), (1, 0));
    }
}
