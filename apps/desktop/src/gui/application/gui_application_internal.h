#ifndef _GUI_APPLICATION_INTERNAL_H_
#define _GUI_APPLICATION_INTERNAL_H_

#include "application/gui_application.h"
#include "application/login_launch_policy.h"

#include <SDL3/SDL.h>
#include <display_stream_id.h>
#include <openssl/rand.h>
#include <remote_action.h>
#include <slint.h>
#include <tinyfiledialogs.h>

#include <algorithm>
#include <cctype>
#include <charconv>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <filesystem>
#include <fstream>
#include <future>
#include <iterator>
#include <map>
#include <memory>
#include <mutex>
#include <nlohmann/json.hpp>
#include <optional>
#include <random>
#include <set>
#include <shared_mutex>
#include <sstream>
#include <stdexcept>
#include <string>
#include <string_view>
#include <system_error>
#include <thread>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

#include "crossdesk_ui.h"
#include "fa_solid_900.h"
#include "features/about/about_catalog.h"
#include "features/feedback/diagnostic_export.h"
#include "features/file_transfer/transfer_notification_layout.h"
#include "features/file_transfer/transfer_notification_state.h"
#include "features/file_transfer/file_browser_window.h"
#include "features/gallery/gallery_fullscreen_transition.h"
#include "features/gallery/gallery_window_state.h"
#include "features/gallery/gallery_workspace.h"
#include "features/gallery/preview_bandwidth.h"
#include "features/gallery/preview_resolution.h"
#include "features/input/pointer_motion.h"
#include "relative_mouse_motion.h"
#include "features/input/stream_keyboard_focus.h"
#include "drop_directory.h"
#include "filesystem_utf8.h"
#include "localization.h"
#include "platform.h"
#ifndef __OHOS__
#include "platform/instance_activation.h"
#endif
#include "platform/native_cursor.h"
#include "platform/video_renderer.h"
#include "rendering/slint_video_presenter.h"
#include "rendering/video_geometry.h"
#include "rendering/video_frame_diagnostics.h"
#include "runtime/privacy_control_state.h"
#include "runtime/display_window_frame.h"
#if _WIN32
#include <windows.h>
#include <GL/gl.h>

#include "platform/path_backend.h"
#include "platform/windows/gui/folder_dialog.h"
#include "platform/windows/gui/slint_backend.h"
#include "platform/windows/gui/session_end_observer.h"
#include "platform/windows/gui/stream_file_drop.h"
#include "platform/windows/gui/stream_fullscreen.h"
#include "platform/windows/gui/stream_titlebar.h"
#include "platform/windows/gui/tray/win_tray.h"
#include "platform/windows/gui/window_fullscreen_shortcut.h"
#include "platform/windows/gui/window_icons.h"
#include "platform/windows/gui/window_taskbar.h"
#include "platform/windows/runtime_daemon.h"
#include "platform/windows/service/autostart_control.h"
#include "platform/windows/service/interactive_desktop.h"
#include "platform/windows/service/unattended_config.h"
#include "platform/windows/speaker_capturer/process_audio_loopback.h"
#elif defined(__APPLE__)
#include "platform/macos/runtime_daemon.h"
#include "platform/macos/gui/tray/mac_tray.h"
#include "platform/macos/gui/video_frame_scheduler.h"
#include "platform/macos/gui/metal_video_renderer.h"
#include "platform/window_drag.h"
#elif defined(__OHOS__)
#include "platform/harmony/harmony_autostart.h"
#include "platform/harmony/gui/tray/harmony_tray.h"
#include "platform/harmony/gui/window_state.h"
#include "tools/file_transfer.h"
#elif (defined(__linux__) && !defined(__OHOS__))
#include <GL/gl.h>
#include <X11/Xatom.h>
#include <X11/Xcursor/Xcursor.h>
#include <X11/Xlib.h>
#include <X11/extensions/Xrandr.h>
#include <unistd.h>

#include "platform/linux/gui/cuda_graphics.h"
#include "platform/linux/gui/tray/linux_tray.h"
#include "platform/linux/gui/wayland_activation.h"
#include "platform/linux/headless/headless_console.h"
// Xlib defines Status as a macro, which collides with UpdateChecker::Status.
#undef Status
#endif
#include "rd_log.h"
#include "server_window_state.h"
#include "signal_server_settings.h"
#include <minirtc.h>
#include "ui/announcement_text.h"
#include "ui/model_update.h"
#include "ui/release_notes_text.h"
#include "ui/ui_localization.h"
#include "ui/ui_theme.h"
#include "update_checker.h"
#if CROSSDESK_HAS_UPDATER
#include "updater/update_controller.h"
#endif
#include "window_geometry.h"
#include "window_presentation.h"

