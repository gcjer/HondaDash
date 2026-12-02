# HondaDash

[简体中文](README.md) · **English**

HondaDash runs a **local CarLife instance on the same Android phone** (the CarLife component bundled in OPPO Car+), mirrors that screen to a **Honda instrument cluster** over the instrument's own Wi-Fi hotspot, and sends dashboard touches back to CarLife.

It is the **Honda-only fork** of the Android app in [CarWithin](https://github.com/xmz28/CarWithin). Only the Honda PXC (EasyConn) channel is kept — ninebot, Tailing, ZEEHO and all Wi-Fi Direct code have been removed. Output choices: **Wuyang-Honda** (480×624 cap for NWF125) and **Sundiro Honda** (size follows the instrument).

> Licensed **AGPL-3.0**, inherited from upstream. If you distribute a modified build you must also publish the complete corresponding source under AGPL-3.0. See [UPSTREAM.md](UPSTREAM.md).

- App id `com.hondadash.app`, minSdk 26, JDK 21, Android SDK 37.
- Build: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- Release: bump `versionCode`/`versionName`, commit, `git tag vX.Y.Z && git push --tags`. CI uploads the signed APK and `update.json`.
- Usage: join the instrument hotspot in system Wi-Fi → *当前输出* → pick the Honda model → *连接当前 Wi-Fi 上的仪表* → *启动本机 CarLife*.
- Branding knobs: [BRANDING.md](BRANDING.md). Honda protocol notes: [docs/HONDA-ADAPTATION.md](docs/HONDA-ADAPTATION.md).
