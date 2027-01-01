# CrossDesk 模块与文件定位表

按“我要改什么 → 先打开哪些文件”快速定位，避免盲搜巨型生成文件（`localization/catalog.json`、`apps/desktop/src/gui/assets/fonts/fa_solid_900.h`、`apps/desktop/src/thumbnail/stb_image*.h`、`apps/desktop/src/config_center/SimpleIni.h`）。

## 任务路由表

| 修改目标 | 首选文件 |
| --- | --- |
| Windows 主界面 / 弹窗 / 主题 | `apps/desktop/src/gui/ui/main_window.slint`、`crossdesk_ui.slint`、`ui_theme.slint`、`ui_surface.slint`、`ui_radius.slint` |
| Windows 远控流窗口 | `apps/desktop/src/gui/ui/stream_window.slint`、`remote_cursor.slint`、`apps/desktop/src/gui/rendering/slint_video_presenter.cpp` |
| Windows 定制默认配置（IP 直连、熄屏、自动锁屏、保持唤醒） | `apps/desktop/src/config_center/config_center.h`、`config_center.cpp`、`keep_awake_mode.h`、`apps/desktop/src/gui/application/gui_application_settings.cpp` |
| Windows DeskHub / Gallery / 分组管理 | `apps/desktop/src/gui/application/gui_application_gallery.cpp`、`apps/desktop/src/gui/features/gallery/` |
| Windows 直连网络 / 密码 / 限流 | `apps/desktop/src/network/lan/lan_transport.cpp`、`lan_session_manager.cpp`、`lan_auth_limiter.cpp`、`lan_password.cpp`、`temporary_password.h` |
| Windows 系统服务 / 无人值守 / 交互桌面 | `apps/desktop/src/platform/windows/service/service_host.cpp`、`session_helper_main.cpp`、`unattended_config.cpp`、`unattended_security.cpp`、`local_host_channel.cpp`、`interactive_state.h` |
| Windows 锁屏解锁与空格键输入 | `apps/desktop/src/platform/windows/unlock/credential_provider.cpp`、`windows_unlock.cpp`、`apps/desktop/src/platform/windows/input/keyboard/keyboard_capturer.cpp`（搜索 `VK_SPACE`） |
| Windows 隐私屏 / 物理熄屏 / 遮罩 | `apps/desktop/src/platform/windows/privacy/privacy_backend_win.cpp`、`privacy_display_off.cpp`、`privacy_band_guard.cpp`、`band_module/`、`cursor_helper/` |
| Windows 屏幕捕获 / 虚拟显示 / 音频 | `apps/desktop/src/platform/windows/screen_capturer/screen_capturer_win.cpp`、`screen_capturer_dxgi.cpp`、`screen_capturer_wgc.cpp`、`wgc_session_impl.cpp`、`virtual_display/usbmmidd_virtual_display.cpp` |
| Windows 应用内更新与验签 | `apps/desktop/src/updater/update_core.cpp`、`update_controller.cpp`、`package_download.cpp`、`apps/desktop/src/version_checker/update_checker.cpp`、`apps/desktop/src/platform/windows/updater/update_platform.cpp` |
| Windows Xmake 构建目标与依赖 | `xmake.lua`、`apps/desktop/xmake/options.lua`、`platform.lua`、`targets.lua`、`rules/about_resources.lua` |
| Android 首页直连 / IP:端口解析 / 设置 | `apps/android/app/src/main/java/cn/crossdesk/mobile/MainActivity.java`、`DirectConnectionConfig.java`、`SettingsUi.java`、`RecentConnections.java`、`HomeLayout.java` |
| Android 远控画面 / 触控鼠标 / 手动旋屏 | `apps/android/app/src/main/java/cn/crossdesk/mobile/RemoteVideoView.java`、`RemoteViewport.java`、`RemoteMouseInput.java`、`RemoteOrientation.java`、`TwoFingerScroll.java` |
| Android 远控悬浮菜单 / 快捷键 / 键盘 | `apps/android/app/src/main/java/cn/crossdesk/mobile/SessionControls.java`、`RemoteShortcutPanel.java`、`RemoteKeyboard.java`、`RemoteKeyboardInput.java`、`KeyMap.java` |
| Android 锁屏一键解锁状态机与弹窗 | `apps/android/app/src/main/java/cn/crossdesk/mobile/WindowsUnlockController.java` |
| Android 文件传输 / 剪贴板 / 隐私屏 | `apps/android/app/src/main/java/cn/crossdesk/mobile/SessionFiles.java`、`RemoteFileList.java`、`ClipboardDialog.java`、`ClipboardSync.java`、`RemotePrivacyScreen.java` |
| Android 视觉组件（FlClash 风格） | `apps/android/app/src/main/java/cn/crossdesk/mobile/Fl*.java`、`SuperellipseDrawable.java`、`MobileUi.java`、`SegmentedControl.java` |
| Android 应用内更新与覆盖安装 | `apps/android/app/src/main/java/cn/crossdesk/mobile/AppUpdateChecker.java`、`AppUpdateInstaller.java`、`UpdateFileProvider.java`、`RemoteVersionCheck.java` |
| Android JNI / Native 会话与协议 | `apps/android/app/src/main/java/cn/crossdesk/mobile/NativeSession.java`、`apps/android/native/rtc_bridge.cpp`、`apps/android/native/xmake.lua`、`libs/controller/src/mobile_*.cpp` |
| 双端共享协议 / 动作 / 文件传输格式 | `libs/wire/include/`、`libs/wire/src/remote_action.cpp`、`file_transfer.cpp`、`app_version.cpp` |
| 本地化文案 | `localization/catalog.json`、`localization/generate.py`（禁止手改生成物） |
| 双端版本号 / 清单签验 / 云端 CI | `.github/custom-versions.json`、`.github/scripts/update_version_manifest.py`、`.github/workflows/build-custom-windows.yml`、`build-custom-android.yml`、`build-android.yml`、`sign-android.yml` |
| 第三方许可清单与隐私政策 | `deps/ThirdPartyLicenses.json`、`PRIVACY.md`（保持 LF 与 `## 中文` / `## English`）、`apps/android/scripts/generate_notices.py` |