namespace crossdesk {

using ScreenPoint = std::pair<int, int>;

inline void RequestDisplayKeyFrame(gui_detail::RemoteSession& session, int display) {
  {
    std::lock_guard lock(session.remote_version_mutex_);
    if (session.wayland_share_ended_) return;
  }
  const auto& id = session.lan_session_ ? session.lan_session_->remote_id : session.remote_id_;
  const auto stream = MakeDisplayStreamId(display);
  MiniRtcRequestRemoteVideoKeyFrame(session.peer_, id.data(), id.size(), stream.c_str());
}

inline slint::SharedString UiText(std::string_view value) {
  return slint::SharedString(value);
}

inline const char* GroupNameErrorMessage(gallery::Workspace::GroupNameError error) {
  using Error = gallery::Workspace::GroupNameError;
  switch (error) {
    case Error::kOk: return nullptr;
    case Error::kEmpty: return "请输入分组名称";
    case Error::kTooLong: return "分组名称过长";
    case Error::kReserved: return "不能使用系统保留分组名称";
    case Error::kDuplicate: return "分组名称已存在";
    case Error::kNotFound: return "此分组已更名或删除，请重新选择。";
  }
  return "保存失败，请重试";
}

inline std::string FormatPeerId(const char* id) {
  if (!id) {
    return {};
  }
  std::string compact(id);
  if (compact.size() != 9) {
    return compact;
  }
  compact.insert(3, " ");
  compact.insert(7, " ");
  return compact;
}

inline std::string Trim(std::string value) {
  const auto first =
      std::find_if_not(value.begin(), value.end(),
                       [](unsigned char ch) { return std::isspace(ch) != 0; });
  const auto last =
      std::find_if_not(value.rbegin(), value.rend(), [](unsigned char ch) {
        return std::isspace(ch) != 0;
      }).base();
  if (first >= last) {
    return {};
  }
  return std::string(first, last);
}

inline std::optional<int> ParsePort(const slint::SharedString& text) {
  const std::string value(text);
  int port = 0;
  const auto [end, error] =
      std::from_chars(value.data(), value.data() + value.size(), port);
  if (error != std::errc{} || end != value.data() + value.size() || port <= 0 ||
      port > 65535) {
    return std::nullopt;
  }
  return port;
}

inline std::string ConnectionStatusText(MiniRtcConnectionStatus status, int language) {
  switch (status) {
    case MiniRtcConnectionConnected:
      return localization::p2p_connected[language];
    case MiniRtcConnectionConnecting:
      return localization::p2p_connecting[language];
    case MiniRtcConnectionGathering:
      return localization::p2p_gathering[language];
    case MiniRtcConnectionDisconnected:
      return localization::p2p_disconnected[language];
    case MiniRtcConnectionNoSuchTransmissionId:
      return localization::no_such_id[language];
    case MiniRtcConnectionIncorrectPassword:
      return localization::reinput_password[language];
    case MiniRtcConnectionClosed:
      return localization::p2p_closed[language];
    case MiniRtcConnectionRemoteUnavailable:
      return localization::device_offline[language];
    case MiniRtcConnectionProxyRelayUnavailable:
      return localization::proxy_relay_unavailable[language];
    case MiniRtcConnectionFailed:
    default:
      return localization::p2p_failed[language];
  }
}

inline std::string PlatformVersion(HostPlatform platform, const std::string& version) {
  const char* name = "—";
  switch (platform) {
    case HostPlatform::Windows: name = "Windows"; break;
    case HostPlatform::MacOS: name = "macOS"; break;
    case HostPlatform::Linux: name = "Linux"; break;
    case HostPlatform::IOS: name = "iOS"; break;
    case HostPlatform::Android: name = "Android"; break;
    case HostPlatform::HarmonyOS: name = "HarmonyOS"; break;
    default: break;
  }
  if (platform == HostPlatform::Unknown && version.empty()) return "—";
  return std::string(name) + " / " + (version.empty() ? "—" : version);
}

inline std::string FormatResolution(int width, int height) {
  return std::to_string(width) + " × " + std::to_string(height);
}

inline std::string FormatBitrate(uint32_t bits_per_second) {
  char text[48];
  if (bits_per_second < 1000) {
    std::snprintf(text, sizeof(text), "%u bps", bits_per_second);
  } else if (bits_per_second < 1000000) {
    std::snprintf(text, sizeof(text), "%u kbps", bits_per_second / 1000);
  } else {
    std::snprintf(text, sizeof(text), "%.1f Mbps", bits_per_second / 1000000.0);
  }
  return text;
}

struct WindowDragState {
  bool active = false;
  bool use_global_pointer = false;
  float pointer_start_x = 0;
  float pointer_start_y = 0;
  float last_local_x = 0;
  float last_local_y = 0;
  float global_to_physical_scale = 1;
  slint::PhysicalPosition window_start;
  slint::PhysicalPosition last_target;
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  std::unique_ptr<Display, decltype(&XCloseDisplay)> x11_display{nullptr,
                                                              XCloseDisplay};
  slint::Timer pointer_timer;
#endif

