# Publishing a new version

Installed apps find updates by reading the **latest GitHub Release** of the repo set in `gradle.properties` (`limitlock.updateRepo`). Each release must have a signed APK attached.

## Steps

1. In `app/build.gradle.kts`, raise `versionCode` by 1 and set `versionName` (for example `1.3.0`).
2. Build, test and check the APK:
   ```
   powershell -File scripts/release.ps1
   ```
   This runs the tests and lint, builds the signed release, checks the signature and version, and puts `LimitLock-<version>.apk` in `dist/`.
3. Commit, tag and push:
   ```
   git commit -am "Release 1.3.0"
   git tag v1.3.0
   git push origin main --tags
   ```
4. Create the release with the APK attached (GitHub CLI, or the website):
   ```
   gh release create v1.3.0 dist/LimitLock-1.3.0.apk --title "LimitLock 1.3.0" --notes-file notes.md
   ```
   The first line of the notes appears in the app's update banner, so make it say what changed.

Within a day, installed apps show "LimitLock 1.3.0 is available". People can also tap Settings > Check now.

## Rules

- **Always sign with the same key** (`keystore/`, never committed). Android refuses an update signed by a different key, and the app checks this before installing. If the key is lost, nobody can update; they would have to uninstall and lose their limits. Keep at least two backups.
- The tag must be `v` + `versionName`, and `versionCode` must go up every release.
- Mark test builds as **pre-release** on GitHub. The app ignores pre-releases and drafts.
