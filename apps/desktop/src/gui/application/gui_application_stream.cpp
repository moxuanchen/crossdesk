#include "application/gui_application_internal.h"

namespace crossdesk {
namespace {

using namespace std::chrono_literals;

bool SupportsControlHandCursor([[maybe_unused]] const slint::Window& window) {
#if defined(_WIN32)
  return LoadCursorW(nullptr, IDC_HAND) != nullptr;
#elif defined(__linux__) && !defined(__OHOS__)
  // Match winit's pointer aliases, without using any move/grab fallback.
  constexpr const char* names[] = {"pointer", "hand2", "hand1", "hand",
                                  "pointing_hand"};
  if (window.wayland_surface()) {
    const char* theme = std::getenv("XCURSOR_THEME");
    for (const char* name : names) {
      if (auto* images = XcursorLibraryLoadImages(name, theme, 24)) {
        const bool available = images->nimage > 0;
        XcursorImagesDestroy(images);
        if (available) return true;
      }
    }
    return false;
  }
  std::unique_ptr<Display, decltype(&XCloseDisplay)> display{
      XOpenDisplay(nullptr), XCloseDisplay};
  if (!display) return false;
  for (const char* name : names) {
    const Cursor cursor = XcursorLibraryLoadCursor(display.get(), name);
    if (cursor != None) {
      XFreeCursor(display.get(), cursor);
      return true;
    }
  }
  return false;
#else
  // AppKit supplies pointingHandCursor; other adapters resolve pointer.
  return true;
#endif
}

std::string FormatLossRate(float loss_rate) {
  if (loss_rate < 0.01f) {
    return "0%";
  }
  char text[24];
  std::snprintf(text, sizeof(text), "%.0f%%", loss_rate * 100.0f);
  return text;
}

uint32_t DecodeFirstUtf8CodePoint(const std::string& text) {
  if (text.empty()) {
    return 0;
  }
  const auto* bytes = reinterpret_cast<const unsigned char*>(text.data());
  if (bytes[0] < 0x80) {
    return bytes[0];
  }
  if ((bytes[0] & 0xE0) == 0xC0 && text.size() >= 2) {
    return ((bytes[0] & 0x1F) << 6) | (bytes[1] & 0x3F);
  }
  if ((bytes[0] & 0xF0) == 0xE0 && text.size() >= 3) {
    return ((bytes[0] & 0x0F) << 12) | ((bytes[1] & 0x3F) << 6) |
           (bytes[2] & 0x3F);
  }
  if ((bytes[0] & 0xF8) == 0xF0 && text.size() >= 4) {
    return ((bytes[0] & 0x07) << 18) | ((bytes[1] & 0x3F) << 12) |
           ((bytes[2] & 0x3F) << 6) | (bytes[3] & 0x3F);
  }
  return 0;
}

int SlintKeyToWindowsVk(const std::string& text) {
  const uint32_t key = DecodeFirstUtf8CodePoint(text);
  if (key >= 'a' && key <= 'z') {
    return static_cast<int>(key - 'a' + 'A');
  }
  if ((key >= 'A' && key <= 'Z') || (key >= '0' && key <= '9')) {
    return static_cast<int>(key);
  }
  if (key >= 0xF704 && key <= 0xF71B) {
    return 0x70 + static_cast<int>(key - 0xF704);
  }

  switch (key) {
    case 0x08:
      return 0x08;
    case 0x09:
    case 0x19:
      return 0x09;
    case 0x0A:
      return 0x0D;
    case 0x1B:
      return 0x1B;
    case 0x7F:
      return 0x2E;
    case 0x10:
      return 0xA0;
    case 0x15:
      return 0xA1;
#ifdef __APPLE__
    // Slint reports Command as Control and Control as Meta on macOS.
    // Match native capture before the per-session Ctrl/Command swap.
    case 0x11:
      return 0x5B;
    case 0x16:
      return 0x5C;
    case 0x17:
      return 0xA2;
    case 0x18:
      return 0xA3;
#else
    case 0x11:
      return 0xA2;
    case 0x16:
      return 0xA3;
    case 0x17:
      return 0x5B;
    case 0x18:
      return 0x5C;
#endif
    case 0x12:
      return 0xA4;
#if defined(__linux__) && !defined(__OHOS__)
    case 0xF749:  // Right Alt in the Linux Slint runtime.
#endif
    case 0x13:
      return 0xA5;
    case 0x14:
      return 0x14;
    case 0x20:
      return 0x20;
    case 0xF700:
      return 0x26;
    case 0xF701:
      return 0x28;
    case 0xF702:
      return 0x25;
    case 0xF703:
      return 0x27;
    case 0xF727:
      return 0x2D;
    case 0xF729:
      return 0x24;
    case 0xF72B:
      return 0x23;
    case 0xF72C:
      return 0x21;
    case 0xF72D:
      return 0x22;
    case 0xF72F:
      return 0x91;
    case 0xF730:
      return 0x13;
    case 0xF731:
      return 0x2C;
    case 0xF734:
      return 0xB2;
    case 0xF735:
      return 0x5D;
    case 0xF748:
      return 0xA6;
    case ';':
    case ':':
      return 0xBA;
    case '\'':
    case '"':
      return 0xDE;
    case '`':
    case '~':
      return 0xC0;
    case ',':
    case '<':
      return 0xBC;
    case '.':
    case '>':
      return 0xBE;
    case '/':
    case '?':
      return 0xBF;
    case '\\':
    case '|':
      return 0xDC;
    case '[':
    case '{':
      return 0xDB;
    case ']':
    case '}':
      return 0xDD;
    case '-':
    case '_':
      return 0xBD;
    case '=':
    case '+':
      return 0xBB;
    case '!':
      return '1';
    case '@':
      return '2';
    case '#':
      return '3';
    case '$':
      return '4';
    case '%':
      return '5';
    case '^':
      return '6';
    case '&':
      return '7';
    case '*':
      return '8';
    case '(':
      return '9';
    case ')':
      return '0';
    default:
      return -1;
  }
}

#ifndef __OHOS__

std::optional<ScreenPoint> RemoteFilePoint(gui_detail::RemoteSession& session, VideoPoint position) {
  std::lock_guard lock(session.remote_version_mutex_);
  const int index = session.selected_display_;
  if (index < 0 || index >= static_cast<int>(session.display_info_list_.size())) return {};
  const auto& d = session.display_info_list_[index];
  if (d.width <= 0 || d.height <= 0) return {};
  return ScreenPoint{d.left + std::clamp(static_cast<int>(position.x * d.width), 0, d.width - 1),
                     d.top + std::clamp(static_cast<int>(position.y * d.height), 0, d.height - 1)};
}

std::optional<ScreenPoint> LocalFilePoint(const slint::Window& window, float x, float y) {
  // Winit can deliver a captured release after CursorLeft with (-1, -1)
  // instead of a final CursorMoved. Never treat that sentinel as a folder.
#if defined(__APPLE__)
  int sx, sy;
  if (MacFileDragScreenPoint(window.appkit_view(), x, y, sx, sy)) return ScreenPoint{sx, sy};
#elif defined(_WIN32)
  POINT point{std::lround(x * window.scale_factor()), std::lround(y * window.scale_factor())};
  if ((x == -1 && y == -1) ? GetCursorPos(&point) : ClientToScreen(window.win32_hwnd(), &point))
    return ScreenPoint{point.x, point.y};
#elif defined(__linux__)
  if (window.wayland_surface()) return {};
  std::unique_ptr<Display, decltype(&XCloseDisplay)> display(XOpenDisplay(nullptr), XCloseDisplay);
  if (!display) return {};
  int sx, sy;
  ::Window child;
  if (x == -1 && y == -1) {
    ::Window root;
    int local_x, local_y;
    unsigned buttons;
    if (XQueryPointer(display.get(), DefaultRootWindow(display.get()), &root, &child,
                      &sx, &sy, &local_x, &local_y, &buttons)) return ScreenPoint{sx, sy};
    return {};
  }
  const auto active = ActiveX11StreamWindow(display.get(), window);
  if (active && XTranslateCoordinates(display.get(), active, DefaultRootWindow(display.get()),
      std::lround(x * window.scale_factor()), std::lround(y * window.scale_factor()), &sx, &sy, &child))
    return ScreenPoint{sx, sy};
#endif
  return {};
}

std::optional<VideoPoint> FileDropPosition(const slint::Window& window) {
  float x = 0, y = 0;
#if defined(_WIN32)
  POINT point{};
  if (!GetCursorPos(&point) || !ScreenToClient(window.win32_hwnd(), &point)) return {};
  x = point.x / window.scale_factor();
  y = point.y / window.scale_factor();
#elif defined(__APPLE__)
  if (!MacFileDropPosition(window.appkit_view(), x, y)) return {};
#elif defined(__linux__)
  if (window.wayland_surface()) return {};
  std::unique_ptr<Display, decltype(&XCloseDisplay)> display(XOpenDisplay(nullptr), XCloseDisplay);
  if (!display) return {};
  ::Window current = DefaultRootWindow(display.get()), root, child;
  int rx, ry, cx, cy;
  unsigned int buttons;
  for (;;) {
    if (!XQueryPointer(display.get(), current, &root, &child, &rx, &ry, &cx, &cy, &buttons))
      return {};
    if (X11GetWindowProcessId(display.get(), current) == static_cast<unsigned long>(getpid())) break;
    if (!child) return {};
    current = child;
  }
  x = cx / window.scale_factor();
  y = cy / window.scale_factor();
#else
  return {};
#endif
  return VideoPoint{x, y};
}

#endif

#if defined(_WIN32) || defined(__APPLE__)
auto StreamKeyboardTarget(const slint::Window& window) {
#if defined(_WIN32)
  return [hwnd = window.win32_hwnd()] {
    POINT point{};
    return hwnd && GetForegroundWindow() == hwnd && GetCursorPos(&point) &&
           GetAncestor(WindowFromPoint(point), GA_ROOT) == hwnd;
  };
#else
  return [view = window.appkit_view()] { return IsMacStreamKeyboardTarget(view); };
#endif
}
#endif

std::optional<VideoPoint> StreamPointerPosition(const slint::Window& window) {
#if defined(_WIN32)
  const HWND hwnd = window.win32_hwnd();
  POINT point{};
  if (!hwnd || GetForegroundWindow() != hwnd || !GetCursorPos(&point) ||
      !ScreenToClient(hwnd, &point)) return {};
  const float scale = window.scale_factor();
  return VideoPoint{point.x / scale, point.y / scale};
#elif defined(__APPLE__)
  VideoPoint point{};
  if (GetMacStreamPointerPosition(window.appkit_view(), point.x, point.y)) return point;
  return {};
#elif defined(__linux__) && !defined(__OHOS__)
  if (window.wayland_surface()) return {};
  std::unique_ptr<Display, decltype(&XCloseDisplay)> display(XOpenDisplay(nullptr), XCloseDisplay);
  const auto active = ActiveX11StreamWindow(display.get(), window);
  ::Window root, child;
  int root_x, root_y, client_x, client_y;
  unsigned int buttons;
  if (!active || !XQueryPointer(display.get(), active, &root, &child, &root_x, &root_y,
                               &client_x, &client_y, &buttons)) return {};
  const float scale = window.scale_factor();
  return VideoPoint{client_x / scale, client_y / scale};
#else
  return {};
#endif
}

// Place the native cursor in the stream's client area so Slint hit-tests its
// controls at the same position as the scaled video cursor. A video edge exit
// can also land outside the window if the destination is on a display.
bool PlaceStreamControlPointer(const slint::Window& window, float x, float y,
                               bool edge_exit = false) {
#if defined(_WIN32)
  const HWND hwnd = window.win32_hwnd();
  if (!hwnd || GetForegroundWindow() != hwnd) return false;
  RECT client{};
  POINT current{};
  if (!GetClientRect(hwnd, &client) || IsRectEmpty(&client) || !GetCursorPos(&current) ||
      GetAncestor(WindowFromPoint(current), GA_ROOT) != hwnd ||
      !ScreenToClient(hwnd, &current) || !PtInRect(&client, current)) return false;
  const float scale = window.scale_factor();
  POINT target{std::lround(x * scale), std::lround(y * scale)};
  if (!edge_exit) {
    target.x = std::clamp(target.x, client.left, client.right - 1);
    target.y = std::clamp(target.y, client.top, client.bottom - 1);
  }
  if (!ClientToScreen(hwnd, &target)) return false;
  const bool valid_target = edge_exit ? MonitorFromPoint(target, MONITOR_DEFAULTTONULL) != nullptr
                                     : GetAncestor(WindowFromPoint(target), GA_ROOT) == hwnd;
  return valid_target && SetCursorPos(target.x, target.y) && GetCursorPos(&current) &&
         current.x == target.x && current.y == target.y;
#elif defined(__APPLE__)
  return edge_exit ? PlaceMacStreamEdgePointer(window.appkit_view(), x, y)
                   : PlaceMacStreamControlPointer(window.appkit_view(), x, y);
#elif defined(__linux__) && !defined(__OHOS__)
  if (window.wayland_surface()) return false;
  std::unique_ptr<Display, decltype(&XCloseDisplay)> display(XOpenDisplay(nullptr), XCloseDisplay);
  const auto active = ActiveX11StreamWindow(display.get(), window);
  if (!active) return false;
  const auto size = window.size();
  if (!size.width || !size.height) return false;
  const float scale = window.scale_factor();
  int px = std::lround(x * scale);
  int py = std::lround(y * scale);
  if (edge_exit) {
    const auto screen_root = DefaultRootWindow(display.get());
    int screen_x, screen_y;
    ::Window child;
    if (!XTranslateCoordinates(display.get(), active, screen_root, px, py,
                               &screen_x, &screen_y, &child) ||
        !X11PointOnDisplay(display.get(), screen_root, screen_x, screen_y)) return false;
    XWarpPointer(display.get(), active, screen_root, 0, 0, 0, 0, screen_x, screen_y);
  } else {
    px = std::clamp(px, 0, static_cast<int>(size.width) - 1);
    py = std::clamp(py, 0, static_cast<int>(size.height) - 1);
    XWarpPointer(display.get(), active, active, 0, 0, 0, 0, px, py);
  }
  ::Window root, child;
  int root_x, root_y, client_x, client_y;
  unsigned int buttons;
  return XQueryPointer(display.get(), active, &root, &child, &root_x, &root_y,
                       &client_x, &client_y, &buttons) && client_x == px && client_y == py;
#else
  return false;
#endif
}

constexpr int kStreamTitlebarLogicalHeight = 32;

bool PositionWindowAtCenter(slint::Window& window, const slint::Window& anchor,
                            float logical_width, float logical_height) {
#if defined(_WIN32)
  if (PositionWindowsStreamWindow(window, anchor, logical_width, logical_height)) return true;
#endif
  if (!CanUseGlobalPointerPosition()) {
    return false;
  }

  const SDL_DisplayID display = DisplayForSlintWindow(anchor);
  SDL_Rect usable_bounds{};
  if (display == 0 || !SDL_GetDisplayUsableBounds(display, &usable_bounds)) {
    LOG_WARN("Unable to obtain usable display bounds for stream window: {}",
             SDL_GetError());
    return false;
  }

#if defined(__APPLE__)
  const float target_x =
      static_cast<float>(usable_bounds.x) +
      std::max(0.0f, (usable_bounds.w - logical_width) / 2.0f);
  const float target_y =
      static_cast<float>(usable_bounds.y) +
      std::max(0.0f, (usable_bounds.h - logical_height) / 2.0f);
  window.set_position(
      slint::LogicalPosition(slint::Point<float>{target_x, target_y}));
#else
  const auto target = window_geometry::CenteredPosition(
      PhysicalDisplayBounds(usable_bounds),
      PhysicalWindowSize(window, logical_width, logical_height));
  window.set_position(slint::PhysicalPosition(
      slint::Point<int32_t>{target.x, target.y}));
#endif
  return true;
}

}  // namespace

void GuiApplication::BindStreamCallbacks(StreamView& view) {
  auto& stream = view.window;
  stream->set_session_unlock_can_save(unlock::VaultAvailable());
  stream->on_submit_session_unlock([this, &view](slint::SharedString text, bool remember, bool blank) {
    if (text.size() > 1024) return;
    auto password = std::make_shared<unlock::Password>();
    password->blank = blank;
    password->text.assign(text.data(), text.size());
    SubmitSessionUnlock(view.session, std::move(password), remember);
  });
  stream->on_cancel_session_unlock([&view] {
    auto& state = view.session->unlock_;
    std::lock_guard lock(state.mutex);
    state.to_save.reset();
    state.saved.reset();
    state.step = unlock::Step::done;
    state.notice.clear();
  });
#if defined(__APPLE__)
  stream->on_fullscreen_video_inset([&view](float width, float height) {
    return StreamWindowVideoTransitionInset(view.window->window().appkit_view(), width, height);
  });
#endif
#ifndef __OHOS__
  stream->set_sensitivity_capture_enabled(true);
  stream->on_toggle_game_mode([this, &view] {
    if (view.window->get_game_mode_enabled()) {
      EndGameMouse(view);
      return;
    }
    if (!view.session->relative_mouse_supported_ || !AcceptStreamInput(view)) return;
    ReleasePressedMouseButtons();
    view.window->invoke_reset_pressed_input();
    keyboard_.TakeEscapePress();
    ResetPointerMotion();
    view.window->set_game_mode_enabled(true);
  });
  stream->on_capture_game_mouse([this, &view](float x, float y) {
    if (!AcceptStreamInput(view) || !view.window->get_game_mode_enabled() ||
        !view.session->relative_mouse_supported_) return;
    // Capture begins over the actual video, even with custom desktop pointer gain.
    if (!MapRemotePointer(*view.session, x, y, false)) return;
    FlushPointerMove();
    if (!view.window->window().set_relative_mouse_capture(true)) {
      EndGameMouse(view);
      view.window->invoke_show_drop_error(UiText(localization::Literal(
          "无法捕获游戏鼠标", localization_language_index_)));
      return;
    }
    view.game_motion = {};
    view.window->set_game_mouse_active(true);
  });
#endif
  stream->on_pointer_left_video([&view] {
    using Capture = StreamView::SensitivityCapture;
    if (view.sensitivity_capture == Capture::Unavailable ||
        view.sensitivity_capture == Capture::HandoffInside) {
      view.sensitivity_capture = Capture::Ready;
      view.sensitivity_motion = {};
    }
  });
  stream->on_native_cursor_changed([&view] { view.SyncNativeCursor(); });
  stream->on_place_control_pointer([&view](float x, float y) {
    return PlaceStreamControlPointer(view.window->window(), x, y);
  });
  stream->set_clipboard_globally_enabled(config_center_->IsClipboardSyncEnabled());
  stream->set_clipboard_enabled(view.session->clipboard_sync_enabled_.load());
  stream->on_toggle_clipboard([this, &view] {
    if (view.session->view_only_ || !config_center_->IsClipboardSyncEnabled()) return;
    const auto& device = view.session->device_preference_key_;
    const bool enabled = !view.session->clipboard_sync_enabled_.load();
    if (config_center_->SetDeviceClipboardSyncEnabled(device, enabled) != 0) {
      view.window->set_clipboard_save_error(UiText(
          localization::Literal("保存失败，请重试", localization_language_index_)));
      return;
    }
    clipboard_.SetDeviceSyncEnabled(device, enabled);
    for (auto& [_, other] : ui_->streams) {
      if (other.session->device_preference_key_ == device) {
        other.window->set_clipboard_enabled(enabled);
        other.window->set_clipboard_save_error("");
      }
    }
  });
  stream->set_mouse_sensitivity_percent(config_center_->GetMouseSensitivityPercent());
  stream->set_wheel_sensitivity_percent(
      config_center_->GetWheelSensitivityPercent(view.session->device_preference_key_));
  stream->on_save_input_sensitivity([this, &view](int mouse, int wheel) {
    auto& window = view.window;
    const int old_mouse = config_center_->GetMouseSensitivityPercent();
    const auto& device = view.session->device_preference_key_;
    const int old_wheel = config_center_->GetWheelSensitivityPercent(device);
    if (mouse == old_mouse && wheel == old_wheel) return;
    if (config_center_->SetInputSensitivity(device, mouse, wheel) != 0) {
      window->set_mouse_sensitivity_percent(old_mouse);
      window->set_wheel_sensitivity_percent(old_wheel);
      window->set_sensitivity_error(UiText(localization::Literal(
          "保存失败，请重试", localization_language_index_)));
      return;
    }
    for (auto& [_, other] : ui_->streams) {
      if (mouse != old_mouse) other.window->set_mouse_sensitivity_percent(mouse);
      if (other.session->device_preference_key_ == device) {
        other.window->set_wheel_sensitivity_percent(wheel);
        other.window->set_sensitivity_error("");
      }
    }
    if (mouse != old_mouse) ResetPointerMotion();
  });
  stream->set_invert_wheel(config_center_->IsWheelInverted(view.session->device_preference_key_));
  stream->on_save_invert_wheel([this, &view](bool inverted) {
    const auto& device = view.session->device_preference_key_;
    if (config_center_->SetWheelInverted(device, inverted) != 0) {
      view.window->set_invert_wheel(config_center_->IsWheelInverted(device));
      view.window->set_sensitivity_error(UiText(localization::Literal(
          "保存失败，请重试", localization_language_index_)));
      return;
    }
    for (auto& [_, other] : ui_->streams) {
      if (other.session->device_preference_key_ != device) continue;
      other.window->set_invert_wheel(inverted);
      other.window->set_sensitivity_error("");
    }
  });
#ifdef _WIN32
  stream->set_global_keyboard_hook_visible(true);
  stream->set_global_keyboard_hook(config_center_->IsGlobalKeyboardHookEnabled());
  stream->on_save_global_keyboard_hook([this, &view](bool enabled) {
    if (config_center_->SetGlobalKeyboardHook(enabled) != 0) {
      view.window->set_global_keyboard_hook(config_center_->IsGlobalKeyboardHookEnabled());
      view.window->set_sensitivity_error(UiText(localization::Literal(
          "保存失败，请重试", localization_language_index_)));
      return;
    }
    for (auto& [_, other] : ui_->streams) {
      other.window->set_global_keyboard_hook(enabled);
      other.window->set_sensitivity_error("");
    }
  });
#endif
  stream->set_swap_macos_ctrl_cmd(config_center_->IsSwapMacosCtrlCmd());
  stream->on_save_swap_macos_ctrl_cmd([this, &view](bool enabled) {
    auto& window = view.window;
    const bool previous = config_center_->IsSwapMacosCtrlCmd();
    if (enabled == previous) return;
    if (config_center_->SetSwapMacosCtrlCmd(enabled) != 0) {
      window->set_swap_macos_ctrl_cmd(previous);
      window->set_sensitivity_error(UiText(localization::Literal(
          "保存失败，请重试", localization_language_index_)));
      return;
    }
    window->set_sensitivity_error("");
    for (auto& [_, other] : ui_->streams)
      other.window->set_swap_macos_ctrl_cmd(enabled);
  });
  stream->on_dismiss_remote_update([&view] {
    std::lock_guard lock(view.session->remote_version_mutex_);
    view.session->remote_update_dismissed_ = true;
  });
  const auto close_window = [this, &view] {
    const auto& props = view.session;
    if (props->wall_managed_) {
      if (ui_->gallery_control_id.empty() && controlled_remote_id_ == props->remote_id_)
        ReleaseControl();
      if (microphone_target_ == props) StopMicrophone();
      props->stream_window_open_ = false;
    } else if (FindRemoteSession(props->remote_id_) == props) {
      if (view.window->get_manual_disconnect_lock() || view.window->get_automatic_disconnect_lock()) {
        view.window->invoke_open_disconnect_menu();
        return;
      }
      DisconnectSession(props->remote_id_);
    }
  };
  stream->window().on_close_requested([close_window] {
    close_window();
    // The next UI tick detaches the renderer and native chrome before hiding.
    return slint::CloseRequestResponse::KeepWindowShown;
  });
  stream->on_close_stream_window(close_window);
  stream->on_stream_title_drag([&view](int phase, float x, float y) {
    DragWindow(view.window, phase, x, y, view.drag);
  });
  stream->on_minimize_stream_window([&view] {
    view.ObserveWindowState();
#if defined(__APPLE__)
    MinimizeMacStreamWindow(view.window->window().appkit_view());
#else
    view.window->window().set_minimized(true);
#endif
  });
  stream->on_toggle_maximize_stream_window([&view] {
    view.ObserveWindowState();
    auto& window = view.window->window();
    const bool maximize = !window.is_maximized();
    view.window->set_window_maximized(maximize);
    window.set_maximized(maximize);
  });
  stream->on_open_display_window([this, &view](int tab) {
    const auto& session = view.session;
    if (tab < 0 || size_t(tab) >= view.tab_displays.size() || view.tab_displays.size() < 2 ||
        !session->display_windows_supported_ || session->closing_ ||
        session->connection_status_ != MiniRtcConnectionConnected) return;
    const int slot = view.tab_displays[tab];
    if (slot >= kMaxResolutionDisplays || view.display_windows.contains(slot)) return;
    if (slot == session->selected_display_) {
      const int next = view.tab_displays[tab == 0 ? 1 : tab - 1];
      // Keep the current tab until the replacement actually delivers video.
      if (SwitchStreamDisplay(view, next)) view.detach_after_switch.emplace(slot, next);
      return;
    }
    auto frame = session->display_windows_.Open(
        slot, std::atomic_load_explicit(&video_frame_wakeup_, std::memory_order_acquire));
    if (!frame) return;
    auto& display = view.display_windows.try_emplace(slot, std::move(frame)).first->second;
    BindDisplayWindowInput(view, slot);
    SyncStreamDisplayTabs(view, true);
    display.window->window().set_minimized(false);
    display.window->show();
#if defined(__APPLE__)
    MacActivateWindow(display.window->window().appkit_view());
#elif defined(_WIN32)
    SetForegroundWindow(display.window->window().win32_hwnd());
#elif defined(__linux__) && !defined(__OHOS__)
    auto& native = display.window->window();
    if (native.wayland_surface()) {
      platform::ActivateWaylandWindow(native.wayland_display(), native.wayland_surface(), {});
    }
#endif
  });
  stream->on_switch_display([this, &view](int tab) {
    if (tab >= 0 && size_t(tab) < view.tab_displays.size())
      SwitchStreamDisplay(view, view.tab_displays[tab]);
  });
  stream->on_send_shortcut([this, &view](slint::SharedString shortcut) {
    const auto& props = view.session;
    if (!props->peer_ || props->closing_ || props->view_only_ || !props->control_mouse_ ||
        view.window->get_modal_visible() || props->connection_status_ != MiniRtcConnectionConnected)
      return;
    const std::string_view name(shortcut.data(), shortcut.size());
    {
      std::lock_guard lock(props->remote_version_mutex_);
      if (props->remote_platform_ != HostPlatform::Windows ||
          (name == "Ctrl+Alt+Del" && props->remote_service_available_ != true))
        return;
    }
    const auto send = [&](const RemoteAction& action, const std::string& channel) {
      const auto message = action.to_json();
      if (MiniRtcSendReliableDataFrame(props->peer_, message.data(), message.size(),
                                      channel.c_str()) == 0) return true;
      view.window->invoke_show_drop_error(UiText(localization::Literal(
          "指令发送失败，请重试", localization_language_index_)));
      return false;
    };
    RemoteAction action{};
    if (name == "Win") {
      if (privacy_.Snapshot().input_blocked || !AcceptStreamInput(view)) return;
      // This is an explicit remote Windows key, independent of local modifier swapping.
      action.type = ControlType::keyboard;
      action.k = {0x5B, 0x5B, true, KeyFlag::key_down};
      if (send(action, props->keyboard_label_)) {
        action.k.flag = KeyFlag::key_up;
        send(action, props->keyboard_label_);
      }
    } else if (name == "Ctrl+Alt+Del" || name == "Win+L") {
      action.type = ControlType::service_command;
      action.c.flag = name == "Ctrl+Alt+Del" ? ServiceCommandFlag::send_sas
                                              : ServiceCommandFlag::lock_workstation;
      send(action, props->control_data_label_);
    }
  });
  stream->on_toggle_privacy([&view] { view.SendPrivacy(StreamView::PrivacyAction::Toggle); });
  stream->on_lock_privacy([&view] { view.SendPrivacy(StreamView::PrivacyAction::Relock); });
  stream->on_dismiss_privacy_unlock([&view] {
    std::lock_guard lock(view.session->privacy_status_mutex_);
    view.session->privacy_unlock_notice_ = false;
  });
  stream->on_toggle_mouse_control([this, &view] {
    const auto& props = view.session;
    if (!props->connection_established_) {
      return;
    }
    SetSessionViewOnly(props, props->control_mouse_);
    SetStreamKeyboardFocus(view, true);
  });
  stream->on_change_video_settings([&view](int quality, int frame_rate_index,
                                          int preference) {
    const auto& props = view.session;
    if (!props->peer_ ||
        props->connection_status_.load() != MiniRtcConnectionConnected)
      return;
    RemoteAction action{};
    action.type = ControlType::video_settings;
    if (frame_rate_index < 0 || frame_rate_index >= int(kVideoFrameRates.size())) return;
    action.vs = {quality, kVideoFrameRates[frame_rate_index], preference};
    if (!ValidVideoSettings(action.vs) ||
        (action.vs.frame_rate > 60 && !props->high_frame_rate_supported_))
      return;
    {
      std::lock_guard lock(props->video_settings_mutex_);
      if (!props->video_settings_supported_) return;
      action.vs.request_id = props->video_settings_.request_id + 1;
      const auto message = action.to_json();
      if (MiniRtcSendReliableDataFrame(props->peer_, message.data(), message.size(),
                                props->control_data_label_.c_str()) != 0)
        return;
      props->video_settings_ = action.vs;
      props->video_settings_pending_ = true;
      props->video_settings_failed_ = false;
      props->video_settings_request_tick_ = SDL_GetTicks();
    }
  });
  stream->on_change_remote_resolution([this, &view](int index) {
    const auto& props = view.session;
    if (!props->peer_ || props->closing_ || props->view_only_ || index < 0 ||
        props->connection_status_ != MiniRtcConnectionConnected ||
        view.resolution_choices.display_id != props->selected_display_ ||
        index >= int(view.resolution_choices.modes.size())) return;
    RemoteAction action;
    action.type = ControlType::display_resolution;
    {
      std::lock_guard lock(props->display_resolution_mutex_);
      auto& state = props->display_resolution_;
      const DisplayResolutionChange selection{props->selected_display_,
          view.resolution_choices.display_key, view.resolution_choices.modes[index]};
      // Explicitly choosing the current mode also establishes a preference.
      const auto current = std::find_if(state.displays.begin(), state.displays.end(),
          [&](const auto& display) {
            return SupportsDisplayResolution(display, selection) &&
                   display.current == selection.resolution;
          });
      if (!state.pending && current != state.displays.end()) {
        if (!remote_display_settings_.RememberResolution(props->device_preference_key_,
                current->CurrentPreference()))
          LOG_WARN("Could not save remote display resolution");
        return;
      }
      if (!state.Begin(selection, SDL_GetTicks())) return;
      action.resolution_change = state.requested;
    }
    const auto message = action.to_json();
    if (MiniRtcSendReliableDataFrame(props->peer_, message.data(), message.size(),
                                    props->control_data_label_.c_str()) != 0) {
      std::lock_guard lock(props->display_resolution_mutex_);
      if (props->display_resolution_.requested.request_id == action.resolution_change.request_id) {
        props->display_resolution_.pending = false;
        props->display_resolution_.failed = true;
      }
    }
  });
  stream->on_toggle_audio([this, &view] {
    const auto& props = view.session;
    if (!props->connection_established_) {
      return;
    }
    if (props->audio_capture_button_pressed_)
      MuteRemoteAudio(props);
    else
      UnmuteRemoteAudio(props);
    SyncAudioPlayback();
    SaveToolbarPreference(*props, &ToolbarPreferences::audio, props->audio_capture_button_pressed_);
  });
  stream->on_toggle_microphone([this, &view] { ToggleMicrophone(view.session); });
  stream->on_select_file([this, &view] {
    OpenFileManager(view.session->remote_id_);
  });
#ifndef __OHOS__
  struct DropBatch {
    int x, y;
    std::vector<std::string> paths;
  };
  auto drop = [this, window = slint::ComponentWeakHandle(stream), session = view.session,
               pending = std::weak_ptr<DropBatch>{}]
      (std::optional<VideoPoint> position, std::vector<std::string> paths) mutable {
        const auto target = window.lock();
        if (!target || (*target)->get_modal_visible() || (*target)->get_fullscreen_transitioning() ||
            !session->stream_window_open_ || session->view_only_ ||
            session->closing_ ||
            session->connection_status_ != MiniRtcConnectionConnected)
          return;
        const auto& stream = *target;
        const auto local = position ? position : FileDropPosition(stream->window());
        if (!local) return;
        const float y = local->y - stream->get_video_area_top();
        if (stream->invoke_is_local_control_area(local->x, y)) return;
        std::optional<VideoPoint> point;
        {
          std::lock_guard lock(session->video_frame_mutex_);
          point = MapVideoPoint(local->x, y, stream->get_video_area_width(),
              stream->get_video_area_height(), session->video_width_, session->video_height_,
              stream->window().scale_factor());
        }
        if (!point) return;
        const auto message = UiText(localization::Literal(
            "无法发送到此位置，请在文件管理器中选择目标目录。", localization_language_index_));
        const auto remote = RemoteFilePoint(*session, *point);
        if (!remote) { stream->invoke_show_drop_error(message); return; }
        const auto [screen_x, screen_y] = *remote;
        // Winit delivers one event per path. Resolve the destination once for
        // all paths in this native drop, independent of later pointer motion.
        auto batch = pending.lock();
        if (position || !batch || batch->x != screen_x || batch->y != screen_y) {
          batch = std::make_shared<DropBatch>(DropBatch{screen_x, screen_y, {}});
          if (!position) pending = batch;
          slint::invoke_from_event_loop([this, window, session, batch, message, position] {
            if (session->closing_ || session->view_only_ || !session->stream_window_open_ || !window.lock() ||
                FindRemoteSession(session->remote_id_) != session) return;
#ifdef _WIN32
            if (position) {
              const auto target = window.lock();
              if (!target || !ConfirmWindowsFileDrop((*target)->window().win32_hwnd(),
                      localization::Literal("发送到远端", localization_language_index_), batch->paths) ||
                  session->closing_ || session->view_only_ || !session->stream_window_open_ ||
                  session->connection_status_ != MiniRtcConnectionConnected ||
                  FindRemoteSession(session->remote_id_) != session) return;
            }
#endif
            const auto error = [window, message] {
              slint::invoke_from_event_loop([window, message] {
                if (const auto target = window.lock()) (*target)->invoke_show_drop_error(message);
              });
            };
            if (!transfers_.CopyToPoint(session->remote_id_, std::move(batch->paths),
                                        batch->x, batch->y, error)) error();
          });
        }
        for (auto& path : paths) batch->paths.emplace_back(std::move(path));
      };
  stream->window().on_file_dropped([drop](const slint::SharedString& path) mutable {
    drop(std::nullopt, {std::string(path)});
  });
#ifdef _WIN32
  view.windows_file_drop = [window = slint::ComponentWeakHandle(stream), drop]
      (POINT point, std::vector<std::string> paths) mutable {
    if (const auto target = window.lock()) {
      const auto scale = (*target)->window().scale_factor();
      if (scale > 0) drop(VideoPoint{point.x / scale, point.y / scale}, std::move(paths));
    }
  };
#endif
#endif
  stream->on_toggle_stats([&view] {
    view.session->net_traffic_stats_button_pressed_ =
        !view.session->net_traffic_stats_button_pressed_;
  });
  stream->on_toggle_fullscreen([this, &view] {
#if defined(__APPLE__)
    if (IsStreamWindowFullscreenTransitioning(view.window->window().appkit_view())) return;
#endif
    EndSensitivityCapture(view);
    view.sensitivity_capture = StreamView::SensitivityCapture::Ready;
    view.ObserveWindowState();
    const bool fullscreen = !view.window->get_fullscreen_enabled();
    SetStreamFullscreen(view, fullscreen);
    SaveToolbarPreference(*view.session, &ToolbarPreferences::fullscreen, fullscreen);
  });
  stream->on_lock_and_disconnect([this, &view] { RequestDisconnectLock(view); });
  stream->on_disconnect([this, &view] {
    if (FindRemoteSession(view.session->remote_id_) == view.session)
      DisconnectSession(view.session->remote_id_);
  });
  stream->on_pointer_input([this, &view](slint::PointerEventButton button,
                                        slint::PointerEventKind kind, float x,
                                        float y) {
    if (kind == slint::PointerEventKind::Cancel) {
#ifndef __OHOS__
      view.file_drag.reset();
#endif
      // Pointer capture can end while the same window still owns the keyboard.
      if (ui_->input_display < 0 && ui_->gallery_control_id.empty() &&
          controlled_remote_id_ == view.session->remote_id_) {
        ReleasePressedMouseButtons(view.window->get_game_mouse_active());
      }
      return;
    }
    const auto mouse_button = static_cast<int>(button);
    const bool relative = view.window->get_game_mouse_active();
    const bool accepted = AcceptStreamInput(view);
#ifndef __OHOS__
    const auto drag_position = view.sensitivity_capture == StreamView::SensitivityCapture::Active
        ? view.sensitivity_motion.Position() : VideoPoint{x, y};
    if (accepted && HandleFileDrag(view, mouse_button, static_cast<int>(kind), drag_position)) return;
#endif
    bool send = false;
    if (accepted && relative) {
      send = kind != slint::PointerEventKind::Move && FlushGameMouseMotion(view);
    } else if (accepted && view.sensitivity_capture == StreamView::SensitivityCapture::Active) {
      send = kind != slint::PointerEventKind::Move && FlushSensitivityCapture(view);
    } else if (accepted) {
      send = kind == slint::PointerEventKind::Up ||
          PrepareSensitivityCapture(view, {x, y}, kind == slint::PointerEventKind::Down);
    }
    if (send) {
      SendPointerInput(mouse_button, static_cast<int>(kind), x, y,
                       view.window->get_pointer_shift(), relative);
#ifndef __OHOS__
      if (kind == slint::PointerEventKind::Down && button == slint::PointerEventButton::Left &&
          !relative && !view.window->get_game_mode_enabled() && ui_->pressed_mouse_buttons.size() == 1 &&
          ui_->pressed_mouse_buttons.count(mouse_button) && transfers_.SupportsDragSources(view.session->remote_id_) &&
          SupportsFolderHitTesting() && CanUseGlobalPointerPosition()) {
        if (auto origin = RemoteFilePoint(*view.session, {ui_->pointer_x, ui_->pointer_y})) {
          view.file_drag = std::make_shared<StreamView::FileDrag>();
          view.file_drag->origin = *origin;
          view.file_drag->press = drag_position;
          keyboard_.TakeEscapePress();
        }
      }
#endif
    }
    // A down over a letterbox or an inactive window never starts a remote drag.
    if (kind == slint::PointerEventKind::Down &&
        (!accepted || !ui_->pressed_mouse_buttons.count(mouse_button))) {
      view.window->invoke_set_remote_button(button, false);
    }
  });
  stream->on_scroll_input([this, &view](float dx, float dy, float x, float y) {
    const bool relative = view.window->get_game_mouse_active();
    if (!AcceptStreamInput(view)) return;
    const bool send = relative ? FlushGameMouseMotion(view)
        : view.sensitivity_capture == StreamView::SensitivityCapture::Active
            ? FlushSensitivityCapture(view)
            : !view.WaitingForSensitivityReentry();
    if (send)
      SendScrollInput(dx, dy, x, y, view.window->get_pointer_shift(),
                      IsPreciseScrollEvent(view.window->window()), relative);
  });
  stream->on_key_input([this, &view](slint::SharedString text, bool pressed,
                              bool control, bool alt, bool shift, bool meta) {
#ifndef __OHOS__
    if (pressed && text == slint::platform::key_codes::Escape) CancelFileDrag(view, true);
#endif
    if (!AcceptStreamInput(view) || !UpdateStreamKeyboardCapture(view)) return;
    SendKeyInput(std::string(text), pressed, control, alt, shift, meta);
  });
  stream->on_keyboard_focus_changed([this, &view](bool focused) {
    SetStreamKeyboardFocus(view, focused);
  });
  stream->on_keyboard_pointer_changed([this, &view] { UpdateStreamKeyboardCapture(view); });
}

void GuiApplication::SetStreamKeyboardFocus(StreamView& view, bool focused, int slot) {
  if (ui_->releasing_input) return;
  const auto& props = view.session;
  const auto& id = props->remote_id_;
  ui::DisplayWindow* display = nullptr;
  if (slot >= 0) {
    const auto it = view.display_windows.find(slot);
    if (it == view.display_windows.end()) return;
    display = &*it->second.window;
  }
  auto& window = display ? display->window() : view.window->window();
  const bool visible = window.is_visible() && !window.is_minimized();
  const bool local_ui = !display && view.window->get_local_input_active();
  focused = focused && visible && props->stream_window_open_ && !props->closing_ && !local_ui &&
      props->connection_status_ == MiniRtcConnectionConnected &&
      (!display || (display->get_control_enabled() &&
                    props->control_mouse_ && !props->view_only_));
#if defined(__APPLE__)
  const bool active = visible && IsStreamWindowActive(window.appkit_view());
#elif defined(_WIN32)
  const auto hwnd = visible ? window.win32_hwnd() : nullptr;
  const bool active = hwnd && GetForegroundWindow() == hwnd;
#endif
#if defined(__APPLE__) || defined(_WIN32)
  if (display) display->set_window_active(active);
  else view.window->set_window_active(active);
  focused = focused && active;
#elif defined(__OHOS__)
  focused = focused && IsHarmonyWindowActive(window);
#else
  focused = focused && (display
      ? display->get_window_active() && display->get_video_input_focused()
      : view.window->get_window_active() && view.window->get_video_input_focused());
#endif
  const bool owns_input = ui_->gallery_control_id.empty() && controlled_remote_id_ == id &&
                          ui_->input_display == slot;
  if (!focused) {
    if (owns_input) {
      UpdateStreamKeyboardFocus(false, local_ui, focus_on_stream_window_,
          [this](bool preserve_local_ui) { ReleaseControl(preserve_local_ui); });
    }
    return;
  }
  if (focus_on_stream_window_ && owns_input) {
    RestoreClipboardFocus(*props);
    return;
  }
  if (!controlled_remote_id_.empty()) ReleaseControl();
  if (!props->display_input_supported_ && props->peer_ &&
      (display || props->legacy_display_input_.Target() >= 0) &&
      !props->legacy_display_input_.Select(props->peer_, display ? slot : props->selected_display_.load()))
    return;
  controlled_remote_id_ = id;
  ui_->input_display = slot;
  focus_on_stream_window_ = true;
#if defined(_WIN32) || defined(__APPLE__)
  // The hook may see the next shortcut before Slint dispatches a pointer leave.
  const auto target = StreamKeyboardTarget(window);
  devices_.SetKeyboardCaptureFilter(target);
  if (display) display->on_keyboard_pointer_inside(target);
  else view.window->on_keyboard_pointer_inside(target);
#ifdef _WIN32
  // A repeat or release can reach Slint before the first native capture tick.
  const auto inherited = [this](slint::SharedString text) {
    if (keyboard_capturer_is_started_) return false;
    const int key = SlintKeyToWindowsVk(std::string(text));
    return !IsKeyboardModifier(key) && !keyboard_.HasWindowPress(key);
  };
  if (display) display->on_ignore_inherited_key(inherited);
  else view.window->on_ignore_inherited_key(inherited);
#endif
#endif
  UpdateStreamKeyboardCapture(view);
#if defined(__linux__) && !defined(__OHOS__)
  keyboard_.SetWaylandSurface(window.wayland_surface());
  if (!keyboard_.UsesWaylandWindow() && IsWaylandSession()) {
    if (!ui_->x11_focus_display) ui_->x11_focus_display = XOpenDisplay(nullptr);
    const auto xid = ActiveX11StreamWindow(ui_->x11_focus_display, window);
    if (xid && X11WindowTitle(ui_->x11_focus_display, xid) ==
                   std::string(display ? display->get_display_title() : view.window->get_session_title())) {
      devices_.SetXWaylandKeyboardWindow(xid);
    }
  }
#endif
  {
    std::unique_lock lock(remote_sessions_mutex_);
    for (const auto& [_, session] : remote_sessions_)
      session->last_focused_stream_ = session == props;
    props->clipboard_focused_ = props->control_mouse_;
  }
  clipboard_.SetInputCaptured(props->control_mouse_ ? props : nullptr);
  if (props->control_mouse_) clipboard_.HandleLocalUpdate();
}

void GuiApplication::RestoreClipboardFocus(RemoteSession& session) {
  // A disconnect can clear clipboard focus between two UI ticks without
  // changing which window owns input.
  if (!session.control_mouse_ || session.view_only_ || session.clipboard_focused_) return;
  {
    std::unique_lock lock(remote_sessions_mutex_);
    if (session.closing_ || session.connection_status_ != MiniRtcConnectionConnected) return;
    session.clipboard_focused_ = true;
  }
  clipboard_.HandleLocalUpdate();
}

bool GuiApplication::UpdateStreamKeyboardCapture(StreamView& view) {
  if (!focus_on_stream_window_ || controlled_remote_id_ != view.session->remote_id_)
    return false;
  const bool inside = ui_->input_display < 0 ? view.window->invoke_keyboard_pointer_inside()
      : view.display_windows.at(ui_->input_display).window->invoke_keyboard_pointer_inside();
  const bool capture = view.session->control_mouse_ && inside;
  if (std::exchange(start_keyboard_capturer_, capture) && !capture) {
    devices_.StopKeyboardCapturer();
    keyboard_.ForceReleasePressedKeys();
  }
#ifdef __APPLE__
  if (capture && !keyboard_.MacRelayActive()) devices_.UpdateMacRelayTarget(true);
#endif
  return capture;
}

bool GuiApplication::AcceptStreamInput(StreamView& view, int slot) {
  SetStreamKeyboardFocus(view, true, slot);
  return !ui_->releasing_input && focus_on_stream_window_ && ui_->input_display == slot &&
         view.session->control_mouse_ && !view.session->view_only_ &&
         controlled_remote_id_ == view.session->remote_id_;
}

bool GuiApplication::RequestWindowFullscreen(StreamView& view) {
  // A shortcut can be the first input after switching between session windows.
  SetStreamKeyboardFocus(view, true);
  if (ui_->releasing_input || !focus_on_stream_window_ || ui_->input_display >= 0 || !ui_->gallery_control_id.empty() ||
      controlled_remote_id_ != view.session->remote_id_ || view.window->get_local_input_active() ||
      !view.window->invoke_keyboard_pointer_inside() ||
      (keyboard_capturer_is_started_ && !keyboard_capturer_uses_window_events_)) return false;
  devices_.RequestFullscreenToggle();
  return true;
}

bool GuiApplication::WindowFullscreenKeyDown() {
#if defined(_WIN32) || defined(__APPLE__)
  auto* view = FindStreamView(controlled_remote_id_);
  if (!view || !ui_->gallery_control_id.empty()) return false;
#if defined(_WIN32)
  return ui_->window_shortcut.InProgress(view->window->window().win32_hwnd());
#else
  return IsStreamWindowFullscreenKeyDown(view->window->window().appkit_view());
#endif
#else
  return false;
#endif
}

void GuiApplication::SyncStreamKeyboardFocus() {
#if defined(__OHOS__)
  ui_->main->set_window_active(IsHarmonyWindowActive(ui_->main->window()));
  ui_->wall->set_window_active(IsHarmonyWindowActive(ui_->wall->window()));
#endif
  if (!ui_->gallery_control_id.empty()) {
#if defined(__APPLE__)
    if (!IsGalleryWindowActive()) ReleaseControl();
#elif defined(_WIN32)
    if (GetForegroundWindow() != ui_->wall->window().win32_hwnd()) ReleaseControl();
#elif defined(__OHOS__)
    if (!IsHarmonyWindowActive(ui_->wall->window())) ReleaseControl();
#endif
  }
  for (auto& [_, view] : ui_->streams) {
#if defined(__OHOS__)
    view.window->set_window_active(IsHarmonyWindowActive(view.window->window()));
#endif
    SetStreamKeyboardFocus(view, true);
    for (auto& [slot, display] : view.display_windows) SetStreamKeyboardFocus(view, true, slot);
  }
}

GuiApplication::StreamView* GuiApplication::FindStreamView(const std::string& id) {
  if (!ui_) return nullptr;
  auto it = ui_->streams.find(id);
  return it == ui_->streams.end() ? nullptr : &it->second;
}

void GuiApplication::SyncStreamCursor(StreamView& view) {
  auto& stream = view.window;
  const auto& props = view.session;
  HostPlatform platform;
  {
    std::lock_guard lock(props->remote_version_mutex_);
    platform = props->remote_platform_;
  }
  const bool use_remote_cursor = config_center_->UseRemoteCursor();
  auto shape = RemoteCursorShape::default_cursor;
  bool active = false;
  bool suppressed = false;
  CursorState state{};
  uint64_t id = 0;
  std::shared_ptr<const CapturedCursorImage> bitmap;
  {
    std::lock_guard lock(props->remote_cursor_state_mutex_);
    if (props->connection_status_ == MiniRtcConnectionConnected && props->remote_cursor_state_received_) {
      state = props->remote_cursor_state_;
      active = use_remote_cursor;
      if (active) shape = props->cursor_presentation_.Resolve(SDL_GetTicks(), platform);
      suppressed = CursorPresentation::SuppressCursor(state, shape);
      if (active && !suppressed && state.visible &&
          (state.render_mode == CursorRenderMode::separate ||
           state.render_mode == CursorRenderMode::legacy)) {
        id = state.image_id;
        if (const auto* image = props->cursor_images_.Find(id)) bitmap = *image;
      }
    }
  }
  view.native_cursor_bitmap = bitmap;
  view.native_cursor_image_id = id;
  if (props->connection_status_ == MiniRtcConnectionConnected) {
    view.UpdateNativeCursorWindow();
  } else {
    view.DetachNativeCursor();
  }
  stream->set_use_remote_cursor(use_remote_cursor);
  stream->set_remote_cursor_active(active && props->control_mouse_);
  stream->set_remote_cursor_shape(static_cast<int>(shape));
  stream->set_remote_cursor_suppressed(suppressed && props->control_mouse_);
  const bool was_bitmap = stream->get_remote_cursor_use_bitmap();

  int frame_width, frame_height;
  {
    std::lock_guard lock(props->video_frame_mutex_);
    frame_width = props->video_width_;
    frame_height = props->video_height_;
  }
  stream->set_remote_cursor_frame_width(frame_width);
  stream->set_remote_cursor_frame_height(frame_height);

  if (bitmap && bitmap != view.stream_cursor_pixels.lock()) {
    const auto* texture = view.cursor_textures.Find(id);
    if (!texture || texture->pixels.lock() != bitmap) {
      view.cursor_textures.Insert(id, MakeCursorTexture(bitmap));
      texture = view.cursor_textures.Find(id);
    } else {
      view.cursor_textures.Touch(id);
    }
    stream->set_remote_cursor_image(texture->image);
    stream->set_remote_cursor_bitmap_scale(texture->bitmap_scale);
    stream->set_remote_cursor_image_width(bitmap->width);
    stream->set_remote_cursor_image_height(bitmap->height);
    stream->set_remote_cursor_hotspot_x(bitmap->hotspot_x);
    stream->set_remote_cursor_hotspot_y(bitmap->hotspot_y);
    view.stream_cursor_pixels = bitmap;
  } else if (!bitmap && was_bitmap) {
    stream->set_remote_cursor_image({});
    view.stream_cursor_pixels.reset();
  }
  stream->set_remote_cursor_use_bitmap(bool(bitmap));
  const auto host = HostCursorPositionFor(state, bool(bitmap));
  const auto host_position = [&](int slot, bool separate) {
    ui::HostCursorPosition position{};
    position.valid = separate && !suppressed && slot >= 0 && host.display_id == slot;
    position.x = host.x;
    position.y = host.y;
    return position;
  };
  const auto& legacy = props->legacy_display_input_;
  const int main_slot = props->selected_display_.load();
  stream->set_host_cursor(host_position(main_slot, legacy.Target() < 0 || legacy.Target() == main_slot));
  view.SyncNativeCursor();

  for (auto& [slot, display] : view.display_windows) {
    auto& window = display.window;
    const bool legacy_primary = legacy.Target() == slot && legacy.Ready();
    const bool separate = props->separate_display_cursor_supported_ || legacy_primary;
    // Old hosts compose the independent stream. A focus-driven legacy primary
    // instead follows the cursor mode reported on the session's mouse channel.
    window->set_suppress_local_cursor(separate ? suppressed : props->display_input_supported_.load());
    window->set_remote_cursor_shape(separate ? static_cast<int>(shape) : 0);
    window->set_host_cursor(host_position(slot, separate));
    if (separate && bitmap) {
      if (display.cursor_pixels.lock() != bitmap) {
        window->set_remote_cursor_image(stream->get_remote_cursor_image());
        window->set_remote_cursor_bitmap_scale(stream->get_remote_cursor_bitmap_scale());
        window->set_remote_cursor_hotspot_x(bitmap->hotspot_x);
        window->set_remote_cursor_hotspot_y(bitmap->hotspot_y);
        display.cursor_pixels = bitmap;
      }
    } else if (window->get_remote_cursor_image().size().width > 0) {
      window->set_remote_cursor_image({});
      display.cursor_pixels.reset();
    }
    SyncWindowCursor(window, display.native_cursor_window, bitmap.get(), id);
  }
}

void GuiApplication::SyncStreamWindows() {
  std::map<std::string, std::shared_ptr<RemoteSession>> open;
  {
    std::shared_lock lock(remote_sessions_mutex_);
    for (const auto& [id, session] : remote_sessions_)
      if (!session->closing_ && session->stream_window_open_ && session->was_connected_)
        open.emplace(id, session);
  }
  for (auto it = ui_->streams.begin(); it != ui_->streams.end();) {
    auto session = open.find(it->first);
    if (session != open.end() && session->second == it->second.session) {
      ++it;
      continue;
    }
    if (ui_->gallery_control_id.empty() && controlled_remote_id_ == it->first)
      ReleaseControl();
    if (!it->second.display_windows.empty()) {
      for (auto& [_, display] : it->second.display_windows) display.Hide();
      SyncDisplayWindows(it->second);
    }
    it->second.SaveSize(*config_center_);
    it = ui_->streams.erase(it);
  }
  for (const auto& [id, session] : open) {
    auto [it, created] = ui_->streams.try_emplace(id, session);
    if (created) InitializeStreamWindow(it->second);
    SyncStreamWindow(it->second);
  }
}

void GuiApplication::InitializeStreamWindow(StreamView& view) {
  auto& stream = view.window;
  ui_theme::Apply(stream, config_center_->GetThemePreference());
  // A DeskHub preview starts without input. Opening its control window
  // promotes it to interactive use unless the user chose view-only mode.
  if (view.session->wall_managed_ && !view.session->view_only_) {
    view.session->control_mouse_ = true;
    view.session->enable_mouse_control_ = true;
    if (ui_->gallery_control_id == view.session->remote_id_)
      ui_->gallery_previous_mouse_control = true;
  }
  if (const auto& direct = view.session->lan_session_) {
    view.endpoint = lan::FormatEndpoint(direct->target.address, direct->target.port);
    // LAN permits simultaneous connections to the same address. Give each
    // window a stable title even when the other connection closes first.
    for (const auto& [_, other] : ui_->streams)
      if (&view != &other && other.endpoint == view.endpoint)
        view.endpoint_window_number = std::max(view.endpoint_window_number,
                                               other.endpoint_window_number + 1);
  } else {
    view.endpoint = FormatPeerId(view.session->remote_id_.c_str());
  }
#if defined(__linux__) && !defined(__OHOS__)
  stream->window().set_xdg_app_id("crossdesk-remote-control");
  ui_->ConfigureLinuxTitlebar(stream, use_x11_custom_titlebar_);
#endif
#if defined(_WIN32)
  InitializeWindowsStreamTitlebar(stream);
  stream->set_fullscreen_shortcut_label("Ctrl+Alt+F");
#elif defined(__APPLE__)
  stream->set_fullscreen_shortcut_label("Globe+F");
#endif
  stream->set_control_hand_cursor_supported(SupportsControlHandCursor(ui_->main->window()));
  RegisterFontAwesome(stream->window());
  ui_localization::ApplyStreamWindowStrings(stream, localization_language_index_);
  stream->set_display_full_names(view.display_model);
  stream->set_displays(view.display_tab_model);
  stream->set_remote_resolutions(view.resolution_model);
  stream->set_stats_rows(view.stats_model);
  stream->set_native_cursor_supported(kHasNativeStreamCursor);
  BindStreamCallbacks(view);
  {
    std::lock_guard lock(view.session->remote_cursor_state_mutex_);
    view.session->refresh_cursor_image_ =
        [this, weak = slint::ComponentWeakHandle(stream), id = view.session->remote_id_] {
          slint::invoke_from_event_loop([this, weak, id] {
            if (auto handle = weak.lock()) {
              if (auto* stream_view = FindStreamView(id);
                  stream_view && &*stream_view->window == &**handle)
                SyncStreamCursor(*stream_view);
            }
          });
        };
  }
  view.presenter.PrepareWindow(stream, [this, &view] {
    NotifyVideoFrameReady(*view.session);
  });
  view.session->SetVideoRenderer(view.renderer);
  if (stream->get_custom_titlebar()) view.normal_size.height += kStreamTitlebarLogicalHeight;
  if (auto saved = config_center_->GetStreamWindowSize(view.session->device_preference_key_))
    view.normal_size = *saved;
  // Windows waits for the native frame to fit the saved size to the monitor's work area.
#if !defined(_WIN32)
  stream->window().set_size(slint::LogicalSize({
      static_cast<float>(view.normal_size.width), static_cast<float>(view.normal_size.height)}));
#endif
}

void GuiApplication::SetStreamFullscreen(StreamView& view, bool fullscreen) {
  auto& stream = view.window;
#if !defined(__APPLE__)
  stream->set_fullscreen_enabled(fullscreen);
#endif
  auto& window = stream->window();
  window.request_redraw();
#if defined(_WIN32)
  view.windows_fullscreen.Set(*stream, fullscreen);
#else
  window.set_fullscreen(fullscreen);
#endif
#if defined(__APPLE__)
  NotifyVideoFrameReady(*view.session);
#endif
}

void GuiApplication::SyncSessionUnlock(StreamView& view) {
  using unlock::Step;
  auto& state = view.session->unlock_;
  std::shared_ptr<unlock::Password> automatic;
  bool prompt = false, linux_host = false, allow_blank = false, confirm_blank = false;
  std::string confirm_account, notice;
  {
    std::lock_guard lock(state.mutex);
    linux_host = state.offer.IsLinux();
    allow_blank = state.offer.allow_blank;
    if (!view.session->CanPromptForSessionUnlock() ||
        ((state.step == Step::loading || state.step == Step::prompt || state.step == Step::submitted) &&
          unlock::Clock::now() >= state.deadline)) {
      if (state.step != Step::idle) state.step = Step::done;
      state.to_save.reset();
    }
    if (state.step == Step::offered && !view.unlock_lookup.valid()) {
      state.step = Step::loading;
      view.lookup_nonce = state.offer.nonce;
      const auto history = view.session->history_store_->UnlockHistoryKey(view.session->DeviceRecordId());
      std::packaged_task<std::shared_ptr<unlock::SavedPassword>()> task([history, target = state.target, allow_blank] {
        return unlock::LookupPassword(history, target, allow_blank);
      });
      view.unlock_lookup = task.get_future();
      std::thread(std::move(task)).detach();
    }
    if (view.unlock_lookup.valid() && view.unlock_lookup.wait_for(0ms) == std::future_status::ready) {
      auto value = view.unlock_lookup.get();
      if (state.step == Step::loading && state.offer.nonce == view.lookup_nonce) {
        state.step = Step::prompt;
        state.saved = std::move(value);
        if (!state.saved->confirm && state.saved->password.HasValue()) {
          automatic = std::make_shared<unlock::Password>();
          automatic->text = state.saved->password.text;
          automatic->blank = state.saved->password.blank;
        }
      }
    }
    if (state.step == Step::accepted || state.step == Step::rejected) {
      const bool accepted = state.step == Step::accepted;
      if (state.saved && (state.to_save || state.saved->password.HasValue())) {
        std::packaged_task<bool()> task([saved = state.saved, value = std::move(state.to_save), accepted] {
          return unlock::FinishPassword(*saved, accepted, value.get());
        });
        view.unlock_saved = task.get_future();
        std::thread(std::move(task)).detach();
      }
      state.to_save.reset();
      if (!accepted) state.notice = linux_host ? "Linux 拒绝了密码，请在远端登录界面重试。"
                                             : "Windows 拒绝了账号密码。请关闭此提示，在远端登录界面重试或选择 PIN。";
      state.step = Step::done;
    }
    if (view.unlock_saved.valid() && view.unlock_saved.wait_for(0ms) == std::future_status::ready &&
        !view.unlock_saved.get()) state.notice = "无法保存密码，请检查系统凭据库后重试。";
    prompt = state.step == Step::prompt && !automatic;
    if (prompt && state.saved && state.saved->confirm) {
      confirm_blank = state.saved->password.blank;
      const auto& account = state.offer.account;
      confirm_account = linux_host ? account.substr(account.find(':', 6) + 1) : account;
    }
    if (state.step == Step::done) state.saved.reset();
    notice = state.notice;
  }
  if (automatic) SubmitSessionUnlock(view.session, std::move(automatic), false);
  auto window = view.window;
  if (prompt || !notice.empty()) {
    window->set_session_unlock_confirm_label(UiText(localization::Literal(linux_host ? "确认使用已填写的密码解锁此 Linux 账号" : "确认使用已填写的密码解锁此 Windows 账号", localization_language_index_)));
    window->set_session_unlock_password_label(UiText(localization::Literal(linux_host ? "Linux 账号密码" : "Windows 账号密码", localization_language_index_)));
    window->set_session_unlock_blank_label(allow_blank ?
        UiText(localization::Literal("此账号未设置密码", localization_language_index_)) : slint::SharedString{});
    window->set_session_unlock_pin_label(linux_host ? slint::SharedString{} :
        UiText(localization::Literal("在 Windows 登录界面使用 PIN", localization_language_index_)));
    window->set_session_unlock_title(UiText(localization::Literal(linux_host ? "远端 Linux 已锁屏" : "远端 Windows 已锁屏", localization_language_index_)));
    window->set_session_unlock_remember_label(UiText(localization::Literal("下次直接登录", localization_language_index_)));
    window->set_session_unlock_submit_label(UiText(localization::Literal("解锁", localization_language_index_)));
  }
  window->set_session_unlock_notice(notice.empty() ? slint::SharedString{} :
      UiText(localization::Literal(notice.c_str(), localization_language_index_)));
  window->set_session_unlock_confirm_account(UiText(confirm_account));
  window->set_session_unlock_confirm_blank(confirm_blank);
  window->set_session_unlock_prompt(prompt);
}

void GuiApplication::BindDisplayWindowInput(StreamView& view, int slot) {
  auto& display = view.display_windows.at(slot);
  auto& window = display.window;
  ui_theme::Apply(window, config_center_->GetThemePreference());
  RegisterFontAwesome(window->window());
  window->set_show_display_tab(true);
  ui_localization::ApplyStreamWindowStrings(window, localization_language_index_);
  window->on_toggle_fullscreen([&display] {
    auto& native = display.window->window();
#if defined(__APPLE__)
    ToggleMacDisplayWindowFullscreen(native.appkit_view());
#else
    native.set_fullscreen(!native.is_fullscreen());
#endif
  });
#if defined(_WIN32)
  InitializeWindowsStreamTitlebar(window);
#elif defined(__linux__) && !defined(__OHOS__)
  window->window().set_xdg_app_id("crossdesk-remote-control");
  ui_->ConfigureLinuxTitlebar(window, use_x11_custom_titlebar_);
  window->on_stream_title_drag([&display](int phase, float x, float y) {
    DragWindow(display.window, phase, x, y, display.drag);
  });
#endif
#if defined(_WIN32) || (defined(__linux__) && !defined(__OHOS__))
  window->on_minimize_stream_window([&display] { display.window->window().set_minimized(true); });
  window->on_toggle_maximize_stream_window([&display] {
    auto& native = display.window->window();
    native.set_maximized(!native.is_maximized());
  });
  window->on_close_stream_window([&display] { display.Hide(); });
#endif
  window->window().on_close_requested([&display] {
    display.DetachCursor();
    return slint::CloseRequestResponse::HideWindow;
  });
  window->on_native_cursor_changed([&view, &display] {
    SyncWindowCursor(display.window, display.native_cursor_window,
                     view.native_cursor_bitmap.get(), view.native_cursor_image_id);
  });
  window->on_keyboard_focus_changed([this, &view, slot](bool focused) {
    SetStreamKeyboardFocus(view, focused, slot);
  });
  window->on_pointer_input([this, &view, slot](slint::PointerEventButton button,
      slint::PointerEventKind kind, float x, float y, bool shift) {
    if (kind == slint::PointerEventKind::Cancel) {
      if (controlled_remote_id_ == view.session->remote_id_ && ui_->input_display == slot)
        ReleasePressedMouseButtons();
    } else if (AcceptStreamInput(view, slot)) {
      SendPointerInput(static_cast<int>(button), static_cast<int>(kind), x, y, shift);
    }
  });
  window->on_scroll_input([this, &view, slot](float dx, float dy, float x, float y, bool shift) {
    if (AcceptStreamInput(view, slot))
      SendScrollInput(dx, dy, x, y, shift,
                      IsPreciseScrollEvent(view.display_windows.at(slot).window->window()));
  });
  window->on_key_input([this, &view, slot](slint::SharedString text, bool pressed,
      bool control, bool alt, bool shift, bool meta) {
    if (AcceptStreamInput(view, slot) && UpdateStreamKeyboardCapture(view))
      SendKeyInput(std::string(text), pressed, control, alt, shift, meta);
  });
}

bool GuiApplication::SwitchStreamDisplay(StreamView& view, int slot) {
  const auto& props = view.session;
  if (!props->peer_ || props->closing_ ||
      props->connection_status_ != MiniRtcConnectionConnected || slot < 0) return false;
  bool reliable;
  {
    std::lock_guard lock(props->remote_version_mutex_);
    if (slot >= static_cast<int>(props->display_info_list_.size()) || view.display_windows.contains(slot)) return false;
    // Legacy hosts announce their displays and receive display_id on "data".
    reliable = props->remote_host_info_received_;
  }
  if (controlled_remote_id_ == props->remote_id_) ReleasePressedInput();
  RemoteAction action{};
  action.type = ControlType::display_id;
  action.d = slot;
  const auto& channel = reliable ? props->control_data_label_ : props->data_label_;
  const auto send = reliable ? MiniRtcSendReliableDataFrame : MiniRtcSendDataFrame;
  if (!props->display_input_supported_ && props->legacy_display_input_.Target() >= 0) {
    if (!props->legacy_display_input_.Select(props->peer_, slot)) return false;
  } else {
    const auto message = action.to_json();
    if (send(props->peer_, message.data(), message.size(), channel.c_str()) != 0) return false;
  }
  LOG_DEBUG("Requested display {} for {} on {}", slot + 1, props->remote_id_, channel);
  view.detach_after_switch.reset();
  props->display_windows_.Request(slot);
  props->first_frame_retry_ = {};
  return true;
}

void GuiApplication::SyncDisplayWindows(StreamView& view) {
  auto& session = *view.session;
  const bool available = session.display_windows_supported_ && !session.closing_ &&
      session.connection_status_ == MiniRtcConnectionConnected;
  auto& legacy_input = session.legacy_display_input_;
  const bool reset = session.display_subscription_reset_.exchange(false);
  if (legacy_input.Target() >= 0 && (!available || session.display_input_supported_ || reset))
    legacy_input.Reset();
  if (reset) {
    view.subscribed_displays.clear();
    view.detach_after_switch.reset();
    if (view.display_windows.empty()) session.display_windows_.Reset();
  }
  const auto now = std::chrono::steady_clock::now();
  const auto selection = session.display_windows_.Poll(now);
  if (session.selected_display_ != selection.current) {
    if (controlled_remote_id_ == session.remote_id_ && ui_->input_display < 0)
      ReleasePressedInput();
    session.selected_display_ = selection.current;
    view.resolution_choices = {};
    view.window->global<ui::RemoteCursor>().invoke_reset();
    std::lock_guard lock(session.remote_cursor_state_mutex_);
    session.cursor_presentation_ = {};
  }
  if (view.detach_after_switch && selection.pending < 0) {
    const auto [slot, replacement] = *view.detach_after_switch;
    view.detach_after_switch.reset();
    const auto tab = std::find(view.tab_displays.begin(), view.tab_displays.end(), slot);
    if (available && replacement == selection.current && tab != view.tab_displays.end())
      view.window->invoke_open_display_window(int(tab - view.tab_displays.begin()));
  }
  if (view.display_windows.empty() && view.subscribed_displays.empty() && legacy_input.Target() < 0) return;
  bool physical_displays_off;
  {
    std::lock_guard lock(session.privacy_status_mutex_);
    physical_displays_off = session.privacy_status_received_ &&
        session.privacy_status_.physical_displays_off && SDL_GetTicks() - session.privacy_status_tick_ <= 5000;
  }
  size_t count;
  {
    std::lock_guard lock(session.remote_version_mutex_);
    count = session.display_info_list_.size();
  }
  const int active = session.selected_display_.load();
  const int selected = active < int(count) ? active : 0;
  std::vector<int> requested;
  for (auto it = view.display_windows.begin(); it != view.display_windows.end();) {
    const auto slot = it->first;
    auto& display = it->second;
    if (!available || size_t(slot) >= count || slot == selected ||
        !display.window->window().is_visible()) {
      if (controlled_remote_id_ == session.remote_id_ && ui_->input_display == slot)
        ReleaseControl();
      display.Hide();
      session.display_windows_.Close(slot);
      it = view.display_windows.erase(it);
      continue;
    }
    ++it;
    auto& native = display.window->window();
#if defined(__APPLE__)
    display.window->set_fullscreen_enabled(IsStreamWindowFullscreen(native.appkit_view()));
#else
    display.window->set_fullscreen_enabled(native.is_fullscreen());
    display.window->set_window_maximized(native.is_maximized());
#endif
#if defined(_WIN32)
    if (display.window->get_windows_titlebar() && native.win32_hwnd() &&
        !ConfigureWindowsStreamTitlebar(display.window))
      display.window->set_windows_titlebar(false);
    if (!display.window->get_windows_titlebar()) ConfigureWindowsNativeTitlebar(display.window);
#endif
    auto& frame = *display.frame;
    const bool visible = !display.window->window().is_minimized();
    const bool was_visible = frame.visible.exchange(visible);
    if (visible && !was_visible) {
      display.presenter.Invalidate();
      display.visible_since = now;
      display.first_frame_retry = {};
    }
    if (visible && (display.presenter.EnsureAttached() || !was_visible)) frame.MarkDirty();
    if (!physical_displays_off && !display.window->get_display_off_text().empty()) {
      display.visible_since = now;
      display.first_frame_retry = {};
      display.window->set_status(UiText(localization::receiving_screen[localization_language_index_]));
    }
    display.window->set_display_off_text(physical_displays_off
        ? UiText(localization::Literal("隐私屏已关闭实体显示器，请在主窗口查看桌面。", localization_language_index_))
        : slint::SharedString{});
    display.window->set_control_enabled(visible &&
        session.control_mouse_ && !session.view_only_ && display.window->get_display_status().empty() &&
        display.window->get_has_frame());
    const bool owns_input = controlled_remote_id_ == session.remote_id_ &&
        ui_->gallery_control_id.empty() && ui_->input_display == slot && focus_on_stream_window_;
    display.window->set_owns_pointer(owns_input);
    auto handle = visible ? NativeCursorWindow(display.window->window()) : nullptr;
    if (handle != display.native_cursor_window) {
      if (display.native_cursor_window) ClearNativeStreamCursor(display.native_cursor_window);
      display.native_cursor_window = handle;
      display.window->set_native_cursor_active(false);
      display.window->set_native_cursor_transparent(false);
    }
    if (!visible) continue;
    requested.push_back(slot);
    std::unique_lock lock(frame.mutex, std::try_to_lock);
    if (!lock) continue;
    const auto updated = frame.updated;
    lock.unlock();
    const bool stalled = now - updated > std::chrono::seconds(4);
    const bool waiting = updated < display.visible_since || !display.window->get_has_frame() || stalled;
    const bool paused = session.preview_subscription_supported_ && session.preview_requested_.fps == 0;
    if (display.first_frame_retry.Due(waiting && !physical_displays_off && !paused, now))
      RequestDisplayKeyFrame(session, slot);
    if (stalled) {
      display.window->set_status(UiText(localization::receiving_screen[localization_language_index_]));
    }
  }
  if (legacy_input.Target() >= 0 && session.peer_) {
    const bool owns_input = controlled_remote_id_ == session.remote_id_ && ui_->gallery_control_id.empty();
    const int target = owns_input && ui_->input_display >= 0 && session.control_mouse_ && !session.view_only_
        ? ui_->input_display : selection.pending >= 0 ? selection.pending : selected;
    legacy_input.Select(session.peer_, target);
    if (!session.control_mouse_ || session.view_only_) legacy_input.DiscardPending();
    legacy_input.Flush(session.peer_);
    if (view.display_windows.empty() && legacy_input.Ready()) legacy_input.Reset();
  }
  // Another controller can move the shared capture at any time. Pin our
  // visible main view even if every detached window is minimized. The host
  // skips independent capture of whichever slot it is already broadcasting.
  if (!view.display_windows.empty() && view.Visible() &&
      selected >= 0 && selected < int(count) && selected < kMaxResolutionDisplays)
    requested.insert(std::lower_bound(requested.begin(), requested.end(), selected), selected);
  if (!available) {
    view.subscribed_displays.clear();
    session.display_windows_.Reset();
  } else if (requested != view.subscribed_displays && session.peer_ &&
             now >= view.retry_display_subscription) {
    RemoteAction action{};
    action.type = ControlType::display_windows;
    action.window_displays = requested;
    action.separate_display_cursor = true;
    const auto message = action.to_json();
    if (MiniRtcSendReliableDataFrame(session.peer_, message.data(), message.size(),
                                     session.control_data_label_.c_str()) == 0)
      view.subscribed_displays = std::move(requested);
    else
      view.retry_display_subscription = now + std::chrono::milliseconds(250);
  }
  if (view.display_windows.empty() && view.subscribed_displays.empty())
    session.display_windows_.Unsubscribed();
}

void GuiApplication::SyncStreamDisplayTabs(StreamView& view, bool connected) {
  auto& stream = view.window;
  const auto& props = view.session;
  std::vector<slint::SharedString> displays;
  std::vector<slint::SharedString> tab_labels;
  view.tab_displays.clear();
  int selected = -1;
  std::vector<DisplayInfo> display_info;
  {
    std::lock_guard lock(props->remote_version_mutex_);
    const char* reason = props->display_windows_reported_ ? "设备不支持" : "被控端版本过低，请升级到最新版本。";
    if (!connected || props->closing_) reason = "未连接";
    stream->set_display_window_disabled_hint(UiText(localization::Literal(reason, localization_language_index_)));
    display_info = props->display_info_list_;
  }
  displays.reserve(display_info.size());
  tab_labels.reserve(display_info.size());
  for (size_t index = 0; index < display_info.size(); ++index) {
    const auto& name = display_info[index].name;
    auto full_name = UiText(localization::FormatDisplayLabel(index, name, localization_language_index_));
    const auto& type = name == kCrossDeskVirtualDisplayName
        ? localization::Literal("虚拟屏", localization_language_index_)
        : localization::display_screen[localization_language_index_];
    auto tab_label = UiText(type + " " + std::to_string(index + 1));
    if (auto detached = view.display_windows.find(int(index)); detached != view.display_windows.end()) {
      auto& window = detached->second.window;
      auto title = full_name + " — " + stream->get_session_title();
      if (!props->control_mouse_ || props->view_only_)
        title = title + " · " + stream->global<ui::StreamStrings>().get_view_only();
#if defined(__APPLE__)
      if (!detached->second.titlebar_ready || window->get_display_title() != title) {
        detached->second.titlebar_ready = ConfigureDetachedDisplayTab(
            window->window().appkit_view(), std::string(tab_label), std::string(full_name),
            std::string(window->global<ui::StreamStrings>().get_fullscreen_window()));
        window->set_show_display_tab(!detached->second.titlebar_ready);
      }
#endif
      window->set_display_label(tab_label);
      window->set_display_full_name(full_name);
      window->set_display_title(title);
      continue;
    }
    if (props->selected_display_ == int(index)) selected = int(view.tab_displays.size());
    view.tab_displays.push_back(int(index));
    tab_labels.emplace_back(std::move(tab_label));
    displays.emplace_back(std::move(full_name));
  }
  const bool can_open = connected && !props->closing_ && props->display_windows_supported_ &&
                        view.tab_displays.size() > 1;
  stream->set_display_windows_supported(can_open);
#if defined(__APPLE__)
  auto* metal = dynamic_cast<MacMetalVideoRenderer*>(view.renderer.get());
  const bool native_tabs = metal && metal->IsAttached();
  const auto& strings = stream->global<ui::StreamStrings>();
  const auto open_label = strings.get_open_display_window();
  const auto open_help = can_open ? strings.get_display_window_quality_hint() : stream->get_display_window_tooltip();
  if (native_tabs &&
      (stream->get_native_display_tabs() != native_tabs || view.titlebar_labels != tab_labels ||
       view.titlebar_full_names != displays ||
       view.titlebar_open_label != open_label ||
       view.titlebar_open_help != open_help || view.titlebar_can_open != can_open)) {
    view.titlebar_labels = tab_labels;
    view.titlebar_full_names = displays;
    view.titlebar_selection = selected;
    view.titlebar_open_label = open_label;
    view.titlebar_open_help = open_help;
    view.titlebar_can_open = can_open;
    metal->SetDisplayTabs(std::vector<std::string>(tab_labels.begin(), tab_labels.end()),
        std::vector<std::string>(displays.begin(), displays.end()),
        selected, can_open, std::string(open_label), std::string(open_help),
        [weak = slint::ComponentWeakHandle(stream)](int index, bool open) {
          if (auto window = weak.lock()) (*window)->invoke_activate_display_tab(index, open);
        });
  } else if (native_tabs && view.titlebar_selection != selected) {
    view.titlebar_selection = selected;
    metal->SetSelectedDisplayTab(selected);
  }
  const auto hover = native_tabs && view.Visible() && !stream->get_fullscreen_transitioning()
      ? metal->HoveredDisplayTab() : MacMetalVideoRenderer::DisplayTabHover{};
  stream->set_native_display_hint_x(hover.x);
  stream->set_native_display_hint_y(hover.y);
  stream->set_native_display_hint_label(hover.label_index);
  stream->set_native_display_tabs(native_tabs);
#endif
  ui::UpdateModelRows(*view.display_model, std::move(displays));
  ui::UpdateModelRows(*view.display_tab_model, std::move(tab_labels));
  stream->set_selected_display(selected);
}

void GuiApplication::SyncStreamWindow(StreamView& view) {
  SyncSessionUnlock(view);
  auto& stream = view.window;
  const auto& props = view.session;
  const auto name = SessionDisplayName(props->remote_id_);
  auto title = "CrossDesk — " + (name.empty() ? view.endpoint : name + " (" + view.endpoint + ")");
  if (view.endpoint_window_number > 1) title += " #" + std::to_string(view.endpoint_window_number);
  stream->set_session_title(UiText(title));
#if _WIN32
  ConfigureWindowsStreamTaskbar(stream->window().win32_hwnd());
  ConfigureWindowsFileDrop(stream->window().win32_hwnd(), view.windows_file_drop);
  ConfigureWindowsWindowIcons(stream->window().win32_hwnd());
#elif defined(__APPLE__)
  if (view.chrome_attempts > 0) {
    if (ConfigureStreamWindowLiveResize(stream->window().appkit_view(),
            [weak = slint::ComponentWeakHandle(stream), session = std::weak_ptr(props)](bool active) {
              if (auto handle = weak.lock()) {
                (*handle)->set_fullscreen_transitioning(active);
                if (!active) {
                  StreamView::ApplyMacWindowState(**handle);
                  if (auto props = session.lock()) props->frame_dirty_.store(true);
                }
                return (*handle)->get_native_video_enabled();
              }
              return false;
            }, [this, id = props->remote_id_] {
              auto* view = FindStreamView(id);
              return view && RequestWindowFullscreen(*view);
            })) {
      view.chrome_attempts = 0;
    } else {
      --view.chrome_attempts;
    }
  }
#endif
  const bool attached_now = view.presenter.EnsureAttached();
#if defined(__APPLE__)
  if (attached_now) stream->set_native_display_tabs(false);
#endif
  const MiniRtcConnectionStatus status = props->connection_status_.load();
  SyncDisplayWindows(view);
  SyncStreamDisplayTabs(view, status == MiniRtcConnectionConnected);
  if (view.position_attempts > 0 && NativeWindowReady(stream->window())) {
    if (PositionWindowAtCenter(stream->window(), ui_->main->window(),
            view.normal_size.width, view.normal_size.height))
      --view.position_attempts;
    else
      view.position_attempts = 0;
    if (view.position_attempts == 0) {
      stream->show();
      if (remote_display_settings_.GetToolbarPreferences(props->device_preference_key_).fullscreen &&
          !view.Fullscreen())
        SetStreamFullscreen(view, true);
    }
  }
  const bool visible = view.Visible();
  const bool became_visible = visible && !view.was_visible;
  if (became_visible) view.presenter.Invalidate();
  if (attached_now || became_visible) {
    NotifyVideoFrameReady(*props);
  }
  view.was_visible = visible;
  std::optional<bool> lock_result;
  std::optional<bool> lock_policy;
  bool other_controllers = false;
  bool lock_pending = false;
  bool remote_update_available = false;
  std::optional<bool> remote_service_available;
  bool wayland_share_ended = false;
  std::string remote_version;
  HostPlatform remote_platform = HostPlatform::Unknown;
  if (status == MiniRtcConnectionConnected) {
    std::lock_guard lock(props->remote_version_mutex_);
    lock_policy = props->lock_on_disconnect_;
    other_controllers = props->other_controllers_connected_;
    lock_result = props->disconnect_lock_request_.TakeResult();
    lock_pending = props->disconnect_lock_request_.id != 0;
    remote_platform = props->remote_platform_;
    remote_service_available = props->remote_service_available_;
    if (props->net_traffic_stats_button_pressed_) remote_version = props->remote_app_version_;
    wayland_share_ended = props->wayland_share_ended_;
    // Wait for host_info: a version still in transit is not a legacy peer.
    if (props->remote_host_info_received_ && !props->remote_update_dismissed_) {
      remote_update_available = props->remote_app_version_.empty() ||
          (update_checker_->latest() &&
           AvailableAppUpdate(props->remote_app_version_,
                              *update_checker_->latest()).has_value());
    }
  }
  stream->set_automatic_disconnect_lock(lock_policy == true);
  stream->set_manual_disconnect_lock(lock_policy == false && !props->view_only_);
  stream->set_other_controllers_connected(other_controllers);
  stream->set_disconnect_lock_pending(lock_pending);
  if (lock_result == true) {
    DisconnectSession(props->remote_id_);
    return;
  }
  if (lock_result == false) {
    stream->set_disconnect_lock_failed(true);
    stream->invoke_open_disconnect_menu();
  }
  stream->set_remote_update_visible(remote_update_available);
#ifndef __OHOS__
  const bool game_mouse_available = visible && props->relative_mouse_supported_ &&
      props->control_mouse_ && !props->view_only_ &&
      status == MiniRtcConnectionConnected;
  stream->set_game_mouse_available(game_mouse_available);
  if (stream->get_game_mode_enabled()) {
    if (game_mouse_available && focus_on_stream_window_ && ui_->input_display < 0 &&
        controlled_remote_id_ == props->remote_id_ && !stream->get_local_input_active())
      FlushGameMouseMotion(view);
    else
      EndGameMouse(view);
  }
  if (view.sensitivity_capture == StreamView::SensitivityCapture::Active) {
    if (visible && focus_on_stream_window_ && ui_->input_display < 0 && controlled_remote_id_ == props->remote_id_ &&
        ui_->gallery_control_id.empty() && props->control_mouse_ && !props->view_only_ &&
        status == MiniRtcConnectionConnected &&
        !stream->get_local_input_active() && !stream->get_fullscreen_transitioning()) {
      FlushSensitivityCapture(view);
    } else {
      EndSensitivityCapture(view);
    }
  }
#endif
  stream->set_swap_macos_ctrl_cmd_visible(
      MacosModifierSwap::AppliesTo(remote_platform));
  const bool windows_host = remote_platform == HostPlatform::Windows;
  stream->set_shortcuts_visible(windows_host);
  stream->set_secure_attention_available(windows_host && remote_service_available == true);
  stream->set_service_warning(UiText(
      windows_host && remote_service_available == false
          ? localization::remote_service_unavailable_message[localization_language_index_]
          : std::string{}));
  const auto codecs = props->net_traffic_stats_.LoadVideoCodecs();
  const bool hevc_timeout = status == MiniRtcConnectionConnected &&
      !codecs.hevc_timeout_stream.empty() &&
      codecs.hevc_timeout_stream == MakeDisplayStreamId(props->selected_display_);
  stream->set_video_warning(UiText(wayland_share_ended
      ? localization::wayland_share_ended[localization_language_index_]
      : hevc_timeout ? localization::remote_hevc_timeout[localization_language_index_]
                     : std::string{}));
  const bool waiting_for_frame =
      status == MiniRtcConnectionConnected &&
      !hevc_timeout && !wayland_share_ended && !stream->get_has_frame();
  // Once the peer is connected, the frame-waiting hint replaces the
  // connection status. Keeping these states mutually exclusive also avoids a
  // transient overlap when both properties are synchronized in one tick.
  stream->set_status_text(UiText(
          status == MiniRtcConnectionConnected
              ? std::string{}
              : ConnectionStatusText(status, localization_language_index_)));
  stream->set_receiving_text(UiText(
          waiting_for_frame
              ? localization::receiving_screen[localization_language_index_]
              : std::string{}));
  stream->set_mouse_control_enabled(props->control_mouse_);
  stream->set_view_only(props->view_only_);
  if (props->toolbar_save_failed_.exchange(false))
    stream->invoke_show_drop_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
  if (visible && props->password_save_failed_ && !props->password_save_warning_shown_) {
    stream->invoke_show_drop_error(UiText(localization::Literal(
        "无法保存密码，请检查系统凭据库后重试。", localization_language_index_)));
    props->password_save_warning_shown_ = true;
  }
  if (visible || status != MiniRtcConnectionConnected)
    stream->set_session_connected(status == MiniRtcConnectionConnected);
  bool restore_privacy = false;
  {
    std::lock_guard lock(props->privacy_status_mutex_);
    const auto& status = props->privacy_status_;
    const auto& command = props->privacy_request_;
    const uint64_t now = SDL_GetTicks();
    const auto controls = GetPrivacyControlState(
        status, props->privacy_status_received_, command.pending,
        now - props->privacy_status_tick_, now - command.tick);
    const bool connected =
        props->connection_status_.load() == MiniRtcConnectionConnected;
    // The host needs an active capture before it can accept an enable command.
    if (props->view_only_ || props->wall_managed_) props->privacy_restore_pending_ = false;
    restore_privacy = props->privacy_restore_pending_ && connected && controls.can_restore &&
        props->control_mouse_ && props->privacy_desktop_available_ && stream->get_has_frame();
    stream->set_privacy_unlock_visible(connected && props->privacy_unlock_notice_);
    stream->set_privacy_can_lock(connected && !props->view_only_ &&
                                 props->privacy_desktop_available_ && controls.can_lock);
    stream->set_privacy_active(controls.active);
    stream->set_privacy_off(connected && controls.off);
    stream->set_privacy_unsupported(controls.unsupported);
    stream->set_privacy_visible(props->privacy_desktop_available_);
    stream->set_privacy_can_toggle(
        props->privacy_desktop_available_ && props->control_mouse_ &&
        connected && controls.can_toggle);
    const int language = localization_language_index_;
    std::string text = !connected || !props->privacy_status_received_
        ? localization::privacy_screen[language]
        : controls.unsupported ? localization::privacy_unsupported[language]
        : controls.enabled ? localization::privacy_on[language]
        : controls.off ? localization::privacy_off[language]
        : localization::privacy_screen[language];
    stream->set_privacy_status_text(UiText(text));
  }
  if (restore_privacy) view.SendPrivacy(StreamView::PrivacyAction::Restore);
  std::optional<VideoPoint> game_cursor;
  if (stream->get_game_mouse_active()) {
    std::lock_guard lock(props->remote_cursor_state_mutex_);
    const bool remote_cursor_active =
        status == MiniRtcConnectionConnected && props->control_mouse_ &&
        props->remote_cursor_state_received_;
    if (remote_cursor_active) {
      const auto& cursor = props->remote_cursor_state_;
      if (cursor.position_valid &&
          cursor.display_id == props->selected_display_ && cursor.visible &&
          (cursor.render_mode == CursorRenderMode::separate ||
           cursor.render_mode == CursorRenderMode::legacy) &&
          cursor.shape != RemoteCursorShape::none) {
        game_cursor = VideoPoint{cursor.x + cursor.visual_offset_x, cursor.y + cursor.visual_offset_y};
      }
    }
  }
  float game_cursor_x = -1;
  if (game_cursor) {
    std::lock_guard lock(props->video_frame_mutex_);
    if (props->video_width_ > 0 && props->video_height_ > 0) {
      const float width = stream->get_video_area_width(), height = stream->get_video_area_height();
      const float scale = std::min(width / props->video_width_, height / props->video_height_);
      game_cursor_x = width * 0.5f + (game_cursor->x - 0.5f) * props->video_width_ * scale;
      stream->set_game_cursor_y(height * 0.5f + (game_cursor->y - 0.5f) * props->video_height_ * scale);
    }
  }
  stream->set_game_cursor_x(game_cursor_x);
  stream->set_audio_enabled(props->audio_capture_button_pressed_);
  using MicUi = RemoteSession::MicrophoneUi;
  const auto mic = props->microphone_ui_;
#ifndef __OHOS__
  stream->set_microphone_visible(status == MiniRtcConnectionConnected && props->microphone_supported_);
#endif
  stream->set_microphone_active(mic == MicUi::sending);
  stream->set_microphone_pending(mic == MicUi::waiting);
  stream->set_microphone_error(mic == MicUi::busy || mic == MicUi::remote_error ||
                               mic == MicUi::local_error || mic == MicUi::connection_error);
  const int mic_language = localization_language_index_;
  const auto mic_tooltip = [&] {
    switch (mic) {
      case MicUi::sending: return localization::microphone_disable[mic_language];
      case MicUi::waiting: return localization::microphone_pending[mic_language];
      case MicUi::busy: return localization::microphone_busy[mic_language];
      case MicUi::remote_error:
        if (windows_host) return localization::microphone_windows_remote_error[mic_language];
        return remote_platform == HostPlatform::MacOS
            ? localization::microphone_mac_remote_error[mic_language]
            : localization::microphone_remote_error[mic_language];
      case MicUi::local_error: return localization::microphone_local_error[mic_language];
      case MicUi::connection_error: return localization::microphone_connection_error[mic_language];
      default: return windows_host ? localization::microphone_windows_enable[mic_language]
                                   : localization::microphone_enable[mic_language];
    }
  };
  stream->set_microphone_tooltip(UiText(mic_tooltip()));
  stream->set_microphone_setup_needed(windows_host && mic == MicUi::remote_error &&
                                     stream->get_microphone_visible() && !props->view_only_);
  {
    std::lock_guard lock(props->video_settings_mutex_);
    // Preview subscriptions share the requested settings. Reverting on a
    // delayed reply would send the previous frame rate back to the host.
    const bool waiting_for_reply = props->video_settings_pending_ &&
        SDL_GetTicks() - props->video_settings_request_tick_ > 5000;
    stream->set_video_settings_enabled(status == MiniRtcConnectionConnected &&
                                     props->video_settings_supported_);
    stream->set_video_settings_feedback(UiText(
        props->video_settings_failed_
            ? localization::video_settings_failed[localization_language_index_]
            : waiting_for_reply ? localization::video_settings_pending[localization_language_index_]
            : props->video_settings_save_failed_
                ? localization::Literal("保存失败，请重试", localization_language_index_) : ""));
    view.confirmed_frame_rate = props->confirmed_frame_rate_.Get();
    stream->set_video_quality_index(props->video_settings_.quality);
    stream->set_high_frame_rate_supported(props->high_frame_rate_supported_);
    stream->set_frame_rate_index(int(std::find(kVideoFrameRates.begin(), kVideoFrameRates.end(),
        props->video_settings_.frame_rate) - kVideoFrameRates.begin()));
    stream->set_adaptation_policy_index(props->video_settings_.preference);
  }
  view.ObserveWindowState();
  stream->set_stats_visible(props->net_traffic_stats_button_pressed_);

  {
    std::lock_guard lock(props->display_resolution_mutex_);
    auto& state = props->display_resolution_;
    state.Expire(SDL_GetTicks());
    view.resolution_choices = {};
    int selected = -1;
    std::vector<slint::SharedString> resolutions;
    for (const auto& display : state.displays) {
      if (display.display_id != props->selected_display_) continue;
      view.resolution_choices = display;
      for (const auto& mode : display.modes) {
        if (mode == display.current) selected = int(resolutions.size());
        resolutions.emplace_back(UiText(FormatResolution(mode.width, mode.height)));
      }
      break;
    }
    const bool visible = status == MiniRtcConnectionConnected &&
                         !resolutions.empty();
    ui::UpdateModelRows(*view.resolution_model, std::move(resolutions));
    stream->set_remote_resolution_visible(visible);
    stream->set_remote_resolution_enabled(visible && !props->view_only_ && !state.pending);
    stream->set_remote_resolution_index(selected);
    stream->set_remote_resolution_feedback(UiText(
        state.failed ? localization::video_settings_failed[localization_language_index_] : ""));
  }

  SyncStreamCursor(view);

  const auto net = props->net_traffic_stats_.Load();
  if (props->net_traffic_stats_button_pressed_) {
    static const auto local_system = UiText(PlatformVersion(ClientPlatform(), AppVersion()));
    stream->set_stats_controller(local_system);
    stream->set_stats_host(UiText(PlatformVersion(remote_platform, remote_version)));
    stream->set_stats_capture(UiText(status == MiniRtcConnectionConnected && !codecs.capture_method.empty()
                                        ? codecs.capture_method : "—"));
  }
  stream->set_stats_encoder(UiText(
      status == MiniRtcConnectionConnected && !codecs.remote_encoder.empty()
          ? codecs.remote_encoder : "—"));
  stream->set_stats_decoder(UiText(
      status == MiniRtcConnectionConnected && !codecs.local_decoder.empty()
          ? codecs.local_decoder : "—"));
  stream->set_stats_encryption_enabled(
      status == MiniRtcConnectionConnected && net.srtp_active);
  std::vector<ui::NetworkStatsRow> stats_rows;
  stats_rows.reserve(4);
  const auto append_stats_row = [&](const std::string& label,
                                    const auto& inbound, const auto& outbound) {
    ui::NetworkStatsRow row;
    row.label = UiText(label);
    row.inbound = UiText(FormatBitrate(inbound.bitrate));
    row.outbound = UiText(FormatBitrate(outbound.bitrate));
    row.loss_rate = UiText(FormatLossRate(inbound.loss_rate));
    stats_rows.push_back(std::move(row));
  };
  append_stats_row(localization::video[localization_language_index_],
                   net.video_inbound_stats, net.video_outbound_stats);
  append_stats_row(localization::audio[localization_language_index_],
                   net.audio_inbound_stats, net.audio_outbound_stats);
  append_stats_row(localization::data[localization_language_index_],
                   net.data_inbound_stats, net.data_outbound_stats);
  append_stats_row(localization::total[localization_language_index_],
                   net.total_inbound_stats, net.total_outbound_stats);
  ui::UpdateModelRows(*view.stats_model, std::move(stats_rows));
  {
    std::lock_guard lock(props->video_frame_mutex_);
    stream->set_stats_resolution(UiText(FormatResolution(props->video_width_, props->video_height_)));
  }
  const auto mode = props->traversal_mode_.load();
  const bool direct = mode == MiniRtcTraversalP2P &&
                      status == MiniRtcConnectionConnected;
  stream->set_stats_connection_mode(UiText(mode == MiniRtcTraversalP2P
      ? localization::connection_mode_direct[localization_language_index_]
      : mode == MiniRtcTraversalRelay
          ? localization::connection_mode_relay[localization_language_index_] +
                (net.relay_protocol[0] ? " (" + std::string(net.relay_protocol) + ")" : "") : "—"));
  stream->set_stats_local_endpoint(UiText(direct ? net.local_endpoint : ""));
  std::string remote_endpoint = direct ? net.remote_endpoint : "";
  const auto& session = props->lan_session_;
  if (!remote_endpoint.empty() && session &&
      lan::IsDnsName(session->target.address))
    remote_endpoint =
        lan::FormatEndpoint(session->target.address, session->target.port) +
        " → " + remote_endpoint;
  stream->set_stats_remote_endpoint(UiText(remote_endpoint));

  stream->set_stats_fps(UiText(std::to_string(props->fps_)));
  if (props->net_traffic_stats_button_pressed_) {
    const auto decoded = props->received_video_stats_.Get();
    stream->set_stats_decode_fps(UiText(decoded.fps ? std::to_string(*decoded.fps) : "—"));
    stream->set_stats_target_fps(UiText(view.confirmed_frame_rate ? std::to_string(*view.confirmed_frame_rate) : "—"));
  }
  const auto now = std::chrono::steady_clock::now();
  const bool show_latency = props->net_traffic_stats_button_pressed_ &&
                            status == MiniRtcConnectionConnected;
  const bool refresh_latency = show_latency &&
      (props->last_latency_refresh_ == std::chrono::steady_clock::time_point{} ||
       now - props->last_latency_refresh_ >= 1s);
  if (!show_latency) {
    props->last_latency_refresh_ = {};
    props->video_latency_snapshot_.reset();
  } else if (refresh_latency) {
    props->last_latency_refresh_ = now;
    props->video_latency_snapshot_ = props->video_latency_->Get(now);
  }
  const auto& latency = props->video_latency_snapshot_;
  stream->set_stats_video_latency(UiText(
          latency ? std::to_string(
                        static_cast<int>(std::lround(latency->average_ms))) +
                        " ms"
                  : "—"));
  const auto display_rtt = props->net_traffic_stats_.SmoothedRttMs(now);
  std::string connection_latency = "—";
  if (show_latency && display_rtt) {
    connection_latency =
        *display_rtt < 1
            ? "<1 ms"
            : std::to_string(static_cast<int>(std::lround(*display_rtt))) + " ms";
  }
  stream->set_stats_connection_latency(UiText(connection_latency));
  if (refresh_latency) {
    LOG_DEBUG("Latency stats: remote={} video_ms={} video_samples={} video_endpoint={} "
              "rtt_raw_ms={} rtt_display_ms={}",
              props->remote_id_, latency ? latency->average_ms : -1,
              latency ? latency->samples : 0,
              !latency ? "unavailable" : latency->estimated ? "estimated" : "presented",
              net.rtt_ms,
              display_rtt.value_or(-1));
  }
}

void GuiApplication::SyncSessionVideoStats() {
  const auto now = VideoLatencyFrame::Clock::now();
  const bool log = last_video_frame_gap_log_time_ ==
                       VideoLatencyFrame::Clock::time_point{} ||
      now - last_video_frame_gap_log_time_ >= std::chrono::seconds(5);
  if (log) last_video_frame_gap_log_time_ = now;
  std::shared_lock lock(remote_sessions_mutex_);
  for (const auto& [id, props] : remote_sessions_) {
    if (!props) continue;
    const bool connected = props->connection_status_ == MiniRtcConnectionConnected;
    props->UpdatePresentationFps(connected, now);
    const bool paused = props->preview_subscription_supported_ &&
                        props->preview_requested_.fps == 0;
    const auto* view = FindStreamView(id);
    const bool active = connected && view && view->Visible() && !props->closing_ && !paused;
    LogVideoFrameDiagnostics(id,
        props->video_latency_->SetFrameGapTrackingEnabled(
            active, props->selected_display_, now));
    if (active && log) {
      LogVideoFrameDiagnostics(id, props->video_latency_->TakeDiagnostics(now));
    }
  }
}

void GuiApplication::SyncStreamVideoFrame(
    StreamView& view, std::optional<double> timer_lateness_ms) {
  const auto& props = view.session;
  props->video_latency_->RecordRenderTick(timer_lateness_ms);

  SlintVideoPresenter<>::Frame frame;
  {
    std::lock_guard lock(props->video_frame_mutex_);
    frame.nv12 = props->front_frame_;
    frame.width = props->video_width_;
    frame.height = props->video_height_;
    frame.sequence = props->video_frame_sequence_;
    frame.timing = props->video_frame_timing_;
  }

  const auto result = view.presenter.Present(frame);
  if (result.width > 0 && result.height > 0) {
    view.window
        ->set_stats_resolution(UiText(FormatResolution(result.width, result.height)));
  }
  props->frame_count_ += result.new_frames;
}

void GuiApplication::PresentPendingVideoFrame(std::optional<double> timer_lateness_ms) {
  for (auto& [_, view] : ui_->streams) {
    if (view.Visible() && (view.session->frame_dirty_.exchange(false) || view.presenter.NeedsRedraw()))
      SyncStreamVideoFrame(view, timer_lateness_ms);
    for (auto& [slot, display] : view.display_windows) {
      auto& frame = *display.frame;
      if (!frame.visible || !(frame.dirty.exchange(false) || display.presenter.NeedsRedraw())) continue;
      gui_detail::DisplayWindowFrame::Presenter::Frame latest;
      {
        std::lock_guard lock(frame.mutex);
        latest = frame.latest;
      }
      const auto result = display.presenter.Present(latest);
      if (result.width > 0 && result.height > 0) {
        display.window->set_source_width(result.width);
        display.window->set_source_height(result.height);
      }
    }
  }
}

void GuiApplication::RequestVideoPresent() {
  if (!video_present_enabled_.load(std::memory_order_relaxed)) return;
  // A decoder thread can produce frames faster than the UI drains wakeups, and
  // the post itself allocates on the event queue. Coalesce to one in-flight
  // task; the newest frame is picked up when it runs because presentation reads
  // the session's latest frame, not a queued copy.
  if (video_present_queued_.exchange(true, std::memory_order_acq_rel)) return;
  const auto queued_at = std::chrono::steady_clock::now();
  // Safe to capture this: the task only runs while the event loop is running,
  // and Cleanup() (which resets ui_) runs after run_event_loop() returns.
  slint::invoke_from_event_loop([this, queued_at] {
    video_present_queued_.store(false, std::memory_order_release);
    if (exit_ || !ui_) return;
    const double queued_ms = std::chrono::duration<double, std::milli>(
        std::chrono::steady_clock::now() - queued_at).count();
    for (auto& [_, view] : ui_->streams) {
      if (view.Visible() && view.session->frame_dirty_)
        view.session->video_latency_->RecordFrameWake(queued_ms);
    }
    PresentPendingVideoFrame();
  });
}

void GuiApplication::UpdateVideoFrameScheduler() {
#if defined(__APPLE__)
  if (ui_->video_scheduler.IsRunning()) {
    bool visible = false, pending = false;
    for (auto& [_, view] : ui_->streams) {
      if (view.Visible()) {
        visible = true;
        pending |= view.session->frame_dirty_ || view.presenter.NeedsRedraw();
      }
      for (auto& [slot, display] : view.display_windows) {
        if (!display.frame->visible) continue;
        visible = true;
        pending |= display.frame->dirty || display.presenter.NeedsRedraw();
      }
    }
    ui_->video_scheduler.SetEnabled(visible);
    if (pending) ui_->video_scheduler.Request();
    return;
  }
#endif
  const bool visible = std::any_of(ui_->streams.begin(), ui_->streams.end(),
      [](const auto& entry) { return entry.second.HasVisibleVideo(); });
  video_present_enabled_.store(visible, std::memory_order_relaxed);
  if (!visible) {
    if (ui_->video_timer.running()) ui_->video_timer.stop();
    next_video_frame_time_ = {};
  } else if (!ui_->video_timer.running()) {
    ScheduleNextVideoFrame();
  }
}

void GuiApplication::ScheduleNextVideoFrame() {
  // Frame arrival can already wake the UI immediately. This timer picks up
  // pending work between wakeups and is shared by all visible stream windows.
  // Use the fastest confirmed target; legacy peers start at the previous 60 Hz.
  int refresh_rate = 0;
  for (const auto& [_, view] : ui_->streams) {
    if (view.HasVisibleVideo())
      refresh_rate = std::max(refresh_rate, view.confirmed_frame_rate.value_or(60));
  }
  if (refresh_rate == 0) refresh_rate = 60;  // All streams are paused or hidden.
  const auto frame_interval = std::chrono::nanoseconds(1'000'000'000 / refresh_rate);
  const auto now = std::chrono::steady_clock::now();
  if (next_video_frame_time_ == std::chrono::steady_clock::time_point{}) {
    next_video_frame_time_ = now;
  }

  if (now >= next_video_frame_time_) {
    const double lateness_ms = std::chrono::duration<double, std::milli>(
        now - next_video_frame_time_).count();
    for (auto& [_, view] : ui_->streams) {
      if (!view.Visible()) continue;
      view.session->video_latency_->RecordSchedulerTick(
          lateness_ms, (now - next_video_frame_time_) / frame_interval);
    }
    // Measure a long stall before resynchronizing, without replaying missed
    // frames. Otherwise the most important scheduler delays appear as zero.
    if (now - next_video_frame_time_ > 250ms) next_video_frame_time_ = now;
    PresentPendingVideoFrame(lateness_ms);
    do {
      next_video_frame_time_ += frame_interval;
    } while (next_video_frame_time_ <= now);
  }

  const auto after_render = std::chrono::steady_clock::now();
  const auto remaining = std::max(next_video_frame_time_ - after_render,
                                  std::chrono::steady_clock::duration::zero());
  const auto delay_ns =
      std::chrono::duration_cast<std::chrono::nanoseconds>(remaining).count();
  const auto delay_ms = std::max<int64_t>(1, (delay_ns + 999'999) / 1'000'000);
  ui_->video_timer.start(slint::TimerMode::SingleShot,
                         std::chrono::milliseconds(delay_ms),
                         [this] { ScheduleNextVideoFrame(); });
}

void GuiApplication::SetSessionViewOnly(const std::shared_ptr<RemoteSession>& session, bool view_only) {
  if (controlled_remote_id_ == session->remote_id_ || !gallery_group_control_id_.empty())
    ReleaseControl();
  if (view_only) {
    if (microphone_target_ == session) StopMicrophone();
    session->clipboard_focused_ = false;
    session->legacy_display_input_.DiscardPending();
  }
  session->view_only_ = view_only;
  if (view_only) clipboard_.RevokeSessionFileOffers(session->remote_id_);
  session->control_mouse_ = !view_only;
  session->enable_mouse_control_ = !view_only;
}

void GuiApplication::ShowStreamWindow(const std::shared_ptr<RemoteSession>& session) {
  session->stream_window_open_ = true;
  if (auto* view = FindStreamView(session->remote_id_)) {
    // Let the initial presentation install the display tabs and position the window.
    if (view->position_attempts > 0) return;
    auto& window = view->window->window();
    window.set_minimized(false);
    view->window->show();
#if defined(__APPLE__)
    MacActivateWindow(window.appkit_view());
#elif defined(_WIN32)
    SetForegroundWindow(window.win32_hwnd());
#elif defined(__linux__) && !defined(__OHOS__)
    if (window.wayland_surface()) {
      platform::ActivateWaylandWindow(window.wayland_display(), window.wayland_surface(), {});
    } else {
      if (!ui_->x11_focus_display) ui_->x11_focus_display = XOpenDisplay(nullptr);
      X11ActivateWindow(ui_->x11_focus_display, std::string(view->window->get_session_title()));
    }
#endif
  }
}

#if defined(__APPLE__)
void GuiApplication::ShowWindowForDockReopen() {
  const StreamView* target = nullptr;
  std::uint64_t latest_order = 0;
  for (const auto& [_, view] : ui_->streams) {
    const auto& window = view.window->window();
    if (view.session->closing_ || !view.session->stream_window_open_ ||
        !NativeWindowReady(window) ||
        (!window.is_visible() && !window.is_minimized()))
      continue;

    const auto order = StreamWindowActivationOrder(window.appkit_view());
    if (!target || order > latest_order ||
        (order == latest_order && view.Visible() && !target->Visible())) {
      target = &view;
      latest_order = order;
    }
  }

  if (target) ShowStreamWindow(target->session);
  else ShowMainWindow();
}
#endif

void GuiApplication::CloseDisconnectedSessions() {
  std::vector<std::shared_ptr<RemoteSession>> closed;
  {
    std::shared_lock lock(remote_sessions_mutex_);
    for (const auto& [id, props] : remote_sessions_) {
      if (props && props->remote_close_pending_.exchange(false)) {
        closed.push_back(props);
      }
    }
  }
  // CloseRemoteSession drains transport callbacks and takes the session map
  // lock. Do this on the UI thread, outside both the callback and map lock.
  for (const auto& props : closed) {
    if (props->polling_join_) PollIdJoin(props);
    if (props->join_error_) continue;
    if (props->remote_trust_rejected_) {
      const auto target = props->lan_session_
          ? lan::FormatEndpoint(props->lan_session_->target.address, props->lan_session_->target.port)
          : FormatPeerId(props->remote_id_.c_str());
      ui_->Window(props->wall_managed_)->set_untrusted_target(UiText(target));
    }
    DisconnectSession(props->remote_id_);
  }
}

void GuiApplication::RequestDisconnectLock(StreamView& view) {
  const auto& session = view.session;
  if (!session->peer_ || session->closing_ || session->view_only_ ||
      session->connection_status_ != MiniRtcConnectionConnected ||
      FindRemoteSession(session->remote_id_) != session) return;
  RemoteAction action{};
  action.type = ControlType::disconnect_lock_request;
  {
    std::lock_guard lock(session->remote_version_mutex_);
    if (session->lock_on_disconnect_ != false || session->other_controllers_connected_ ||
        session->disconnect_lock_request_.id) return;
    if (++next_disconnect_lock_request_ == 0) ++next_disconnect_lock_request_;
    action.lock_request_id = next_disconnect_lock_request_;
    session->disconnect_lock_request_.Begin(action.lock_request_id);
  }
  view.window->set_disconnect_lock_failed(false);
  view.window->set_disconnect_lock_pending(true);
  const auto message = action.to_json();
  if (MiniRtcSendReliableDataFrame(session->peer_, message.data(), message.size(),
                                   session->control_data_label_.c_str()) != 0) {
    std::lock_guard lock(session->remote_version_mutex_);
    session->disconnect_lock_request_.Complete(action.lock_request_id, false);
  }
}

void GuiApplication::DisconnectSession(const std::string& id) {
  const auto props = FindRemoteSession(id);
  const std::string remote_id = props ? props->remote_id_ : id;
  // A user disconnect also cancels work that could reconnect this device.
  // Mark in place: this can run while SyncGallery is iterating the queue.
  for (auto& operation : ui_->batch_operations) {
    if (operation.id == id || (props && operation.id == props->DeviceRecordId())) {
      operation.state = SlintUi::BatchOperation::State::Finished;
      operation.password.reset();
    }
  }
  CancelPendingConnection(remote_id);
  if (ui_->gallery_requested_auth == remote_id)
    ui_->gallery_requested_auth.clear();
  if (ui_->gallery_auth_id == remote_id) {
    ui_->gallery_auth_id.clear();
    show_connection_status_window_ = false;
  }
  if (!props) {
    return;
  }
  if (controlled_remote_id_ == remote_id)
    ReleaseControl();
  else if (!gallery_group_control_id_.empty())
    ReleasePressedInput();
  keyboard_.ReleaseRemotePressedKeys(remote_id, "stream_window_closed");
  CloseRemoteSession(props);
  ResetRemoteSessionResources(props);
  {
    std::unique_lock lock(remote_sessions_mutex_);
    remote_sessions_.erase(remote_id);
  }
  if (connection_dialog_target_ == remote_id) connection_dialog_target_.clear();
}

void GuiApplication::ResetPointerMotion() {
  ui_->pointer_motion = {};
  ui_->wall->global<ui::RemoteCursor>().invoke_reset();
  if (auto* view = FindStreamView(controlled_remote_id_); view && ui_->gallery_control_id.empty()) {
    EndSensitivityCapture(*view);
    view->sensitivity_capture = StreamView::SensitivityCapture::Ready;
    view->sensitivity_motion = {};
    view->window->global<ui::RemoteCursor>().invoke_reset();
  }
}

#ifndef __OHOS__
void GuiApplication::CancelRemoteDrag() {
  FlushPointerMove();
  RemoteAction escape{};
  escape.type = ControlType::keyboard;
  escape.k = {0x1b, 0x01, false, KeyFlag::key_down};
  SendRemoteInput(escape);
  escape.k.flag = KeyFlag::key_up;
  SendRemoteInput(escape);
  ReleasePressedMouseButtons();
}

void GuiApplication::CancelFileDrag(StreamView& view, bool escape_pressed) {
  auto drag = std::move(view.file_drag);
  if (!drag || drag->handed_off || !drag->outside || controlled_remote_id_ != view.session->remote_id_ ||
      !ui_->gallery_control_id.empty() || ui_->input_display >= 0 || !ui_->pressed_mouse_buttons.count(1)) return;
  // A timed-out or superseded release might still be a file drag. Escape
  // first so releasing over the last remote folder cannot move the original.
  if ((drag->drop_target.valid() && !drag->paths) || escape_pressed) CancelRemoteDrag();
  else if (drag->drop_target.valid()) ReleasePressedMouseButtons();
}

bool GuiApplication::HandleFileDrag(StreamView& view, int button, int kind, VideoPoint position) {
  using Kind = slint::PointerEventKind;
  const auto event = static_cast<Kind>(kind);
  auto drag = view.file_drag;
  if (!drag) return false;
  if (event == Kind::Down || view.window->get_modal_visible() || view.session->view_only_ ||
      ui_->input_display >= 0 || !ui_->gallery_control_id.empty()) {
    CancelFileDrag(view);
    return false;
  }
  if (drag->drop_target.valid()) return true;
  const bool release = event == Kind::Up && button == static_cast<int>(slint::PointerEventButton::Left);
  if (!release && event != Kind::Move) return false;
  auto& window = view.window->window();
  const auto size = window.size();
  const float y = position.y + view.window->get_video_area_top();
  drag->outside = position.x < 0 || y < 0 || position.x * window.scale_factor() >= size.width ||
                  y * window.scale_factor() >= size.height;
  if (release && !drag->outside) {
    view.file_drag.reset();
    return drag->handed_off;
  }
  if (!drag->requested && (drag->outside ||
      std::hypot(position.x - drag->press.x, position.y - drag->press.y) >= 4)) {
    drag->requested = true;
    const auto session = view.session;
    const std::weak_ptr<StreamView::FileDrag> current = drag;
    if (!transfers_.browser().ReadDragSources(session->remote_id_, drag->origin.first, drag->origin.second,
        [this, session, current](std::vector<std::string> paths) {
          slint::invoke_from_event_loop([this, session, current, paths = std::move(paths)]() mutable {
            const auto drag = current.lock();
            auto* view = FindStreamView(session->remote_id_);
            if (!drag || !view || view->session != session || view->file_drag != drag) return;
            drag->paths = std::move(paths);
            FinishFileDrag(*view);
          });
        })) { view.file_drag.reset(); return false; }
  }
  if (release) {
    const auto point = LocalFilePoint(window, position.x, y);
    if (!point) { view.file_drag.reset(); return drag->handed_off; }
    drag->drop_target = transfers_.browser().CaptureDropTarget(view.session->remote_id_, point->first, point->second);
    drag->release_deadline = std::chrono::steady_clock::now() + std::chrono::seconds(5);
  }
  FinishFileDrag(view);
  return drag->handed_off || drag->drop_target.valid();
}

void GuiApplication::FinishFileDrag(StreamView& view) {
  auto drag = view.file_drag;
  if (!drag || !drag->paths) return;
  if (view.session->closing_ || view.session->view_only_ || !view.session->stream_window_open_ ||
      controlled_remote_id_ != view.session->remote_id_ || ui_->input_display >= 0) {
    view.file_drag.reset();
    return;
  }
  if (drag->paths->empty()) { CancelFileDrag(view); return; }
  if (!drag->outside) return;
  // Only cancel a confirmed file drag. An ordinary drag that leaves the
  // window still receives its normal remote button-up.
  if (!drag->handed_off && ui_->pressed_mouse_buttons.count(1)) {
    CancelRemoteDrag();
    drag->handed_off = true;
  }
  if (!drag->handed_off || !drag->drop_target.valid()) return;
  view.file_drag.reset();
  auto error = [weak = slint::ComponentWeakHandle(view.window), language = localization_language_index_] {
    slint::invoke_from_event_loop([weak, language] {
      if (auto target = weak.lock()) (*target)->invoke_show_drop_error(UiText(localization::Literal(
          "无法发送到此位置，请在文件管理器中选择目标目录。", language)));
    });
  };
  if (!transfers_.DownloadDrop(view.session->remote_id_, std::move(*drag->paths), std::move(drag->drop_target), error))
    error();
}
#endif

bool GuiApplication::PrepareSensitivityCapture(StreamView& view, VideoPoint local, bool pressed) {
#ifndef __OHOS__
  using Capture = StreamView::SensitivityCapture;
  auto& stream = view.window;
  if (config_center_->GetMouseSensitivityPercent() == 100) return true;
  const auto bounds = view.VideoFrame();
  if (!bounds || view.session->view_only_ || stream->get_fullscreen_transitioning()) return false;
  auto& state = view.sensitivity_capture;
  if (view.WaitingForSensitivityReentry()) {
    if (!bounds->Contains(local)) {
      if (state == Capture::WarpedEdge) return false;
      state = Capture::Ready;
      return false;
    }
    if (state == Capture::WarpedEdge) {
      // A queued move can still carry the coordinates from before the warp.
      constexpr float kReentryInset = 2;
      const auto edge = *view.sensitivity_exit_edge;
      if (!bounds->HasReenteredFrom(local, edge, kReentryInset)) return false;
      auto native = StreamPointerPosition(stream->window());
      if (!native) return false;
      native->y -= stream->get_video_area_top();
      if (!bounds->HasReenteredFrom(*native, edge, kReentryInset) ||
          stream->invoke_is_local_control_area(native->x, native->y)) return false;
      local = *native;
    } else if (!pressed) {
      if (state == Capture::Handoff) state = Capture::HandoffInside;
      return false;
    }
    state = Capture::Ready;
  }
  if (state == Capture::Ready && bounds->Contains(local) &&
      !stream->invoke_is_local_control_area(local.x, local.y)) {
    if (!stream->window().set_relative_mouse_capture(true)) {
      state = Capture::Unavailable;
    } else {
      keyboard_.TakeEscapePress();
      state = Capture::Active;
      view.sensitivity_motion.Start(local, *bounds);
      auto& cursor = stream->global<ui::RemoteCursor>();
      cursor.set_adjusted_y(local.y);
      cursor.set_adjusted_x(local.x);
      cursor.set_outside_video(false);
      stream->set_sensitivity_capture_active(true);
    }
  }
#endif
  return true;
}

void GuiApplication::EndSensitivityCapture(StreamView& view, std::optional<VideoPoint> handoff,
                                           std::optional<VideoEdge> edge, bool keep_drag) {
#ifndef __OHOS__
  using Capture = StreamView::SensitivityCapture;
  if (view.sensitivity_capture != Capture::Active) return;
  view.sensitivity_capture = Capture::Handoff;
  if (!keep_drag && ui_->gallery_control_id.empty() && controlled_remote_id_ == view.session->remote_id_)
    ReleasePressedMouseButtons();
  auto& stream = view.window;
  const auto& window = stream->window();
  const auto place_handoff = [&] {
    if (!handoff) return false;
    const auto video_top = stream->get_video_area_top();
    if (edge) {
      if (const auto bounds = view.VideoFrame()) {
        constexpr float kEdgeExitOffset = 4;
        const auto outside = bounds->OffsetFromEdge(view.sensitivity_motion.Position(), *edge,
                                                    kEdgeExitOffset);
        const float pixel = 1 / std::max(1.0f, window.scale_factor());
        const auto inside = bounds->Clamp(bounds->OffsetFromEdge(*handoff, *edge, -pixel));
        // At the outermost display edge, land just inside the frame.
        if (PlaceStreamControlPointer(window, outside.x, video_top + outside.y, true) ||
            PlaceStreamControlPointer(window, inside.x, video_top + inside.y, true)) return true;
      }
    }
    return PlaceStreamControlPointer(window, handoff->x, video_top + handoff->y);
  };
  if (keep_drag) {
    // Relative-mode buttons came from the capture overlay. Transfer the
    // outstanding release to the absolute input surface before hiding it.
    stream->invoke_set_remote_button(slint::PointerEventButton::Left, true);
  } else {
    stream->invoke_reset_pressed_input();
  }
  bool placed = false;
#if defined(__APPLE__)
  // Quartz can place the cursor while it is still disassociated.
  placed = place_handoff();
  window.set_relative_mouse_capture(false);
#else
  // Windows and X11 must remove confinement before moving the hidden cursor.
  window.release_relative_mouse_capture([&] { placed = place_handoff(); });
#endif
  view.sensitivity_exit_edge = placed ? edge : std::nullopt;
  stream->global<ui::RemoteCursor>().invoke_reset();
  stream->set_sensitivity_capture_active(false);
  view.sensitivity_motion = {};
  if (placed) {
    if (edge) {
      view.sensitivity_capture = Capture::WarpedEdge;
    } else if (stream->invoke_is_local_control_area(handoff->x, handoff->y)) {
      view.sensitivity_capture = Capture::Ready;
    }
  }
#endif
}

bool GuiApplication::FlushSensitivityCapture(StreamView& view) {
#ifndef __OHOS__
  auto& stream = view.window;
  const auto bounds = view.VideoFrame();
  const int percent = config_center_->GetMouseSensitivityPercent();
  double dx = 0, dy = 0;
  if (!bounds || percent == 100 || !stream->window().take_relative_mouse_motion(dx, dy)) {
    EndSensitivityCapture(view);
    return false;
  }
  if (keyboard_.TakeEscapePress()) {
    CancelFileDrag(view);
    EndSensitivityCapture(view, bounds->Clamp(view.sensitivity_motion.Position()));
    return false;
  }
  const auto previous = view.sensitivity_motion.Position();
  const auto point = view.sensitivity_motion.Move(dx, dy, *bounds, percent);
  if (view.file_drag && (dx || dy))
    HandleFileDrag(view, 0, static_cast<int>(slint::PointerEventKind::Move), point);
  // Keep the remote drag captured until its last button-up has been sent.
  const bool can_handoff = ui_->pressed_mouse_buttons.empty();
  // The toolbar can sit over a black bar. Use the attempted motion only for
  // local hit testing, and keep the displayed and forwarded hotspot in-frame.
  const VideoBounds surface{0, 0, stream->get_video_area_width(), stream->get_video_area_height()};
  const auto toolbar_target = surface.Clamp(view.sensitivity_motion.ProjectedPosition());
  if (can_handoff && stream->invoke_is_local_control_area(toolbar_target.x, toolbar_target.y)) {
    EndSensitivityCapture(view, toolbar_target);
    return false;
  }
  if (point.x != previous.x || point.y != previous.y) {
    auto& cursor = stream->global<ui::RemoteCursor>();
    cursor.set_adjusted_y(point.y);
    cursor.set_adjusted_x(point.x);
    SendPointerInput(static_cast<int>(slint::PointerEventButton::Other),
                     static_cast<int>(slint::PointerEventKind::Move), point.x, point.y, false);
  }
  const auto edge = view.sensitivity_motion.ExitEdge();
  const bool file_drag = view.file_drag && view.file_drag->paths && !view.file_drag->paths->empty();
  if ((can_handoff || file_drag) && edge && !stream->get_fullscreen_enabled()) {
    // Native placement can round to a physical pixel. Stay at least one
    // physical pixel inside the exclusive frame edges.
    const float pixel = 1 / std::max(0.01f, stream->window().scale_factor());
    const VideoPoint target{std::min(point.x, std::max(bounds->left, bounds->right - pixel)),
                            std::min(point.y, std::max(bounds->top, bounds->bottom - pixel))};
    EndSensitivityCapture(view, target, edge, file_drag);
    return false;
  }
#endif
  return true;
}

std::optional<VideoPoint> GuiApplication::MapRemotePointer(
    RemoteSession& session, float x, float y, bool apply_sensitivity) {
  const bool gallery = !ui_->gallery_control_id.empty();
  auto* view = FindStreamView(session.remote_id_);
  if (!gallery && !view) return std::nullopt;
  if (ui_->input_display >= 0) {
    const auto& window = view->display_windows.at(ui_->input_display).window;
    return MapVideoPoint(x, y, window->get_video_area_width(), window->get_video_area_height(),
                         window->get_source_width(), window->get_source_height(),
                         window->window().scale_factor());
  }
  const auto width = gallery ? ui_->wall->get_gallery_video_width()
                             : view->window->get_video_area_width();
  const auto height = gallery ? ui_->wall->get_gallery_video_height()
                              : view->window->get_video_area_height();
  std::optional<VideoBounds> bounds;
  if (gallery) {
    std::lock_guard lock(session.video_frame_mutex_);
    bounds = ContainedVideoBounds(width, height, session.video_width_, session.video_height_);
  } else {
    bounds = view->VideoFrame();
  }
  if (!bounds) return std::nullopt;
  const float scale = gallery ? ui_->wall->window().scale_factor()
                              : view->window->window().scale_factor();
  if (!apply_sensitivity) return bounds->Normalize({x, y}, scale);
  if (!gallery && view->sensitivity_capture == StreamView::SensitivityCapture::Active)
    return bounds->Normalize(view->sensitivity_motion.Position(), scale);

  const auto& cursor = gallery ? ui_->wall->global<ui::RemoteCursor>()
                               : view->window->global<ui::RemoteCursor>();
  if (!std::isfinite(width) || !std::isfinite(height) ||
      !(width > 0 && height > 0 && x >= 0 && x < width && y >= 0 && y < height)) {
    cursor.set_adjusted_x(-1);
    cursor.set_outside_video(true);
    return std::nullopt;
  }
  const int percent = config_center_->GetMouseSensitivityPercent();
  if (percent != 100) {
    auto& motion = gallery ? ui_->pointer_motion : view->sensitivity_motion;
    if (!cursor.get_adjusted()) {
      if (!bounds->Contains({x, y})) return std::nullopt;
      motion.Start({x, y}, *bounds);
    }
    const auto adjusted = motion.Update({x, y}, *bounds, percent);
    x = adjusted.x;
    y = adjusted.y;
    cursor.set_adjusted_y(y);
    cursor.set_adjusted_x(x);
  }
  const auto point = bounds->Normalize({x, y}, scale);
  cursor.set_outside_video(!point);
  // The stream takes over local hover after this callback. Do not send the
  // covered move, press or scroll to the peer.
  if (percent != 100 && !gallery && ui_->pressed_mouse_buttons.empty() &&
      view->window->invoke_is_local_control_area(x, y)) {
    return std::nullopt;
  }
  return point;
}

void GuiApplication::SyncPointerShift(bool shift) {
  if (ui_->gallery_control_id.empty() && !start_keyboard_capturer_) return;
  if (keyboard_capturer_is_started_ && !keyboard_capturer_uses_window_events_) {
    // A native Shift edge may already be queued for the next UI tick.
    devices_.DrainCapturedKeyboardInput();
  } else {
    keyboard_.SyncPointerShift(shift);
  }
}

void GuiApplication::EndGameMouse(StreamView& view) {
  if (!view.window->get_game_mode_enabled()) return;
  view.window->set_game_mode_enabled(false);
  if (view.window->get_game_mouse_active()) {
    if (controlled_remote_id_ == view.session->remote_id_ && ui_->gallery_control_id.empty())
      ReleasePressedMouseButtons(true);
    view.window->set_game_mouse_active(false);
#ifndef __OHOS__
    view.window->window().set_relative_mouse_capture(false);
#endif
  }
  view.window->invoke_reset_pressed_input();
}

bool GuiApplication::FlushGameMouseMotion(StreamView& view) {
#ifndef __OHOS__
  double dx = 0, dy = 0;
  if (keyboard_.TakeEscapePress()) {
    EndGameMouse(view);
    return false;
  }
  if (!view.window->get_game_mouse_active()) return true;
  if (view.window->window().take_relative_mouse_motion(dx, dy)) {
    if (dx || dy) {
      const float gain = config_center_->GetMouseSensitivityPercent() / 100.0f;
      RemoteAction action{};
      action.type = ControlType::mouse;
      action.m = view.game_motion.Move(dx * gain, dy * gain);
      if (action.m.dx || action.m.dy) SendRemoteInput(action);
    }
    return true;
  }
#endif
  EndGameMouse(view);
  return false;
}

void GuiApplication::FlushPointerMove() {
  ui_->pointer_timer.stop();
  auto move = std::exchange(ui_->pending_move, std::nullopt);
  if (!move) return;
  const auto session = ui_->move_session.lock();
  if (session && session == FindRemoteSession(controlled_remote_id_) && session->control_mouse_ &&
      move->mouse_display == ui_->PointerDisplay(*session)) {
    SendRemoteInput(*move);
    ui_->next_pointer_send = std::chrono::steady_clock::now() + 4ms;
  }
}

void GuiApplication::SendPointerInput(int button, int kind, float x, float y,
                                      bool shift, bool relative) {
  auto props = FindRemoteSession(controlled_remote_id_);
  if (!props || !props->peer_ || !props->control_mouse_) {
    return;
  }
  if (kind == 0) {
    ReleaseControl();
    return;
  }
  if (kind == 2 && !ui_->pressed_mouse_buttons.count(button)) return;
  auto point = relative ? VideoPoint{} : MapRemotePointer(*props, x, y);
  if (!point) {
    if (kind != 2) return;
    point = VideoPoint{ui_->pointer_x, ui_->pointer_y};
  }

  RemoteAction action{};
  action.type = ControlType::mouse;
  action.m = {};
  action.m.x = point->x;
  action.m.y = point->y;
  action.m.relative = relative;
  action.mouse_display = relative ? -1 : ui_->PointerDisplay(*props);
  // Slint enum order: Cancel=0, Down=1, Up=2, Move=3.
  if (kind == 3) {
    action.m.flag = MouseFlag::move;
  } else if (kind == 1 || kind == 2) {
    const auto flag = PointerButtonFlag(button, kind == 1);
    if (!flag) return;
    if (kind == 1 && IsSideButton(*flag) && !props->side_buttons_supported_ &&
        gallery_group_control_id_ != controlled_remote_id_) return;
    action.m.flag = *flag;
  } else {
    return;
  }

  if (kind != 3) FlushPointerMove();
  if (kind == 1) {
    SyncPointerShift(shift);
    ui_->pressed_mouse_buttons.insert(button);
  }
  if (kind == 2) ui_->pressed_mouse_buttons.erase(button);
  ui_->pointer_display = action.mouse_display;
  ui_->pointer_x = point->x;
  ui_->pointer_y = point->y;
  if (kind == 3 && !relative) {
    // Send the first move immediately. Keep the latest absolute endpoint of a
    // burst and flush it before a click or scroll. Relative deltas are additive.
    ui_->pending_move = action;
    ui_->move_session = props;
    const auto delay = ui_->next_pointer_send - std::chrono::steady_clock::now();
    if (delay <= decltype(delay)::zero()) FlushPointerMove();
    else if (!ui_->pointer_timer.running())
      ui_->pointer_timer.start(slint::TimerMode::SingleShot,
          std::chrono::ceil<std::chrono::milliseconds>(delay), [this] { FlushPointerMove(); });
    return;
  }
  SendRemoteInput(action);
}

void GuiApplication::SendScrollInput(float delta_x, float delta_y, float x,
                                     float y, bool shift, bool precise, bool relative) {
  FlushPointerMove();
  auto props = FindRemoteSession(controlled_remote_id_);
  if (!props || !props->peer_ || !props->control_mouse_) {
    return;
  }
  const auto point = relative ? VideoPoint{} : MapRemotePointer(*props, x, y);
  if (!point) {
    return;
  }
  RemoteAction action{};
  action.type = ControlType::mouse;
  action.m.x = point->x;
  action.m.y = point->y;
  action.m.relative = relative;
  action.mouse_display = relative ? -1 : ui_->PointerDisplay(*props);
  const bool vertical = std::abs(delta_y) >= std::abs(delta_x);
  const float delta = vertical ? delta_y : delta_x;
  action.m.flag =
      vertical ? MouseFlag::wheel_vertical : MouseFlag::wheel_horizontal;
  ui_->pointer_display = action.mouse_display;
  ui_->pointer_x = point->x;
  ui_->pointer_y = point->y;
  SyncPointerShift(shift);
  SendRemoteInput(action, delta, precise);
}

#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
KeyboardLayoutMode GuiApplication::CurrentKeyboardLayoutMode() {
  if (controlled_remote_id_.empty()) return KeyboardLayoutMode::Physical;
  if (auto* view = FindStreamView(controlled_remote_id_);
      ui_->input_display < 0 && ui_->gallery_control_id.empty() && view && view->window->get_game_mode_enabled())
    return KeyboardLayoutMode::Physical;
  if (gallery_group_control_id_ != controlled_remote_id_) {
    const auto props = FindRemoteSession(controlled_remote_id_);
    return props ? props->keyboard_layout_mode_.load() : KeyboardLayoutMode::Physical;
  }
  // A group shares one physical key state. Use text only when every
  // recipient can consume the same sequence of commits and shortcuts.
  std::shared_lock lock(remote_sessions_mutex_);
  auto mode = KeyboardLayoutMode::Text;
  bool has_recipient = false;
  for (const auto& [id, props] : remote_sessions_) {
    if (!props || !props->peer_ || props->closing_ || props->view_only_ ||
        props->connection_status_ != MiniRtcConnectionConnected) continue;
    const auto peer_mode = props->keyboard_layout_mode_.load();
    if (peer_mode == KeyboardLayoutMode::Physical) return peer_mode;
    if (peer_mode == KeyboardLayoutMode::PhysicalWithText ||
        (peer_mode == KeyboardLayoutMode::Ime && mode == KeyboardLayoutMode::Text))
      mode = peer_mode;
    has_recipient = true;
  }
  return has_recipient ? mode : KeyboardLayoutMode::Physical;
}
#endif

void GuiApplication::SendKeyInput(const std::string& text, bool pressed,
                                  bool control, bool alt, bool shift,
                                  bool meta) {
  (void)control;
  (void)alt;
  (void)meta;
  auto props = FindRemoteSession(controlled_remote_id_);
  if (!props || !props->peer_ || !props->control_mouse_ ||
      props->connection_status_.load() != MiniRtcConnectionConnected) {
    return;
  }


  // Native capture forwards the event independently. Slint keyboard events
  // are used only by platforms whose native capture backend is unavailable.
  if (keyboard_capturer_is_started_ && !keyboard_capturer_uses_window_events_) {
    return;
  }

#ifdef __APPLE__
  if (IsMacCrossDeskKeyboardEvent()) return;
#endif
  const int virtual_key = SlintKeyToWindowsVk(text);
#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  const auto character = DecodeFirstUtf8CodePoint(text);
  const auto layout_mode = CurrentKeyboardLayoutMode();
  if (character > 0x20 && !(character >= 0x7f && character <= 0x9f) &&
      !(character >= 0xF700 && character <= 0xF8FF) &&
      TranslatesLayoutKeys(layout_mode) && (
#if defined(__linux__) && !defined(__OHOS__)
          keyboard_.UsesWaylandWindow() ||
#endif
          !keyboard_.HasWindowPress(virtual_key))) {
    // Slint already provides layout-resolved text when the native hook is unavailable.
    bool text_chord = !control && !alt;
#ifdef _WIN32
    if (!text_chord && !meta && character <= 0xffff &&
        keyboard_.HasWindowPress(VK_RMENU) && !keyboard_.HasWindowPress(VK_LMENU) &&
        !keyboard_.HasWindowPress(VK_RCONTROL)) {
      // Right Alt is also an ordinary shortcut modifier on some layouts.
      const SHORT stroke = VkKeyScanExW(static_cast<wchar_t>(character), GetKeyboardLayout(0));
      text_chord = stroke != -1 && (HIBYTE(stroke) & 6) == 6;  // Ctrl + Alt
    }
#elif defined(__APPLE__)
    // Slint maps Command to control and Control to meta. Option selects characters.
    text_chord = !control;
#endif
    if (!meta && text_chord) {
      const bool prefer_key = layout_mode == KeyboardLayoutMode::Ime &&
          text.size() == 1 && ImeTypingKey(character, shift);
      keyboard_.SyncPointerShift(shift);
      keyboard_.SendWindowKey(virtual_key, pressed, shift, false, text, prefer_key);
      return;
    }
  }
#endif
  keyboard_.SendWindowKey(virtual_key, pressed, shift, text == "\x13");
}

}  // namespace crossdesk