  bool ReadGlobalPointer(float* x, float* y) {
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
    const char* driver = SDL_GetCurrentVideoDriver();
    if (driver && std::strcmp(driver, "x11") == 0) {
      // Slint can dispatch motion before SDL pumps its XInput2 events, and
      // pointer warps do not emit raw motion at all. Query X11 directly so
      // dragging never depends on SDL's cached global pointer position.
      if (!x11_display) {
        x11_display.reset(XOpenDisplay(nullptr));
      }
      if (!x11_display) {
        return false;
      }
      ::Window root, child;
      int root_x, root_y, local_x, local_y;
      unsigned int buttons;
      if (!XQueryPointer(x11_display.get(), DefaultRootWindow(x11_display.get()),
                         &root, &child, &root_x, &root_y, &local_x, &local_y,
                         &buttons)) {
        return false;
      }
      *x = static_cast<float>(root_x);
      *y = static_cast<float>(root_y);
      return true;
    }
#endif
    SDL_GetGlobalMouseState(x, y);
    return true;
  }
};

struct CursorTexture {
  std::weak_ptr<const CapturedCursorImage> pixels;
  slint::Image image;
  float bitmap_scale = 1.f;
};

inline CursorTexture MakeCursorTexture(const std::shared_ptr<const CapturedCursorImage>& bitmap) {
  slint::SharedPixelBuffer<slint::Rgba8Pixel> pixels(bitmap->width, bitmap->height);
  std::memcpy(pixels.begin(), bitmap->rgba.data(), bitmap->rgba.size());
  constexpr float kVisibleEdge = 21.f;  // Logical height of the fallback arrow.
  return {bitmap, slint::Image(std::move(pixels)), 1.f / CursorPixelsPerLogicalUnit(*bitmap, kVisibleEdge)};
}

inline void* NativeCursorWindow([[maybe_unused]] slint::Window& window) {
#if defined(__APPLE__)
  return window.appkit_view();
#elif defined(_WIN32)
  return window.win32_hwnd();
#else
  return nullptr;
#endif
}

template <class Window>
void SyncWindowCursor(Window& window, void* handle, const CapturedCursorImage* bitmap, uint64_t id) {
  if (!handle) return;
  NativeCursorSpec spec;
  if (window->get_native_cursor_wants_transparent()) {
    spec.mode = NativeCursorMode::Transparent;
  } else if (window->get_native_cursor_wants_bitmap() && bitmap) {
    spec.mode = NativeCursorMode::Bitmap;
    spec.image_id = id;
    spec.bitmap = bitmap;
    spec.scale = window->get_remote_cursor_bitmap_scale();
  }
  if (spec.mode != NativeCursorMode::System) {
    const auto bounds = window->get_remote_cursor_frame();
    spec.bounds = {bounds.x, bounds.y, bounds.width, bounds.height};
  }
  const auto mode = ApplyNativeStreamCursor(handle, spec);
  window->set_native_cursor_active(mode == NativeCursorMode::Bitmap);
  window->set_native_cursor_transparent(mode == NativeCursorMode::Transparent);
}

inline std::optional<MouseFlag> PointerButtonFlag(int button, bool down) {
  using Button = slint::PointerEventButton;
  switch (static_cast<Button>(button)) {
    case Button::Left: return down ? MouseFlag::left_down : MouseFlag::left_up;
    case Button::Right: return down ? MouseFlag::right_down : MouseFlag::right_up;
    case Button::Middle: return down ? MouseFlag::middle_down : MouseFlag::middle_up;
    case Button::Back: return down ? MouseFlag::back_down : MouseFlag::back_up;
    case Button::Forward: return down ? MouseFlag::forward_down : MouseFlag::forward_up;
    default: return std::nullopt;  // Other has no unique physical button number.
  }
}

inline bool IsPreciseScrollEvent([[maybe_unused]] const slint::Window& window) {
#ifdef __APPLE__
  return window.is_precise_scroll_event();
#else
  return false;
#endif
}

inline void RegisterFontAwesome(slint::Window& window) {
  if (const auto error = window.window_handle().register_font_from_data(
          fa_solid_900_ttf, fa_solid_900_ttf_len)) {
    LOG_ERROR("Failed to register Font Awesome for Slint window: {}",
              error->data());
  }
}

inline bool CanUseGlobalPointerPosition() {
  const char* driver = SDL_GetCurrentVideoDriver();
  if (driver == nullptr) {
    return false;
  }
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  // Wayland deliberately does not expose global pointer coordinates or allow
  // clients to position top-level windows.
  return std::strcmp(driver, "wayland") != 0;
#else
  return true;
#endif
}

inline SDL_DisplayID DisplayForSlintWindow(const slint::Window& window) {
  const auto position = window.position();
  const auto size = window.size();
#if defined(__APPLE__)
  const float scale = std::max(window.scale_factor(), 0.01f);
  const SDL_Point center{
      static_cast<int>(
          std::lround(position.x / scale + size.width / (2.0f * scale))),
      static_cast<int>(
          std::lround(position.y / scale + size.height / (2.0f * scale)))};
#else
  const SDL_Point center{
      position.x + static_cast<int>(size.width / 2),
      position.y + static_cast<int>(size.height / 2)};
#endif
  const SDL_DisplayID display = SDL_GetDisplayForPoint(&center);
  return display != 0 ? display : SDL_GetPrimaryDisplay();
}

#if !defined(__APPLE__)
inline window_geometry::PhysicalSize PhysicalWindowSize(const slint::Window& window,
                                                 float logical_width,
                                                 float logical_height) {
  const auto size = window.size();
  if (size.width > 0 && size.height > 0) {
    return {static_cast<int>(size.width), static_cast<int>(size.height)};
  }

  const float scale = std::max(window.scale_factor(), 0.01f);
  return {std::max(1, static_cast<int>(std::lround(logical_width * scale))),
          std::max(1, static_cast<int>(std::lround(logical_height * scale)))};
}

inline window_geometry::PhysicalRect PhysicalDisplayBounds(const SDL_Rect& bounds) {
  return {bounds.x, bounds.y, bounds.w, bounds.h};
}
#endif

template <typename WindowHandle>
void DragWindow(WindowHandle& component, int phase, float mouse_x,
                float mouse_y, WindowDragState& state) {
  if (phase == 1) {
#if defined(__APPLE__)
    // Let AppKit run the native move loop. This preserves macOS window
    // snapping, Spaces, multi-display, and high-DPI behavior without manually
    // updating the window position for every pointer event.
    if (!StartNativeWindowDrag()) {
      LOG_WARN("Unable to start native macOS window drag");
    }
    state.active = false;
    return;
#endif
    auto& window = component->window();
    state.active = true;
    state.last_local_x = mouse_x;
    state.last_local_y = mouse_y;
    state.window_start = window.position();
    state.last_target = state.window_start;
    state.use_global_pointer =
        CanUseGlobalPointerPosition() &&
        state.ReadGlobalPointer(&state.pointer_start_x, &state.pointer_start_y);
    if (state.use_global_pointer) {
#if defined(__APPLE__)
      // Cocoa reports global pointer positions in logical screen points,
      // while Slint/winit accepts physical window positions.
      state.global_to_physical_scale = window.scale_factor();
#else
      state.global_to_physical_scale = 1.0f;
#endif
    }
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
    if (state.use_global_pointer && state.x11_display) {
      // Moving the window can leave consecutive pointer events at identical
      // local coordinates, so Slint need not emit another TouchArea::moved.
      // Follow the global pointer throughout the drag, including those moves.
      state.pointer_timer.start(
          slint::TimerMode::Repeated, std::chrono::milliseconds(16),
          [weak = slint::ComponentWeakHandle(component), &state] {
            if (auto window = weak.lock()) {
              DragWindow(*window, 2, 0, 0, state);
            } else {
              state.active = false;
              state.pointer_timer.stop();
            }
          });
    }
#endif
    return;
  }
  if (phase == 0) {
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
    state.pointer_timer.stop();
    if (state.use_global_pointer && state.x11_display) {
      DragWindow(component, 2, mouse_x, mouse_y, state);
    }
#endif
    state.active = false;
    return;
  }
  if (!state.active || phase != 2) {
    return;
  }

  auto& window = component->window();
  if (state.use_global_pointer) {
    float pointer_x = 0;
    float pointer_y = 0;
    if (!state.ReadGlobalPointer(&pointer_x, &pointer_y)) {
      return;
    }
    const int delta_x = static_cast<int>(std::lround(
        (pointer_x - state.pointer_start_x) * state.global_to_physical_scale));
    const int delta_y = static_cast<int>(std::lround(
        (pointer_y - state.pointer_start_y) * state.global_to_physical_scale));
    const slint::PhysicalPosition target(slint::Point<int32_t>{
        state.window_start.x + delta_x, state.window_start.y + delta_y});
    if (target.x != state.last_target.x || target.y != state.last_target.y) {
      window.set_position(target);
      state.last_target = target;
    }
    return;
  }

  // Retain the previous behavior for backends without global pointer access.
  const float scale = window.scale_factor();
  const auto position = window.position();
  const int delta_x =
      static_cast<int>(std::lround((mouse_x - state.last_local_x) * scale));
  const int delta_y =
      static_cast<int>(std::lround((mouse_y - state.last_local_y) * scale));
  if (delta_x != 0 || delta_y != 0) {
    window.set_position(slint::PhysicalPosition(
        slint::Point<int32_t>{position.x + delta_x, position.y + delta_y}));
  }
  state.last_local_x = mouse_x;
  state.last_local_y = mouse_y;
}

struct GuiApplication::StreamView {
  explicit StreamView(std::shared_ptr<RemoteSession> props)
      : session(std::move(props)), renderer(CreateVideoRenderer()),
        presenter(renderer, session->remote_id_) {}

