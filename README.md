<p align="center">
  <img src="desktop/src-tauri/icons/128x128.png" width="96" alt="Declutter logo">
</p>

<h1 align="center">Declutter</h1>

<p align="center">
  <b>See what's filling your storage, find what you no longer use, and clean it up safely.</b><br>
  For Windows, Linux and Android. Free and open source, with no ads, no account and no tracking.
</p>

<p align="center">
  <a href="https://github.com/Chetan7595/DECLUTTER/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Chetan7595/DECLUTTER?label=release"></a>
  <a href="https://github.com/Chetan7595/DECLUTTER/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Chetan7595/DECLUTTER/total"></a>
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/github/license/Chetan7595/DECLUTTER"></a>
  <img alt="Platforms" src="https://img.shields.io/badge/platforms-Windows%20%7C%20Linux%20%7C%20Android-blue">
</p>

<p align="center">
  <img src="docs/screenshots/desktop-home.png" width="800" alt="Declutter on Windows: drives, free-space trend and space you could free">
</p>

## Download

| Platform | Get it | Notes |
| --- | --- | --- |
| **Windows** 10 / 11 | [`Declutter_x64-setup.exe`](https://github.com/Chetan7595/DECLUTTER/releases/latest) | SmartScreen may warn because the installer isn't code-signed: **More info → Run anyway** |
| **Linux** (Ubuntu, Debian, Mint…) | [`.deb`](https://github.com/Chetan7595/DECLUTTER/releases/latest) | `sudo apt install ./Declutter_*_amd64.deb` |
| **Linux** (any distribution) | [`.AppImage`](https://github.com/Chetan7595/DECLUTTER/releases/latest) | `chmod +x`, then run. Needs `libfuse2` |
| **Android** 8.0+ | [`Declutter-android.apk`](https://github.com/Chetan7595/DECLUTTER/releases/latest) | Allow installing from your Files app; Play Protect may ask you to confirm |

All files are on the [latest release](https://github.com/Chetan7595/DECLUTTER/releases/latest) page. The apps tell you when a new version is out.

## What it does

- **See where the space went:** a space map of every folder, the biggest folders, and a 30-day free-space trend.
- **Junk cleanup:** temporary files, browser caches, crash reports, developer caches (npm, pip, Cargo…), old installers, and the Recycle Bin or Trash.
- **Large and unused files:** files you haven't opened in months or years, with previews.
- **Duplicates:** exact copies, compared byte for byte, and on Android also similar and blurry photos.
- **Phone to PC over Wi-Fi:** see your phone's biggest videos and photos on your PC and move them across in one step. The connection is encrypted, and there's no cloud and no cable.
- **Android extras:** App storage (which apps use the most space), WhatsApp and Telegram media, a home-screen widget, and a low-storage alert.
- **Windows extras:** keep OneDrive files online-only to free space without deleting them.

<table>
  <tr>
    <td><img src="docs/screenshots/desktop-space-map.png" alt="Space map"></td>
    <td><img src="docs/screenshots/desktop-junk.png" alt="Junk cleanup"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/desktop-duplicates.png" alt="Duplicate files"></td>
    <td><img src="docs/screenshots/desktop-phone.png" alt="Moving videos from the phone to the PC"></td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/android-home.png" width="200" alt="Android home">
  <img src="docs/screenshots/android-space.png" width="200" alt="Android space map">
  <img src="docs/screenshots/android-apps.png" width="200" alt="Android app storage">
  <img src="docs/screenshots/android-connect.png" width="200" alt="Android Connect to PC">
</p>

## Why Declutter

- **Safe by design.** Your files go to the Recycle Bin or Trash first, never straight to deletion. System folders, program files and app data are refused by the code itself, not just hidden in the interface.
- **Private.** No account, no ads, no analytics. Your files only leave a device when you send them to your own PC over your own Wi-Fi. The only internet request is an optional update check.
- **You decide.** Declutter suggests and pre-selects, but nothing is removed until you confirm.
- **Light.** The Windows installer is about 3 MB and the Android app under 2 MB.

## Apps in this repository

| App | Folder | Stack |
| --- | --- | --- |
| **Windows & Linux** | [`desktop/`](desktop/) | Tauri 2 · Rust · React · TypeScript |
| **Android** | [`android/`](android/) | Kotlin · Jetpack Compose · Material 3 |

Each app's README has its full feature list and build steps.

## Repository layout

```
.
├── desktop/          Windows and Linux app (Tauri)
├── android/          Android app (Gradle project)
├── .github/workflows CI for both apps, and the release build
├── docs/releases/    Release notes, one file per version
├── .gitattributes    Line endings and binary files
└── .gitignore        Shared ignores (secrets, OS and editor files)
```

Each app has its own README with build steps and its own `.gitignore`.

## CI and releases

- **Android CI**, **Windows CI** and **Linux CI** run on every pull request and test the app it touches; for an app that wasn't changed, the tests are skipped. Linux CI also builds the `.deb` and AppImage.
- `main` only accepts pull requests whose **Android tests**, **Windows tests**, **Linux tests** and **CodeQL** checks pass.
- **Dependabot** opens weekly update PRs for npm, Cargo, Gradle and Actions, and security fixes as soon as they're published. **Android dependency graph** sends the Android libraries to GitHub so Dependabot can check them too. Actions are pinned to commit SHAs.
- Found a security problem? See [SECURITY.md](SECURITY.md).
- **Release:** bump the version in both apps, merge, then push a tag such as `v0.4.0`. GitHub builds the signed APK, the Windows installer and the Linux packages, checks the APK signature, and publishes the release.
  - Release notes come from `docs/releases/v0.4.0.md` if that file exists. Otherwise they are written from the merged pull requests.
  - A tag with a suffix, such as `v0.4.0-rc.1`, becomes a pre-release.
  - A tag containing `-test`, such as `v0.4.0-test.1`, builds and checks everything but publishes nothing. The files are kept as workflow artifacts for 7 days.
- The Android signing key is stored as encrypted secrets in the `release` environment, which only `v*` tags can use.

## Contributing

- Branch from `main` with a descriptive name, for example `feature/…`, `fix/…` or `chore/…`.
- Use [Conventional Commits](https://www.conventionalcommits.org/), for example `feat(android): add duplicate finder`.
- Open a pull request. CI must pass before merging.
- Never commit signing keys, `keystore.properties`, `local.properties` or `.env` files. They are git-ignored.

## License

[MIT](LICENSE). Free to use, change and share.

If Declutter freed some space for you, a ⭐ on GitHub helps other people find it.
