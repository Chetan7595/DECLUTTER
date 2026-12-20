# Declutter

See what's filling your storage, find files you no longer use, and clean up safely. Everything you remove goes to a recycle bin first.

| App | Folder | Stack | Get it |
| --- | --- | --- | --- |
| **Windows & Linux** | [`desktop/`](desktop/) | Tauri 2 · Rust · React · TypeScript | [Latest release](https://github.com/Chetan7595/DECLUTTER/releases/latest) |
| **Android** | [`android/`](android/) | Kotlin · Jetpack Compose · Material 3 | [Download APK](https://github.com/Chetan7595/DECLUTTER/releases/latest) · [build from source](android/README.md) |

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

- **Android CI**, **Windows CI** and **Linux CI** run the tests on every pull request that touches that app. Linux CI also builds the `.deb` and AppImage.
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
