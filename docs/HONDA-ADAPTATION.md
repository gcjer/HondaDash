# 本田仪表适配笔记

本文记录「本田专用」在技术上的现实边界，以及接入某个具体车型/仪表时的做法。

**0.2.0 起的状态**：五羊本田 / 新大洲本田（PXC / EasyConn）已经**实现**——
仪表自己开热点、手机加入，手机监听 TCP 10920/10921/10922 并向仪表 10930 探测，
仪表回连后在控制通道做 HUID/RSA 身份与 SN 校验、在媒体通道协商尺寸、逐帧拉取 H.264。
实现逐条对齐 iOS 端 CarWithin-wuyang 的 `App/PxcConnection.swift`（实车抓包确认）。
尚未真机验证的只有：你手上那台车机的实际尺寸上限与是否需要触摸回传。

**本田两轮 TFT（RoadSync）仍然是另一件事**：它走 BLE + 结构化卡片，没有视频通道，本项目未涉及。

## 1. 五羊本田 / 新大洲本田（已实现，PXC）

代码落点：

| 文件 | 内容 |
|---|---|
| `StreamProfile.honda()` | 480×624 上限 / 30fps / 3Mbps / `Transport.HONDA_TCP` |
| `HondaMedia.java` | 媒体配置（命令 16）解析：偶数对齐、帧率缺省 30、编码字段、扩展位；回包 9 字节 |
| `TailingConnection`（本田分支） | 控台：HUID 身份、SN 校验 0x103e0→0x201c0、日夜模式 0x10200、未知命令回 +1；媒体：16/48/64/96/112/114/32；视频：首帧 8 字节前缀 + `u32 长度` + 裸 H.264 |
| `WifiRoute.java` | 不走 Wi-Fi Direct，直接取当前 Wi-Fi 的 IPv4 与网关（.1） |
| `MirrorSession.runHonda()` | 协商完成后再建编码器，每帧等仪表拉取（114）才发 |
| `MainActivity` | 本田不显示 P2P 扫描，改为「连接当前 Wi-Fi 上的仪表」 |

**换车型要改的只有三处**：`StreamProfile.honda()` 里的宽高上限（仪表显示缓冲 ≤ 多少）、
必要时 `InstrumentModel.HONDA` 的标题、以及真机抓包后确认的媒体命令细节。
`HondaMediaTest` 覆盖了对齐/上限/回包字节，改参数后跑 `./gradlew testDebugUnitTest` 即可。

## 2. 三条技术路线的对比

| 路线 | 目标设备 | 现状 | 工作量 |
|---|---|---|---|
| A. Wi-Fi Direct 投屏（现有能力） | 任何走 P2P、能被当「仪表」的屏幕 | 协议栈齐全，缺目标设备参数 | 小～中（有抓包就快） |
| B. 本田两轮 TFT / RoadSync（BLE） | Africa Twin、NT1100、X-ADV 等 TFT 车型 | **完全没有 BLE 代码** | 大（需要完整逆向 + 新传输层） |
| C. 本田四轮车机（CarLife 车机端） | 支持百度 CarLife 的本田车机 | 本项目角色相反 | 不适用 |

### A. PXC / Wi-Fi 投屏 —— 已落地到本田

本项目的发送侧已经支持 4 种线上格式：

- 九号私有 RTP：`UDP 5012` 视频 + `5013` RTCP 心跳，20 字节头、1380 字节分片
- 九号 7 寸：同 5012，但外面套 KCP（conv 由心跳回包给出）
- 台铃 4.3：`TCP 10920/10921/10922`，逐帧「仪表请求 JPEG → 手机回一帧」
- 极核 6.2：`TCP`，1024×480 H.264，逐帧「仪表请求 → 手机回帧」

只要目标屏的「仪表侧」能被假设成上述任一形态之一，改 `StreamProfile` 就能跑。
如果不能，就需要**在仪表侧抓包**。抓包要点：

