//! Low-storage alerts. Once a day (and soon after the PC wakes if it was off at
//! that time) the system runs `declutter --check-storage`: Task Scheduler on
//! Windows, a systemd user timer on Linux. The check shows a notification when
//! a fixed drive is almost full, then exits.

use crate::scanner::now_secs;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

/// The Start menu shortcut made by the installer carries this ID; notifications
/// sent with it show Declutter's name and icon, and clicking one opens the app.
pub const APP_ID: &str = "app.declutter.desktop";
#[cfg(windows)]
const TASK_NAME: &str = "Declutter storage check";
const REPEAT_SECS: i64 = 3 * 86_400;

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct AlertSettings {
    pub low_storage: bool,
    pub threshold_percent: u32,
    /// When the last alert was shown (Unix seconds); 0 once space is back.
    pub last_alert_at: i64,
}

impl Default for AlertSettings {
    fn default() -> Self {
        AlertSettings { low_storage: false, threshold_percent: 10, last_alert_at: 0 }
    }
}

/// Same folder Tauri uses for the app's data (`%APPDATA%\app.declutter.desktop`),
/// so the headless check and the app share the file.
pub fn data_dir() -> Option<PathBuf> {
    dirs::data_dir().map(|d| d.join(APP_ID))
}

pub fn load(dir: &Path) -> AlertSettings {
    std::fs::read_to_string(dir.join("alerts.json"))
        .ok()
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default()
}

