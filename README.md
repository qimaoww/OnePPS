# OnePPS

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)

纯原生 Android 一加 / OPlus 快充与电池控制端（零 WebView、零 Gradle、零 AndroidX，支持 Android 10+）。自动识别机型与 KernelSU 模块，支持 **KSU 联动**（`@onepps_ctl`）与 **独立 Root** 双通道，全程动态内存控制、内置开机防砖熔断保护。

## 支持机型与核心能力

| 机型 | 覆盖版本 | 核心功能 |
| :--- | :--- | :--- |
| **一加 Ace 3 Pro** (`PJX110` / `corvette`) | ColorOS 15 / 16 / 17 全部 21 个版本（GKI 6.1） | **动态模式**免重启热切 `原厂 / 33W / 55W`、三档充电加速（`关闭 / 均衡加速 / 极速`，冰川电池安全包络）、`PPS 优先于 UFCS`、`关闭 UFCS`（含开机保持）；**电池解容**（原厂 / 标准 `2850·2800·4520 mV` / 自定义 5 项电压参数、3% 预留开关、深放归零与开机熔断）；搭配 [PJX110-PPS-KSU](https://github.com/qimaoww/PJX110-PPS-KSU) 解锁 **DTBO 模式**（GitHub 按需下载镜像 / 离线补丁、保留 AVB 与救援恢复） |
| **一加平板** (`OPD2407` / `OP615AL1`) | ColorOS 15 / 16 / 17 共 13 内核 / 15 正式版 ROM | **动态模式** `18–55W` 连续功率调节 + `33W / 45W / 55W` 预设、充电加速（`COOL_DOWN = 0` + 亮屏不降流）、`关闭 UFCS`（含开机保持）、四层开机防砖熔断；搭配 [OPD2407-PPS](https://github.com/qimaoww/OPD2407-PPS) 支持 **KSU 联动** |
| **其他一加 / OPlus 机型** | 通用监测模式 | 实时功率 / 协议 / 温度 / 电压 / 电流监测、通用 `UFCS_DISABLE` 开关、内核充电日志 |

## 主要特性

- **双通道自动切换**：优先通过 `@onepps_ctl` 与 KSU 模块联动，也可切换为独立 Root 运行，通道间配置与自启严格互斥。
- **充放电独立遥测与曲线**：统一英文协议标签（`Public/Private PPS`、`Public/Private UFCS`、`SUPERVOOC`、`PD` 等）、双电芯压差与异常告警；充电（单次独立归档）与耗电（`90%+` 切周期）曲线完全分离，支持独立保留条数管理。
- **自适应原生界面**：三栏导航（充电 / 电池详情 / 设置），自动适配系统深浅色与手机单栏 / 平板横屏双栏（`≥ 700dp`），支持后台保活通知、一键诊断 ZIP 导出与在线检查更新。

## 扩展新机型

1. 在 `payload/devices/<device_id>/` 放入该机型的 `.ko`、校验表与控制脚本；
2. 在 `payload/onepps_ctl.sh` 的 `detect_adapter()` 注册机型匹配与分发函数；
3. 重新编译 APK 即可自动递归打包并校验全部 `payload/`。

## 编译与签名

- **包名**：`io.github.qimaoww.onepps`（`minSdk=29` / `targetSdk=34`）
- **签名**：RSA-4096 PKCS12，**APK Signature Scheme v2 + v3**（禁用 v1）；正式密钥通过环境变量（`ONEPPS_KEYSTORE` / `ONEPPS_KEY_ALIAS` / `ONEPPS_STORE_PASS` / `ONEPPS_KEY_PASS`）或本地 gitignored 的 `apk/signing.properties`（模板见 [apk/signing.properties.example](apk/signing.properties.example)）注入。
- **依赖**：JDK 17/21 与 Android SDK（`platforms;android-34`、`build-tools;34.0.0`，配置 `ANDROID_HOME`）。

```powershell
# Windows (PowerShell)
.\apk\build_apk.ps1 -InitReleaseKeystore   # 首次生成正式签名密钥库（可选）
.\apk\build_apk.ps1 -BuildType release     # 编译正式签名包
.\apk\build_apk.ps1 -BuildType debug       # 本地调试包
```

```bash
# Linux / macOS
bash apk/build_apk.sh --build-type release
bash apk/build_apk.sh --build-type debug
```

> 仓库内置 [build-apk.yml](.github/workflows/build-apk.yml)，推送代码自动执行脚本语法、`*.ko` SHA-256 校验与 APK 编译；配置签名 Secrets 后推 `v*` 标签可自动发布 Release。

## 许可协议

- **用户态代码与资源**（APK 源码、UI、Shell 控制脚本、偏移表、构建脚本与文档）：**[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)**（`LicenseRef-MITNC-1.0`）。
- **内置内核模块二进制**（`payload/` 下的 `pjx110_pps_runtime.ko`、`opd2407_pps_cpa.ko`、`oplus_batt_unlock.ko`）：因对接 Linux 内核 `EXPORT_SYMBOL_GPL` 接口，单独适用 **[GPL-2.0-only](LICENSES/GPL-2.0-only.txt)**；对应源码见 [PJX110-PPS-KSU](https://github.com/qimaoww/PJX110-PPS-KSU) 与 [OPD2407-PPS](https://github.com/qimaoww/OPD2407-PPS)。
