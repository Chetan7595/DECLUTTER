# Declutter for Android

Find what's filling your phone and clean it up safely. Native Kotlin app built with Jetpack Compose and Material 3.

## Features

| Screen | What it does |
| --- | --- |
| **Home** | Storage used/free, one-tap scan, a 30-day free-space trend chart, how much space you could free, space by file type, biggest folders |
| **Space** | Treemap of the biggest folders (tap a box to open it), then a list of what's inside, biggest first |
| **Junk** | Thumbnail cache, old APK installers, empty folders, plus a shortcut to system storage settings for other apps' caches. After cleaning, free space before and after |
| **Files** | Large and unused files with filters for age, size, type and name; photos and videos show a thumbnail |
| **Duplicates** | Identical files found by content (SHA-256), with "keep oldest" selection. Hashes are remembered, so searching again only reads new or changed files |
| **Similar photos** | Burst shots and near-identical pictures grouped by a perceptual hash, with the sharpest one suggested to keep; possibly blurry camera photos on a second tab |
| **Chat media** | WhatsApp, WhatsApp Business and Telegram photos, videos, voice notes, documents and viewed statuses, filtered by app and type, with "select 3+ months old" |
| **App storage** | Every app's size, data and cache, biggest first, with the apps worth clearing. Tap one to open its settings and clear the cache (Android lets only you do that). Needs Usage access, which Declutter asks for |
| **Connect to PC** | With Declutter for Windows on the same Wi-Fi, the PC sees the phone's storage and biggest videos and photos and can move them to the PC. The PC checks the phone with a pairing code the first time, you tap Allow for each session, and the connection is encrypted. A file only goes to Declutter's trash after the PC confirms its copy matches. Works only while the screen is open |
| **Trash** | Everything Declutter removes waits here for 30 days and can be restored |
| **History** | Every clean-up and restore, plus total space freed |
| **Settings** | Low storage alert (checked daily, at 5–20% free), an optional weekly clean-up reminder that scans in the background and says how much you could free, System/Light/Dark theme, a button to add the widget, and an update check |
| **Widget** | Home-screen widget with free space and a usage bar; tap to open Declutter |

### Safety

- Scanning only reads files.
- Nothing is removed without a confirmation dialog.
- User files go to Declutter's own trash (`/storage/emulated/0/.DeclutterTrash`), not straight to deletion. Android has no system-wide recycle bin.
- `Android/data`, `Android/obb`, `Android/media`, hidden folders and anything outside shared storage are never offered for removal. The one exception is the media folders of WhatsApp and Telegram (never their databases or backups), listed in [`ChatMediaLocations`](app/src/main/java/app/declutter/data/storage/ChatMediaLocations.kt). This is enforced in one place: [`SafetyRules`](app/src/main/java/app/declutter/data/storage/SafetyRules.kt).
- In a group of similar photos at least one is always kept.
- Photo analysis runs on the phone, a few photos at a time. Signatures are cached in the app's cache folder so later checks only look at new photos.
- Scans list several folders at once; shared storage answers requests in parallel.
- No account, no analytics. Your files only leave the phone when you send them to your own PC with Connect to PC, over your local network. The only internet request is the optional daily update check (Settings → Check for new versions), which asks GitHub for the latest release and can be turned off.

## Requirements

- Android 8.0 (API 26) or newer.
- **All files access** (Android 11+) or storage permission (Android 8-10). The app asks on first launch.
- **Notifications** (Android 13+), only if you turn on an alert. The app asks when you do.

> Google Play only allows *All files access* for file-manager-type apps after a policy review. The app is meant for sideloading or for publishing with that declaration.

## Build

Requirements: JDK 21 or newer and the Android SDK (API 37.1). Gradle downloads the SDK platform if it is missing. Use an Android Studio release that supports Android Gradle Plugin 9.5.

```powershell
cd android
.\gradlew.bat assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat testDebugUnitTest      # unit tests
.\gradlew.bat installDebug           # install on a connected phone or emulator
```

On macOS or Linux use `./gradlew`.

### Release build

Create `android/keystore.properties` (git-ignored) pointing at your signing key:

```properties
storeFile=../declutter-release.jks
storePassword=...
keyAlias=declutter
keyPassword=...
```

Then run `.\gradlew.bat assembleRelease`. Without that file, the release build is unsigned.

## Architecture

Single-activity MVVM with unidirectional data flow:

```
ui (Compose screens)  →  ViewModels (StateFlow<UiState>)  →  use cases  →  repositories  →  java.io / Android APIs
```

```
app/src/main/java/app/declutter/
├── DeclutterApp.kt          Application; owns the AppContainer
├── MainActivity.kt          Permission gate + navigation host
├── di/AppContainer.kt       Manual dependency injection
├── domain/
│   ├── model/               Plain data classes (no Android imports)
│   └── usecase/             Move to trash, clean junk, empty trash (+ history logging)
├── data/
│   ├── apps/                AppStorageRepository (app sizes via StorageStatsManager)
│   ├── link/                Connect to PC: HTTPS server, key in Android Keystore, media list
│   ├── storage/             SafetyRules, StorageScanner, ScanResult, ScanRepository, DuplicateFinder, StorageHistoryRepository
│   ├── junk/                JunkRepository
│   ├── trash/               TrashRepository (own recycle bin with JSON index)
│   ├── history/             HistoryRepository
│   ├── settings/            AppearanceRepository (theme)
│   └── system/              Permission, FileProvider opener
├── ui/
│   ├── theme/               Colours, shapes, light/dark
│   ├── components/          Shared composables (cards, charts, dialogs, file rows)
│   ├── navigation/          Routes + bottom navigation
│   └── <feature>/           One package per screen: Screen + ViewModel
├── widget/StorageWidget.kt  Home-screen widget (RemoteViews)
└── util/                    Format (sizes, counts, dates), Treemap (squarified layout)
```

- **Scanning** walks shared storage once on a background dispatcher. It never follows symlinks, and it keeps an immutable `ScanResult` that every screen reads from `ScanRepository.state`.
- **Removing files** returns a new `ScanResult` without them, so all screens update at once without a rescan.
- The data layer is plain Kotlin and `java.io`, so it is unit-tested on the JVM with temporary folders (`app/src/test`).

## Code style

Kotlin official code style (`kotlin.code.style=official`). Dependency versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
