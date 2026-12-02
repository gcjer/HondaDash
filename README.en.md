# HondaDash

[简体中文](README.md) · **English**

HondaDash runs a **local CarLife instance on the same Android phone** (the CarLife component bundled in OPPO Car+), mirrors that screen to an instrument cluster over **Wi-Fi Direct**, and sends touch input back to CarLife.

It is a **Honda-oriented fork** of the Android app in [CarWithin](https://github.com/xmz28/CarWithin): rebranded, new package id, upstream donation and self-update channels replaced, plus a personal signing key, CI and a release pipeline. The protocol implementation is untouched.

> Licensed **AGPL-3.0**, inherited from upstream. If you distribute a modified build you must also publish the complete corresponding source under AGPL-3.0. See [UPSTREAM.md](UPSTREAM.md).

- App id `com.hondadash.app`, minSdk 26, JDK 21, Android SDK 37.
- Build: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- Release: bump `versionCode`/`versionName` in `app/build.gradle.kts`, commit, `git tag vX.Y.Z && git push --tags`. CI uploads the signed APK and `update.json`.
- Honda dash support is **not implemented yet**: [docs/HONDA-ADAPTATION.md](docs/HONDA-ADAPTATION.md).
- Branding knobs: [BRANDING.md](BRANDING.md).

Build output: `app/build/outputs/apk/debug/app-debug.apk`, `app/build/outputs/apk/release/app-release.apk`.