pub fn save(dir: &Path, s: &AlertSettings) -> Result<(), String> {
    std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    let json = serde_json::to_string_pretty(s).map_err(|e| e.to_string())?;
    std::fs::write(dir.join("alerts.json"), json).map_err(|e| e.to_string())
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct DriveSpace {
    pub mount: String,
    pub total: u64,
    pub free: u64,
    pub removable: bool,
}

impl DriveSpace {
    pub fn free_percent(&self) -> u32 {
        if self.total == 0 { 100 } else { (self.free * 100 / self.total) as u32 }
    }
}

/// Filesystems that hold no user files: system images, memory, containers.
const SKIP_FS: &[&str] = &[
    "squashfs", "tmpfs", "devtmpfs", "ramfs", "overlay", "efivarfs", "proc", "sysfs", "autofs", "nsfs", "fuse.snapfuse",
    "fuse.portal", "fuse.gvfsd-fuse",
];

/// Linux mounts a person thinks of as a drive: `/`, `/home`, `/mnt/...`,
/// USB drives under `/media` and so on, but not `/boot`, snaps or `/run`.
/// Every Windows drive counts.
pub fn is_user_mount(mount: &str, fs: &str, total: u64) -> bool {
    if cfg!(windows) {
        return true;
    }
    if total == 0 || SKIP_FS.contains(&fs) {
        return false;
    }
    if mount == "/" || mount.starts_with("/run/media/") {
        return true;
    }
    let system = ["/boot", "/efi", "/snap", "/var/snap", "/var/lib", "/run", "/dev", "/proc", "/sys", "/tmp", "/usr", "/opt"];
    !system.iter().any(|s| mount == *s || mount.starts_with(&format!("{s}/")))
}

/// The disks worth showing. On Linux one partition can be mounted more than
/// once (btrfs `/` and `/home`); it's listed once, at its shortest mount.
pub fn user_disks(disks: &sysinfo::Disks) -> Vec<&sysinfo::Disk> {
    let mut list: Vec<&sysinfo::Disk> = disks
        .iter()
        .filter(|d| is_user_mount(&d.mount_point().to_string_lossy(), &d.file_system().to_string_lossy(), d.total_space()))
        .collect();
    if !cfg!(windows) {
        list.sort_by_key(|d| d.mount_point().as_os_str().len());
        let mut seen = std::collections::HashSet::new();
        list.retain(|d| seen.insert((d.name().to_os_string(), d.total_space())));
        list.sort_by(|a, b| a.mount_point().cmp(b.mount_point()));
    }
    list
}

pub fn drives() -> Vec<DriveSpace> {
    // The OS can refuse the disk list; then there's simply nothing to check.
    let Ok(disks) = sysinfo::Disks::new_with_refreshed_list() else { return Vec::new() };
    user_disks(&disks)
        .into_iter()
        .map(|d| DriveSpace {
            mount: d.mount_point().to_string_lossy().to_string(),
            total: d.total_space(),
            free: d.available_space(),
            removable: d.is_removable(),
        })
        .collect()
}

/// Fixed drives with less free space than the threshold. USB sticks and SD
/// cards are left out: being full is normal for them.
pub fn low_drives(drives: &[DriveSpace], threshold_percent: u32) -> Vec<DriveSpace> {
    drives
        .iter()
        .filter(|d| !d.removable && d.total > 0 && d.free * 100 < d.total * threshold_percent as u64)
        .cloned()
        .collect()
}

/// What the daily check should do.
#[derive(Debug, PartialEq)]
pub enum Decision {
    Notify(Vec<DriveSpace>),
    /// Still low, but the user was told less than three days ago.
    AlreadyNotified,
    /// Every drive is fine: forget the last alert so the next drop is reported at once.
    Fine,
    Disabled,
}

pub fn decide(settings: &AlertSettings, drives: &[DriveSpace], now: i64) -> Decision {
    if !settings.low_storage {
        return Decision::Disabled;
    }
    let low = low_drives(drives, settings.threshold_percent);
    if low.is_empty() {
        Decision::Fine
    } else if now - settings.last_alert_at < REPEAT_SECS {
        Decision::AlreadyNotified
    } else {
        Decision::Notify(low)
    }
}

pub fn message(low: &[DriveSpace]) -> (String, String) {
    let gb = |b: u64| b as f64 / 1_073_741_824.0;
    let title = if low.len() == 1 {
        format!("Drive {} is almost full", low[0].mount.trim_end_matches('\\'))
    } else {
        format!("{} drives are almost full", low.len())
    };
    let parts: Vec<String> = low
        .iter()
        .map(|d| format!("{} has {:.1} GB free ({}%)", d.mount.trim_end_matches('\\'), gb(d.free), d.free_percent()))
        .collect();
    (title, format!("{}. Open Declutter to see what you can clean up.", parts.join(", ")))
}

#[cfg(windows)]
pub fn notify(title: &str, text: &str) -> Result<(), String> {
    tauri_winrt_notification::Toast::new(APP_ID)
        .title(title)
        .text1(text)
        .show()
        .map_err(|e| e.to_string())
}

/// Linux: `notify-send` (libnotify), or GLib's `gdbus` where that's missing.
#[cfg(not(windows))]
pub fn notify(title: &str, text: &str) -> Result<(), String> {
    let ran = |cmd: &str, args: &[&str]| std::process::Command::new(cmd).args(args).output().is_ok_and(|o| o.status.success());
    if ran("notify-send", &["--app-name=Declutter", "--icon=drive-harddisk", title, text]) {
        return Ok(());
    }
    let call = [
        "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
        "--method", "org.freedesktop.Notifications.Notify", "Declutter", "0", "drive-harddisk", title, text, "[]", "{}", "-1",
    ];
    if ran("gdbus", &call) {
        return Ok(());
    }
    Err("Couldn't show a notification. Install notify-send (the libnotify-bin or libnotify package).".into())
}

/// Entry point of `declutter.exe --check-storage`. Returns the process exit code.
pub fn run_check() -> i32 {
    let Some(dir) = data_dir() else { return 1 };
    let mut settings = load(&dir);
    let drives = drives();
    crate::trend::record(&dir, &drives, now_secs());
    match decide(&settings, &drives, now_secs()) {
        Decision::Notify(low) => {
            let (title, text) = message(&low);
            if notify(&title, &text).is_err() {
                return 1;
            }
            settings.last_alert_at = now_secs();
        }
        Decision::Fine if settings.last_alert_at != 0 => settings.last_alert_at = 0,
        _ => return 0,
    }
    if save(&dir, &settings).is_err() { 1 } else { 0 }
}

// ---------- Task Scheduler ----------

fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// A daily task for the current user, without admin rights. If the PC is off at
/// noon it runs as soon as possible afterwards; it never wakes the PC.
pub fn task_xml(exe: &Path) -> String {
    format!(
        r#"<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
  <RegistrationInfo>
    <Description>Declutter: shows a notification when a drive is almost full.</Description>
  </RegistrationInfo>
  <Triggers>
    <CalendarTrigger>
      <StartBoundary>2026-01-01T12:00:00</StartBoundary>
      <ScheduleByDay><DaysInterval>1</DaysInterval></ScheduleByDay>
    </CalendarTrigger>
  </Triggers>
  <Principals>
    <Principal id="Author">
      <LogonType>InteractiveToken</LogonType>
      <RunLevel>LeastPrivilege</RunLevel>
    </Principal>
  </Principals>
  <Settings>
    <StartWhenAvailable>true</StartWhenAvailable>
    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
    <ExecutionTimeLimit>PT5M</ExecutionTimeLimit>
    <WakeToRun>false</WakeToRun>
  </Settings>
  <Actions Context="Author">
    <Exec>
      <Command>{}</Command>
      <Arguments>--check-storage</Arguments>
    </Exec>
  </Actions>
</Task>
"#,
        xml_escape(&exe.to_string_lossy())
    )
}

#[cfg(windows)]
fn schtasks(args: &[&str]) -> Result<String, String> {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    let out = std::process::Command::new("schtasks")
        .args(args)
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .map_err(|e| e.to_string())?;
    if out.status.success() {
        Ok(String::from_utf8_lossy(&out.stdout).to_string())
    } else {
        Err(String::from_utf8_lossy(&out.stderr).trim().to_string())
    }
}

// ---------- systemd (Linux) ----------

#[cfg(not(windows))]
const UNIT: &str = "declutter-storage-check";

/// Quotes a path for a systemd `ExecStart=` line.
pub fn systemd_quote(s: &str) -> String {
    let escaped = s.replace('\\', "\\\\").replace('"', "\\\"").replace('%', "%%").replace('$', "$$");
    format!("\"{escaped}\"")
}

/// The service and the timer that runs it daily at noon, or soon after the
/// computer starts if it was off then (`Persistent=true`).
pub fn systemd_units(exe: &Path) -> (String, String) {
    let service = format!(
        "[Unit]\nDescription=Declutter: shows a notification when a drive is almost full\n\n[Service]\nType=oneshot\nExecStart={} --check-storage\nTimeoutStartSec=5min\n",
        systemd_quote(&exe.to_string_lossy())
    );
    let timer = "[Unit]\nDescription=Daily Declutter storage check\n\n[Timer]\nOnCalendar=*-*-* 12:00:00\nPersistent=true\n\n[Install]\nWantedBy=timers.target\n".to_string();
    (service, timer)
}

#[cfg(not(windows))]
fn unit_dir() -> Result<PathBuf, String> {
    dirs::config_dir().map(|d| d.join("systemd").join("user")).ok_or_else(|| "No config folder".into())
}

#[cfg(not(windows))]
fn systemctl(args: &[&str]) -> Result<(), String> {
    let out = std::process::Command::new("systemctl")
        .arg("--user")
        .args(args)
        .output()
        .map_err(|_| "Alerts need systemd, which this system doesn't seem to use.".to_string())?;
    if out.status.success() { Ok(()) } else { Err(String::from_utf8_lossy(&out.stderr).trim().to_string()) }
}

/// Creates or replaces the daily task for this copy of Declutter.
#[cfg(not(windows))]
pub fn register_task() -> Result<(), String> {
    // An AppImage runs from a temporary mount; $APPIMAGE is the file itself.
    let exe = std::env::var_os("APPIMAGE").map(PathBuf::from).map_or_else(std::env::current_exe, Ok).map_err(|e| e.to_string())?;
    let dir = unit_dir()?;
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let (service, timer) = systemd_units(&exe);
    std::fs::write(dir.join(format!("{UNIT}.service")), service).map_err(|e| e.to_string())?;
    std::fs::write(dir.join(format!("{UNIT}.timer")), timer).map_err(|e| e.to_string())?;
    systemctl(&["daemon-reload"])?;
    systemctl(&["enable", "--now", &format!("{UNIT}.timer")])
}

#[cfg(not(windows))]
pub fn unregister_task() -> Result<(), String> {
    if !task_exists() {
        return Ok(());
    }
    let _ = systemctl(&["disable", "--now", &format!("{UNIT}.timer")]);
    let dir = unit_dir()?;
    for ext in ["timer", "service"] {
        let _ = std::fs::remove_file(dir.join(format!("{UNIT}.{ext}")));
    }
    systemctl(&["daemon-reload"])
}

#[cfg(not(windows))]
pub fn task_exists() -> bool {
    unit_dir().is_ok_and(|d| d.join(format!("{UNIT}.timer")).exists()) && systemctl(&["is-enabled", "--quiet", &format!("{UNIT}.timer")]).is_ok()
}

/// Creates or replaces the daily task for this copy of Declutter.
#[cfg(windows)]
pub fn register_task() -> Result<(), String> {
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    let xml_path = std::env::temp_dir().join("declutter-task.xml");
    // Task Scheduler wants UTF-16 with a byte-order mark, matching the declaration.
    let mut bytes = vec![0xFF, 0xFE];
    for unit in task_xml(&exe).encode_utf16() {
        bytes.extend_from_slice(&unit.to_le_bytes());
    }
    std::fs::write(&xml_path, bytes).map_err(|e| e.to_string())?;
    let xml = xml_path.to_string_lossy().to_string();
    let result = schtasks(&["/Create", "/TN", TASK_NAME, "/XML", &xml, "/F"]);
    let _ = std::fs::remove_file(&xml_path);
    result.map(|_| ())
}

#[cfg(windows)]
pub fn unregister_task() -> Result<(), String> {
    if !task_exists() {
        return Ok(());
    }
    schtasks(&["/Delete", "/TN", TASK_NAME, "/F"]).map(|_| ())
}

#[cfg(windows)]
pub fn task_exists() -> bool {
    schtasks(&["/Query", "/TN", TASK_NAME]).is_ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    const GB: u64 = 1 << 30;

    fn drive(mount: &str, free_gb: u64, total_gb: u64, removable: bool) -> DriveSpace {
        DriveSpace { mount: mount.into(), total: total_gb * GB, free: free_gb * GB, removable }
    }

    fn on(last: i64) -> AlertSettings {
        AlertSettings { low_storage: true, threshold_percent: 10, last_alert_at: last }
    }

    #[test]
    fn only_fixed_drives_below_the_threshold_are_low() {
        let drives = [drive("C:\\", 9, 100, false), drive("D:\\", 10, 100, false), drive("E:\\", 1, 64, true)];
        let low = low_drives(&drives, 10);
        assert_eq!(low.iter().map(|d| d.mount.as_str()).collect::<Vec<_>>(), vec!["C:\\"]);
    }

    #[test]
    fn notifies_then_waits_three_days_then_resets_when_fine() {
        let now = 1_000_000_000;
        let low = [drive("C:\\", 5, 100, false)];
        assert!(matches!(decide(&on(0), &low, now), Decision::Notify(_)));
        assert_eq!(decide(&on(now - 86_400), &low, now), Decision::AlreadyNotified);
        assert!(matches!(decide(&on(now - 4 * 86_400), &low, now), Decision::Notify(_)));
        assert_eq!(decide(&on(now), &[drive("C:\\", 50, 100, false)], now), Decision::Fine);
        assert_eq!(decide(&AlertSettings::default(), &low, now), Decision::Disabled);
    }

    #[test]
    fn message_names_the_drives() {
        let (title, text) = message(&[drive("C:\\", 5, 100, false)]);
        assert_eq!(title, "Drive C: is almost full");
        assert!(text.starts_with("C: has 5.0 GB free (5%)"), "{text}");
        let (title, _) = message(&[drive("C:\\", 5, 100, false), drive("D:\\", 1, 100, false)]);
        assert_eq!(title, "2 drives are almost full");
    }

    #[test]
    fn task_runs_this_exe_with_the_check_flag() {
        let xml = task_xml(Path::new("C:\\Users\\A&B\\Declutter\\declutter.exe"));
        assert!(xml.contains("<Command>C:\\Users\\A&amp;B\\Declutter\\declutter.exe</Command>"));
        assert!(xml.contains("<Arguments>--check-storage</Arguments>"));
        assert!(xml.contains("<StartWhenAvailable>true</StartWhenAvailable>"));
        assert!(xml.contains("<RunLevel>LeastPrivilege</RunLevel>"));
    }

    #[test]
    fn settings_round_trip_and_tolerate_missing_fields() {
        let dir = std::path::absolute(Path::new(env!("CARGO_MANIFEST_DIR")).parent().unwrap().join("test-tmp").join("alerts")).unwrap();
        let s = AlertSettings { low_storage: true, threshold_percent: 15, last_alert_at: 42 };
        save(&dir, &s).unwrap();
        assert_eq!(load(&dir), s);
        std::fs::write(dir.join("alerts.json"), r#"{"lowStorage":true}"#).unwrap();
        assert_eq!(load(&dir), AlertSettings { low_storage: true, ..AlertSettings::default() });
        let _ = std::fs::remove_dir_all(&dir);
        let _ = std::fs::remove_dir(dir.parent().unwrap());
    }

    #[test]
    fn linux_drives_are_the_ones_people_use() {
        if cfg!(windows) {
            return; // every Windows drive counts
        }
        for (mount, fs) in [("/", "ext4"), ("/home", "btrfs"), ("/mnt/data", "ntfs3"), ("/media/me/USB", "vfat"), ("/run/media/me/USB", "exfat")] {
            assert!(is_user_mount(mount, fs, 100), "{mount} should show");
        }
        for (mount, fs) in [
            ("/boot/efi", "vfat"),
            ("/snap/core/1", "squashfs"),
            ("/run/user/1000", "tmpfs"),
            ("/var/lib/docker/overlay2/x/merged", "overlay"),
            ("/dev/shm", "tmpfs"),
            ("/boot", "ext4"),
            ("/runner", "ext4x"),
        ] {
            let expect = mount == "/runner";
            assert_eq!(is_user_mount(mount, fs, 100), expect, "{mount}");
        }
        assert!(!is_user_mount("/", "ext4", 0), "no size, no drive");
    }

    #[test]
    fn systemd_units_run_this_copy_daily() {
        let (service, timer) = systemd_units(Path::new("/home/me/Apps/Declutter 100%.AppImage"));
        assert!(service.contains("ExecStart=\"/home/me/Apps/Declutter 100%%.AppImage\" --check-storage"), "{service}");
        assert!(service.contains("Type=oneshot"));
        assert!(timer.contains("OnCalendar=*-*-* 12:00:00") && timer.contains("Persistent=true") && timer.contains("WantedBy=timers.target"));
        assert_eq!(systemd_quote("a\"b$c\\d"), "\"a\\\"b$$c\\\\d\"");
    }
}

