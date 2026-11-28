# Substitute

Substitute 是一款基于 Jetpack Compose + Material Design 3 构建的 Android 通行密钥提供者与密码管理器切换工具，支持 **Shizuku** 和 **Root** 双通道授权。

## 核心功能

- **通行密钥提供者**：读取并切换系统当前通行密钥提供者（`credential_service_primary` / `credential_service`）。
- **密码管理器**：读取并切换系统当前自动填充/密码管理器（`autofill_service`）。
- **统一为一个应用**：一键将通行密钥和密码填写都指向同一个应用。
- **全部清除**：一键将通行密钥提供者和密码管理器都设为无。
- **打开系统设置**：快速跳转到系统「密码、通行密钥和自动填充」设置页。
- **主题与授权设置**：支持浅色/深色/跟随系统、Material You 动态取色，以及自动 / Shizuku / Root 授权模式切换。

## 构建命令

```bash
./gradlew :manager:assembleDebug
./gradlew :manager:assembleRelease
```
