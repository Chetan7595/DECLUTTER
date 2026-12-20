//! Rules that decide what the app may ever offer to delete.
//! Every delete command re-checks these on the Rust side, so the UI can never
//! talk the backend into removing a system file.

use std::path::Path;

pub const ATTR_HIDDEN: u32 = 0x2;
pub const ATTR_SYSTEM: u32 = 0x4;
pub const ATTR_OFFLINE: u32 = 0x1000;
pub const ATTR_RECALL_ON_OPEN: u32 = 0x40000;
pub const ATTR_RECALL_ON_DATA_ACCESS: u32 = 0x400000;

/// Folders directly under a drive root that belong to Windows or installed programs.
const PROTECTED_ROOT_DIRS: &[&str] = &[
    "windows",
    "program files",
    "program files (x86)",
    "programdata",
    "$recycle.bin",
    "system volume information",
    "recovery",
    "boot",
    "$windows.~bt",
    "$windows.~ws",
    "$winreagent",
    "msocache",
    "perflogs",
    "config.msi",
];

/// Files directly under a drive root that Windows needs.
const PROTECTED_ROOT_FILES: &[&str] = &[
    "pagefile.sys",
    "hiberfil.sys",
    "swapfile.sys",
    "dumpstack.log",
    "dumpstack.log.tmp",
    "bootmgr",
];

/// Path segments that mark program data anywhere on disk.
const PROTECTED_SEGMENTS: &[&str] = &["appdata", "windowsapps"];

/// Top-level folders on Linux that belong to the system or installed software.
const UNIX_SYSTEM_DIRS: &[&str] = &[
    "bin", "boot", "dev", "etc", "lib", "lib32", "lib64", "libx32", "lost+found", "opt", "proc", "root", "run", "sbin",
    "snap", "srv", "sys", "tmp", "usr", "var",
];

/// Files directly under `/` that Linux needs.
const UNIX_ROOT_FILES: &[&str] = &["swapfile", "swap.img"];

/// A Windows path (`C:\...`, `c:/...`, `\\?\C:\...` or a network share), as
/// opposed to a Unix one. Decided from the text so the rules for both can be
/// tested anywhere.
fn is_windows_path(path: &Path) -> bool {
    let s = path.to_string_lossy();
    let s = s.trim_start_matches("\\\\?\\");
    let b = s.as_bytes();
    s.starts_with("\\\\") || (b.len() >= 2 && b[0].is_ascii_alphabetic() && b[1] == b':')
}

/// Linux: the system, installed software, and hidden files and folders
/// (`~/.config`, `~/.local`, `~/.cache`...), which hold apps' own data.
fn is_protected_unix(path: &Path) -> bool {
    let segs: Vec<String> = path
        .to_string_lossy()
        .split('/')
        .filter(|p| !p.is_empty() && *p != ".")
        .map(|p| p.to_lowercase())
        .collect();
    if segs.is_empty() || segs.iter().any(|s| s == "..") {
        return true; // `/` itself, or a path that could point anywhere
    }
    if UNIX_SYSTEM_DIRS.contains(&segs[0].as_str()) {
        return true;
    }
    if segs.len() == 1 && UNIX_ROOT_FILES.contains(&segs[0].as_str()) {
        return true;
    }
    // ~/snap holds the data of snap apps.
    if segs.len() >= 3 && segs[0] == "home" && segs[2] == "snap" {
        return true;
    }
    segs.iter().any(|s| s.starts_with('.'))
}

/// Everything after the drive letter, lower-cased, split into segments.
fn segments(path: &Path) -> Vec<String> {
    let s = path.to_string_lossy().to_lowercase().replace('/', "\\");
    let s = s.trim_start_matches("\\\\?\\");
    let rest = match s.find(":\\") {
        Some(i) => &s[i + 2..],
        None => s,
    };
    rest.split('\\').filter(|p| !p.is_empty()).map(|p| p.to_string()).collect()
}

/// True when the path is inside the operating system, program folders, or
/// app data (on Linux also any hidden file or folder).
pub fn is_protected(path: &Path) -> bool {
    if !is_windows_path(path) {
        return is_protected_unix(path);
    }
    let segs = segments(path);
    if segs.is_empty() {
        return true; // a drive root itself
    }
    if PROTECTED_ROOT_DIRS.contains(&segs[0].as_str()) {
        return true;
    }
    if segs.len() == 1 && PROTECTED_ROOT_FILES.contains(&segs[0].as_str()) {
        return true;
    }
    if segs.len() >= 2 && segs[0] == "users" && (segs[1] == "default" || segs[1] == "all users") {
        return true;
    }
    if segs.len() >= 3 && segs[0] == "users" && segs[2].starts_with("ntuser") {
        return true;
    }
    segs.iter().any(|s| PROTECTED_SEGMENTS.contains(&s.as_str()))
}