1. 手机先连官方 App / 官方投屏，让仪表正常出画。
2. 在手机上抓 `p2p0` 接口（root 后用 `tcpdump -i p2p0 -w`；或 PC 上做 P2P GO 中继）。
3. 至少要能回答：端口号、TCP/UDP、首包握手字节、分辨率怎么协商、是否有心跳/ACK、关键帧怎么请求、触摸往哪个方向走。
4. 有了这些，照 `NinebotProtocol` / `TailingProtocol` 写一个类，再在 `MirrorSession.run()` 里加分支。

**现有代码里的接入点（加一款新仪表只动这 4 处）**

```
app/src/main/java/com/hondadash/app/
├── DeviceCatalog.java      加名字正则                （例：HONDA-[A-Fa-f0-9]{6}）
├── InstrumentOutput.kt     加 InstrumentModel 枚举项 + matches() 分支
├── StreamProfile.java      加预设（分辨率/帧率/码率/Scale/Codec/Transport）
└── MirrorSession.java      若线格式全新，加 runXxx() 分支与 Transport 枚举值
```

UI 下拉菜单会自动出现新选项（`InstrumentModel.entries`），不需要改界面。
`StreamProfile` 的紧凑构造器有强校验（偶数宽高、≤1920×1080、fps 5–30、码率 250–8000 kbps），
不满足会直接抛异常，加预设时注意。

### B. 本田两轮 TFT / RoadSync —— 是另一个项目

本田 TFT 仪表（RoadSync 生态）和视频投屏是两件不同的事：

- 手机 ↔ 仪表只走 **蓝牙低功耗（BLE）**，没有 Wi-Fi Direct、没有视频通道；
- 仪表上显示的是**结构化卡片**：转向导航（路口、距离、路名）、来电、音乐信息，由本田 RoadSync App 推送；
- 这条链路是本田私有的 GATT 服务 + 私有编码，未公开，且 RoadSync App 有反调试与签名校验。

要复刻它，需要：BLE 扫描/连接、GATT 特征值逆向、配对与加密（LE Secure Connections）、
卡片数据格式逆向、以及适配导航数据来源（这类数据通常来自地图 SDK 的转向指令，不是屏幕像素）。
这与 CarWithin 的技术路线**没有复用价值**，代码库中现在也没有任何 `BLUETOOTH_*` 权限或 GATT 代码。

如果这是你的真实目标，建议先确认三件事，再决定要不要开工：

1. 目标车型与 TFT 型号（例如 Africa Twin CRF1100L 2024 的 6.5 寸 TFT）；
2. 是否只想要「导航转向提示」这类低成本卡片（可先做只写的单向推送，风险和工作量都小得多）；
3. 是否能拿到官方 App 与固件样本用于逆向（Android 端 `com.honda.roadsync` 之类）。

### C. 本田四轮车机

本田国产车型的车机（Honda CONNECT）部分支持百度 CarLife。但那是**车机端**：
本项目做的是车机端协议（`CarLifeLink` 假装车机去连手机本机的 CarLife），
方向刚好相反。要投到本田四轮车机上，用的是 CarLife **手机端**，本项目帮不上。

## 2. 我需要你提供什么（想做 A 路线的话）

| 需要 | 用途 |
|---|---|
| 车型 / 仪表型号 + 屏幕分辨率 | 定 `StreamProfile` |
| 仪表开启投屏后，手机 Wi-Fi 列表里出现的名字（例如 `DIRECT-xxxx`） | 定 `DeviceCatalog` 正则 |
| 官方 App 名字（车机端配套 App） | 判断是否有现成协议可参考 |
| 一段抓包（pcap）+ 官方投屏成功时的出画过程 | 逆向线格式的必需品 |

只有前两项也能先做「连接 + 协商」的骨架，出画必须靠抓包。

## 3. 合规提醒

- 本项目是个人非官方工具，与本田无关联，「Honda / 本田」是权利人商标，发布时不要暗示官方授权。
- 逆向车机/仪表协议在多数司法辖区属于灰色地带；仅自用风险较低，公开分发并收费风险高，自行评估。
- 代码是 AGPL-3.0：公开分发二进制必须同时提供完整源码。
