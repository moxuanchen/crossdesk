# CrossDesk 定制版架构地图

本仓库采用 **方向 B（Windows x64 被控端 + Android arm64 控制端独立演进）**：已移除 iOS、HarmonyOS、Linux、macOS、CLI、MCP、Docker 与 `libs/terminal` 等非目标平台目录。同步上游 `upstream/dev` 时优先按需 cherry-pick / 移植补丁，不做全仓硬 merge。

## 顶层分层

```text
crossdesk/
├── libs/
│   ├── wire/          # 双端共享协议与序列化（禁止依赖桌面/OS 头文件）
│   └── controller/    # 控制端通用逻辑（直连、设备信任、文件浏览、Windows 解锁协议）
├── deps/
│   ├── ThirdPartyLicenses.json  # 双端共用的第三方许可清单
│   ├── submodules/minirtc/      # 音视频与信令传输子模块（LGPL-3.0）
│   └── thirdparty/              # 桌面端第三方 Xmake 配方
├── apps/
│   ├── desktop/       # Windows x64 被控端（Slint UI + GuiRuntime + 系统服务 + 隐私熄屏 + 更新器）
│   └── android/       # Android arm64 控制端（Java UI + JNI rtc_bridge.cpp + MiniRTC + 更新器）
├── localization/      # 唯一文案源 catalog.json + generate.py（生成 C++ / NSIS / Android 资源）
├── scripts/           # 基础版本校验（version.py）与移动端光标 SVG→XML 生成器
└── .github/           # 独立双端版本配置 custom-versions.json + 云端构建/签名工作流 + version.json 签验脚本
```

### 硬边界约束
- `apps/desktop/tests/repository_structure_test.cpp` 强制检查：`libs/wire` 不得引用 `apps/desktop`、`platform/common` 或系统原生头文件；`apps/desktop/xmake/targets.lua` 不得把 `platform/` 子目录暴露为 `public = true` 的 include。
- `localization/catalog.json` 是唯一文案编辑入口；生成物（`localization_data.h`、`LocalizationKeys.java`、`values*/strings.xml`、`installer_languages.nsh`、`repair_languages.cmd.in`）随仓库提交，不要手改生成文件。
- `apps/desktop/src/gui/assets/fonts/fa_solid_900.h` 定义了非 `inline` 全局数组（供 `file_browser_window.cpp` 通过 `extern` 链接），**只能在 `gui_application.cpp` 单一编译单元中包含**，严禁放入 `gui_application_internal.h` 等共享头（否则 Windows 链接报错 `LNK2005`）。
- Windows 安装包与服务修复工具仅保留 `en` 和 `zh-Hans`；桌面与 Android 应用界面保留 12 种语言。

## 核心跨端链路

1. **IP 直连 / 设备 ID 双模式**
   - 默认 `ip_direct_only = true`（端口 `52888`），不连接官方信令/中继。
   - Windows：`ConfigCenter` 持久化策略 → `apps/desktop/src/network/lan/` 提供直连监听、鉴权限流与临时密码。
   - Android：`MainActivity` 读取 `ipDirectOnly` / `directPort`，支持首页独立端口框与粘贴 `IP:端口` / `[IPv6]:端口`；底层通过 `libs/controller/src/mobile_direct_connection.cpp` 与 `apps/android/native/rtc_bridge.cpp` 建连。
2. **Windows 无人值守服务、交互桌面与锁屏解锁**
   - `crossdesk_service`（`service_host.cpp`）以 SYSTEM 运行，管理会话状态、安全桌面输入与隐私屏持有。
   - `crossdesk_session_helper`（`session_helper_main.cpp`）在用户/Winlogon 会话采集画面与注入输入；交互桌面阶段通过 `WindowsInteractiveStage` 同步到 Android，防止锁屏/解锁期间状态错位。
   - `crossdesk_unlock`（`credential_provider.cpp`）配合 `mobile_windows_unlock.cpp` 与 Android `MainActivity` 填充状态机完成远程解锁；Windows `keyboard_capturer.cpp` 对空格发送 `VK_SPACE`。
