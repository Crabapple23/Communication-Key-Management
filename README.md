<div align="center">

# Substitute

一款极简、现代的 Android **通行密钥提供者（Passkey）** 与 **密码管理器（Autofill）** 切换工具

基于 Jetpack Compose + Material Design 3 构建 · 支持 **Shizuku** 与 **Root（Magisk / KernelSU / APatch）** 双通道授权

[![Android](https://img.shields.io/badge/Android-8.0%2B%20(Passkey%2014%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-MPL--2.0-orange?style=flat-square)](LICENSE)

</div>

---

## 界面预览

<p align="center">
  <img src="docs/screenshots/home.jpg" width="280" alt="Substitute 主界面" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/passkey-picker.jpg" width="280" alt="通行密钥提供者选择弹窗" />
</p>

---

## 项目简介

在部分 Android 定制 ROM 中，系统的「通行密钥提供者」与「密码管理器（自动填充服务）」入口较深、或受到系统默认限制，导致切换第三方密码管理器（如 Google 密码管理工具、Bitwarden、Microsoft Authenticator、KeePassDX 等）不够方便。

**Substitute** 通过 **Shizuku**（无需 Root）或 **Root** 权限直接读写 Android 系统安全设置，让你在一个简洁的界面中自由查看、切换、统一或清空通行密钥提供者与密码管理器。

---

## 核心功能

- **通行密钥提供者切换**：扫描设备已安装的 `CredentialProviderService` 应用，展示各应用图标与名称，一键切换系统首选通行密钥提供者。
- **密码管理器切换**：扫描设备已安装的 `AutofillService` 应用，一键切换系统自动填充/密码管理器。
- **无障碍填充（兼容模式）管理**：筛选支持无障碍填充的密码管理器（如 Bitwarden、KeePassDX、1Password、Enpass 等），通过 Shizuku / Root 一键开关对应系统无障碍服务（不影响其他已开启的无障碍服务），缓解非标准登录页不弹原生下拉框的问题。
  > **局限性说明**：此处控制的是 Android 系统无障碍服务开关，部分密码管理器首次使用可能还需在自身设置中勾选启用；对于使用纯自绘安全键盘或主动屏蔽无障碍的应用（如部分银行、支付、游戏 App），依然无法自动填充；极少数应用可能检测无障碍状态，可随时在 Substitute 中一键关闭。
- **统一为一个应用**：自动识别同时支持通行密钥与密码填写的应用，一键将两项服务指向同一应用。
- **全部清除**：二次确认后一键将通行密钥提供者与密码管理器同时设为「无」。
- **打开系统设置**：快速直达系统「密码、通行密钥和自动填充」设置页（低版本自动回退）。
- **Shizuku + Root 双通道授权**：
  - 支持 **Shizuku**（基于官方 `UserService` + AIDL，无需 Root）。
  - 支持 **Magisk**、**KernelSU / KernelSU Next**、**APatch**（自动识别当前 Root 框架，支持白名单授权后无感重试）。
  - 设置页支持在 `自动 / Shizuku / Root` 之间自由切换。
- **外观与主题**：支持跟随系统 / 浅色 / 深色模式与 Material You 动态取色（Android 12+），提供自适应渐变矢量图标与 Android 13+ 单色主题图标。
- **内置诊断日志**：设置页内置诊断日志，支持应用内查看、一键复制与导出 `.txt` 文件（通过系统 SAF，无需存储权限），便于反馈与排查机型兼容问题。

---

## 授权说明

| 授权方式 | 使用方法 |
| --- | --- |
| **Shizuku**（推荐，免 Root） | 启动 Shizuku 服务后打开 Substitute，点击顶部授权卡片允许 Shizuku 权限即可。 |
| **Magisk** | 打开 Substitute 或在设置中切至 Root 模式，点击重试并在弹出的超级用户提示中允许授权。 |
| **KernelSU / APatch** | 先在 KernelSU / APatch 管理器中为 **Substitute** 开启超级用户权限，再回到应用点击顶部卡片重试即可生效（无需重启应用）。 |

---

## 工作原理

Substitute 通过特权通道读写 Android `Settings.Secure` 中的标准系统配置项：

| 功能 | 对应 `Settings.Secure` 键名 | 服务发现 Intent Action |
| --- | --- | --- |
| 通行密钥提供者 | `credential_service_primary`、`credential_service` | `android.service.credentials.CredentialProviderService` |
| 密码管理器 | `autofill_service` | `android.service.autofill.AutofillService` |

服务发现采用本地 `PackageManager` 与特权 `cmd package query-services` 合并去重机制，兼顾响应速度与系统级完整可见性。

---

## 系统要求

- **最低版本**：Android 8.0（API 26）起支持密码管理器（AutofillService）切换。
- **通行密钥**：Android 14（API 34）及以上完整支持通行密钥提供者（Credential Manager）切换。
- **权限环境**：已运行 Shizuku，或具备 Root（Magisk / KernelSU / APatch）。

---

## 构建说明

### 本地构建

需要 JDK 21 与 Android SDK（`compileSdk 36`）：

```bash
# 构建 Debug APK
./gradlew :manager:assembleDebug

# 构建 Release APK（根目录配置 signing.properties 时使用正式签名，否则回退 debug 签名）
./gradlew :manager:assembleRelease
```

构建产物位于 `manager/build/outputs/apk/`（Release 同时拷贝至 `out/apk/`）。

### GitHub Actions 构建

仓库已配置自动化工作流：
- **Substitute CI**（`.github/workflows/manager-ci.yml`）：推送代码后自动构建 Debug APK 并上传为 `substitute-debug-apk` Artifact。
- **Substitute Release**（`.github/workflows/manager-release.yml`）：推送 `v*` 标签或手动触发后构建 Release APK。

---

## 致谢与许可证

- UI 组件风格与基础工程演进自 [Stellar](https://github.com/roro2239/Stellar)（基于 [Shizuku](https://github.com/RikkaApps/Shizuku)）。
- 使用了 [Shizuku API](https://github.com/RikkaApps/Shizuku-API)、[libsu](https://github.com/topjohnwu/libsu) 与 [Capsule](https://github.com/Kyant0/Capsule)。
- 本项目采用 [Mozilla Public License 2.0](LICENSE) 开源许可。
