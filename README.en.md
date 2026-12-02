# HondaDash

[简体中文](README.md) · **English**

HondaDash runs the phone's **CarLife engine locally** (the CarLife core inside Xiaomi CarWith, Honor CarConnect, vivo Jovi InCar, OPPO Car+, or the standalone Baidu CarLife+ app), mirrors that screen to a **Honda instrument cluster** over the instrument's own Wi-Fi hotspot, and sends dashboard touches back. It can also **scan the instrument's Wi-Fi QR code and start projecting in one step**.

It is the **Honda-only fork** of the Android app in [CarWithin](https://github.com/xmz28/CarWithin). Only the Honda PXC (EasyConn) channel is kept — ninebot, Tailing, ZEEHO and all Wi-Fi Direct code have been removed. Output choices: **Wuyang-Honda** (480×624 cap for NWF125) and **Sundiro Honda** (size follows the instrument).

> Licensed **AGPL-3.0**, inherited from upstream. If you distribute a modified build you must also publish the complete corresponding source under AGPL-3.0. See [UPSTREAM.md](UPSTREAM.md).

- App id `com.hondadash.app`, minSdk 26, JDK 21, Android SDK 37.
- Build: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- Release: bump `versionCode`/`versionName`, commit, `git tag vX.Y.Z && git push --tags`. CI uploads the signed APK and `update.json`.
- Quick start: tap **扫码连仪表 Wi-Fi 并投屏** on the home screen → scan the QR shown by the instrument → confirm → connect and project.
- Manual start: join the instrument hotspot in system Wi-Fi → tap **启动 <source>** → open the vendor's wireless-connection page when prompted.
- Source selection: automatic by phone brand (Xiaomi→CarWith, Honor→Honor CarConnect, vivo→Jovi InCar, OPPO/OnePlus/realme→Car+, otherwise Baidu CarLife+), or pick one manually on the home screen or under *Settings → 车联*.
- Branding knobs: [BRANDING.md](BRANDING.md). Honda protocol notes: [docs/HONDA-ADAPTATION.md](docs/HONDA-ADAPTATION.md).