## 巨型文件锚点（快速跳转）

以下行号基于当前 `dev` 分支实测，大幅编辑后可能小幅偏移：

- **`apps/desktop/src/gui/application/gui_application.cpp`**（~8,071 行，已拆出 `gui_application_internal.h`、`gui_application_gallery.cpp`、`gui_application_settings.cpp`）
  - 构造与主循环：`AppVersion`（L973）、`GuiApplication::GuiApplication`（L975）、`Run`（L984）、`InitializeUi`（L1303）、`InitializeSystemTray`（L1600）、`Cleanup`（L7991）
  - 回调绑定：`BindMainCallbacks`（L1804）、`BindStreamCallbacks`（L2592）、`BindTrustedDeviceCallbacks`（L6271）
  - 定时与状态同步：`Tick`（L3149）、`PollUpdateCheck`（L3563）、`SyncMainWindow`（L4363）、`SyncSessionUnlock`（L5271）、`SyncStreamWindow`（L5689）
  - 连接、断开与拖拽：`ConnectFromUi`（L6817）、`RequestDisconnectLock`（L6945）、`DisconnectSession`（L6970）、`HandleFileDrag`（L7038）
  - 设置与直连策略：已独立至 `gui_application_settings.cpp`（~804 行）
  - DeskHub / Gallery / 分组管理：已独立至 `gui_application_gallery.cpp`（~1,473 行）
- **`apps/desktop/src/gui/ui/main_window.slint`**（~4,665 行）
  - 数据结构与公共文案：`RecentConnection`（L28）、`UiStrings`（L165）
  - 主窗口组件：`MainWindow`（L491）
  - 设置弹窗：`settings-dialog`（L3298）
- **`apps/android/app/src/main/java/cn/crossdesk/mobile/MainActivity.java`**（~2,954 行）
  - 直连端口/端点解析与配置弹窗：已独立至 `DirectConnectionConfig.java`（~115 行）
  - 剪贴板弹窗：已独立至 `ClipboardDialog.java`（~126 行）
  - 锁屏一键解锁状态机与弹窗：已独立至 `WindowsUnlockController.java`（~273 行）
  - 首页与最近连接：`home`（L643）、`renderRecentConnections`（L828）、`renderPreviews`（L2102）
  - 建连、断开与旋屏：`connectOrPrompt`（L1353）、`rotateScreen`（L1497）、`confirmDisconnect`（L1533）
  - 设置与剪贴板入口：`settings`（L1784）、`connectionSettings`（L1866）、`privacySettings`（L1887）、`clipboard`（L2347）
- **`apps/desktop/src/platform/windows/service/service_host.cpp`**（~3,207 行）
  - 安全桌面键盘/鼠标 IPC 编解码：L325–L500
  - 会话令牌与锁屏状态检测：`CreateSessionSystemToken`（L502）、`IsCredentialUiVisible`（L589）、`QuerySessionLockState`（L636）
