# OnePPS — 一加 / OPlus 通用动态模式 PPS 快充控制端

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)

**OnePPS** 是一款 100% 纯原生 Android 通用快充控制 APK（零 WebView、零 Gradle 依赖、零 `INTERNET` 权限），自动识别机型与已安装的 KernelSU 模块，同时支持 **KSU 模块免 Root 联动**（配合 `PJX110-PPS-KSU v1.3.0-rc6+` 或 `OPD2407-PPS v1.3.0+` 无需授予 APK Root 权限）与 **独立 Root 运行**，全程动态内存控制不刷写任何系统分区，内置开机防砖熔断保护。

## 已内置适配机型

| 机型代号 | 设备 | 覆盖版本 | 支持特性 |
|---|---|---|---|
| **PJX110 / corvette** | 一加 Ace 3 Pro | ColorOS 15 / 16 / 17 全部 21 个版本（GKI 6.1） | 免重启热切 `原厂 / 33W / 55W`、三档充电加速（`关闭 / 均衡加速 / 极速` 冰川电池 `4.57V` 安全包络）、`PPS 优先于 UFCS`、`关闭 UFCS`（含重启保持）、双电芯电压与压差监测、开机熔断保护；刷入 `PJX110-PPS-KSU` 模块联动时额外解锁统一 `DTBO 模式`（全分区 / 补丁、保留 AVB、校验与救援恢复） |
| **OPD2407 / OP615AL1** | 一加平板（MT6897） | ColorOS 15 / 16 / 17 共 13 个内核 / 15 个正式版 ROM | `18–55W` 连续功率上限 + `33W / 45W / 55W` 预设、安全充电加速（`COOL_DOWN = 0` + 亮屏不降流）、`关闭 UFCS`（含重启保持）、四层开机防砖熔断；刷入 `OPD2407-PPS v1.3.0+` 模块支持免 Root 联动 |
| **其他一加 / OPlus 机型** | 通用监测模式 | 任意 Root 设备 | 实时充电功率 / 协议 / 温度 / 电压 / 电流 / `COOL_DOWN` 监测、通用 `UFCS_DISABLE` 开关、内核充电日志 |

## 界面与自适应布局

- 自动跟随系统 **浅色 / 深色** 主题；
- **手机竖屏**（`< 700dp`）单栏卡片流，**平板横屏**（`≥ 700dp`）自动切换双栏平衡布局；
- 控制卡片根据 `onepps_ctl.sh` 返回的机型能力（`cap_power_mode` / `cap_boost_max` / `cap_pps_first` / `cap_ufcs`）动态渲染对应控件。

## 如何扩展新机型

1. 在 `payload/devices/<device_id>/` 下放入该机型的 `.ko`、校验表与控制脚本；
2. 在 `payload/onepps_ctl.sh` 的 `detect_adapter()` 中增加机型特征匹配与 `handle_<device_id>()` 分发函数；
3. 重新运行 `.\apk\build_apk.ps1` 即可自动打包进 APK（`RootShell.java` 会自动递归同步整个 `assets/payload/`）。

## 包名与签名规范

- **包名（Application ID）**：`io.github.qimaoww.onepps`（GitHub 反向域名规范，版本号 `versionCode=11000` / `versionName=1.1.0`）
- **签名规范**：
  - **APK Signature Scheme v2 + v3**（`minSdkVersion=29`，禁用旧版 v1 以消除 Janus 风险）；
  - **RSA 4096-bit + SHA256withRSA**（PKCS12 密钥库）；
  - **Release 与 Debug 严格隔离**：正式签名密钥与口令**绝不硬编码入库**，通过环境变量（`ONEPPS_KEYSTORE` / `ONEPPS_KEY_ALIAS` / `ONEPPS_STORE_PASS` / `ONEPPS_KEY_PASS`）或本地 gitignored 的 `apk/signing.properties`（模板见 [apk/signing.properties.example](apk/signing.properties.example)）注入。

## 编译与签名

前置依赖：JDK 17/21（`javac` / `jar` / `keytool` 在 `PATH` 中）与 Android SDK（`platforms;android-34`、`build-tools;34.0.0`，设置 `ANDROID_HOME`）。

### Windows (PowerShell)

```powershell
# 1. 首次生成 RSA-4096 正式签名密钥库（交互输入密码，自动写入本地 gitignored 的 apk/signing.properties）
.\apk\build_apk.ps1 -InitReleaseKeystore

# 2. 编译并签名 Release APK（输出 dist\OnePPS-v1.0.0-release.apk）
.\apk\build_apk.ps1 -BuildType release

# 3. 本地开发 Debug 构建（输出 dist\OnePPS-v1.0.0-debug.apk）
.\apk\build_apk.ps1 -BuildType debug
```

### Linux / macOS (Bash)

```bash
# 自动选择（存在正式签名配置时构建 release，否则构建 debug）
bash apk/build_apk.sh

# 指定构建类型
bash apk/build_apk.sh --build-type debug
bash apk/build_apk.sh --build-type release
```

### GitHub Actions 自动构建与发布

仓库已内置 [.github/workflows/build-apk.yml](.github/workflows/build-apk.yml)：

- 每次推送到 `main`、提 PR 或手动触发 `workflow_dispatch`，自动校验全部内置脚本语法与内核模块 SHA-256，编译并签名原生 APK 上传为 Workflow Artifact（保留 30 天）；
- 推送 `v*` 标签（如 `v1.0.0`）且已配置正式签名 Secrets 时自动创建 GitHub Release（未配置 Secrets 时不会覆盖本地编译上传的正式签名 Release）；或在手动触发时勾选 `publish_release` 强制发布；
- **配置正式 Release 签名（可选）**：在仓库 `Settings → Secrets and variables → Actions` 中添加以下 Secrets 后，CI 会自动切换为 Release 正式签名（未配置时自动以 RSA-4096 v2+v3 Debug 签名构建）：
  - `ONEPPS_KEYSTORE_BASE64`：`onepps-release.jks` 的 Base64 编码（`[Convert]::ToBase64String([IO.File]::ReadAllBytes("onepps-release.jks"))` 或 `base64 -w0 onepps-release.jks`）
  - `ONEPPS_KEY_ALIAS`：密钥别名（如 `onepps-release`）
  - `ONEPPS_STORE_PASS`：密钥库密码
  - `ONEPPS_KEY_PASS`：密钥密码（可选，留空时默认与 `ONEPPS_STORE_PASS` 相同）

## 许可协议

- 本项目用户态代码与资源（Android 原生 APK 源码、UI、Shell 控制脚本、偏移表、构建脚本与文档）采用 **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)**（`LicenseRef-MITNC-1.0`）发布。
- `payload/devices/` 中内置的 Linux 内核模块二进制（`*.ko`）因对接 Linux 内核 `EXPORT_SYMBOL_GPL` 接口，单独适用 **[GPL-2.0-only](LICENSES/GPL-2.0-only.txt)**（与模块 `.modinfo` 中 `license=GPL` 声明一致）；对应内核模块源码见 [PJX110-PPS-KSU](https://github.com/qimaoww/PJX110-PPS-KSU) 与 [OPD2407-PPS](https://github.com/qimaoww/OPD2407-PPS)。
