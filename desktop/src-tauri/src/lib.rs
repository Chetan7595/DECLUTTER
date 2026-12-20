mod alerts;
mod cloud;
mod devjunk;
mod duplicates;
mod junk;
mod phone;
mod preview;
mod safety;
mod scanner;
mod trend;

use junk::CleanResult;
use scanner::{now_secs, ScanData, ScanSummary};
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use tauri::{AppHandle, Emitter, Manager, State};

#[derive(Default)]
struct AppState {
    scan: Mutex<Option<ScanData>>,
    busy: AtomicBool,
    cancel: Arc<AtomicBool>,
    phone: Mutex<Option<Arc<phone::Session>>>,
    phone_cancel: AtomicBool,
}

// ---------- shared shapes sent to the UI ----------

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Drive {
    name: String,
    mount: String,
    total: u64,
    free: u64,
    file_system: String,
    removable: bool,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct FileItem {
    path: String,
    name: String,
    folder: String,
    size: u64,
    modified: i64,
    accessed: i64,
    last_used: i64,
    category: u8,
    /// In a OneDrive folder: deleting it also deletes it from OneDrive.
    in_cloud: bool,
}

impl From<&scanner::FileRec> for FileItem {
    fn from(f: &scanner::FileRec) -> Self {
        let p = Path::new(&f.path);
        FileItem {
            path: f.path.clone(),
            name: p.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default(),
            folder: p.parent().map(|n| n.to_string_lossy().to_string()).unwrap_or_default(),
            size: f.size,
            modified: f.modified,
            accessed: f.accessed,
            last_used: f.modified.max(f.accessed),
            category: f.category,
            in_cloud: cloud::in_cloud_folder(&f.path),
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct FolderEntry {
    name: String,
    path: String,
    size: u64,
    files: u64,
    is_dir: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct FolderView {
    path: String,
    name: String,
    size: u64,
    files: u64,
    parent: Option<String>,
    entries: Vec<FolderEntry>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct FileQuery {
    min_size: u64,
    unused_days: Option<i64>,
    category: Option<u8>,
    search: Option<String>,
    limit: usize,
}

#[derive(Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
struct HistoryEntry {
    time: i64,
    action: String,
    files: u64,
    bytes: u64,
    failed: u64,
    to_recycle_bin: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct RecycleBinInfo {
    size: u64,
    items: u64,
}

// ---------- drives & scanning ----------

/// Windows shows the volume label. On Linux the device name (`/dev/sda1`)
/// means little, so a drive is named after where it's mounted.
fn drive_label(name: &str, mount: &str) -> String {
    if cfg!(windows) {
        return name.to_string();
    }
    match mount.trim_end_matches('/').rsplit('/').next() {
        Some("") | None => "System".into(),
        Some(last) => last.to_string(),
    }
}

#[tauri::command]
fn get_drives() -> Vec<Drive> {
    // The OS can refuse the disk list; Home then shows no drives instead of failing.
    let Ok(disks) = sysinfo::Disks::new_with_refreshed_list() else { return Vec::new() };
    let drives: Vec<Drive> = alerts::user_disks(&disks)
        .into_iter()
        .map(|d| Drive {
            name: drive_label(&d.name().to_string_lossy(), &d.mount_point().to_string_lossy()),
            mount: d.mount_point().to_string_lossy().to_string(),
            total: d.total_space(),
            free: d.available_space(),
            file_system: d.file_system().to_string_lossy().to_string(),
            removable: d.is_removable(),
        })
        .collect();
    // Every read is also today's point of the free-space trend.
    if let Some(dir) = alerts::data_dir() {
        let space: Vec<alerts::DriveSpace> = drives
            .iter()
            .map(|d| alerts::DriveSpace { mount: d.mount.clone(), total: d.total, free: d.free, removable: d.removable })
            .collect();
        trend::record(&dir, &space, scanner::now_secs());
    }
    drives
}

#[tauri::command]
fn get_trend() -> Vec<trend::Sample> {
    alerts::data_dir().map(|d| trend::load(&d)).unwrap_or_default()
}

#[tauri::command]
fn preview_file(path: String) -> preview::Preview {
    preview::preview(Path::new(&path))
}

#[tauri::command]
fn start_scan(app: AppHandle, state: State<AppState>, root: String) -> Result<(), String> {
    if state.busy.swap(true, Ordering::SeqCst) {
        return Err("Another scan is already running.".into());
    }
    state.cancel.store(false, Ordering::SeqCst);
    let cancel = state.cancel.clone();
    std::thread::spawn(move || {
        let data = scanner::scan(Path::new(&root), &cancel, |p| {
            let _ = app.emit("scan-progress", p);
        });
        let summary = data.summary.clone();
        let st = app.state::<AppState>();
        *st.scan.lock().unwrap() = Some(data);
        st.busy.store(false, Ordering::SeqCst);
        let _ = app.emit("scan-complete", summary);
    });
    Ok(())
}

#[tauri::command]
fn cancel_task(state: State<AppState>) {
    state.cancel.store(true, Ordering::SeqCst);
}

#[tauri::command]
fn get_summary(state: State<AppState>) -> Option<ScanSummary> {
    state.scan.lock().unwrap().as_ref().map(|d| d.summary.clone())
}

#[tauri::command]
fn get_folder(state: State<AppState>, path: Option<String>) -> Result<FolderView, String> {
    let guard = state.scan.lock().unwrap();
    let data = guard.as_ref().ok_or("No scan yet")?;
    let idx = match &path {
        Some(p) => *data.dir_index.get(&scanner::key(p)).ok_or("Folder not in the last scan")?,
        None => 0,
    };
    let d = &data.dirs[idx];
    let mut entries: Vec<FolderEntry> = d
        .children
        .iter()
        .map(|&c| {
            let cd = &data.dirs[c];
            FolderEntry {
                name: Path::new(&cd.path)
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_else(|| cd.path.clone()),
                path: cd.path.clone(),
                size: cd.total_size,
                files: cd.total_files,
                is_dir: true,
            }
        })
        .filter(|e| e.size > 0)
        .collect();
    if d.own_size > 0 {
        entries.push(FolderEntry {
            name: "Files in this folder".into(),
            path: d.path.clone(),
            size: d.own_size,
            files: d.own_files,
            is_dir: false,
        });
    }
    entries.sort_by(|a, b| b.size.cmp(&a.size));
    Ok(FolderView {
        path: d.path.clone(),
        name: Path::new(&d.path)
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_else(|| d.path.clone()),
        size: d.total_size,
        files: d.total_files,
        parent: d.parent.map(|p| data.dirs[p].path.clone()),
        entries,
    })
}

#[tauri::command]
fn query_files(state: State<AppState>, query: FileQuery) -> Result<Vec<FileItem>, String> {
    let guard = state.scan.lock().unwrap();
    let data = guard.as_ref().ok_or("No scan yet")?;
    let cutoff = query.unused_days.map(|d| now_secs() - d * 86_400);
    let search = query.search.as_ref().map(|s| s.to_lowercase()).filter(|s| !s.is_empty());
    Ok(data
        .files
        .iter()
        .filter(|f| f.size >= query.min_size)
        .filter(|f| cutoff.map_or(true, |c| f.modified.max(f.accessed) < c))
        .filter(|f| query.category.map_or(true, |c| f.category == c))
        .filter(|f| search.as_ref().map_or(true, |s| f.path.to_lowercase().contains(s)))
        .take(query.limit)
        .map(FileItem::from)
        .collect())
}

#[tauri::command]
async fn find_duplicates(app: AppHandle) -> Result<Vec<Vec<FileItem>>, String> {
    let st = app.state::<AppState>();
    let files = {
        let guard = st.scan.lock().unwrap();
        guard.as_ref().ok_or("Run a scan first")?.files.clone()
    };
    if st.busy.swap(true, Ordering::SeqCst) {
        return Err("Another task is running.".into());
    }
    st.cancel.store(false, Ordering::SeqCst);
    let cancel = st.cancel.clone();
    let app2 = app.clone();
    let groups = tauri::async_runtime::spawn_blocking(move || {
        // Hashes from earlier searches are reused; only new or changed files are read.
        let dir = alerts::data_dir();
        let mut cache = dir.as_deref().map(duplicates::HashCache::load).unwrap_or_default();
        let groups = duplicates::find_cached(&files, &mut cache, &cancel, |done, total| {
            let _ = app2.emit("dup-progress", (done, total));
        });
        if let Some(dir) = &dir {
            cache.save(dir, &files);
        }
        groups
    })
    .await
    .map_err(|e| e.to_string());
    st.busy.store(false, Ordering::SeqCst);
    Ok(groups?
        .iter()
        .map(|g| g.iter().map(FileItem::from).collect())
        .collect())
}

// ---------- cleaning ----------

#[tauri::command]
async fn scan_junk() -> Vec<junk::JunkCategory> {
    tauri::async_runtime::spawn_blocking(junk::scan_all).await.unwrap_or_default()
}

#[tauri::command]
async fn clean_junk(app: AppHandle, ids: Vec<String>) -> Result<CleanResult, String> {
    let ids2 = ids.clone();
    let r = tauri::async_runtime::spawn_blocking(move || junk::clean(&ids2))
        .await
        .map_err(|e| e.to_string())?;
    log_history(&app, &format!("Junk cleanup ({})", ids.join(", ")), &r, false);
    Ok(r)
}

#[tauri::command]
async fn recycle_files(app: AppHandle, paths: Vec<String>, action: String) -> Result<CleanResult, String> {
    let mut ok: Vec<(PathBuf, u64)> = vec![];
    let mut refused = 0u64;
    for p in &paths {
        let pb = PathBuf::from(p);
        match safety::check_user_file(&pb) {
            Ok(meta) => ok.push((pb, meta.len())),
            Err(_) => refused += 1,
        }
    }
    let mut r = tauri::async_runtime::spawn_blocking(move || junk::recycle(&ok))
        .await
        .map_err(|e| e.to_string())?;
    r.failed += refused;
    if let Some(data) = app.state::<AppState>().scan.lock().unwrap().as_mut() {
        data.forget_files(&r.removed_paths);
    }
    log_history(&app, &action, &r, true);
    Ok(r)
}

// ---------- OneDrive ----------

#[tauri::command]
async fn cloud_overview() -> Result<cloud::CloudOverview, String> {
    tauri::async_runtime::spawn_blocking(|| cloud::overview(cloud::roots(), &AtomicBool::new(false)))
        .await
        .map_err(|e| e.to_string())
}

/// Frees the space of OneDrive files without deleting them from OneDrive.
#[tauri::command]
async fn make_online_only(app: AppHandle, paths: Vec<String>) -> Result<CleanResult, String> {
    let r = tauri::async_runtime::spawn_blocking(move || cloud::make_online_only(cloud::roots(), &paths))
        .await
        .map_err(|e| e.to_string())?;
    let r = CleanResult { removed: r.done, failed: r.failed, freed: r.bytes, removed_paths: r.done_paths };
    if let Some(data) = app.state::<AppState>().scan.lock().unwrap().as_mut() {
        data.forget_files(&r.removed_paths);
    }
    if r.removed > 0 {
        log_history(&app, "Made online-only (still in OneDrive)", &r, false);
    }
    Ok(r)
}

// ---------- phone ----------

fn phones_path(app: &AppHandle) -> Option<PathBuf> {
    let dir = app.path().app_data_dir().ok()?;
    std::fs::create_dir_all(&dir).ok()?;
    Some(dir.join("phones.json"))
}

fn known_phones(app: &AppHandle) -> Vec<phone::KnownPhone> {
    phones_path(app)
        .and_then(|p| std::fs::read_to_string(p).ok())
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default()
}

fn remember_phone(app: &AppHandle, p: phone::KnownPhone) {
    let mut list = known_phones(app);
    list.retain(|k| k.fingerprint != p.fingerprint);
    list.insert(0, p);
    if let (Some(path), Ok(s)) = (phones_path(app), serde_json::to_string_pretty(&list)) {
        let _ = std::fs::write(path, s);
    }
}

fn session(app: &AppHandle) -> Result<Arc<phone::Session>, String> {
    app.state::<AppState>().phone.lock().unwrap().clone().ok_or_else(|| "Not connected to a phone".into())
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PhoneList {
    found: Vec<phone::FoundPhone>,
    known: Vec<phone::KnownPhone>,
}

/// Phones with Connect to PC open on this network, and phones paired before.
#[tauri::command]
async fn phone_find(app: AppHandle) -> Result<PhoneList, String> {
    let found = tauri::async_runtime::spawn_blocking(|| phone::find(std::time::Duration::from_secs(3)))
        .await
        .map_err(|e| e.to_string())?;
    Ok(PhoneList { found, known: known_phones(&app) })
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PhoneInfo {
    name: String,
    storage: phone::Storage,
}

/// Connects and waits for the user to tap Allow on the phone; the number to
/// compare arrives as a "phone-check" event meanwhile.
#[tauri::command]
async fn phone_connect(app: AppHandle, addr: String, code: Option<String>) -> Result<PhoneInfo, String> {
    let known = known_phones(&app);
    let pc_name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "this PC".into());
    let app2 = app.clone();
    let (session, info) = tauri::async_runtime::spawn_blocking(move || {
        phone::connect(&addr, code.as_deref().filter(|c| !c.trim().is_empty()), &known, &pc_name, |check| {
            let _ = app2.emit("phone-check", check.to_string());
        })
    })
    .await
    .map_err(|e| e.to_string())??;
    remember_phone(&app, info);
    let session = Arc::new(session);
    let s2 = session.clone();
    let storage = tauri::async_runtime::spawn_blocking(move || s2.storage()).await.map_err(|e| e.to_string())??;
    let name = session.name.clone();
    *app.state::<AppState>().phone.lock().unwrap() = Some(session);
    Ok(PhoneInfo { name, storage })
}

#[tauri::command]
fn phone_disconnect(state: State<AppState>) {
    state.phone_cancel.store(true, Ordering::Relaxed);
    *state.phone.lock().unwrap() = None;
}

#[tauri::command]
async fn phone_media(app: AppHandle) -> Result<Vec<phone::MediaItem>, String> {
    let s = session(&app)?;
    tauri::async_runtime::spawn_blocking(move || s.media()).await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn phone_storage(app: AppHandle) -> Result<phone::Storage, String> {
    let s = session(&app)?;
    tauri::async_runtime::spawn_blocking(move || s.storage()).await.map_err(|e| e.to_string())?
}

/// A small JPEG preview as a data URL.
#[tauri::command]
async fn phone_thumb(app: AppHandle, id: String) -> Result<String, String> {
    use base64::Engine;
    let s = session(&app)?;
    let bytes = tauri::async_runtime::spawn_blocking(move || s.thumb(&id)).await.map_err(|e| e.to_string())??;
    Ok(format!("data:image/jpeg;base64,{}", base64::engine::general_purpose::STANDARD.encode(bytes)))
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct PhoneProgress {
    done: usize,
    total: usize,
    bytes: u64,
    total_bytes: u64,
    current: String,
}

#[derive(Serialize, Default)]
#[serde(rename_all = "camelCase")]
struct PhoneMoveResult {
    /// Copied to this PC and checked.
    copied: usize,
    /// Of those, moved to the phone's trash.
    removed: usize,
    failed: usize,
    copied_bytes: u64,
    freed_on_phone: u64,
    folder: String,
    errors: Vec<String>,
}

/// Copies `items` into Pictures\From phone and checks each copy. With
/// `remove`, each checked file then goes to the phone's Declutter trash.
#[tauri::command]
async fn phone_move(app: AppHandle, items: Vec<phone::MediaItem>, remove: bool) -> Result<PhoneMoveResult, String> {
    let s = session(&app)?;
    let folder = dirs::picture_dir()
        .or_else(dirs::home_dir)
        .ok_or("No Pictures folder")?
        .join("From phone")
        .join(phone::safe_file_name(&s.name));
    app.state::<AppState>().phone_cancel.store(false, Ordering::Relaxed);
    let app2 = app.clone();
    tauri::async_runtime::spawn_blocking(move || {
        let cancel = &app2.state::<AppState>().phone_cancel;
        let total_bytes: u64 = items.iter().map(|i| i.size).sum();
        let mut r = PhoneMoveResult { folder: folder.to_string_lossy().to_string(), ..Default::default() };
        let mut bytes = 0u64;
        let mut last_emit = std::time::Instant::now();
        for (i, item) in items.iter().enumerate() {
            if cancel.load(Ordering::Relaxed) {
                break;
            }
            let emit = |bytes: u64| PhoneProgress { done: i, total: items.len(), bytes, total_bytes, current: item.name.clone() };
            let _ = app2.emit("phone-progress", emit(bytes));
            let started_at = bytes;
            let copied = s.download(item, &folder, cancel, |n| {
                bytes += n;
                if last_emit.elapsed().as_millis() > 200 {
                    last_emit = std::time::Instant::now();
                    let _ = app2.emit("phone-progress", emit(bytes));
                }
            });
            match copied {
                Ok((_, sha)) => {
                    r.copied += 1;
                    r.copied_bytes += item.size;
                    if remove {
                        match s.trash(&item.id, &sha) {
                            Ok(freed) => {
                                r.removed += 1;
                                r.freed_on_phone += freed;
                            }
                            Err(e) => r.errors.push(format!("{}: copied, but kept on the phone ({e})", item.name)),
                        }
                    }
                }
                Err(e) => {
                    bytes = started_at + item.size;
                    if e != "Stopped" {
                        r.failed += 1;
                        r.errors.push(format!("{}: {e}", item.name));
                    }
                }
            }
        }
        let _ = app2.emit("phone-progress", PhoneProgress { done: items.len(), total: items.len(), bytes, total_bytes, current: String::new() });
        Ok(r)
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
fn phone_cancel(state: State<AppState>) {
    state.phone_cancel.store(true, Ordering::Relaxed);
}

#[tauri::command]
fn phone_forget(app: AppHandle, fingerprint: String) {
    let mut list = known_phones(&app);
    list.retain(|k| k.fingerprint != fingerprint);
    if let (Some(path), Ok(s)) = (phones_path(&app), serde_json::to_string_pretty(&list)) {
        let _ = std::fs::write(path, s);
    }
}

// ---------- developer projects & empty folders ----------

/// Runs `f` on the last scan, off the UI thread.
async fn with_scan<T: Send + 'static>(app: &AppHandle, f: fn(&ScanData) -> T) -> Result<T, String> {
    let app2 = app.clone();
    tauri::async_runtime::spawn_blocking(move || {
        let st = app2.state::<AppState>();
        let guard = st.scan.lock().unwrap();
        guard.as_ref().map(f).ok_or_else(|| "Run a scan first".to_string())
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn find_dev_folders(app: AppHandle) -> Result<Vec<devjunk::DevFolder>, String> {
    with_scan(&app, devjunk::find_dev_folders).await
}

#[tauri::command]
async fn find_empty_folders(app: AppHandle) -> Result<Vec<devjunk::EmptyFolder>, String> {
    with_scan(&app, devjunk::find_empty_folders).await
}

fn finish_folder_removal(app: &AppHandle, r: &devjunk::RemoveResult, action: &str, to_recycle_bin: bool) -> CleanResult {
    if let Some(data) = app.state::<AppState>().scan.lock().unwrap().as_mut() {
        data.forget_dirs(&r.removed_paths);
    }
    let result = CleanResult { removed: r.removed, failed: r.failed, freed: r.freed, removed_paths: r.removed_paths.clone() };
    log_history(app, action, &CleanResult { removed: r.files.max(r.removed), ..result.clone() }, to_recycle_bin);
    result
}

#[tauri::command]
async fn remove_dev_folders(app: AppHandle, paths: Vec<String>) -> Result<CleanResult, String> {
    let r = tauri::async_runtime::spawn_blocking(move || devjunk::remove_dev_folders(&paths))
        .await
        .map_err(|e| e.to_string())?;
    Ok(finish_folder_removal(&app, &r, "Removed project build folders", false))
}

#[tauri::command]
async fn remove_empty_folders(app: AppHandle, paths: Vec<String>) -> Result<CleanResult, String> {
    let r = tauri::async_runtime::spawn_blocking(move || devjunk::remove_empty_folders(&paths))
        .await
        .map_err(|e| e.to_string())?;
    Ok(finish_folder_removal(&app, &r, "Removed empty folders", true))
}

// ---------- low-storage alerts ----------

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct AlertsView {
    settings: alerts::AlertSettings,
    task_scheduled: bool,
    drives: Vec<alerts::DriveSpace>,
}

fn alerts_view() -> Result<AlertsView, String> {
    let dir = alerts::data_dir().ok_or("no app data folder")?;
    Ok(AlertsView { settings: alerts::load(&dir), task_scheduled: alerts::task_exists(), drives: alerts::drives() })
}

#[tauri::command]
async fn get_alerts() -> Result<AlertsView, String> {
    tauri::async_runtime::spawn_blocking(alerts_view).await.map_err(|e| e.to_string())?
}

/// Saves the settings and adds or removes the daily Task Scheduler task to match.
#[tauri::command]
async fn set_alerts(low_storage: bool, threshold_percent: u32) -> Result<AlertsView, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let dir = alerts::data_dir().ok_or("no app data folder")?;
        let mut s = alerts::load(&dir);
        s.low_storage = low_storage;
        s.threshold_percent = threshold_percent.clamp(1, 50);
        alerts::save(&dir, &s)?;
        if low_storage {
            alerts::register_task()?;
            // Check once now, so a new alert level takes effect today.
            alerts::run_check();
        } else {
            alerts::unregister_task()?;
        }
        alerts_view()
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
fn test_notification() -> Result<(), String> {
    alerts::notify("Notifications work", "Declutter will tell you here when a drive is almost full.")
}

/// `declutter.exe --check-storage`: see [`alerts::run_check`].
pub fn check_storage() -> i32 {
    alerts::run_check()
}

#[tauri::command]
fn recycle_bin_info() -> RecycleBinInfo {
    #[cfg(windows)]
    unsafe {
        use windows_sys::Win32::UI::Shell::{SHQueryRecycleBinW, SHQUERYRBINFO};
        let mut info: SHQUERYRBINFO = std::mem::zeroed();
        info.cbSize = std::mem::size_of::<SHQUERYRBINFO>() as u32;
        if SHQueryRecycleBinW(std::ptr::null(), &mut info) == 0 {
            return RecycleBinInfo { size: info.i64Size as u64, items: info.i64NumItems as u64 };
        }
    }
    #[cfg(not(windows))]
    if let Some(trash) = dirs::data_dir().map(|d| d.join("Trash").join("files")) {
        // The Trash in the home folder; each top-level entry is one item.
        let items = std::fs::read_dir(&trash).map_or(0, |rd| rd.count() as u64);
        return RecycleBinInfo { size: devjunk::tree_size(&trash).0, items };
    }
    RecycleBinInfo { size: 0, items: 0 }
}

#[tauri::command]
fn empty_recycle_bin(app: AppHandle) -> Result<(), String> {
    let before = recycle_bin_info();
    #[cfg(windows)]
    unsafe {
        use windows_sys::Win32::UI::Shell::SHEmptyRecycleBinW;
        // No confirmation dialog (the app asked already), no progress UI, no sound.
        let hr = SHEmptyRecycleBinW(std::ptr::null_mut(), std::ptr::null(), 0x1 | 0x2 | 0x4);
        if hr != 0 && before.items > 0 {
            return Err(format!("Windows could not empty the Recycle Bin (code {hr:#x})."));
        }
    }
    #[cfg(not(windows))]
    {
        let items = trash::os_limited::list().map_err(|e| e.to_string())?;
        trash::os_limited::purge_all(items).map_err(|e| format!("Couldn't empty the Trash: {e}"))?;
    }
    let r = CleanResult { removed: before.items, failed: 0, freed: before.size, removed_paths: vec![] };
    log_history(&app, if cfg!(windows) { "Emptied the Recycle Bin" } else { "Emptied the Trash" }, &r, false);
    Ok(())
}

// ---------- explorer helpers ----------

/// Opens a folder, file or web page with the system's default app.
fn open_with_system(target: &str) -> Result<(), String> {
    let program = if cfg!(windows) { "explorer" } else { "xdg-open" };
    std::process::Command::new(program).arg(target).spawn().map(|_| ()).map_err(|e| e.to_string())
}

/// `file://` URL for a path, as file managers expect it.
fn file_url(path: &str) -> String {
    let mut url = String::from("file://");
    for b in path.bytes() {
        if b.is_ascii_alphanumeric() || b"/-._~".contains(&b) {
            url.push(b as char);
        } else {
            url.push_str(&format!("%{b:02X}"));
        }
    }
    url
}

#[tauri::command]
fn show_in_explorer(path: String) -> Result<(), String> {
    let p = PathBuf::from(&path);
    if cfg!(windows) {
        let mut cmd = std::process::Command::new("explorer");
        if p.is_file() {
            cmd.arg(format!("/select,{}", path));
        } else {
            cmd.arg(&path);
        }
        return cmd.spawn().map(|_| ()).map_err(|e| e.to_string());
    }
    if p.is_file() {
        // Most Linux file managers can open the folder with the file selected.
        let shown = std::process::Command::new("dbus-send")
            .args([
                "--session",
                "--print-reply",
                "--dest=org.freedesktop.FileManager1",
                "--type=method_call",
                "/org/freedesktop/FileManager1",
                "org.freedesktop.FileManager1.ShowItems",
                &format!("array:string:{}", file_url(&path)),
                "string:",
            ])
            .output()
            .is_ok_and(|o| o.status.success());
        if shown {
            return Ok(());
        }
        return open_with_system(&p.parent().unwrap_or(&p).to_string_lossy());
    }
    open_with_system(&path)
}

#[tauri::command]
fn open_recycle_bin() -> Result<(), String> {
    if cfg!(windows) {
        return open_with_system("shell:RecycleBinFolder");
    }
    let opened = std::process::Command::new("xdg-open").arg("trash:///").status().is_ok_and(|s| s.success());
    if opened {
        return Ok(());
    }
    let files = dirs::data_dir().ok_or("No Trash folder")?.join("Trash").join("files");
    open_with_system(&files.to_string_lossy())
}

/// Where Declutter is published; the update check only ever opens pages here.
const RELEASES_URL: &str = "https://github.com/Chetan7595/DECLUTTER/releases";

/// True for this repository's release pages only, so a bad answer from the
/// network can't make Declutter open some other link or run a command.
fn is_release_page(url: &str) -> bool {
    url.strip_prefix(RELEASES_URL).is_some_and(|rest| {
        (rest.is_empty() || rest.starts_with('/'))
            && rest.chars().all(|c| c.is_ascii_alphanumeric() || "/._-".contains(c))
    })
}

#[tauri::command]
fn open_release_page(url: String) -> Result<(), String> {
    if !is_release_page(&url) {
        return Err("Not a Declutter release page.".into());
    }
    open_with_system(&url)
}

// ---------- history ----------

fn history_path(app: &AppHandle) -> Option<PathBuf> {
    let dir = app.path().app_data_dir().ok()?;
    std::fs::create_dir_all(&dir).ok()?;
    Some(dir.join("history.json"))
}

fn read_history(app: &AppHandle) -> Vec<HistoryEntry> {
    history_path(app)
        .and_then(|p| std::fs::read_to_string(p).ok())
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default()
}

fn log_history(app: &AppHandle, action: &str, r: &CleanResult, to_recycle_bin: bool) {
    if r.removed == 0 && r.failed == 0 {
        return;
    }
    let mut h = read_history(app);
    h.insert(
        0,
        HistoryEntry {
            time: now_secs(),
            action: action.into(),
            files: r.removed,
            bytes: r.freed,
            failed: r.failed,
            to_recycle_bin,
        },
    );
    h.truncate(500);
    if let (Some(p), Ok(s)) = (history_path(app), serde_json::to_string_pretty(&h)) {
        let _ = std::fs::write(p, s);
    }
}

#[tauri::command]
fn get_history(app: AppHandle) -> Vec<HistoryEntry> {
    read_history(&app)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .manage(AppState::default())
        .invoke_handler(tauri::generate_handler![
            get_drives,
            get_trend,
            preview_file,
            start_scan,
            cancel_task,
            get_summary,
            get_folder,
            query_files,
            find_duplicates,
            scan_junk,
            clean_junk,
            recycle_files,
            find_dev_folders,
            find_empty_folders,
            remove_dev_folders,
            remove_empty_folders,
            get_alerts,
            set_alerts,
            test_notification,
            recycle_bin_info,
            empty_recycle_bin,
            show_in_explorer,
            open_recycle_bin,
            open_release_page,
            cloud_overview,
            make_online_only,
            phone_find,
            phone_connect,
            phone_disconnect,
            phone_media,
            phone_storage,
            phone_thumb,
            phone_move,
            phone_cancel,
            phone_forget,
            get_history,
        ])
        .run(tauri::generate_context!())
        .expect("error while running Declutter");
}

#[cfg(test)]
mod live_tests {
    //! Read-only checks against this machine's real folders. Nothing is deleted.
    use super::*;

    #[test]
    #[ignore = "slow: scans real folders; run with cargo test -- --ignored"]
    fn scan_home_folder_read_only() {
        let home = dirs::home_dir().unwrap();
        let cancel = AtomicBool::new(false);
        let data = scanner::scan(&home, &cancel, |_| {});
        let s = &data.summary;
        println!("scanned {} files, {} dirs, {} MB in {} ms, skipped {} dirs",
            s.total_files, s.total_dirs, s.total_size / 1_048_576, s.duration_ms, s.skipped_dirs);
        println!("candidates >=1MB: {}, unused 6m: {} files / {} MB",
            s.candidate_files, s.unused_6m_files, s.unused_6m_size / 1_048_576);
        for c in &s.categories {
            println!("  {:<28} {:>8} MB {:>8} files", c.name, c.size / 1_048_576, c.files);
        }
        // Folder totals must add up to the root total.
        assert_eq!(data.dirs[0].total_size, s.total_size);
        // No protected or AppData file may ever be offered.
        assert!(data.files.iter().all(|f| !safety::is_protected(std::path::Path::new(&f.path))));
        for f in data.files.iter().take(5) {
            println!("  big: {} MB  {}", f.size / 1_048_576, f.path);
        }
    }

    #[test]
    #[ignore = "slow: scans real folders; run with cargo test -- --ignored"]
    fn junk_scan_read_only() {
        for j in junk::scan_all() {
            println!("  {:<30} {:>8} MB {:>7} files", j.name, j.size / 1_048_576, j.files);
        }
    }

    /// Read-only timings for the performance work:
    /// `DECLUTTER_BENCH=C:\\ cargo test --release --lib bench_live -- --ignored --nocapture`
    #[test]
    #[ignore = "slow: scans a whole drive; run with cargo test -- --ignored"]
    fn bench_live() {
        let root = PathBuf::from(std::env::var("DECLUTTER_BENCH").unwrap_or_else(|_| "C:\\".into()));
        let cancel = AtomicBool::new(false);
        let runs = if std::env::var("DECLUTTER_BENCH_JUNK_ONLY").is_ok() { 0 } else { 2 };
        for run in 1..=runs {
            let t = std::time::Instant::now();
            let data = scanner::scan(&root, &cancel, |_| {});
            let scan_ms = t.elapsed().as_millis();
            let s = &data.summary;
            println!(
                "run {run}: scan {} ms - {} files, {} dirs, {} GB, {} candidates",
                scan_ms, s.total_files, s.total_dirs, s.total_size >> 30, data.files.len()
            );
            let t = std::time::Instant::now();
            let groups = duplicates::find(&data.files, &cancel, |_, _| {});
            println!("run {run}: duplicates {} ms - {} groups", t.elapsed().as_millis(), groups.len());
            let mut cache = duplicates::HashCache::default();
            duplicates::find_cached(&data.files, &mut cache, &cancel, |_, _| {});
            let t = std::time::Instant::now();
            let again = duplicates::find_cached(&data.files, &mut cache, &cancel, |_, _| {});
            println!("run {run}: duplicates with a warm hash cache {} ms - {} groups", t.elapsed().as_millis(), again.len());
        }
        for d in junk::defs() {
            let t = std::time::Instant::now();
            let n = junk::collect(d).len();
            println!("  junk {}: {} ms, {} files", d.id, t.elapsed().as_millis(), n);
        }
        let t = std::time::Instant::now();
        let junk = junk::scan_all();
        println!("junk scan {} ms - {} categories", t.elapsed().as_millis(), junk.len());
    }

    #[test]
    #[ignore = "reads a real file and the real drives; run with cargo test -- --ignored"]
    fn preview_and_trend_live() {
        // A picture of your own, e.g. DECLUTTER_PREVIEW=C:\\Users\\me\\Pictures\\photo.jpg
        if let Ok(path) = std::env::var("DECLUTTER_PREVIEW") {
            match preview::preview(Path::new(&path)) {
                preview::Preview::Image { data_url } => println!("image preview: {} chars, starts {}", data_url.len(), &data_url[..40]),
                other => panic!("expected an image preview, got {other:?}"),
            }
        }
        // The trend goes to a test folder, not the app's data folder.
        let dir = std::path::absolute("test-tmp/trend-live").unwrap();
        let _ = std::fs::remove_dir_all(&dir);
        trend::record(&dir, &alerts::drives(), scanner::now_secs());
        trend::record(&dir, &alerts::drives(), scanner::now_secs());
        let samples = trend::load(&dir);
        for s in &samples {
            println!("day {} {} {} GB free of {} GB", s.day, s.mount, s.free >> 30, s.total >> 30);
        }
        assert!(!samples.is_empty(), "no fixed drives recorded");
        let mounts: std::collections::HashSet<_> = samples.iter().map(|s| &s.mount).collect();
        assert_eq!(mounts.len(), samples.len(), "one sample per drive per day");
    }

    #[test]
    #[ignore = "shows a real Windows notification; run with cargo test -- --ignored"]
    fn notification_live() {
        let drives = alerts::drives();
        for d in &drives {
            println!("  {} {} of {} GB free, removable {}", d.mount, d.free >> 30, d.total >> 30, d.removable);
        }
        alerts::notify("Declutter test", "This is a test notification from the developer build.").unwrap();
    }

    #[test]
    #[ignore = "slow: scans real folders; run with cargo test -- --ignored"]
    fn dev_and_empty_folders_read_only() {
        // DECLUTTER_LIVE_ROOT picks the folder; the home folder otherwise.
        let root = std::env::var_os("DECLUTTER_LIVE_ROOT").map(PathBuf::from).or_else(dirs::home_dir).unwrap();
        let cancel = AtomicBool::new(false);
        let data = scanner::scan(&root, &cancel, |_| {});
        let dev = devjunk::find_dev_folders(&data);
        println!("build folders under {}: {}", root.display(), dev.len());
        for f in dev.iter().take(10) {
            println!("  {:>7} MB  idle {:>4} days  {:<8} {}", f.size / 1_048_576, devjunk::idle_days(f), f.tool, f.path);
        }
        let empty = devjunk::find_empty_folders(&data);
        println!("empty folders: {}", empty.len());
        for f in empty.iter().take(10) {
            println!("  {}", f.path);
        }
        assert!(dev.iter().all(|f| !safety::is_protected(Path::new(&f.path))));
    }

    #[test]
    #[ignore = "slow: scans real folders; run with cargo test -- --ignored"]
    fn duplicates_on_downloads_read_only() {
        let Some(dl) = dirs::download_dir() else { return };
        let cancel = AtomicBool::new(false);
        let data = scanner::scan(&dl, &cancel, |_| {});
        let groups = duplicates::find(&data.files, &cancel, |_, _| {});
        println!("duplicate groups in Downloads: {}", groups.len());
        for g in groups.iter().take(3) {
            println!("  {} copies x {} MB: {}", g.len(), g[0].size / 1_048_576, g[0].path);
        }
    }
}

#[cfg(test)]
mod release_page_tests {
    use super::{drive_label, file_url, is_release_page};

    #[test]
    fn linux_drives_are_named_by_mount() {
        if cfg!(windows) {
            assert_eq!(drive_label("Data", "D:\\"), "Data");
        } else {
            assert_eq!(drive_label("/dev/nvme0n1p2", "/"), "System");
            assert_eq!(drive_label("/dev/sdb1", "/media/me/USB STICK"), "USB STICK");
            assert_eq!(drive_label("/dev/sda1", "/mnt/data/"), "data");
        }
    }

    #[test]
    fn file_urls_escape_what_they_must() {
        assert_eq!(file_url("/home/me/My Videos/a#1,b.mp4"), "file:///home/me/My%20Videos/a%231%2Cb.mp4");
        assert_eq!(file_url("/home/me/caf\u{e9}.jpg"), "file:///home/me/caf%C3%A9.jpg");
    }

    #[test]
    fn only_this_repositorys_release_pages_are_opened() {
        assert!(is_release_page("https://github.com/Chetan7595/DECLUTTER/releases"));
        assert!(is_release_page("https://github.com/Chetan7595/DECLUTTER/releases/tag/v0.4.0"));
        assert!(is_release_page("https://github.com/Chetan7595/DECLUTTER/releases/latest"));
        assert!(!is_release_page("https://github.com/Chetan7595/DECLUTTER/releasesX"));
        assert!(!is_release_page("https://github.com/someone/else/releases/tag/v1"));
        assert!(!is_release_page("https://github.com/Chetan7595/DECLUTTER/releases/tag/v1 & calc"));
        assert!(!is_release_page("https://github.com/Chetan7595/DECLUTTER/releases/tag/v1?x=\"a\""));
        assert!(!is_release_page("file:///C:/Windows/System32/calc.exe"));
    }
}