  std::shared_ptr<RemoteSession> session;
  std::shared_ptr<VideoRenderer> renderer;
  SlintVideoPresenter<> presenter;
  std::shared_ptr<slint::VectorModel<slint::SharedString>> display_model =
      std::make_shared<slint::VectorModel<slint::SharedString>>();
  std::shared_ptr<slint::VectorModel<slint::SharedString>> display_tab_model =
      std::make_shared<slint::VectorModel<slint::SharedString>>();
  std::shared_ptr<slint::VectorModel<slint::SharedString>> resolution_model =
      std::make_shared<slint::VectorModel<slint::SharedString>>();
  DisplayResolutionInfo resolution_choices;
  struct DisplayWindow {
    explicit DisplayWindow(std::shared_ptr<gui_detail::DisplayWindowFrame> frame)
        : frame(std::move(frame)), presenter(this->frame->renderer, this->frame->stream) {
      presenter.PrepareWindow(window, [weak = std::weak_ptr(this->frame)] {
        if (auto frame = weak.lock()) frame->MarkDirty();
      });
    }
    slint::ComponentHandle<ui::DisplayWindow> window = ui::DisplayWindow::create();
    std::shared_ptr<gui_detail::DisplayWindowFrame> frame;
    gui_detail::DisplayWindowFrame::Presenter presenter;
    FirstFrameRetry first_frame_retry;
    FirstFrameRetry::Clock::time_point visible_since = FirstFrameRetry::Clock::now();
#if defined(__APPLE__)
    bool titlebar_ready = false;
#elif defined(__linux__) && !defined(__OHOS__)
    WindowDragState drag;
#endif
    std::weak_ptr<const CapturedCursorImage> cursor_pixels;
    void* native_cursor_window = nullptr;
    void DetachCursor() {
      if (auto* handle = std::exchange(native_cursor_window, nullptr)) ClearNativeStreamCursor(handle);
    }
    void Hide() {
      frame->visible = false;
      presenter.Detach();
      DetachCursor();
      window->hide();
    }
  };
  std::map<int, DisplayWindow> display_windows;
  bool HasVisibleVideo() const {
    return Visible() || std::any_of(display_windows.begin(), display_windows.end(),
        [](const auto& entry) { return entry.second.frame->visible.load(); });
  }
  std::vector<int> tab_displays;  // Visible tab index to negotiated display slot.
  std::optional<std::pair<int, int>> detach_after_switch;  // Detached slot and replacement.
  std::vector<int> subscribed_displays;
  std::chrono::steady_clock::time_point retry_display_subscription{};

