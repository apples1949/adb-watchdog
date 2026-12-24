# ADB 看门狗（Android）

[English](README.md) | 简体中文

本设备端看门狗用于保住**无线调试**（wireless ADB）：默认跟随系统事件
（网络变化、`adb_wifi_enabled` 被改写）即时触发恢复，并以 30 秒轮询兜底；
优先通过**安全设置直写**把 `Settings.Global.adb_wifi_enabled` 翻回 1，
写入不被系统接受时回退到**无障碍服务**驱动设置界面去点开关。

## AI 改动说明（必读）

- 本仓库相对上游 [sumerchoudhary78/adb-watchdog](https://github.com/sumerchoudhary78/adb-watchdog)
  的**全部改动，均由 AI 编码助手按仓库所有者提出的具体需求完成**。
- **AI 仅实现人工明确提出的需求**：不自行扩展功能、不做需求之外的重构、
  不擅自更改包名与既有接口；每一轮改动都先给出文件清单与说明，经人工确认后再提交。
- APK 由 GitHub Actions 自动构建发布；代码**未经第三方安全审计**，按"尽力而为"提供，
  涉及系统设置与 ADB 权限，请自行评估风险。

### 版本历史（本 fork）

| 版本 | 主要改动 |
|---|---|
| v0.2.0 | 无 Wi-Fi 暂停、界面中英文切换、CI 自动发行 |
| v0.2.1 | 修复启动崩溃（补 `ACCESS_NETWORK_STATE`） |
| v0.2.2 | adb 授权命令可点击复制 |
| v0.2.3 | 状态面板显示无线调试 `IP:端口`（mDNS 自发现） |
| v0.2.4 | 修复启动崩溃（补 `INTERNET`，NSD 所需） |
| v0.2.5 | 通知渠道升级 + 运行时申请通知权限；复活链；服务心跳；覆盖安装后自动重启 |
| v0.2.6 | 打开界面即自愈；通知渠道级别重申；轮询改 30 秒、复活改 10 分钟；新增「上次自动复活」 |
| v0.2.7 / v0.2.8 | 固定签名（keystore 提交进仓库；已被取代——该密钥已公开） |
| v0.2.9 | 事件驱动恢复（网络回调 + 设置观察者），Wi-Fi 恢复后秒级触发 |
| v0.3.0 ~ v0.3.3 | 无障碍入口改为按需显示；新增「打开无线调试设置」按钮；标题栏显示版本号 |
| v0.3.4 | 更换已泄露的调试密钥：私有发行签名 + 证书指纹核验（与上游 PR #8 同一改动） |
| v0.4.0 | 适配 Android 17（adb Wi-Fi 2.0）：以 mDNS 端口核验替代“只看 flag”；半启动状态（flag=1 但无端口）自动 0→1 复位自愈；触发放缓并在失败后 60 秒退避；计数只在核验通过后 +1 |

## 愿景

让在自己手机上开发和调试的人能稳定地用上无线调试。ADB 看门狗把恢复逻辑留在设备上、
把正在做什么展示出来，由机主决定何时运行；项目专注“让无线 ADB 可用”，权限清晰、源码可查。

## 隐私：什么只留在你的手机上

**本应用不会把你的个人数据上传给我们。** 没有账号系统、统计、广告 SDK、遥测或云端后端。

- **本地处理**：检查与恢复 ADB 开关都在手机上完成；不申请通讯录、相册、相机、麦克风、定位权限。
- **本地存储**：偏好设置只存开关状态、语言、轮询间隔、恢复/失败计数、心跳/复活时间戳；诊断写进本机日志，不上传。
- **本地网络发现**：通过 Android 的 mDNS 发现当前 Wi-Fi 上的无线调试服务端口（用于显示地址及核验恢复是否真的起了 TLS 端口），只接受/显示本机地址；应用内没有任何开发者服务器上传端点。
- **剪贴板**：点击授权命令只会把该命令写进剪贴板，不读取剪贴板原有内容。

以上描述对应本仓库当前代码，可查阅
[EndpointProbe.kt](app/src/main/kotlin/com/luffy/adbwatchdog/EndpointProbe.kt)、
[WatchdogService.kt](app/src/main/kotlin/com/luffy/adbwatchdog/WatchdogService.kt) 与
[AndroidManifest.xml](app/src/main/AndroidManifest.xml)。

## 启用后它做什么

1. 打开看门狗 → 运行带常驻通知的前台服务。
2. 监听 Wi-Fi 连接与无线调试开关，30 秒轮询兜底；没连 Wi-Fi 时暂停恢复。
3. 无线调试被关掉时，用你授予的权限写回开关——并核验 mDNS 上真的重新广播了无线调试端口（Android 17 只有系统真正启动服务才会分配端口）；失败则走可选的无障碍界面兜底。
4. 服务被系统杀掉时由精确闹钟拉起；开机或应用更新后自动重启；从最近任务划掉也会安排复活。要停止请关闭看门狗开关。

### 为什么需要这些权限

| 权限 / 能力 | 用途 |
|---|---|
| `WRITE_SECURE_SETTINGS` | 恢复 `adb_wifi_enabled`；需通过 ADB 显式授予，是高权限系统设置权限 |
| 可选的无障碍服务 | 读取当前窗口控件并执行点击/滑动，在设置里找到并打开无线调试 |
| `INTERNET` 与 `ACCESS_NETWORK_STATE` | 本地 mDNS 发现与 Wi-Fi 连接判断 |
| 前台服务与通知 | 保持看门狗运行并显示状态 |
| 开机接收器与闹钟 | 开机、更新或服务被杀后重启 |
| WakeLock 与电池优化豁免 | 息屏时仍能恢复，减少后台被终止 |

**无障碍权限范围较大**：可查看当前窗口并执行手势。恢复时只在内存里临时读取界面文字，不保存不上传；
可唤醒屏幕、划开无密码锁屏、导航设置页、确认无线调试提示；无法解锁 PIN/图案/密码。详见
[WatchdogAccessibilityService.kt](app/src/main/kotlin/com/luffy/adbwatchdog/WatchdogAccessibilityService.kt)。

### 你的控制权

关闭**看门狗开关**即停止服务并取消复活闹钟（不会关闭无线调试本身，如需断开 ADB 请另行在系统设置里关闭）。
看门狗开启期间，你手动关掉无线调试也会被它恢复。配对哪些电脑由你在系统无线调试里决定；本应用不配对电脑、也不给维护者提供远程访问。
可以随时在系统设置里关闭无障碍服务，或用下面的命令撤销安全设置权限：

```sh
adb shell pm revoke com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
```

## 为什么有两条恢复路径

主路径直接写 `Settings.Global.adb_wifi_enabled = 1`。它需要 `WRITE_SECURE_SETTINGS`
权限，普通应用无法通过运行时弹窗申请，只能用 ADB 授予一次：

```sh
adb shell pm grant com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
```

该授权重启不失效。授完之后恢复就是瞬时、无感的。

某些 ColorOS 版本会接受写入但 `AdbService` 无视它（没有任何可观察效果）。
无障碍服务就是这种场景的兜底：通过 intent 打开**开发者选项**，找到
"无线调试"一行并点击开关。较慢（约 3–5 秒）、无需授权，但对设置界面
的改版比较脆弱。

## 当前功能

- **事件驱动恢复** + mDNS 端口核验：Wi-Fi 恢复后秒级触发；30 秒轮询兜底；半启动状态自动 0→1 复位自愈
- **无 Wi-Fi 自动暂停**
- **前台服务 + 常驻通知**（渠道为「默认」级别，可在「通知设置」里调整）
- **复活链**：10 分钟精确闹钟；开机、覆盖安装后自动重启
- **状态面板**：无线调试 / 权限 / 无障碍 / Wi-Fi / 无线调试地址 / 通知权限 / 服务心跳 / 上次自动复活 / 恢复与失败计数
- **双语文案**（中文 / English），持久保存
- **授权辅助**：未授权时显示 adb 命令（点击复制）与无障碍入口
- **私有发行签名**：密钥保存在 GitHub Actions Secrets，CI 核验证书指纹并拒绝 debuggable 包

## 下载安装

到 [Releases 最新发行版](../../releases/latest) 下载 `adb-watchdog-latest.apk` 安装。

- 发行证书 SHA-256：`907a1ba795962796d3fe4f68a3590381700fd77a71523e4c8b58bab9ba44c854`。
  已是此密钥签名的版本可直接覆盖安装（数据与授权保留）。
- **从任何旧密钥（包括已公开的固定调试密钥）迁移**：先卸载旧版（清除应用数据），
  安装新版，再重新执行一次授权（见下）。

## 一次性设置

1. 安装 APK，打开 app，打开「看门狗开关」，允许通知
2. 电脑上执行一次授权（USB ADB 或任意可用 ADB 会话）：

   ```sh
   adb shell pm grant com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
   ```

3. 点「关闭电池优化」→ 选择"不允许优化"
4. 点「立即测试恢复」，状态面板应显示 `无线调试 : 开`，恢复计数 +1

> 没有 adb 条件时：不授权也可用，但恢复依赖无障碍——打开 app 点
> 「打开无障碍设置」启用 **ADB Watchdog (UI fallback)** 即可（恢复会慢几秒）。

## 国产 ROM 保活清单

**MagicOS（荣耀，实测 ELP-AN00 / Android 16–17）**

- 设置 → 应用 → 应用启动管理 → ADB 看门狗 → 手动管理：自启动 / 关联启动 / 后台活动 全开
- 设置 → 通知和状态栏 → ADB 看门狗 → 允许通知，并将「看门狗状态」渠道设为「默认」及以上
- 多任务界面下拉卡片加锁（防一键清理）
- 可选：开发者选项 → 快捷设置开发者图块 → 打开「无线调试」，下拉栏一键开关

**ColorOS（OPPO/一加/realme）**

- 设置 → 电池 → ADB Watchdog → 允许后台活动 / 自启动
- 手机管家 → 隐私权限 → 启动管理 → 允许

> 已实测（MagicOS）：安全设置直写路径有效；通知常驻；切 Wi-Fi 后 1~3 秒恢复。

## 它不做的事

- 不负责重新配对 ADB 主机；端口每次会话随机，电脑端可用 `adb mdns services` 发现
- 不能解锁 PIN/图案/密码锁屏
- 恢复出厂设置后授权失效，需重新授予 `WRITE_SECURE_SETTINGS`
- **手机重启后需手动开一次无线调试**（系统安全设计，无 root 无解），之后由看门狗接管
- 无法直达 MagicOS 的「无线调试」子页（系统没有对外暴露该页面，只能打开开发者选项）
- Android 17 上系统可能要求在「无线调试」页确认“允许在此网络上调试”；看门狗只能停手并提示，无法代替你点系统弹窗

## 构建

需要 JDK 17 与 Android SDK 34。本地 debug 构建使用 Android 自动生成的调试密钥：

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 发行签名与迁移

发行 APK 使用私有密钥，经 GitHub Actions Secrets 提供：`ANDROID_KEYSTORE_BASE64`、
`ANDROID_STORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。CI 只在临时目录还原密钥，
核对 `.github/android-signing-certificate.sha256` 中的证书指纹、拒绝 debuggable 包，并清理临时密钥。
**禁止提交密钥或其 Base64 编码。**

此前的调试私钥已公开，不能再使用；修改密码或删除仓库文件无法撤销泄露。
已安装旧签名 APK 的用户需要先卸载旧版（会清除应用数据），安装新版后重新授予 `WRITE_SECURE_SETTINGS`。

## 目录结构

```
app/src/main/
├── AndroidManifest.xml
├── kotlin/com/luffy/adbwatchdog/
│   ├── AdbWifiController.kt      # 读写安全设置 + 恢复流程
│   ├── EndpointProbe.kt          # mDNS 核验：无线调试 TLS 端口是否真的在广播
│   ├── WatchdogService.kt        # 前台服务：事件驱动恢复 + 轮询兜底 + 心跳
│   ├── ReviveReceiver.kt         # 10 分钟精确闹钟复活链
│   ├── WatchdogAccessibilityService.kt  # 界面兜底恢复（可选）
│   ├── BootReceiver.kt           # 开机 / 覆盖安装后重启
│   └── MainActivity.kt           # 状态面板 + 开关 + 语言切换 + 授权提示
└── res/
    ├── layout/activity_main.xml
    ├── values/{strings,themes}.xml        # 英文
    ├── values-zh/strings.xml              # 中文
    └── xml/accessibility_service_config.xml
```
