# HondaDash

**简体中文** · [English](README.en.md)

在安卓手机上运行**本机 CarLife**（OPPO Car+ 内的车联组件），把画面投送到**本田仪表**，并把仪表上的触摸回传给 CarLife。

本项目是 [CarWithin](https://github.com/xmz28/CarWithin) 安卓端的**本田专用分支**：只保留本田 PXC（EasyConn）通道，输出可选**五羊本田**与**新大洲本田**；九号、台铃、极核以及 Wi-Fi Direct 相关代码已全部移除。

> 代码沿用上游的 **AGPL-3.0**。分发本项目的修改版时，必须同样以 AGPL-3.0 提供完整源码。来源与改动说明见 [UPSTREAM.md](UPSTREAM.md)。

## 和上游的差别

| 项 | 上游 CarWithin Android | 本分支 HondaDash |
|---|---|---|
| 应用名 / 包名 | CarWithin / `com.xmz28.carwithin` | HondaDash / `com.hondadash.app` |
| 支持的仪表 | 九号 5/7/4.3 寸、台铃 4.3 寸、极核 6.2 寸 | **仅本田**（型号无需选择，尺寸自动学习） |
| 命名空间 | `com.example.carwithin` | `com.hondadash.app` |
| 主题色 / 图标 | 蓝紫系 | 本田红 `#CC0000` + 自绘速度箭头标 |
| 赞赏、抖音入口 | 有 | 已移除 |
| 自更新渠道 | `xmz28/CarWithin` | `gcjer/HondaDash`，默认**不**自动检查 |
| 签名 | 发布者自有 | 仓库内自用 keystore，本机与 CI 一致 |
| CI | 无 | GitHub Actions 打包 + 打 tag 自动发布 APK 与 `update.json` |
| 协议实现 | — | **未修改**，与上游一致 |

## 下载与安装

- GitHub Actions 每次构建都会产出 `hondadash-apk` 构件（debug + release）。
- 打 tag（例如 `v0.1.0`）会自动创建 Release，附带 `HondaDash-<版本>.apk` 与 `update.json`。
- 最低安装目标 Android 8.0（API 26）。

## 使用流程

1. 打开手机 Wi-Fi，让仪表进入投屏 / 导航互联模式。
2. 首页 →「当前输出」→ 选择仪表类型 → 扫描并连接。首次扫描按系统提示授予**附近设备**（Android 13+）或**位置**权限。
3. 回首页点「启动本机 CarLife」。进入 Car+ 后可以回 HondaDash 看预览或切全屏；应用会把画面推给已连接的仪表，下次启动会尝试重连上次成功的仪表。
4. 本田仪表不用扫描：先在系统 Wi-Fi 里**加入仪表热点**，再在「当前输出」里点「连接当前 Wi-Fi 上的仪表」，然后在仪表上打开投屏页面。
5. 没画面时，先在「当前输出」里推**动态测试图**，用来区分「编码/网络问题」和「CarLife 问题」。

「设置 → 画面帧率」可选 20 / 25 / 30 FPS，决定向本机 CarLife 申请的**画布帧率**；投给仪表的尺寸与帧率以仪表协商结果为准。

## 兼容性（继承自上游，未重新验证）

| 设备或功能 | 验证范围 |
|---|---|
| OPPO PHB110，Android 16 | 上游已验证本机 CarLife 出画与触控 |
| 本田（NWF125 / 横屏仪表等） | 协议按 iOS 端实车抓包实现（SN 校验、首帧 8 字节前缀、触摸回传）；**画布尺寸完全自适应**，回包即仪表上报尺寸 |
| 本田两轮 TFT（RoadSync / BLE） | 不支持，属于另一条 BLE 技术路线，见 [docs/HONDA-ADAPTATION.md](docs/HONDA-ADAPTATION.md) |

最关键的前置条件：**手机必须自带可用的 CarLife 组件**（首版以 OPPO Car+ 为测试环境）。HondaDash 干的是「假装车机」去连本机 `127.0.0.1` 上的 CarLife，其他品牌的手机/车联组件需要单独验证。

## 排查问题

**「设置 → 诊断与实验」→「导出日志并分享」** 会把「设备信息 + 当前状态 + 完整日志」写成一个文本文件，
直接用微信/邮件发出去即可。日志同时实时落盘（`filesDir/diagnostics.log`，滚动保留约 512 KB），
所以 App 被杀掉后日志也还在。

同一页还有「清除日志」和「清除学习尺寸」（学习到的尺寸异常导致黑屏时先清这个）。

如果日志里出现 `未能绑定到网络 … EPERM`：这是系统/厂商限制（常见于开着 VPN 或 ColorOS 的网络策略），
0.4.1 起会自动回退、不影响投屏；仍连不上时可以先关掉 VPN 再试。

## 关于 CarLife 来源

本机 CarLife **只对接手机自带的 CarLife 组件**，默认目标是 **OPPO Car+**（`com.oplus.ocar`）。
启动时依次尝试 `com.oplus.ocar.CarlifeActivity` → Car+ 启动入口 → `com.baidu.carlife.oppo`，
实际命中哪个会写进日志。其他厂商的车联组件端口/握手不同，未做适配。

仪表型号**不是自动识别的**：仪表真实身份是握手时的 HUID，无法从 Wi-Fi 名字可靠判断，所以需要手动选择
「五羊本田」或「新大洲本田」；只有尺寸会随仪表自动协商并学习。

## 从源码构建

需要 **JDK 21** 和 **Android SDK 37**。

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-21
./gradlew testDebugUnitTest lintDebug assembleDebug      # Debug
./gradlew assembleRelease                                 # 签名 release（读 keystore.properties）
```

产物：`app/build/outputs/apk/debug/app-debug.apk`、`app/build/outputs/apk/release/app-release.apk`。

用 Android Studio 打开仓库根目录即可（工程在根目录，不在子目录）。

## 发布流程

```bash
# 1. 写更新说明（会写进 update.json，用户在更新弹窗里看到）
$EDITOR RELEASE_NOTES.md
# 2. 默认只升 patch（0.5.2 → 0.5.3）；有新功能才 --minor
python3 tools/release.py
# 3. 推送，CI 校验 tag 与 versionName 一致后自动发布 APK 与 update.json
git push origin main --tags
```

版本号规则见 [VERSIONING.md](VERSIONING.md)：**小改动只升 patch**，`versionCode` 每次必须 +1。

App 内的「检查更新」会读 `releases/download/v<versionName>/update.json`，校验 APK 名称、大小与 sha256 后
**在 App 内下载并拉起系统安装器覆盖安装**（首次需要在系统里允许 HondaDash 安装未知应用）。

国内访问 GitHub 慢的话，设置里有 **「GitHub 加速」**（默认开启）：自动用 `ghfast.top` / `gh-proxy.com`
等公共前缀中转，直连兜底，并记住上次可用的线路。安全性由两道校验保证：**sha256 必须与清单一致**，
且**安装前比对 APK 的包名与签名证书必须与本机已安装版本相同** —— 加速代理即使作恶也只能让下载失败。

## 目录结构

```
app/src/main/java/com/hondadash/app/
├── MainActivity.kt          Compose 单 Activity 全部界面
├── Brand.kt                 品牌/仓库常量（改品牌先看这里）
├── ProjectionService.kt     前台服务、状态机、CarLife 会话编排
├── MirrorSession.java       协商 → 编码 → 逐帧发送主循环
├── InstrumentOutput.kt      两款本田型号 + 预览帧源
├── StreamProfile.java       画布/帧率/码率/尺寸上限
├── HondaMedia.java          仪表媒体配置解析与回包
├── PxcConnection.java       本田 PXC 会话（控制/媒体/视频三通道）
├── PxcProtocol.java         PXC 线格式
├── WifiRoute.java           取当前 Wi-Fi 的本机地址与网关
├── Route.java               仪表路由
└── vendor/carlife/CarLifeLink.java   CarLife HU 协议栈
tools/                      品牌图标生成、update.json 生成
docs/                       适配笔记
```

## 许可

- 本项目：AGPL-3.0，见 [LICENSE](LICENSE)。
- 第三方与上游来源：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)、[UPSTREAM.md](UPSTREAM.md)。
- 「Honda / 本田」为其权利人商标，本项目为个人非官方工具，与其无关联。