/// Cloud placeholder (e.g. OneDrive "online only"): uses no local space and
/// opening it would download it, so we never touch its contents.
pub fn is_cloud_placeholder(attrs: u32) -> bool {
    attrs & (ATTR_OFFLINE | ATTR_RECALL_ON_OPEN | ATTR_RECALL_ON_DATA_ACCESS) != 0
}

pub fn is_hidden_or_system(attrs: u32) -> bool {
    attrs & (ATTR_HIDDEN | ATTR_SYSTEM) != 0
}

#[cfg(windows)]
pub fn attributes(meta: &std::fs::Metadata) -> u32 {
    use std::os::windows::fs::MetadataExt;
    meta.file_attributes()
}

#[cfg(not(windows))]
pub fn attributes(_meta: &std::fs::Metadata) -> u32 {
    0
}

/// Checks a path the UI asked us to send to the Recycle Bin.
pub fn check_user_file(path: &Path) -> Result<std::fs::Metadata, String> {
    if is_protected(path) {
        return Err("protected system location".into());
    }
    let meta = std::fs::symlink_metadata(path).map_err(|e| e.to_string())?;
    if !meta.is_file() {
        return Err("not a regular file".into());
    }
    let attrs = attributes(&meta);
    if is_hidden_or_system(attrs) {
        return Err("hidden or system file".into());
    }
    Ok(meta)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn protects_system_locations() {
        assert!(is_protected(Path::new("C:\\Windows\\System32\\kernel32.dll")));
        assert!(is_protected(Path::new("C:\\Program Files\\App\\a.exe")));
        assert!(is_protected(Path::new("c:/programdata/x")));
        assert!(is_protected(Path::new("C:\\Users\\me\\AppData\\Local\\x.db")));
        assert!(is_protected(Path::new("C:\\pagefile.sys")));
        assert!(is_protected(Path::new("C:\\")));
        assert!(is_protected(Path::new("\\\\?\\C:\\Windows\\x")));
    }

    #[test]
    fn allows_user_files() {
        assert!(!is_protected(Path::new("C:\\Users\\me\\Downloads\\movie.mp4")));
        assert!(!is_protected(Path::new("D:\\Backups\\old.zip")));
        assert!(!is_protected(Path::new("C:\\Users\\me\\Documents\\windows notes.txt")));
    }

    #[test]
    fn protects_linux_system_and_hidden_locations() {
        for p in [
            "/",
            "/usr/lib/libc.so.6",
            "/etc/fstab",
            "/var/lib/docker/overlay2/x",
            "/opt/google/chrome/chrome",
            "/proc/kcore",
            "/swapfile",
            "/home/me/.config/app/settings.json",
            "/home/me/.local/share/Steam/game.pak",
            "/home/me/.cache/x",
            "/home/me/Projects/app/.git/objects/pack/a.pack",
            "/home/me/snap/firefox/common/x",
            "/home/me/Videos/../../../etc/passwd",
        ] {
            assert!(is_protected(Path::new(p)), "{p} should be protected");
        }
    }

    #[test]
    fn allows_linux_user_files() {
        for p in [
            "/home/me/Videos/movie.mp4",
            "/home/me/Downloads/ubuntu.iso",
            "/home/me/Documents/usr notes.txt",
            "/media/me/USB/backup.zip",
            "/mnt/data/old.tar",
        ] {
            assert!(!is_protected(Path::new(p)), "{p} should be allowed");
        }
    }

    #[test]
    fn tells_windows_and_linux_paths_apart() {
        assert!(is_windows_path(Path::new("C:\\x")));
        assert!(is_windows_path(Path::new("c:/x")));
        assert!(is_windows_path(Path::new("\\\\?\\D:\\x")));
        assert!(is_windows_path(Path::new("\\\\server\\share\\x")));
        assert!(!is_windows_path(Path::new("/home/me/x")));
        assert!(!is_windows_path(Path::new("/c:/x")));
    }
}