  CursorImageCache<CursorTexture> cursor_textures;
  std::weak_ptr<const CapturedCursorImage> stream_cursor_pixels;
  std::shared_ptr<const CapturedCursorImage> native_cursor_bitmap;
  uint64_t native_cursor_image_id = 0;
  void* native_cursor_window = nullptr;
  std::optional<int> confirmed_frame_rate;
  std::shared_ptr<slint::VectorModel<ui::NetworkStatsRow>> stats_model =
      std::make_shared<slint::VectorModel<ui::NetworkStatsRow>>();
  WindowDragState drag;
#ifndef __OHOS__
  struct FileDrag {
    ScreenPoint origin;
    VideoPoint press;
    bool requested = false, outside = false, handed_off = false;
    std::optional<std::vector<std::string>> paths;
    FileBrowser::DropTarget drop_target;
    std::chrono::steady_clock::time_point release_deadline;
  };
  std::shared_ptr<FileDrag> file_drag;
#endif
  RelativeMouseMotion game_motion;
  enum class SensitivityCapture { Ready, Active, Unavailable, Handoff, HandoffInside, WarpedEdge };
  SensitivityCapture sensitivity_capture = SensitivityCapture::Ready;
  std::optional<VideoEdge> sensitivity_exit_edge;
  PointerMotion sensitivity_motion;
  std::string endpoint;
  unsigned endpoint_window_number = 1;
  ConfigCenter::StreamWindowSize normal_size{1280, 720};
  int position_attempts = 2;
#if defined(_WIN32)
  WindowsStreamFullscreen windows_fullscreen;
  WindowsFileDrop windows_file_drop;
#endif
#if defined(__APPLE__)
  int chrome_attempts = 30;
  std::vector<slint::SharedString> titlebar_labels;
  std::vector<slint::SharedString> titlebar_full_names;
  slint::SharedString titlebar_open_label;
  slint::SharedString titlebar_open_help;
  bool titlebar_can_open = false;
  int titlebar_selection = -1;
#endif
  std::future<std::shared_ptr<unlock::SavedPassword>> unlock_lookup;
  std::string lookup_nonce;
  std::future<bool> unlock_saved;
  bool was_visible = false;
  slint::ComponentHandle<ui::StreamWindow> window = ui::StreamWindow::create();

  bool Visible() const {
    return window->window().is_visible() && !window->window().is_minimized();
  }

  enum class PrivacyAction { Toggle, Relock, Restore };
  void SendPrivacy(PrivacyAction request) {
    const bool relock = request == PrivacyAction::Relock;
    const auto& props = session;
    if (!props->peer_ || props->closing_ || props->view_only_ ||
        (!relock && !props->control_mouse_) ||
        props->connection_status_.load() != MiniRtcConnectionConnected) return;
    RemoteAction action{};
    action.type = ControlType::privacy_command;
    {
      std::lock_guard lock(props->privacy_status_mutex_);
      const auto& status = props->privacy_status_;
      auto& command = props->privacy_request_;
      const uint64_t now = SDL_GetTicks();
      const auto controls = GetPrivacyControlState(
          status, props->privacy_status_received_, command.pending,
          now - props->privacy_status_tick_, now - command.tick);
      if (!props->privacy_desktop_available_ ||
          !(relock ? controls.can_lock : controls.can_toggle)) return;
      // A host update can race the UI tick. Restoration must never toggle an
      // already active screen off or override a local unlock.
      if (request == PrivacyAction::Restore &&
          (!props->privacy_restore_pending_ || !controls.can_restore ||
           props->privacy_unlock_notice_ || props->wall_managed_)) return;
      props->privacy_restore_pending_ = false;
      action.pc.flag = relock ? PrivacyCommandFlag::lock
          : controls.active ? PrivacyCommandFlag::disable : PrivacyCommandFlag::enable;
      action.pc.block_local_input = true;
      command = {true, now, status.revision, std::nullopt};
      if (request == PrivacyAction::Toggle) command.preference = !controls.active;
    }
    const auto message = action.to_json();
    if (MiniRtcSendReliableDataFrame(props->peer_, message.data(), message.size(),
                                    props->control_data_label_.c_str()) != 0) {
      std::lock_guard lock(props->privacy_status_mutex_);
      props->privacy_request_ = {};
      if (!relock) props->privacy_status_received_ = false;
      LOG_WARN("Privacy command send failed");
    }
  }