3. **隐私物理熄屏与断开自动锁屏**
   - Windows 默认 `privacy_display_off = true`（`PrivacyScreenMode::display_off`）、`lock_on_disconnect = true`、`keep_awake = off`。
   - 物理熄屏与遮罩由 `apps/desktop/src/platform/windows/privacy/`（`privacy_backend_win.cpp`、`privacy_display_off.cpp`、`band_module/`、`cursor_helper/`）协同控制。
4. **双端独立版本号与手动覆盖更新**
   - 版本与补丁号配置在 `.github/custom-versions.json`；两工作流共享 `crossdesk-custom-release-publish` 并发组串行合并签名 `version.json`。
   - 发布入口固定为 `releases/latest/download/version.json`，双端均只在用户主动检查时下载、验签 Ed25519 + SHA-256 并原地覆盖安装。

## 已知结构债（后续重构目标）
- **仍偏大的核心文件**（已完成 `GuiApplication` 与 `MainActivity` 大幅拆分、清理桌面端死 UI 代码并完成 Android 75 个 Java 文件按功能分包）：
  - `apps/desktop/src/gui/application/gui_application.cpp`（~3.6k 行，已拆出 `gui_application_internal.h`、`gui_application_settings.cpp`、`gui_application_notifications.cpp`、`gui_application_stream.cpp` 并移除死 UI 模块 `gui_application_gallery.cpp`）
  - `apps/desktop/src/gui/ui/main_window.slint`（~4.2k 行）、`stream_window.slint`（~3.1k 行）
  - `apps/desktop/src/platform/windows/service/service_host.cpp`（~3.2k 行）、`session_helper_main.cpp`（~3.0k 行）
  - `apps/android/app/src/main/java/cn/crossdesk/mobile/MainActivity.java`（~2.4k 行）、`session/RemoteVideoView.java`（~1.5k 行）、`session/SessionControls.java`（~1.1k 行）、`session/NativeSession.java`（~1.0k 行）
- **Android 已按功能分包（7 个包，75 个 Java 文件）**：
  - 根包 `cn.crossdesk.mobile`（4：`CrossDeskApplication`、`MainActivity`、`L10n`、`LocalizationKeys`）
  - `ui/`（16：FlClash 视觉组件、主题、页面宿主与弹窗）
  - `session/`（18：JNI `NativeSession`、前台服务、音视频、画面与视口、悬浮菜单、剪贴板、Windows 解锁）
  - `files/`（5：远端文件浏览与传输）
  - `input/`（16：触控/虚拟鼠标、软硬键盘、快捷键与双指手势）
  - `settings/`（12：直连配置、最近连接、凭据存储、设置/关于页与隐私政策）
  - `update/`（4：Ed25519 更新检查、覆盖安装与 `UpdateFileProvider`）
- **跨边界引用**（`secure_text_input.h` 已下沉至 `libs/wire/include/`）：
  - `apps/android/native/xmake.lua` 仍直接编译 `apps/desktop/src/gui/runtime/cursor_image_decode.cpp`（依赖 `thumbnail/stb_image.h`）。
- **遗留命名文件**（仍被引用，勿盲删）：
  - `apps/desktop/src/version_checker/linux_update_download.{h,cpp}`（被 `version_checker.cpp` 和 `version_checker_test` 引用）
  - `apps/desktop/src/gui/ui/linux_titlebar.slint`（被 `crossdesk_ui.slint`、`main_window.slint`、`stream_window.slint` 引用）
  - `apps/desktop/src/gui/ui/device_strings.slint`（`GalleryStrings` 全局文案表仍被主窗口与弹窗引用）
  - `apps/desktop/src/gui/features/gallery/` 仅保留被运行时/设置复用的工具头（`gallery_window_state.h`、`gallery_workspace.h`、`gallery_storage.{h,cpp}`、`gallery_stream_settings.h`、`preview_bandwidth.h`、`preview_resolution.h`）
