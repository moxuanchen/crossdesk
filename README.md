<p align="center">
  <img src="docs/images/crossdesk-banner.svg" alt="CrossDesk" width="420">
</p>

# CrossDesk 定制版（Windows 被控 + Android 主控）

本仓库基于开源远程桌面项目 [kunkundi/crossdesk](https://github.com/kunkundi/crossdesk) 定制，专注于 **Windows x64 被控端 + Android arm64 控制端** 的私有化 IP 直连远控场景。核心能力尽可能提供开关控制，不需要的上游界面板块、死代码与多余工作流已做精简清理。

---

## 核心定制特性

| 能力 | 定制版默认行为 | 可配置性 |
| --- | --- | --- |
| **连接方式与端口** | 默认开启 **仅 IP 直连**（`ip_direct_only = true`），初始默认端口 `52888`（不写死），不连接官方信令与中继服务器 | Windows 设置与 Android「设置 → 连接模式」均可切换模式与自定义默认直连端口；Android 首页自带独立端口框，也支持 `IP:端口` |
| **被控端隐私熄屏** | 连接时默认使用 **物理熄屏**（`display_off`）。SYSTEM 助手在锁屏接入和远程解锁时保持物理屏隔离，断开自动锁屏后继续保持，直到检测到本地输入或会话解锁 | Windows 设置与 Android 会话悬浮菜单均可随时开关/切换 |
| **断开自动锁屏** | 控制端断开会话后，Windows 被控端自动锁屏（`lock_on_disconnect = true`） | Windows 设置中可开关 |
| **Android 连接与解锁** | 同一界面显示连接、隐私屏准备和首帧进度。等待过久可重试画面。新版 Windows 在确认登录界面后接收锁屏密码或 PIN | 旧版 Windows 仍可使用远程键盘 |
| **锁屏密码支持空格** | Windows 输入注入对空格发送标准 `VK_SPACE`；Android 密码框关闭输入法联想并提供「显示密码」切换 | 开箱即用，支持含前导/中间/尾随空格的 Windows 登录密码 |
| **Android 鼠标指针模式** | 统一固定为 **鼠标指针**（相对触控板）模式，手指与平板手写笔均只滑动移动光标，保留单击左击、长按拖拽、双指轻点右击、双指滑动滚轮、三指平移及屏幕虚拟鼠标 | 「指针灵敏度」支持 0.25×～3.00× 调节（默认 1.00×、步长 0.05×），全局与设备专属设置均可保存，会话内即时调整；支持「虚拟鼠标」显隐与「翻转滚轮方向」，已移除绝对位置、固定指针、原生触控与游戏模式入口 |
| **Android 屏幕旋转** | 取消「自动旋转屏幕」开关，全应用默认跟随系统自动旋转设置，远控悬浮菜单提供手动 **旋转屏幕** 按钮 | 手动切横/竖屏后，若系统自动旋转已开启，物理转向对齐时会自动恢复跟随系统旋转 |
| **去官方化与界面精简** | 关闭首次启动欢迎/赞助弹窗、官方公告、反馈、赞助商广告与上游源码/协议外链；Windows 主界面仅保留本机被控视图，Windows 端及安装包语言仅保留 **简体中文** 与 **English**（支持跟随系统） | 精简代码保持模块化，如需对比上游改动可查阅 Git 历史 |
| **FlClash 风格与液态玻璃** | 双端深度对齐 FlClash 四层无边框表面、超椭圆圆角、语义着色图标徽章（默认直接启用，无额外开关）、`52×32` 弹性开关、`44dp` 分段控件、`34dp` 弹窗与 `38dp` 底部抽屉；Android 悬浮栏采用 1/4 分辨率降采样液态玻璃，Windows 端支持自适应缩放窗口与右侧本机防护快捷开关 | 支持浅色 / 深色 / 跟随系统，Android「设置 → 外观 → 液态玻璃效果」可开关 |
| **双端流畅性优化** | Windows 采用持久 4KB 独立输入管道、无锁游标合成与零拷贝 DXGI 采集、空闲 UI 降频与渲染探测缓存；Android 优化 JNI 线程附着与同步 Surface 解绑、触摸采样合并、连续双指精确滚轮、低延迟音频与预览 LRU 缓存 | 默认自动生效，兼顾低延迟操控与低功耗空闲 |
| **双端独立版本与手动更新** | Windows 与 Android 版本号及补丁号完全独立（默认配置在 `.github/custom-versions.json`），分别发布 `windows-v<base>-<patch>` 与 `android-v<base>-<patch>` GitHub Release；双端均为**用户主动检查、手动应用内下载、Ed25519 + SHA-256 校验后原地覆盖安装** | 无后台自动轮询、无静默自动下载，临时包自动清理，单端发版互不影响另一端版本号 |
| **专属拆分签名 CI** | 拆分为 **Windows x64** 与 **Android arm64** 两个独立工作流，按需单独构建或并行触发；发布时自动合并并保留另一端的 Ed25519 签名 `version.json` | 手动触发，支持各自独立的基线版本、`patch`、`use_cuda`（仅 Windows）、`publish_release`、`release_notes` |

---

## 快速开始

### 1. 获取安装包与更新

首次安装可直接前往本仓库 [GitHub Releases](https://github.com/moxuanchen/crossdesk/releases/latest) 下载，或分别通过两个独立的 GitHub Actions 工作流按需触发构建与发布：

- Windows x64 被控端：**[Build Custom Windows (x64)](.github/workflows/build-custom-windows.yml)**
- Android arm64 控制端：**[Build Custom Android (arm64)](.github/workflows/build-custom-android.yml)**

1. 在仓库 **Actions** 中选择对应平台工作流，点击 **Run workflow** 并按需填写参数（留空则自动读取 `.github/custom-versions.json` 中对应平台的独立配置）：
   - `windows_version` / `android_version`：可选，分别覆盖 Windows 或 Android 的基线版本号（如 `1.7.12`）。
   - `patch`：对应平台的独立补丁号（`0–99`）；Windows 与 Android 可各自独立递增并发布各自的 Release 标签（`windows-v1.7.11-3`、`android-v1.7.11-4`…），Android 端同时自动推导单调递增的 `versionCode`。任一端发布时会自动合并保留另一端在 `version.json` 中的版本与签名下载项。
   - `use_cuda`（仅 Windows）：Windows 构建是否启用 CUDA 硬件编解码（默认 `true`）。
   - `publish_release`：是否自动发布到 GitHub Releases 并合并生成 Ed25519 签名的 `version.json`（默认 `true`）。
   - `release_notes`：可选，填写本次更新日志。
2. 首次安装后，后续升级无需手动找包：在 Windows 端或 Android 端的 **设置 → 关于** 页面点击 **检查更新** → 手动确认下载 → 应用内校验签名与 SHA-256 后直接原地覆盖安装（不留多余安装包）。

> 签名密钥配置与本地编译方式详见 [构建与签名指南](docs/BUILD.md)。

### 2. 部署 Windows x64 被控端

1. 运行下载的 Windows x64 安装包完成安装（建议保留系统服务/无人值守模式，以便在 **Windows 锁屏状态** 下直接连接并输入密码解锁）。
2. 启动 CrossDesk，主界面默认即为 **本机桌面（IP 直连模式）**：
   - 查看显示的本机 `IP:端口`（默认端口 `52888`）和 **6 位 IP 直连密码**（可自定义固定密码）。
   - 确认 Windows 防火墙放行 `52888` 端口的 **TCP 与 UDP** 入站流量。
3. 隐私熄屏（默认物理熄屏）与断开自动锁屏已默认开启，如需微调可在左侧边栏 **设置** 中修改。

### 3. 使用 Android arm64 控制端连接

1. 在 Android 8.0（API 26）及以上的 `arm64-v8a` 设备安装签名 APK。
2. 打开应用（仅 IP 直连模式下**不会弹出**官方联网授权弹窗，也不连接官方服务器）。
3. 确保手机与电脑网络互通（同一局域网、Tailscale / WireGuard / ZeroTier 等私网 VPN，或公网 IPv6/端口转发）。
4. 在首页输入框填写电脑的 **IP 地址或域名**，并在右侧端口框填写监听端口（留空则使用可自定义的默认直连端口，初始为 `52888`；也可直接粘贴 `100.64.0.10:52889` 或 `[2001:db8::20]:52889`），点击 **连接** 并输入被控端的 IP 直连密码。
5. 若电脑处于锁屏状态，在解锁弹窗中输入 Windows 账号密码（支持空格，可点右侧眼睛图标核对，并可选「下次直接登录」加密保存在本机 Android Keystore 中）。

---

## 文档导航

| 文档 | 内容说明 |
| --- | --- |
| [文档总览](docs/README.md) | 全部文档索引与场景入口 |
| [使用指南](docs/USER_GUIDE.md) | Windows 被控端与 Android 控制端完整操作说明、熄屏/锁屏/解锁与开关配置 |
| [连接、安全与数据迁移](docs/CONNECTIONS.md) | IP 直连、私网组网、端口与防火墙、加密指纹、可信设备配对与配置备份 |
| [构建与签名指南](docs/BUILD.md) | GitHub Actions 定制签名构建流、Secrets 生成与配置、覆盖升级与本地构建说明 |
| [常见问题 (FAQ)](docs/FAQ.md) | 锁屏解锁、空格密码、物理熄屏、自签证书提示、防火墙与覆盖安装排查 |
| [隐私说明](PRIVACY.md) | 本地数据存储、仅 IP 直连网络行为及可选开启联网模式时的隐私说明 |

---

## 定制改动文件一览

核心定制改动集中在以下文件：

- **Windows 被控端配置与行为**
  - `apps/desktop/src/config_center/config_center.h` / `config_center.cpp`：默认 `ip_direct_only=true`、`connection_mode=ip`、`enable_privacy_screen=true`、`lock_on_disconnect=true`、`auto_download_updates=false`。
  - `apps/desktop/src/privacy/privacy_screen_mode.h`：默认隐私屏模式改为 `PrivacyScreenMode::display_off`（物理熄屏）。
  - `apps/desktop/src/platform/windows/input/windows_text_input.h`：空格字符发送标准 `VK_SPACE`，修复锁屏/安全桌面空格输入。
  - `apps/desktop/resources/windows/crossdesk.manifest`、`apps/desktop/tests/windows_manifest_resource_test.cpp`、`apps/desktop/src/app/main.cpp`、`apps/desktop/src/platform/windows/service/autostart_control.cpp` / `autostart_state.cpp`、`apps/desktop/src/gui/runtime/gui_runtime.cpp`、`apps/desktop/scripts/windows/trust_custom_cert.ps1`：Windows 安装版改为普通用户权限（`asInvoker`）无护盾启动，日常高权限操作（管理员窗口输入、锁屏/UAC、物理熄屏虚拟显示器）由 `CrossDeskService` 透明接管，开关开机自启/服务修复/覆盖更新按需提权，并提供一键信任本机自签证书脚本。
- **Windows 端界面裁剪与去官方化**
  - `apps/desktop/src/gui/application/gui_application.cpp`：关闭首次启动欢迎弹窗，禁用官网与赞助回调，保留严格手动检查更新，并通过 `ui_localization.h` 映射精简后的语言下拉索引。
  - `apps/desktop/src/gui/assets/localization/localization.h` / `system_language.h`、`apps/desktop/src/config_center/config_center.cpp`、`apps/desktop/src/gui/ui/ui_localization.h`、`apps/desktop/scripts/windows/installer_languages.nsh` / `nsis_script.nsi` / `Repair-CrossDesk-Service.cmd.in` / `repair_languages.cmd.in`：Windows 桌面端、安装向导与服务修复脚本仅保留简体中文与 English（含跟随系统在两者间自动切换）。
  - `apps/desktop/src/gui/ui/main_window.slint` / `about_panel.slint`：移除远程桌面主控卡片（本机卡片全宽显示）、最近连接面板、DeskHub、公告、反馈与赞助商区块，保留「关于」与手动更新能力。
- **Android 控制端定制**
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/MainActivity.java`：新增「仅 IP 直连」（默认开）与自定义默认直连端口（默认 `52888`）；移除官方公告与旧式远端版本弹窗；仅 IP 模式放行本地功能免官方授权；密码框禁用联想并添加明文切换按钮。
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/RemoteVideoView.java`、`MainActivity.java`、`SessionControls.java`：统一手指与平板手写笔为相对「鼠标指针」（触控板）模式，保留虚拟鼠标与翻转滚轮方向，移除绝对位置、固定指针、原生触控与游戏模式入口并在设置页只读展示「鼠标指针」状态。
  - `PointerSensitivity.java`、`PointerSensitivityControl.java` 与上述输入链路：按滑动距离比例调节指针灵敏度，设置页和会话共用滑杆，支持全局/设备专属保存及恢复默认。
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/RemotePreviewStore.java`：仅 IP 直连模式下允许正常启用本地画面预览。
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/AboutPages.java`：移除上游开源许可/组件/源码跳转子页面，聚焦本仓库手动更新与诊断复制。
  - `apps/android/test/android/java/cn/crossdesk/mobile/ControllerTest.java`：补充含空格锁屏密码校验单元测试。
- **双端 FlClash (`prism_ui`) 风格 UI/UX 与动效改造**
  - Windows 端：`apps/desktop/src/gui/ui/ui_theme.slint`、`ui_radius.slint`、`ui_surface.slint`、`rounded_line_edit.slint`、`common.slint`、`workbench_controls.slint`、`settings_controls.slint`、`about_panel.slint`、`main_window.slint` 及辅助控件/弹窗 Slint 文件、`apps/desktop/src/platform/windows/gui/stream_titlebar.cpp`、`win_tray.cpp`：实现四层无边框表面、深色抬升弹窗层级、语义着色 `GlyphBadge` 徽章、自适应缩放窗口与可折叠左侧边栏（本机桌面 / 设置）、Hero 地址与本机防护交互卡片、Win11 DWM 标题栏同色与深色托盘菜单适配。
  - Android 端：`apps/android/app/src/main/java/cn/crossdesk/mobile/SuperellipseDrawable.java`、`FlPressEffect.java`、`FlSwitch.java`、`FlSpinnerView.java`、`FlNavigationDock.java`、`FlDialog.java`、`FlSnapSheet.java`、`FlToastHost.java`、`FlTopBar.java`、`FlLiquidGlass.java` 及 `MobileUi.java`、`SettingsUi.java`、`MainActivity.java`、`SessionControls.java`、`RemoteFileList.java`、`SessionFileList.java`、`RemoteKeyboard.java`、`RemoteShortcutPanel.java`、`PrivacyConsentDialog.java`、`PointerSensitivityControl.java` 等：零外部依赖实现超椭圆表面、语义着色图标徽章、降采样实时液态玻璃悬浮导航栏、可拖拽滑动开关、居中缩放弹窗、支持顶部下拉关闭与橡皮筋阻尼的底部抽屉，并将键盘、快捷键、文件传输与隐私政策页统一迁移至 FlClash 视觉语言。
- **双端流畅性与低延迟优化**
  - Windows 端：`session_helper_shared.h`、`session_helper_main.cpp`、`service_host.h/.cpp`、`named_pipe_deadline.h`、`windows_input_injector.cpp`、`remote_input_dispatcher.cpp`、`mouse_controller.cpp`、`captured_nv12_frame.h/.cpp`、`cursor_frame_compositor.h`、`screen_capturer_dxgi.h/.cpp`、`speaker_capture_controller.cpp`、`gui_application.cpp`、`windows_service_runtime.cpp`、`slint_backend.cpp`：引入独立持久 4KB 输入管道与结构化应答消除 JSON 三重解析、合并连续相对鼠标位移、零拷贝 DXGI 采集与游标直绘、空闲 UI/广播降频以及渲染后端探测缓存。
  - Android 端：`apps/android/native/rtc_bridge.cpp`、`latest_frame_worker.h`、`NativeSession.java`、`RemoteVideoView.java`、`TwoFingerScroll.java`、`RemoteMouseInput.java`、`VirtualMouseBar.java`、`AudioPlayer.java`、`SecretStore.java`、`RemotePreviewStore.java`、`RemoteNetworkStatistics.java`、`RemoteOrientation.java`、`RemoteKeyboardInput.java`、`libs/controller/src/mobile_direct_connection.cpp`：修复 JNI 线程重复附着、同步解绑 Surface、合并触摸采样、支持 1/120 精细双指滚轮、低延迟音频与预览 LRU 缓存（含按帧 ID 计数的精确帧率统计）。
- **独立版本号与自定义更新机制（GitHub Releases + Ed25519 + 原地覆盖）**
  - `apps/desktop/src/version_checker/version_checker.h` / `version_checker.cpp`、`update_checker.h` / `update_checker.cpp`、`network/https_proxy.h` / `https_proxy.cpp`：更新清单指向本仓库 `releases/latest/download/version.json`，改为严格手动检查（不自动后台轮询），通过 libcurl 支持 HTTPS-only 跨域名重定向。
  - `apps/desktop/src/updater/update_core.h` / `update_core.cpp`、`package_download.cpp`：校验下载 URL 归属本仓库 GitHub Releases 并支持 HTTPS 302 分片下载，使用内置 Ed25519 公钥验签与 SHA-256 校验后原地静默覆盖安装并清理临时目录。
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/RemoteVersionCheck.java`、`AppUpdateChecker.java`、`AppUpdateInstaller.java`、`UpdateFileProvider.java`、`AndroidManifest.xml`、`apps/android/native/rtc_bridge.cpp`、`apps/android/scripts/release_version.py`：实现严格手动检查、OpenSSL 3 Ed25519 验签、应用内直接下载 APK 至私有缓存并校验 SHA-256、通过零依赖只读 `UpdateFileProvider` 调起系统安装器完成覆盖安装，启动自动清理旧缓存包；自动推导单调递增 `versionCode`。
- **CI / 工作流**
  - `.github/workflows/build-custom-windows.yml`、`.github/workflows/build-custom-android.yml`、`.github/workflows/build-android.yml`、`sign-android.yml`、`.github/scripts/update_version_manifest.py`：拆分为 Windows x64 与 Android arm64 两个独立工作流，分别注入 `CROSSDESK_UPDATE_PUBLIC_KEY` 编译签名并按需单独发布，自动合并保留另一端在 Ed25519 签名 `version.json` 中的信息，并移除不使用的上游跨平台与自动触发工作流。

---

## 致谢与开源协议

- 本项目 Fork 自 **[kunkundi/crossdesk](https://github.com/kunkundi/crossdesk)**，感谢原作者与社区贡献者的出色工作。
- CrossDesk 主体代码遵循 **GNU General Public License v3.0 (GPL-3.0-only)**，详见 [LICENSE](LICENSE)。
- 底层传输组件 MiniRTC 遵循 **GNU Lesser General Public License v3.0 (LGPL-3.0-only)**，其余第三方组件遵循各自开源协议。
- 本定制版未对许可证作任何限制性修改，继续以 GPL-3.0 协议开放源码，并保留上游版权与开源声明。