  bool Fullscreen() const {
#if defined(__APPLE__)
    return IsStreamWindowFullscreen(window->window().appkit_view());
#else
    return window->window().is_fullscreen();
#endif
  }

  static std::pair<bool, bool> ApplyMacWindowState(const ui::StreamWindow& stream) {
    const auto& native = stream.window();
#if defined(__APPLE__)
    const bool fullscreen = IsStreamWindowFullscreen(native.appkit_view());
    const bool maximized = !fullscreen && native.is_maximized();
    stream.set_immersive_fullscreen(fullscreen && IsMacStreamImmersiveFullscreen(native.appkit_view()));
#else
    const bool fullscreen = native.is_fullscreen();
    const bool maximized = native.is_maximized();
#endif
    stream.set_fullscreen_enabled(fullscreen);
    stream.set_window_maximized(maximized);
    return {fullscreen, maximized};
  }

  void ObserveWindowState() {
    const auto& native = window->window();
#if defined(__APPLE__)
    if (IsStreamWindowFullscreenTransitioning(native.appkit_view())) return;
    const auto [fullscreen, maximized] = ApplyMacWindowState(*window);
#else
    const bool fullscreen = Fullscreen();
    const bool maximized = native.is_maximized();
#endif
#if defined(_WIN32)
    if (window->get_windows_titlebar() && native.win32_hwnd() &&
        !ConfigureWindowsStreamTitlebar(window))
      window->set_windows_titlebar(false);
    if (!window->get_windows_titlebar()) ConfigureWindowsNativeTitlebar(window);
    window->set_fullscreen_top_padding(
        windows_fullscreen.Update(native.win32_hwnd(), fullscreen));
#endif
#if !defined(__APPLE__)
    window->set_fullscreen_enabled(fullscreen);
    window->set_window_maximized(maximized);
#endif
    if (position_attempts > 0 || !Visible() || fullscreen || maximized) return;
    const auto size = native.size();
    const float scale = native.scale_factor();
    if (!(scale > 0)) return;
    // Save logical client dimensions so moving between displays with different
    // backing scales does not change the apparent size on the next connection.
    const int width = std::lround(size.width / scale);
    const int height = std::lround(size.height / scale);
    if (width >= 640 && height >= 360) normal_size = {width, height};
  }

  void SaveSize(ConfigCenter& config) {
    if (position_attempts > 0) return;  // The window closed before its first show.
    ObserveWindowState();
    if (config.SetStreamWindowSize(session->device_preference_key_, normal_size) != 0)
      LOG_WARN("Could not save control window size");
  }

  void UpdateNativeCursorWindow() {
    if constexpr (!kHasNativeStreamCursor) return;
    void* handle = Visible() ? NativeCursorWindow(window->window()) : nullptr;
    if (native_cursor_window != handle) {
      DetachNativeCursor();
      native_cursor_window = handle;
    }
  }

  void SyncNativeCursor() {
    SyncWindowCursor(window, native_cursor_window, native_cursor_bitmap.get(), native_cursor_image_id);
  }

  std::optional<VideoBounds> VideoFrame() const {
    if (!window->get_has_frame()) return std::nullopt;
    const auto frame = window->get_video_frame();
    if (!(frame.width > 0 && frame.height > 0)) return std::nullopt;
    return VideoBounds{frame.x, frame.y, frame.x + frame.width, frame.y + frame.height};
  }

  bool WaitingForSensitivityReentry() const {
    return sensitivity_capture == SensitivityCapture::Handoff ||
           sensitivity_capture == SensitivityCapture::HandoffInside ||
           sensitivity_capture == SensitivityCapture::WarpedEdge;
  }

  void DetachNativeCursor() {
    if (auto* handle = std::exchange(native_cursor_window, nullptr))
      ClearNativeStreamCursor(handle);
    window->set_native_cursor_active(false);
    window->set_native_cursor_transparent(false);
  }

