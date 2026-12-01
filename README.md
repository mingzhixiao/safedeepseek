# SafeDeepSeek (Android)

参考 [ccch1mneyyy/dsh-go](https://github.com/ccch1mneyyy/dsh-go) 设计的极简安全增强版 Android 应用：内置 **PRoot Linux 用户态环境**、**DeepSeek Harness (`dsh`)** 与 **2 小时自毁 2FA 中介隔离网关**。

## 核心架构

```text
┌─────────────────── Android Host App (Kotlin + Compose) ───────────────────┐
│                                                                           │
│  [EncryptedSharedPreferences / Keystore]                                  │
│     ├─ REAL_VPS_SSH  (真实主机:端口，AI 不可见)                             │
│     ├─ REAL_DB       (真实主机:端口，AI 不可见)                             │
│     └─ REAL_REDIS    (真实主机:端口，AI 不可见)                             │
│                                                                           │
│  [Gateway2faService (ForegroundService)]                                  │
│     ├─ 仅监听 127.0.0.1: 2222 (SSH) / 33060 (MySQL) / 63790 (Redis)        │
│     ├─ 生成 6 位动态 DYNAMIC_2FA_TOKEN                                     │
│     ├─ 2 小时 (7200s) 硬性倒计时物理熔断，断开所有 Socket 并擦除 .env.harness │
│     └─ 支持一键 Panic Kill 立即切断所有连接                                │
└───────────────────────────────┬───────────────────────────────────────────┘
                                │ 仅暴露 127.0.0.1 + .env.harness
┌───────────────────────────────▼───────────────────────────────────────────┐
│  [PRoot Alpine Linux 用户态 (filesDir/linux/rootfs)]                       │
│     ├─ /root/workspace/.env.harness (自动加入 .gitignore)                  │
│     ├─ /root/workspace/HARNESS_2FA_RULES.md (Step 3 安全约束规则)          │
│     └─ dsh web --host 127.0.0.1 --port 3080 (内置 WebView 访问)            │
└───────────────────────────────────────────────────────────────────────────┘
```

## 目录结构

- `app/src/main/java/com/safedeepseek/app/gateway/`
  - `GatewayEngine.kt`：纯 JVM 实现的 127.0.0.1 TCP 中介网关，支持 2 小时自毁与物理熔断。
  - `Gateway2faService.kt`：Android 前台服务，持久化运行网关并在通知栏提供 Panic Kill 按钮。
  - `SecureTargetStore.kt`：基于 Android Keystore (`EncryptedSharedPreferences`) 隔离存储真实服务器地址。
  - `EnvHarnessManager.kt`：自动生成/擦除 `.env.harness`、维护 `.gitignore` 并写入 `HARNESS_2FA_RULES.md`。
- `app/src/main/java/com/safedeepseek/app/runtime/`
  - `ProotCommandBuilder.kt`：构造隔离的 PRoot 启动参数（参考 `dsh-go`）。
  - `LinuxBootstrap.kt`：下载并解压 Alpine ARM64 minirootfs，安装 Node.js 与 `@deepseek-ai/harness`。
  - `HarnessRuntimeService.kt`：管理 `dsh web` 前台服务生命周期。
- `app/src/main/java/com/safedeepseek/app/ui/`
  - `GatewayScreen.kt`：2FA 网关控制台、倒计时、Panic Kill 与加密目标配置。
  - `HarnessScreen.kt`：Linux 引导、Harness 启停、WebView 与一键复制 2FA 沙盒系统提示词。
  - `TerminalScreen.kt`：PRoot Linux 交互终端。

## 构建说明

1. 使用 **Android Studio (Ladybug+ / JDK 17)** 打开 `/wzw/safedeepseek`。
2. 将 ARM64 版 `libproot.so` 放入 `app/src/main/jniLibs/arm64-v8a/libproot.so`（可从 Termux PRoot 或 `dsh-go` release 提取）。
3. 运行单元测试与构建 APK：
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
