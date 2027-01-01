# OnePPS

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)

一加 / OPlus 手机与平板的第三方 PPS 快充解锁与电池管理 App，支持 **KSU 联动** 与 **独立 Root** 两种使用方式。

## 功能

- **解锁第三方 PPS 快充**：免重启切换原厂 / 33W / 55W（平板支持 18–55W 连续调节），不改系统分区，重启恢复原厂。
- **充电加速**：解除亮屏和偏温时的充电限流，提高第三方 PPS 充电速度，同时保留原厂高温、过流与过压保护。
- **电池解容**（一加 Ace 3 Pro）：解除循环次数触发的电池锁容，提供 **原厂 / 标准 / 自定义** 三档电压方案，支持开机保持、解除 3% 预留电量与重置深放计数。
- **UFCS 协议开关**：一键关闭或恢复 UFCS 协议（支持开机保持），避免第三方多协议充电头优先走慢速档。
- **DTBO 配置**（搭配 `PJX110-PPS-KSU`）：支持将 33W / 55W 写入 DTBO 持久化，按需下载对应固件镜像并自动保留备份与救援恢复。
- **充电监控与曲线记录**：实时查看功率、协议（`Public/Private PPS`、`Public/Private UFCS`、`SUPERVOOC`、`PD` 等）、温度与双电芯压差；分别记录每次充电和完整耗电曲线，支持亮屏/息屏/离电待机、深度休眠、耗电速率与充电效率统计，及后台通知栏监控与异常告警。

## 动态模式原理

- 一加原厂充电驱动本身已内置完整 PPS 能力，仅出厂默认关闭。动态模式不刷写 `dtbo`、`boot` 等任何系统分区，进系统后按机型在内存中加载轻量内核模块：一加 Ace 3 Pro 在内存中补齐 PPS 设备树节点并拉起原厂驱动链，一加平板在内存中调整协议仲裁表放行 PPS。
- 所有档位、充电加速与电池解容均在内存中即时生效，拔线免重启热切，重启即自动恢复原厂状态。
- 加载前强制校验当前系统驱动版本与内核签名，未适配固件直接拒绝写入；开启开机自启自带异常熔断，上次异常中断时下次开机自动跳过，无变砖风险。

## 支持机型

| 机型 | 支持系统 | 支持功能 |
| :--- | :--- | :--- |
| **一加 Ace 3 Pro** (`PJX110`) | ColorOS 15 / 16 / 17 全部 21 个版本 | 动态模式 33W / 55W、三档充电加速、电池解容、UFCS 开关、KSU 联动 DTBO |
| **一加平板** (`OPD2407`) | ColorOS 15 / 16 / 17 全部 15 个版本 | 动态模式 18–55W 调节、充电加速、UFCS 开关、KSU 联动 |
| **其他一加 / OPlus 机型** | Android 10+（需 Root） | 实时充放电监控、协议识别、UFCS 开关与充/耗电曲线 |

## 使用方式

1. 从 [Releases](https://github.com/qimaoww/OnePPS/releases) 下载安装最新 APK。
2. **推荐搭配 KSU 模块**：已刷入 [PJX110-PPS-KSU](https://github.com/qimaoww/PJX110-PPS-KSU) 或 [OPD2407-PPS](https://github.com/qimaoww/OPD2407-PPS) 时，打开 App 自动启用 **KSU 联动**；也可不装模块，直接授予 Root 权限独立运行。
3. 切换快充档位前先拔掉充电线；开启开机自启自带异常保护，异常重启会自动关闭自启。

## 编译与许可

- **本地编译**：安装 JDK 17/21 与 Android SDK 34 后，运行 `.\apk\build_apk.ps1 -BuildType release`（Windows）或 `bash apk/build_apk.sh --build-type release`（Linux/macOS）。
- **许可协议**：应用本体与脚本采用 [MITNC-1.0](LICENSE)；内置内核模块（`*.ko`）采用 [GPL-2.0-only](LICENSES/GPL-2.0-only.txt)，源码见 [PJX110-PPS-KSU](https://github.com/qimaoww/PJX110-PPS-KSU) 与 [OPD2407-PPS](https://github.com/qimaoww/OPD2407-PPS)。