  ~StreamView() {
#ifndef __OHOS__
    if (sensitivity_capture == SensitivityCapture::Active)
      window->window().set_relative_mouse_capture(false);
#endif
    for (auto& [_, display] : display_windows) display.Hide();
    session->display_windows_.Reset();
    DetachNativeCursor();
    session->SetVideoRenderer(nullptr);
#if defined(__APPLE__)
    ReleaseMacStreamFullscreenPresentation(window->window().appkit_view());
#endif
    presenter.Detach();
    window->hide();
  }
};

struct GuiApplication::SlintUi {
  slint::Timer pointer_timer;
  std::optional<RemoteAction> pending_move;
  std::weak_ptr<RemoteSession> move_session;
  std::chrono::steady_clock::time_point next_pointer_send{};
#if _WIN32
  SessionEndObserver session_end;
  WindowsStreamFullscreen wall_fullscreen;
#endif
  gallery::Workspace gallery;
  std::filesystem::path gallery_path;
  std::vector<std::string> gallery_ids;
  std::set<std::string> gallery_hidden_active_ids;
  struct GroupEditor {
    std::string id;
    std::shared_ptr<slint::VectorModel<ui::DeviceGroupOption>> options =
        std::make_shared<slint::VectorModel<ui::DeviceGroupOption>>();
  };
  GroupEditor group_editors[2];
  // Snapshot while the import picker is open; never includes credentials.
  std::shared_ptr<slint::VectorModel<ui::GalleryRecentDevice>> gallery_recent_model =
      std::make_shared<slint::VectorModel<ui::GalleryRecentDevice>>();
  std::string gallery_focus, gallery_auth_id, gallery_requested_auth,
      gallery_control_id;
  std::chrono::steady_clock::time_point gallery_synced{};
  std::chrono::steady_clock::time_point gallery_network_synced{};
  std::shared_ptr<slint::VectorModel<ui::GalleryNetworkDevice>> gallery_network_model =
      std::make_shared<slint::VectorModel<ui::GalleryNetworkDevice>>();
  gallery::WindowState connection_window, gallery_window;
  gallery::FullscreenTransition gallery_transition;
  int restore_ticks[2] = {};
  bool gallery_shown = false;
  std::optional<slint::PhysicalSize> observed_gallery_size;
  struct Preview {
    std::weak_ptr<RemoteSession> session;
    uint64_t sequence = 0;
    slint::Image image;
    CursorTexture cursor;

