# Declutter

See what's filling your storage, find files you no longer use, and clean up safely. Everything you remove goes to a recycle bin first.

| App | Folder | Stack | Get it |
| --- | --- | --- | --- |
| **Windows** | [`desktop/`](desktop/) | Tauri 2 · Rust · React · TypeScript | [Latest release](https://github.com/Chetan7595/DECLUTTER/releases/latest) |
| **Android** | [`android/`](android/) | Kotlin · Jetpack Compose · Material 3 | [Download APK](https://github.com/Chetan7595/DECLUTTER/releases/latest) · [build from source](android/README.md) |

## Repository layout

```
.
├── desktop/          Windows app (Tauri)
├── android/          Android app (Gradle project)
├── .github/workflows CI for the Android app
├── .gitattributes    Line endings and binary files
└── .gitignore        Shared ignores (secrets, OS and editor files)
```

Each app has its own README with build steps and its own `.gitignore`.

## Contributing

- Branch from `main` with a descriptive name, for example `feature/…`, `fix/…` or `chore/…`.
- Use [Conventional Commits](https://www.conventionalcommits.org/), for example `feat(android): add duplicate finder`.
- Open a pull request. CI must pass before merging.
- Never commit signing keys, `keystore.properties`, `local.properties` or `.env` files. They are git-ignored.
