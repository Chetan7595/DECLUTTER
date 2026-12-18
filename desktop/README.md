# Declutter for Windows

A Windows desktop app that shows what is filling your disk and helps you clean it up safely.
Built with Tauri 2 (Rust backend) and React + TypeScript + Tailwind (interface).

## Features

- **Home**: drive usage, what's using the space by file type, the biggest folders, and an estimate of the space you could free.
- **Space map**: a treemap of folders you can click through.
- **Junk cleanup**: temporary files, browser caches, crash reports, Windows temp files and Windows Update downloads, old installers in Downloads, and the Recycle Bin.
- **Large & unused files**: files not opened or changed for 3, 6, 12 or 24 months, or simply the largest ones, with filters and search.
- **Duplicates**: files with identical contents (size, then the first 64 KB, then a full BLAKE3 hash).
- **History**: every cleanup and how much space it freed.

## Safety

- Your own files always go to the **Recycle Bin**, never straight to permanent deletion.
- Temporary files and caches (which apps recreate) are deleted directly. Files used in the last 24 hours are kept.
- Windows, `Program Files`, `ProgramData`, `AppData`, hidden files and system files are never listed, and the Rust side refuses them even if asked.
- OneDrive "online-only" files are skipped, so a scan never downloads them.
- Duplicates always keep at least one copy.

## Run it

Run these commands inside the `desktop/` folder. Requires Node.js, Rust, and the Microsoft C++ Build Tools.

```powershell
npm install
npm run tauri dev      # run the app with live reload
npm run tauri build    # make an installer in src-tauri/target/release/bundle
```

`npm run dev` opens the interface in a browser with demo data (no real files are touched).

## Layout

```
src/                 React interface
  pages/             Home, SpaceMap, Cleanup, Files, Duplicates, History
  api.ts             typed calls into Rust (demo data in a plain browser)
src-tauri/src/
  scanner.rs         one-pass disk walk: folder sizes, categories, big files
  junk.rs            junk locations and cleaning
  duplicates.rs      duplicate detection
  safety.rs          protected-path rules (with tests)
  lib.rs             commands exposed to the interface
```
