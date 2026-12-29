# CrossDesk Custom Edition Privacy Notice

Last updated: December 27, 2026

[中文](#中文) | [English](#english)

## 中文

更新日期：2026 年 12 月 27 日

本说明适用于本仓库构建的 CrossDesk 定制版（Windows x64 被控端与 Android arm64 控制端，Fork 自 kunkundi/crossdesk）。

### 一、默认运行模式（仅 IP 直连）

本定制版默认启用 **仅 IP 直连**，不连接 CrossDesk 官方信令、中继、公告或官方版本更新服务器。

在保持默认设置且不主动触发更新检查的情况下：

客户端 **不会** 连接任何外部服务器，**不会** 登记官方设备 ID，也 **不会** 上报任何使用数据、崩溃日志或广告追踪信息。

仅当您在「关于」页面 **手动点击「检查更新」** 时，客户端会通过 HTTPS 访问本仓库的 GitHub Releases 清单（`releases/latest/download/version.json`）及对应安装包地址，请求不携带设备 ID 或个人凭据，且安装包在安装前会经过内置 Ed25519 公钥与 SHA-256 校验。

所有远控视频、音频、键鼠输入、剪贴板文本与文件传输均在您的 Android 控制端与 Windows 被控端之间直接加密传输。

### 二、本机保存的数据

物理熄屏与断开自动锁屏同时开启时，Windows 助手会检查本地会话的锁定状态和最近输入时间，用于恢复显示。这些检查在本机完成，最近输入时间不保存或传输，也不记录按键内容。

**Windows 被控端** 在本地保存配置文件、连接密码配置、可信设备名单与本地运行日志，默认位于 `%APPDATA%\CrossDesk\`、 `%LOCALAPPDATA%\CrossDesk\cache\`，以及无人值守服务目录 `%ProgramData%\CrossDeskUnattended\`。

**Android 控制端** 在本机保存连接偏好、最近连接记录与本机配对身份。设备身份私钥、已保存的访问密码及您主动选择记住的 Windows 锁屏密码均通过 Android Keystore 加密存储于应用私有空间，不上传且不纳入系统备份。删除对应连接记录会同步删除已保存的密码。

您主动使用「填入解锁」时，密码或 PIN 通过已建立的加密远控连接发送给 Windows。支持安全填入的 Windows 助手会在输入前确认登录界面。填入回执只包含请求状态，不包含密码或 PIN。

**指针灵敏度** 作为全局或设备专属偏好保存在 Android 应用私有设置中，在控制端本地换算滑动位移，远控连接中发送换算后的鼠标坐标。

**远程画面预览** 在 Android 端默认关闭。仅在您在「设置 → 隐私与预览」手动开启后，才会于本机私有目录保存最近一次连接画面用于卡片预览；关闭该选项或点击「清除预览图」会立即删除。

**剪贴板与文件** 默认仅在您主动操作时传输；若在会话中开启双向剪贴板自动同步，前台复制的文本会发送给远端，切入后台、画中画或断开会话时自动停止。文件收发均通过 Android 系统文件选择器完成，不申请访问整个存储空间。

### 三、Android 端权限说明

Android 控制端仅接收远端画面与音频，不采集本机屏幕或摄像头。仅在您主动开启麦克风透传时使用麦克风权限；切入后台优先使用系统画中画，不支持画中画时通过前台服务与通知保持连接。

### 四、手动关闭「仅 IP 直连」或开启「检查官方更新」时

本定制版保留了可切换开关。如果您在设置中主动关闭 **仅 IP 直连**（改用 9 位设备 ID / 自建服务器），或主动开启 **检查官方更新**：

客户端将按上游 CrossDesk 的网络逻辑连接对应信令服务器、中继服务器或官方版本检查接口，此时需先完成联网隐私授权，且服务端处理的数据受所连接服务器运营方的隐私规则约束。

您可随时重新开启 **仅 IP 直连** 或关闭 **检查官方更新**，或在「设置 → 隐私与预览 → 隐私与授权」撤回联网授权。

---

## English

Last updated: December 27, 2026

This notice applies to the custom CrossDesk build from this repository (Windows x64 host and Android arm64 controller, forked from kunkundi/crossdesk).

### 1. Default mode (IP-direct-only)

This custom build enables **IP-direct-only** mode by default and does **not** contact CrossDesk official signaling, relay, announcement, or official update servers.

Under default settings without a manual update check:

The clients do **not** contact any external servers, do **not** register official device IDs, and do **not** upload analytics, telemetry, crash reports, or advertising identifiers.

Only when you **manually tap Check for Updates** in the About page does the client fetch this repository's GitHub Releases manifest (`releases/latest/download/version.json`) and signed installer over HTTPS, without sending device IDs or credentials. Downloaded packages are verified with the embedded Ed25519 public key and SHA-256 checksum before overwrite installation.

All remote screen, audio, keyboard/mouse input, clipboard text, and file transfers travel directly and encrypted between your Android controller and Windows host.

### 2. Locally stored data

When physical display privacy and lock on disconnect are both enabled, the Windows helper checks the local session lock state and last input time to restore the displays. These checks run locally. CrossDesk neither stores nor transmits the last input time and does not record keystrokes for this check.

The **Windows host** stores local configuration, password settings, trusted device lists, and operational logs under `%APPDATA%\CrossDesk\`, `%LOCALAPPDATA%\CrossDesk\cache\`, and `%ProgramData%\CrossDeskUnattended\` (for unattended service mode).

The **Android controller** stores preferences, recent connections, and pairing identity locally. Pairing private keys, remembered access passwords, and optionally saved Windows lock-screen passwords are encrypted using Android Keystore in private app storage and excluded from device backups. Deleting a recent connection also removes its saved passwords.

When you use the lock-screen fill action, your password or PIN is sent to Windows through the established encrypted session. A compatible Windows helper verifies the sign-in screen before sending input. The reply contains the request status and never includes the credential.

**Pointer sensitivity** is stored as a global or per-device preference in the Android app’s private settings. Swipe distances are converted locally on the controller, and the resulting mouse coordinates are sent over the remote-control connection.

**Remote previews** on Android are disabled by default. When enabled in Settings -> Privacy and previews, one preview frame per connection is stored locally only and can be cleared at any time.

**Clipboard and files** are transferred on user action by default. Optional two-way clipboard text sync runs only while the session is in the foreground and stops in background, picture-in-picture, or on disconnect. File transfers use the Android system document picker.

### 3. Android permissions

The Android controller receives remote video and audio only and does not capture the device screen or camera. Microphone access is used only when you explicitly enable microphone forwarding. Background sessions prefer system picture-in-picture and fall back to a foreground service with a notification when picture-in-picture is unavailable.

### 4. Optional non-default network modes

This custom build keeps switchable toggles. If you manually turn off **IP-direct-only** (to use 9-digit device IDs or a self-hosted server) or turn on **Check official updates**, the client will contact the configured signaling, relay, or update endpoint after network consent. Data processed by those servers is governed by the corresponding server operator's policies. You may re-enable IP-direct-only, disable official update checks, or withdraw network consent under Settings -> Privacy and previews -> Privacy and Authorization.
