# Declutter for Windows and Linux

A desktop app for Windows and Linux that shows what is filling your disk and helps you clean it up safely.
Built with Tauri 2 (Rust backend) and React + TypeScript + Tailwind (interface).

## Features

- **Home**: drive usage, a 30-day free-space trend for each drive, what's using the space by file type, the biggest folders, and an estimate of the space you could free.
- **Space map**: a treemap of folders you can click through.
- **Junk cleanup**: temporary files, browser caches, crash reports, Windows temp files and Windows Update downloads, developer caches (npm, pip, Yarn, NuGet, Cargo, Go), old installers in Downloads, and the Recycle Bin. After cleaning, free space before and after.
- **Large & unused files**: files not opened or changed for 3, 6, 12 or 24 months, or simply the largest ones, with filters and search. Pictures and text files can be previewed.
- **Duplicates**: files with identical contents (size, then the first 64 KB, then a full BLAKE3 hash), with previews. Hashes are remembered, so searching again only reads new or changed files.
- **Projects & folders**: build output of coding projects you haven't touched for 90+ days (`node_modules`, Rust `target`, Gradle `build`, .NET `bin`/`obj`, `.next`, `.angular`), and empty folders.
- **OneDrive**: how much of your OneDrive is stored on this PC and how much is online-only, plus the biggest downloaded files. Pick files to **keep in OneDrive only**: they stay in OneDrive and on your other devices and download again when opened, but stop using space here. This is what Explorer's "Free up space" does. Files marked "Always keep on this device" aren't picked unless you choose them. Elsewhere, files in OneDrive are tagged, deleting them shows a warning that this also removes them from OneDrive, and Duplicates keeps the OneDrive copy. Online-only files are never read, so nothing gets downloaded.
- **Phone**: with Declutter for Android on the same Wi-Fi (its *Connect to PC* screen open), see the phone's free space and its biggest videos and photos, with previews. **Move to this PC** copies them to `Pictures\From phone`, checks each copy's SHA-256 against the phone's file, and only then moves the original to Declutter's trash on the phone (restorable for 30 days); **Copy only** leaves the phone alone. The phone is found automatically or by address. The first time, its pairing code proves it's your phone, and the connection is encrypted (TLS pinned to the phone's key). You also tap Allow on the phone after checking that both screens show the same number. Nothing goes through the internet.
- **History**: every cleanup and how much space it freed.
- **Settings**: a low-storage alert. Windows Task Scheduler (a systemd user timer on Linux) runs a quick check once a day (no scan, no window) and shows a notification when a fixed drive drops below 5–20% free. Turning it off, or uninstalling, removes the task. Also an update check: once a day Declutter asks GitHub whether a newer release is out and shows a link in the sidebar. Nothing about your PC or files is sent, nothing is installed automatically, and it can be turned off.

## On Linux

The same app, packaged as a `.deb` (Debian, Ubuntu, Mint…) and an AppImage (any distribution). The differences:

- Files go to the **Trash** instead of the Recycle Bin, and "Show in file manager" opens your file manager with the file selected.
- Drives are the ones you'd expect (`/`, `/home`, `/mnt/...`, USB drives). Snaps, `/boot` and memory filesystems are left out, and a scan never leaves the drive it started on, so `/proc`, `/sys` and other mounts are never read.
- Junk cleanup looks in `~/.cache` (Chrome, Chromium, Edge, Brave and Firefox caches, thumbnails), `/tmp`, `/var/crash`, developer caches, and old `.deb`, `.rpm` and AppImage files in Downloads. In shared folders such as `/tmp` only your own files are touched. Nothing needs root.
- Alerts use your desktop's notifications (`notify-send`) and a systemd user timer, `declutter-storage-check.timer`.
- The OneDrive page is Windows-only.

Install the `.deb` with `sudo apt install ./Declutter_<version>_amd64.deb`, or make the AppImage executable (`chmod +x`) and run it.

## Safety

- Your own files always go to the **Recycle Bin**, never straight to permanent deletion.
- Temporary files and caches (which apps recreate) are deleted directly. Files used in the last 24 hours are kept.
- Windows, `Program Files`, `ProgramData`, `AppData`, hidden files and system files are never listed, and the Rust side refuses them even if asked. On Linux the same goes for `/usr`, `/etc`, `/var`, `/opt` and the other system folders, `~/snap`, and every hidden file or folder (`~/.config`, `~/.local`…).
- OneDrive "online-only" files are skipped, so a scan never downloads them.
- Duplicates always keep at least one copy.
- A build folder is only listed when its project file sits next to it (`package.json`, `Cargo.toml`, `build.gradle`, `*.csproj`…). Folders inside installed tools (`.vscode`, `.cache`, Python packages, browser profiles) are never listed. Build folders are deleted directly, since the Recycle Bin can't hold hundreds of thousands of small files; the project's tools rebuild them.
- Empty folders are checked again on disk before removal and go to the Recycle Bin. Special folders, folders at the top of a drive or user folder, and anything inside hidden, build or app-data folders are skipped.

## Run it

Run these commands inside the `desktop/` folder. Requires Node.js, Rust, and the Microsoft C++ Build Tools on Windows. On Linux, install WebKitGTK and friends first (Ubuntu: `sudo apt install libwebkit2gtk-4.1-dev libayatana-appindicator3-dev librsvg2-dev patchelf`).

```powershell
npm install
npm run tauri dev      # run the app with live reload
npm run tauri build    # make an installer in src-tauri/target/release/bundle
```

`npm run dev` opens the interface in a browser with demo data (no real files are touched).

## Layout

```
src/                 React interface
  pages/             Home, SpaceMap, Cleanup, Files, Duplicates, Projects, History, Settings
  api.ts             typed calls into Rust (demo data in a plain browser)
src-tauri/src/
  scanner.rs         one-pass parallel disk walk: folder sizes, categories, big files (with tests)
  alerts.rs          low-storage check, notifications, Task Scheduler (with tests)
  trend.rs           free space per drive, one sample a day (with tests)
  preview.rs         read-only picture and text previews (with tests)
  devjunk.rs         project build folders and empty folders (with tests)
  junk.rs            junk locations (listed in parallel) and cleaning
  duplicates.rs      duplicate detection, parallel hashing and hash cache (with tests)
  safety.rs          protected-path rules (with tests)
  lib.rs             commands exposed to the interface
```
