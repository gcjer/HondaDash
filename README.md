# HondaDash

**简体中文** · [English](README.en.md)

[官网 hondadash.us](https://hondadash.us) · [下载](https://hondadash.us/download/) · [GitHub Releases](https://github.com/gcjer/HondaDash/releases) · [问题反馈](https://github.com/gcjer/HondaDash/issues)

> 把手机上的导航、音乐投到**本田仪表**，直接在仪表上看、在仪表上点。

<a href="https://hondadash.us"><img src="docs/screenshots/website-home.webp" alt="HondaDash 官网首页" width="100%"></a>

<p align="center"><sub><a href="https://hondadash.us">hondadash.us</a> · 官网包含 Android / iOS 介绍；本仓库为 Android 版</sub></p>

HondaDash 是一个运行在**安卓手机**上的投屏工具。它不改造仪表，也不要求 root：

- **画面来源**：手机自带的 CarLife 内核（OPPO / 一加 / realme 智慧车载、小米 CarWith、荣耀车联、vivo 智能车载）或独立百度 CarLife+；
- **输出目标**：本田 PXC 仪表（EasyConn，10920 / 10921 / 10922 / 10930）；
- **操作方式**：手机连上仪表热点或通过 Wi-Fi Direct（P2P）直连仪表 → 在车联 App 里点连接 → HondaDash 自动建立会话、投屏并把仪表触摸回传给手机。

<table>
  <tr>
    <td><img src="docs/screenshots/dashboard-nav-music.webp" alt="导航和音乐同屏" width="360"></td>
    <td><img src="docs/screenshots/dashboard-map.webp" alt="仪表导航" width="360"></td>
    <td><img src="docs/screenshots/dashboard-night.webp" alt="夜间导航" width="360"></td>
  </tr>
  <tr>
    <td align="center">导航 + 音乐同屏</td>
    <td align="center">仪表导航</td>
    <td align="center">夜间导航</td>
  </tr>
</table>

图片来自车主实拍，更多截图见 [官网](https://hondadash.us)。

## 功能

- **多厂商车联来源**：按手机品牌自动选择，也可以手动指定。
- **扫码查看仪表 Wi-Fi**：读出 SSID 和密码，支持复制、打开系统 Wi-Fi 手动连接。
- **自动连接**：默认把当前 Wi-Fi 当仪表；启动后自动探测 CarLife 端口，车联通了就出画。
- **P2P 直连**：在「WiFi 设置」扫描 Wi-Fi Direct 仪表，可不连仪表热点直接建立链路；支持显示全部 P2P 设备，并记住上次 P2P 仪表自动重连。
- **断线重连**：链路中断后自动重试；CarWith 未建链时会重新打开连接页。
- **显示区域校准**：四边留白、预览、恢复默认；仪表触摸按实际显示矩形换算。
- **音频**：播放 CarLife 媒体 / 导航 PCM 与 AAC；CarWith 回放防采集，OPPO Car+ / vivo 自动优先实体输出设备，通常无需关闭「互联通道」。
- **尺寸学习**：仪表协商出的真实尺寸会被记住，下次直接按真实尺寸申请源画布。
- **应用内更新**：每次打开自动检查；支持「现在更新 / 下次再说 / 此版本不再提醒」。
- **诊断日志**：设备信息、连接状态、端口、音频和投屏日志可一键导出分享。

## 支持范围

### 手机车联

| 手机 | 车联 App | 状态 |
|---|---|---|
| OPPO / 一加 / realme | 智慧车载（Car+） | ✅ 已验证 |
| 小米 / Redmi / POCO | 小米 CarWith | ✅ 已接入，部分版本需百度 CarLife 兜底 |
| 荣耀 / HONOR | 荣耀车联 | ✅ 已接入，待更多实机验证 |
| vivo / iQOO | 智能车载（Jovi InCar） | ✅ 已接入，待更多实机验证 |
| 任意安卓 | 百度 CarLife+ | ✅ 兜底 |
| 华为 | HiCar | ❌ 不支持（私有协议 + 认证 SDK） |

判断一台手机能不能用：打开车联 App 进到「无线连接」，在 HondaDash 的「设置 → 诊断 → 车联诊断」里看 **CarLife 端口是否 7/7**。

### 仪表

- 支持本田 PXC / EasyConn 仪表；
- 仪表型号不用选，尺寸随仪表协商并学习；
- 不支持本田 RoadSync / BLE 仪表，也不支持九号、台铃、极核等其它品牌。

## 快速开始

1. **仪表进入手机互联 / 投屏模式**，屏幕上会出现 Wi-Fi 二维码。
2. **建立手机与仪表的连接**：在仪表热点模式下，首页点「扫码看 Wi-Fi」读取 SSID / 密码，或到系统 Wi-Fi 手动加入；也可以打开「WiFi 设置」→「扫描 P2P 仪表」使用 Wi-Fi Direct 直连。
3. **打开车联 App**，进入无线连接：
   - OPPO / 一加 / realme：智慧车载（Car+）→ 无线连接；
   - 小米：CarWith → CarLife 连接；
   - 荣耀：荣耀车联 → 无线 WLAN 连接 → 开始连接；
   - vivo：智能车载 → 百度 CarLife+ Wi-Fi Direct → 开始连接；
   - 百度 CarLife+：车机互联 / 无线连接。
4. 看到车联桌面后，回到 HondaDash 点「启动」，等待仪表出画。

> 扫码只读取 Wi-Fi 信息，**不保证自动连上**；自动连接失败时复制密码，到系统 Wi-Fi 手动连接即可。

不同品牌的详细步骤在 HondaDash 里：**设置 → 连接 → 连接说明**。

## 下载与安装

- 官网：[hondadash.us](https://hondadash.us)
- GitHub Releases：<https://github.com/gcjer/HondaDash/releases>
- 最低 Android 8.0（API 26），不需要 root。
- 已安装旧版可直接覆盖安装，数据和设置保留。

## 从源码构建

需要 **JDK 21** 和 **Android SDK 37**：

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-21

./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew assembleRelease   # 读取 keystore.properties
```

产物：

- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

用 Android Studio 打开仓库根目录即可。

## 发布

```bash
# 1. 写更新说明（会写进 update.json）
$EDITOR RELEASE_NOTES.md

# 2. 默认升 patch；有新功能才 --minor
python3 tools/release.py

# 3. 推送 main 和 tag，CI 自动发布 APK 与 update.json
git push origin main --tags
```

App 内更新会校验 APK 名称、大小、sha256 与签名，再拉起系统安装器覆盖安装。国内网络可在设置里开启「GitHub 加速」，代理只负责传输，不能绕过 sha256 与签名校验。

## 目录结构

```text
app/src/main/java/com/hondadash/app/
├── MainActivity.kt          Compose 界面
├── ProjectionService.kt     前台服务、状态机、会话编排
├── MirrorSession.java       仪表协商 → 编码 → 逐帧发送
├── PxcConnection.java       本田 PXC 会话
├── HondaMedia.java          仪表媒体配置解析
├── StreamProfile.java       画布 / 帧率 / 码率 / 缩放
├── LearnedSizes.kt          仪表尺寸学习
├── InstrumentOutput.kt      仪表输出与显示区域
├── CarLifeAudio.kt          CarLife 音频播放
├── CarLifeAudioFormat.kt    音频格式解析
├── CarLifeAudioPayload.kt   音频解密判断
├── Sender.kt / SenderRouter.kt  各厂商车联入口
├── VendorGuide.kt           按品牌的连接说明
├── CarLifeAddresses.kt      多地址探测
├── OutputDisplayArea.kt     显示区域校准
└── vendor/carlife/CarLifeLink.java  CarLife HU 协议栈
tools/                       发版、update.json 生成
docs/                        协议与适配笔记
```

## 说明

- 本项目基于 [CarWithin](https://github.com/xmz28/CarWithin) 安卓端修改，只保留本田 PXC 链路；来源与改动见 [UPSTREAM.md](UPSTREAM.md)。
- 许可证：**AGPL-3.0**，见 [LICENSE](LICENSE)。分发修改版时必须提供完整对应源码。
- 第三方与上游声明：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 「Honda / 本田」为其权利人商标；本项目为个人非官方工具，与本田无关联。
