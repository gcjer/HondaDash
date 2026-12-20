# 本田仪表适配笔记

本分支只保留本田 PXC（EasyConn）通道。本文记录它怎么工作、换车型改哪里，以及**为什么不支持**本田两轮 TFT。

## 1. 已实现：本田（PXC / EasyConn）

协议按 iOS 端 [CarWithin-wuyang](https://github.com/gcjer/CarWithin-wuyang) 的
`App/PxcConnection.swift`（官方 App 实车抓包确认）逐条移植。

**拓扑**（上层 PXC 与底层链路无关，支持两种方式）：

```
仪表热点 / Wi-Fi Direct P2P ──手机──> 手机监听 TCP 10920(视频) / 10921(媒体) / 10922(控制)
                                           │
                                           └─ 手机向 仪表:10930 发 0x70000010 探测
                                                  仪表回 0x70000011 {"status":true}
                                                  手机断开探测连接，等仪表回连上面三个端口
```

- **仪表热点**：默认方式，手机加入仪表热点后从当前 Wi-Fi 取本机 IPv4 与网关（仪表）；
- **P2P（Wi-Fi Direct）**：手机扫描并连接 P2P 仪表，手机作为 Client、仪表作为 Group Owner，
  从 P2P 组取本机 IPv4 与 `groupOwnerAddress`，之后同样跑上面的 PXC 会话。

**握手与数据面**

| 通道 | 命令 | 行为 |
|---|---|---|
| 控制 10922 | `0x10010` | 仪表自报 `HUName/HUID/channel/flavor`，回本机 `pxcVersion/phoneUUID/pubkey/encryptedHUID/supportH264IFrame/supportFunction=0/appVersionFingerPrint` |
| 控制 | `0x103e0` | SN 校验：回 `+1` 空包，再主动下发 `0x201c0 {isOk:true, id:sn, client_set:"easy_conn"}` |
| 控制 | `0x10450` | 时间同步（毫秒时间戳 + 时区） |
| 控制 | `0x10200` | 日夜模式 `{"night":bool}`（只记录） |
| 控制 | 其它 | 一律回 `+1` 空包；`0x0/0x20021/0x20031/0x204c1/0x20491/0x20051/0x20591/0x205a1/0x70000001/0x80000010` 只收不回 |
| 媒体 10921 | `16` | 采集配置：`u16 宽 + u16 高 + [u32 帧率] + [u32 编码字段]`，第 30 字节是扩展位；回 `17`（`u32 编码字段 + u16 宽 + u16 高 + u8 扩展位`） |
| 媒体 | `48→49` | 版本 `u32 3, u32 1` |
| 媒体 | `64→65` | 心跳 |
| 媒体 | `96→97` | 扩展采集配置 `{"state":0}` |
| 媒体 | `112→113` | 开流 |
| 媒体 | `114` | 逐帧拉取（**不回复**，只放行一帧） |
| 媒体 | `32` | 触摸（`u16 action + u16 x + u16 y + …`，action 1=按下，2/3=移动） |
| 视频 10920 | — | 首帧前 8 字节 `0x00` + `u32 LE 长度` + 裸 H.264 Annex-B，每帧都要等 `114` |

**画布从哪来（实测结论）**

- Car+ 通过 AIDL 把「镜像 Surface + 宽高 + DPI」交给 CarLife 组件（`com.baidu.carlife.oppo`），
  **画布在 Car+ 那一步就定了**；我们作为 HU 发的 `VIDEO_INIT` 只是"请求"，MD 会以 Car+ 给的为准
  （实测：请求 480×640 → 回 768×432）。
- **解决办法：智慧车载（Car+）→ 自定义分辨率**，填成仪表上报的分辨率（例如 `480×638`）。
  CarLife 随之按这个比例重排 UI，黑边/变形同时消失。
- 注：`com.baidu.carlife.oppo` 是 Car+ 内部的 CarLife 模块（没有启动入口），不是能单独用的 App；
  应用里只把**能启动的车联 App**当来源：小米 CarWith、荣耀车联、vivo 智能车载、OPPO Car+、百度 CarLife+。
- App 侧会自动向 CarLife 申请「车机分辨率」（仪表页可一键复制），并把它写进日志便于核对。
- 百度 CarLife 独立版只有预设分辨率：设置 → 画面 →「CarLife 分辨率」可固定请求某个预设，
  仪表侧**始终**按车机分辨率输出（我们负责缩放），所以车机分辨率非标准也没问题；
  唯一的差别是 CarLife 会不会按竖屏重排 UI。

**尺寸规则：完全自适应**

- 回包尺寸 = **仪表上报尺寸**（只做偶数对齐），没有任何机型专属上限；
- 只有超出编码安全框（长边 1280 / 短边 720）才**等比**缩小，绝不单轴裁剪；
- 因此 1080×480 的横屏仪表得到 1080×480，1080×1920 的竖屏会等比缩到 720×1280；
- 出画成功后把协商尺寸按 HUID 记下来（`LearnedSizes`），用途只是让下次启动时首页预览框
  直接是正确的宽高比，**不会反过来限制仪表尺寸**；「诊断与实验 → 清除学习尺寸」可重置；
- 编码器按**协商后的尺寸**创建，不是预设值。

## 2. 换车型改哪里

| 想改的东西 | 位置 |
|---|---|
| 尺寸上限 / 画布 / 帧率 / 码率 | `StreamProfile.honda()` |
| 仪表显示名 | `HondaProfile.TITLE` |
| 仪表 IP 不是网关 .1 | `WifiRoute.current()`（目前取当前 Wi-Fi 的网关，失败回退 last octet=1） |
| 触摸/日夜模式等新命令 | `PxcConnection.control()` / `media()` |
| 首页说明文案 | `MainActivity.kt` 的 `Output()` 末尾 |

改完跑 `./gradlew testDebugUnitTest`：`HondaMediaTest`（对齐/上限/回包字节）、
`StreamProfileTest`（预设/排版/AVC 级别）、`PxcProtocolTest`（线格式）会兜住大部分低级错误。

## 2.5 为什么只实现 CarLife，怎么「支持」小米 / 荣耀 / vivo

| 生态 | 使用方 | 协议 | 本项目 |
|---|---|---|---|
| **CarLife（百度）** | OPPO/一加 的 Car+、独立版百度 CarLife | HU 侧 7 端口 + protobuf，已逆向 | ✅ 支持 |
| **ICCOA CarLink** | 小米 CarWith、vivo Jovi InCar | 实现在闭源 `icar-sdk.dex`（公开项目只有签名桩） | ❌ 协议本身接不了，但**若该 App 同时内置 CarLife 内核就能用**（小米 CarWith 已验证；vivo 未验证，用「CarLife 端口」是否 7/7 判断） |
| **HiCar** | 华为 | 华为私有 + 需认证 SDK | ❌ 无法实现 |

「设置 → 诊断 → 车联生态」会列出本机检测到的车联 App 并标注**可用/不可用及原因**，
避免把生态差异误当成配置问题去反复折腾。

### 2.5.1 多厂商来源怎么接（`Sender` / `SenderRouter`）

各家车联 App 的自有协议（ICCOA / HiCar）是闭源的，但**小米 CarWith、荣耀车联、vivo 智能车载都内置 CarLife 内核**。
所以本应用不实现它们的协议，只做两件事：

1. `Sender` 负责把该厂商的「无线连接」页拉起来（`Build.BRAND/MANUFACTURER` 命中品牌时排第一）；
2. `CarLifeLink` 仍然只对接本机 `127.0.0.1` 的 CarLife HU 通道。

| 来源 | 包名 | 入口 |
|---|---|---|
| 小米 CarWith | `com.miui.carlink` | `com.carwith.launcher.settings.phone.carlife.CarLifeWirelessConnectActivity` 等 5 个已知入口 |
| 荣耀车联 | `com.hihonor.auto` | `Intent("com.hihonor.auto.action.CAR_LIFE_MANAGER_VIEW")` + `settings.ManagerActivity` |
| vivo 智能车载 | `com.vivo.car.networking` / `com.vivo.carlauncher` | 启动入口 + Activity 名打分 |
| OPPO Car+ | `com.oplus.ocar` 等 | `CarlifeActivity` / `ConnectTypeRouteActivity` / `CarModeActivity` |
| 百度 CarLife+ | `com.baidu.carlife` | `CarlifeActivity` + 打分兜底 |

拉起前会先探 `127.0.0.1:7240`（已在运行就不重复拉），并对同一来源做 5 秒去重；
拉不起来时按「已知 Activity → 启动入口 → Activity 名打分」三级兜底。
Android 11+ 必须在 `AndroidManifest.xml` 的 `<queries>` 里声明这些包名，否则查不到。

### 2.5.2 扫码连仪表热点

仪表屏幕上会显示 Wi-Fi 二维码。`ScanActivity`（CameraX + ZXing）只识别二维码，
`QrWifi` 解析 `WIFI:T:WPA;S:…;P:…;;` 或 `?ssid=…&pwd=…`，`WifiConnector` 用
`WifiNetworkSpecifier`（Android 10+）连上后把该 `Network` 塞进 `Route`，再起车联、投屏。

- **不要** `bindProcessToNetwork`：绑定后 `127.0.0.1` 的 CarLife 回环可能连不上；
- Android 13+ 需要 `NEARBY_WIFI_DEVICES`，10–12 需要 `ACCESS_FINE_LOCATION`（系统限制，不是额外收集位置）；
- 仪表热点没有外网，系统提示「无法上网」时选保持连接。

## 3. 为什么不支持本田两轮 TFT（RoadSync）

本田 TFT 仪表（Africa Twin、NT1100、X-ADV 等）和视频投屏是两件事：

- 手机 ↔ 仪表只走 **BLE**，没有 Wi-Fi、没有视频通道；
- 仪表显示的是**结构化卡片**：转向导航（路口/距离/路名）、来电、音乐，由本田 RoadSync App 推送；
- 链路是私有 GATT 服务 + 私有编码，未公开，官方 App 有反调试。

复刻它需要 BLE 扫描/GATT 逆向/LE Secure Connections 配对，以及导航转向数据来源（地图 SDK 的指令，
不是屏幕像素）。这跟本项目的技术路线没有复用价值，代码库里也没有任何 BLE 代码。

如果这才是你的目标，先确认三件事再决定要不要开工：目标车型与 TFT 型号、是否只要「转向提示」这类
低成本单向推送、能否拿到官方 App 与固件样本。

## 4. 合规提醒

- 本项目是个人非官方工具，与本田无关联；「Honda / 本田」是权利人商标，发布时不要暗示官方授权。
- 逆向车机/仪表协议在多数司法辖区属于灰色地带；自用风险较低，公开分发并收费风险高，自行评估。
- 代码是 AGPL-3.0：公开分发二进制必须同时提供完整源码。
