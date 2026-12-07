# HondaDash

[简体中文](README.md) · **English**

[Website](https://hondadash.us) · [Download](https://hondadash.us/download/) · [GitHub Releases](https://github.com/gcjer/HondaDash/releases)

HondaDash sends the phone's navigation and music to a **Honda instrument cluster**. It runs on the phone, needs no root, and works with the CarLife engine already built into many phones.

<a href="https://hondadash.us"><img src="docs/screenshots/website-home.webp" alt="HondaDash website" width="100%"></a>

<p align="center"><sub><a href="https://hondadash.us">hondadash.us</a> · the website covers Android and iOS; this repository is the Android app</sub></p>

- **Sources:** OPPO / OnePlus / realme Smart Car (Car+), Xiaomi CarWith, HONOR CarConnect, vivo Jovi InCar, or the standalone Baidu CarLife+ app.
- **Output:** Honda PXC / EasyConn clusters (10920 / 10921 / 10922 / 10930).
- **Control:** mirror, touch back, reconnect, and display-area calibration.

<table>
  <tr>
    <td><img src="docs/screenshots/dashboard-nav-music.webp" alt="Navigation and music" width="360"></td>
    <td><img src="docs/screenshots/dashboard-map.webp" alt="Navigation on the cluster" width="360"></td>
    <td><img src="docs/screenshots/dashboard-night.webp" alt="Night navigation" width="360"></td>
  </tr>
</table>

Photos from real bikes. More on the [website](https://hondadash.us).

## Features

- Multi-vendor source selection, automatic by phone brand.
- QR Wi-Fi helper: read SSID/password, copy it, open system Wi-Fi; scanning does not guarantee auto-connect.
- Uses the current Wi-Fi as the cluster by default; automatic CarLife port detection.
- Automatic reconnect and CarWith connection retries.
- Display-area calibration with touch mapping.
- CarLife PCM/AAC audio playback through the current audio output.
- Learned cluster size reused on the next session.
- In-app update check on every launch with update / later / ignore-this-build.
- Exportable diagnostics.

## Supported phones

| Phone | App | Status |
|---|---|---|
| OPPO / OnePlus / realme | Smart Car (Car+) | ✅ Verified |
| Xiaomi / Redmi / POCO | CarWith | ✅ Integrated; some versions need Baidu CarLife |
| HONOR | Honor CarConnect | ✅ Integrated; more device testing welcome |
| vivo / iQOO | Jovi InCar | ✅ Integrated; more device testing welcome |
| Any Android | Baidu CarLife+ | ✅ Fallback |
| Huawei | HiCar | ❌ Private protocol + certified SDK |

Check **Settings → Diagnostics → CarLife diagnostics** for **7/7** ports after opening the phone's wireless CarLife page.

## Quick start

1. Put the cluster into phone-link / projection mode.
2. Join the cluster hotspot (scan the QR to read the Wi-Fi info, or use system Wi-Fi).
3. Open the phone's car app and start its wireless CarLife connection.
4. Return to HondaDash and tap **Start**.

Per-brand steps are in **Settings → Connection → Connection guide**.

## Build

Requires **JDK 21** and **Android SDK 37**:

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-21
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

APKs: `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/apk/release/app-release.apk`.

## License

AGPL-3.0. Based on [CarWithin](https://github.com/xmz28/CarWithin); see [UPSTREAM.md](UPSTREAM.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Honda is a trademark of its owner; this is an unofficial personal project.
