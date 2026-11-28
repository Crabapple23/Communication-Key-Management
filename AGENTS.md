# AGENTS.md

## 项目概述

Substitute 是一款基于 Jetpack Compose + Material Design 3 构建的 Android 通行密钥提供者与密码管理器切换工具，通过 **Shizuku**（`UserService` + AIDL）和 **Root**（`libsu`）双通道读写系统 `Settings.Secure`（`credential_service_primary`、`credential_service`、`autofill_service`）。

## 构建命令

```bash
./gradlew :manager:assembleDebug
./gradlew :manager:assembleRelease
```

## 模块结构

- `manager/`：`applicationId: com.substitute.manager`
  - `privilege/`：Shizuku `CommandUserService`（AIDL）与 Root `Shell` 双通道提权执行层
  - `credential/`：通行密钥与密码管理器服务扫描、读写、统一与清除逻辑
  - `ui/features/switcher/`：通行密钥与密码管理器切换主页面
  - `ui/features/settings/`：主题设置、动态取色与授权方式设置页
