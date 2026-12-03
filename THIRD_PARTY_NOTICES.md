# HondaDash 第三方声明 / Third-party notices

- [CarNine](https://github.com/xiaolu5hao/CarNine-Ninebot)，提交 f97b9300d62a2737c098a58108057b3e25960b72。CarLife 会话和软件解码模块按 Apache-2.0 引入并适配。保留 [LICENSE](app/src/main/assets/licenses/CarNine-LICENSE.txt) 与 [NOTICE](app/src/main/assets/licenses/CarNine-NOTICE.txt)。
- [Ninebot Pro](https://github.com/xmz28/ninebot_pro) 是上游 CarWithin 的仪表输出实现来源；HondaDash 0.3.0 起只保留本田 PXC 通道，P2P 核验、九号封包、KCP 与台铃/极核传输代码均已删除，仅保留其视频编码思路。
- AndroidX、Compose 和 Material Icons 由 Gradle 声明并按各自的 Apache-2.0 许可分发。

## CarOne (GPL-3.0)

- 项目：https://github.com/taksssss/carone
- 许可：GNU General Public License v3.0
- 用途：`app/src/main/java/com/hondadash/app/carlife/` 下的 `CarlifePlusLink`、`CarlifeFrame`、
  `CarlifeChannel`、`CarlifeTouch`、`Pb`、`Aes`、`AvcStream`、`EncodeSize`、`RsaKey`、`LanPeers`、
  `CarPlusLauncher`、`VendorDetect` 移植自 CarOne，用于实验性的 CarLife 车机端引擎与厂商启动器。
- 依 GPL-3.0 与 AGPL-3.0 的兼容性，本仓库整体仍按 AGPL-3.0 分发；修改这些文件时请保留本声明。


## QITOU (AGPL-3.0-or-later)

- 项目：https://github.com/yuppiesnotzhuhao/QITOU
- 许可：GNU Affero General Public License v3.0 or later
- 借用：`CarLifeAddresses` 的「回环 → Wi-Fi → P2P IPv4」多地址探测思路，以及
  Xiaomi CarWith / vivo Jovi InCar / 荣耀车联的入口列表（`com.carwith.launcher...UCarScreenSettingsActivity`、
  `miui.intent.action.UCAR_APP_SETTINGS`、vivo `carlauncher://.../joviincar` 深链与 `CARLIFE_WLAN` action）。
  代码按本仓库风格重写，未直接复制其类。