    void UpdateCursor(RemoteSession& props, int display, bool use_remote_cursor, ui::GalleryTile& tile) {
      const int legacy = props.legacy_display_input_.Target();
      if (display < 0 || display != props.selected_display_ || (legacy >= 0 && legacy != display)) return;
      CursorState state{};
      std::shared_ptr<const CapturedCursorImage> bitmap;
      {
        std::lock_guard lock(props.remote_cursor_state_mutex_);
        if (!props.remote_cursor_state_received_) return;
        state = props.remote_cursor_state_;
        if (use_remote_cursor && state.image_id) {
          if (const auto* image = props.cursor_images_.Find(state.image_id)) bitmap = *image;
        }
      }
      const auto position = HostCursorPositionFor(state, bool(bitmap));
      if (position.display_id != display) return;
      tile.host_cursor.valid = true;
      tile.host_cursor.x = position.x;
      tile.host_cursor.y = position.y;
      tile.cursor_shape = use_remote_cursor ? static_cast<int>(state.shape) : 0;
      if (!bitmap) return;
      if (cursor.pixels.lock() != bitmap) cursor = MakeCursorTexture(bitmap);
      tile.cursor_image = cursor.image;
      tile.cursor_scale = cursor.bitmap_scale;
      tile.cursor_hotspot_x = bitmap->hotspot_x;
      tile.cursor_hotspot_y = bitmap->hotspot_y;
    }
  };
  std::unordered_map<std::string, Preview> gallery_previews;
  struct PendingPreview {
    std::shared_ptr<RemoteSession> props;
    PreviewSubscription demand;
    bool needs_sync = false;
    bool primary_visible = false;
    bool primary_presented = false;
  };
  std::vector<PendingPreview> gallery_pending_previews;
  std::vector<gallery::PreviewBandwidthDemand> gallery_bandwidth_demands;
  gallery::PreviewBandwidthAllocator gallery_bandwidth_allocator;
  struct BatchOperation {
    std::string id, action, file;
    // Only explicit add-device requests carry credentials; never persisted.
    std::optional<std::string> password;
    bool remember_password = false;
    enum class State { Queued, Running, AwaitingPassword, Finished };
    State state = State::Queued;
    uint32_t file_id = 0;
    std::weak_ptr<RemoteSession> session;
    std::chrono::steady_clock::time_point started{};
  };
  // Transient concurrency control only; completed operations are discarded.
  std::vector<BatchOperation> batch_operations;
  std::string saved_window_signature;
  std::chrono::steady_clock::time_point window_saved{};
  std::shared_ptr<slint::VectorModel<ui::GalleryTile>> gallery_model =
      std::make_shared<slint::VectorModel<ui::GalleryTile>>();
  std::shared_ptr<slint::VectorModel<ui::GalleryActionDevice>> gallery_selected_model =
      std::make_shared<slint::VectorModel<ui::GalleryActionDevice>>();
  int input_display = -1;  // Detached window owning input, or -1 for the main view.
  int pointer_display = -1;  // Target of the last sent position, also used for forced button-up.
  int PointerDisplay(const RemoteSession& session) const {
    if (!session.display_input_supported_) return -1;
    if (input_display >= 0 || !gallery_control_id.empty() ||
        !session.display_windows_.RoutesByDisplay())
      return input_display;
    const int selected = session.selected_display_.load();
    return selected < kMaxResolutionDisplays ? selected : -1;
  }
  float pointer_x = 0, pointer_y = 0;
  std::set<int> pressed_mouse_buttons;
  PointerMotion pointer_motion;
  uint64_t announcement_version = UINT64_MAX;
  std::string announcement_selected_id, announcement_selected_revision;
  // Share the window shell and dialogs, but keep each component's UI state and
  // native window independent. Only the wall instance ever uses gallery mode.
  slint::ComponentHandle<ui::MainWindow> main = ui::MainWindow::create();
  slint::ComponentHandle<ui::MainWindow> wall = ui::MainWindow::create();
  auto& Window(bool gallery) { return gallery ? wall : main; }
  std::shared_ptr<slint::VectorModel<ui::ReleaseNoteBlock>>
      release_note_blocks_model =
          std::make_shared<slint::VectorModel<ui::ReleaseNoteBlock>>();
  std::string confirming_update;
  std::map<std::string, StreamView> streams;
  bool releasing_input = false;
  bool gallery_previous_mouse_control = false;
  std::shared_ptr<slint::VectorModel<ui::RecentConnection>> recent_model =
      std::make_shared<slint::VectorModel<ui::RecentConnection>>();
  struct TransferNotification {
    std::chrono::steady_clock::time_point completed_at{};
    RemoteSession::FileTransferInfo info;
    transfer_notification::Presentation presentation;
  };
  std::map<uint32_t, TransferNotification> transfer_notifications;
  std::optional<slint::ComponentHandle<ui::FileTransferNotification>> transfer_window;
  std::vector<uint32_t> visible_transfer_ids;
  std::string transfer_details_peer;
  std::chrono::steady_clock::time_point next_transfer_sync{};
  bool transfers_pending = false;
  std::optional<slint::ComponentHandle<ui::ClipboardFileNotification>> clipboard_notification;
  uint64_t clipboard_notification_id = 0;
  SDL_DisplayID clipboard_notification_display = 0;
  std::map<std::string, std::unique_ptr<FileBrowserWindow>> file_browsers;
  SDL_DisplayID transfer_display = 0;
  std::shared_ptr<slint::VectorModel<ui::ControllerEntry>> controller_model =
      std::make_shared<slint::VectorModel<ui::ControllerEntry>>();
  std::vector<std::string> controller_ids;
  std::string trusted_device_signature;
  std::shared_ptr<slint::VectorModel<ui::TrustedDeviceEntry>> trusted_device_model =
      std::make_shared<slint::VectorModel<ui::TrustedDeviceEntry>>();
  std::shared_ptr<slint::VectorModel<ui::TrustedDeviceEntry>> trust_candidate_model =
      std::make_shared<slint::VectorModel<ui::TrustedDeviceEntry>>();
  std::string connection_dialog_remote_id;
  bool connection_password_initialized = false;
  bool connection_dialog_gallery = false;
  bool portable_service_dialog_initialized = false;
  std::string recent_model_signature;
  gallery::PreviewResolutionDebouncer recent_preview_resolution;
  gallery::PreviewResolution recent_preview_size;
  std::unordered_map<std::string, slint::Image> recent_preview_images;
  std::optional<std::string> recent_group_filter;
  std::vector<std::string> recent_filter_groups;
  slint::Timer timer;
  std::shared_ptr<void> file_dialog_lifetime = std::make_shared<int>(0);
  bool file_dialog_open = false;
#if _WIN32
  struct ReceiveFolderDialog {
    bool gallery;
    std::stop_source stop;
    std::future<std::string> result;
  };
  std::optional<ReceiveFolderDialog> receive_folder_dialog;
#endif
  std::chrono::steady_clock::time_point system_proxy_checked{};
  std::future<int> proxy_check;
  bool proxy_check_gallery = false;
  int proxy_check_revision = 0;
  std::string proxy_check_target;
  std::future<feedback::ExportResult> diagnostic_export;
  std::string diagnostic_saved_path;
  WindowDragState main_drag, gallery_drag;
  int main_native_titlebar_attempts = 30;
  int gallery_native_titlebar_attempts = 0;
  int localized_language = -1;
  LoginLaunchTrayPolicy login_launch_tray;
  slint::Timer video_timer;
#if defined(__APPLE__)
  bool keychain_preparation_started = false;
  std::future<bool> keychain_preparation;
  MacVideoFrameScheduler video_scheduler;
#endif
#ifndef __OHOS__
  std::unique_ptr<platform::InstanceActivationReceiver> activation_receiver;
#endif
#if _WIN32
  std::unique_ptr<WinTray> tray;
  WindowFullscreenShortcut window_shortcut;
#elif defined(__APPLE__)
  std::unique_ptr<MacTray> tray;
#elif defined(__OHOS__)
  std::unique_ptr<HarmonyTray> tray;
#elif (defined(__linux__) && !defined(__OHOS__))
  std::unique_ptr<LinuxTray> tray;
  Display* x11_focus_display = nullptr;
  bool native_titlebar_move = false;

  void ConfigureLinuxTitlebar(const auto& window, bool custom) const {
    window->set_custom_titlebar(custom);
    window->template global<ui::LinuxTitlebarStyle>().set_native_move(native_titlebar_move);
  }

  int main_activation_attempts = 0;
  std::string main_activation_token;
  std::chrono::steady_clock::time_point last_x11_activation_poll{};
#endif

  ~SlintUi() {
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
    if (x11_focus_display) {
      XCloseDisplay(x11_focus_display);
    }
#endif
  }
};

}  // namespace crossdesk

#endif  // _GUI_APPLICATION_INTERNAL_H_
