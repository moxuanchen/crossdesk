#include "application/gui_application_internal.h"
#include "fa_solid_900.h"


namespace crossdesk {
namespace {

using namespace std::chrono_literals;





std::optional<std::string> GenerateRandomPassword(std::string_view current) {
  constexpr std::string_view alphabet =
      "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  constexpr auto unbiased_limit = 256 - 256 % alphabet.size();
  std::string password;
  do {
    password.clear();
    while (password.size() < 6) {
      unsigned char value;
      if (RAND_bytes(&value, sizeof(value)) != 1) {
        return std::nullopt;
      }
      // Reject the incomplete bucket so every character is equally likely.
      if (value < unbiased_limit) {
        password.push_back(alphabet[value % alphabet.size()]);
      }
    }
  } while (password == current ||
           password.find_first_not_of("0123456789") == std::string::npos);
  return password;
}

std::string CreatePasswordChangeRequestId(uint64_t sequence) {
  const auto timestamp = std::chrono::system_clock::now()
                             .time_since_epoch()
                             .count();
  std::random_device random;
  return std::to_string(timestamp) + "-" + std::to_string(random()) + "-" +
         std::to_string(sequence);
}

#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
bool HasNonEmptyEnvironmentVariable(const char* name) {
  const char* value = std::getenv(name);
  return value != nullptr && value[0] != '\0';
}

class ScopedUnsetEnvironmentVariable {
 public:
  explicit ScopedUnsetEnvironmentVariable(const char* name) : name_(name) {
    if (const char* value = std::getenv(name_)) {
      original_value_ = value;
    }
    unsetenv(name_);
  }

  ~ScopedUnsetEnvironmentVariable() {
    if (original_value_) {
      setenv(name_, original_value_->c_str(), 1);
    } else {
      unsetenv(name_);
    }
  }

  ScopedUnsetEnvironmentVariable(const ScopedUnsetEnvironmentVariable&) =
      delete;
  ScopedUnsetEnvironmentVariable& operator=(
      const ScopedUnsetEnvironmentVariable&) = delete;

 private:
  const char* name_;
  std::optional<std::string> original_value_;
};

bool X11SupportsWindowMove(Display* display) {
  if (!display) return false;
  const Atom supported = XInternAtom(display, "_NET_SUPPORTED", True);
  const Atom move_resize = XInternAtom(display, "_NET_WM_MOVERESIZE", True);
  if (supported == None || move_resize == None) return false;

  Atom type = None;
  int format = 0;
  unsigned long count = 0, remaining = 0;
  unsigned char* data = nullptr;
  const int result = XGetWindowProperty(display, DefaultRootWindow(display),
      supported, 0, 1024, False, XA_ATOM, &type, &format, &count, &remaining, &data);
  const auto* atoms = reinterpret_cast<const Atom*>(data);
  const bool found = result == Success && type == XA_ATOM && format == 32 &&
                     atoms && std::find(atoms, atoms + count, move_resize) != atoms + count;
  if (data) XFree(data);
  return found;
}

::Window X11GetActiveWindow(Display* display) {
  if (!display) {
    return 0;
  }

  const ::Window root = DefaultRootWindow(display);
  const Atom active_window_atom =
      XInternAtom(display, "_NET_ACTIVE_WINDOW", True);
  if (active_window_atom != None) {
    Atom actual_type = None;
    int actual_format = 0;
    unsigned long item_count = 0;
    unsigned long bytes_after = 0;
    unsigned char* data = nullptr;
    if (XGetWindowProperty(display, root, active_window_atom, 0, 1, False,
                           XA_WINDOW, &actual_type, &actual_format, &item_count,
                           &bytes_after, &data) == Success &&
        actual_type == XA_WINDOW && actual_format == 32 && item_count == 1 &&
        data) {
      const ::Window active_window = *reinterpret_cast<const ::Window*>(data);
      XFree(data);
      return active_window;
    }
    if (data) {
      XFree(data);
    }
  }

  ::Window focused_window = 0;
  int revert_to = RevertToNone;
  XGetInputFocus(display, &focused_window, &revert_to);
  return focused_window == None || focused_window == PointerRoot
             ? 0
             : focused_window;
}

std::optional<unsigned long> X11GetWindowProcessId(Display* display,
                                                   ::Window x11_window) {
  if (!display || !x11_window) {
    return std::nullopt;
  }

  const Atom process_id_atom = XInternAtom(display, "_NET_WM_PID", True);
  if (process_id_atom == None) {
    return std::nullopt;
  }

  Atom actual_type = None;
  int actual_format = 0;
  unsigned long item_count = 0;
  unsigned long bytes_after = 0;
  unsigned char* data = nullptr;
  const int status = XGetWindowProperty(
      display, x11_window, process_id_atom, 0, 1, False, XA_CARDINAL,
      &actual_type, &actual_format, &item_count, &bytes_after, &data);
  if (status != Success || actual_type != XA_CARDINAL || actual_format != 32 ||
      item_count != 1 || !data) {
    if (data) {
      XFree(data);
    }
    return std::nullopt;
  }

  const auto process_id = *reinterpret_cast<const unsigned long*>(data);
  XFree(data);
  return process_id;
}

bool X11WindowMatches(Display* display, ::Window x11_window,
                      const slint::Window& slint_window) {
  if (!display || !x11_window) {
    return false;
  }

  XWindowAttributes attributes;
  if (!XGetWindowAttributes(display, x11_window, &attributes)) {
    return false;
  }

  int root_x = 0;
  int root_y = 0;
  ::Window child = 0;
  if (!XTranslateCoordinates(display, x11_window, DefaultRootWindow(display), 0,
                             0, &root_x, &root_y, &child)) {
    return false;
  }

  const auto position = slint_window.position();
  const auto size = slint_window.size();
  constexpr int kGeometryTolerance = 4;
  return std::abs(root_x - position.x) <= kGeometryTolerance &&
         std::abs(root_y - position.y) <= kGeometryTolerance &&
         std::abs(attributes.width - static_cast<int>(size.width)) <=
             kGeometryTolerance &&
         std::abs(attributes.height - static_cast<int>(size.height)) <=
             kGeometryTolerance;
}

::Window ActiveX11StreamWindow(Display* display, const slint::Window& window) {
  const auto active = X11GetActiveWindow(display);
  if (!X11WindowMatches(display, active, window) ||
      X11GetWindowProcessId(display, active) != static_cast<unsigned long>(getpid()))
    return 0;
  return active;
}

bool X11PointOnDisplay(Display* display, ::Window root, int x, int y) {
  XWindowAttributes bounds{};
  if (!XGetWindowAttributes(display, root, &bounds) ||
      x < 0 || y < 0 || x >= bounds.width || y >= bounds.height) return false;

  // The X screen can include gaps between outputs that have no physical display.
  std::unique_ptr<XRRScreenResources, decltype(&XRRFreeScreenResources)> resources(
      XRRGetScreenResourcesCurrent(display, root), XRRFreeScreenResources);
  if (!resources) return true;
  bool has_active_output = false;
  for (int i = 0; i < resources->ncrtc; ++i) {
    std::unique_ptr<XRRCrtcInfo, decltype(&XRRFreeCrtcInfo)> info(
        XRRGetCrtcInfo(display, resources.get(), resources->crtcs[i]), XRRFreeCrtcInfo);
    if (!info || !info->mode || !info->width || !info->height) continue;
    has_active_output = true;
    if (x >= info->x && y >= info->y &&
        x - info->x < static_cast<int>(info->width) &&
        y - info->y < static_cast<int>(info->height)) return true;
  }
  return !has_active_output;
}

std::string X11WindowTitle(Display* display, ::Window window) {
  if (!display || !window) return {};
  unsigned char* name = nullptr;
  unsigned long length = 0, remaining = 0;
  Atom type = None;
  int format = 0;
  XGetWindowProperty(display, window, XInternAtom(display, "_NET_WM_NAME", False),
                     0, 1024, False, XInternAtom(display, "UTF8_STRING", False),
                     &type, &format, &length, &remaining, &name);
  const std::string title = name && format == 8
      ? std::string(reinterpret_cast<char*>(name), length) : std::string{};
  if (name) XFree(name);
  return title;
}

bool X11ActivateWindow(Display* display, std::string_view title) {
  if (!display) return false;
  Atom type = None;
  int format = 0;
  unsigned long count = 0, remaining = 0;
  unsigned char* data = nullptr;
  const auto root = DefaultRootWindow(display);
  if (XGetWindowProperty(display, root, XInternAtom(display, "_NET_CLIENT_LIST", False),
                         0, 4096, False, XA_WINDOW, &type, &format, &count,
                         &remaining, &data) != Success || !data) {
    if (data) XFree(data);
    return false;
  }
  bool activated = false;
  if (type == XA_WINDOW && format == 32) {
    const auto* windows = reinterpret_cast<const ::Window*>(data);
    for (unsigned long i = 0; i < count; ++i) {
      if (X11GetWindowProcessId(display, windows[i]) !=
          static_cast<unsigned long>(getpid())) continue;
      if (X11WindowTitle(display, windows[i]) != title) continue;
      XEvent event{};
      event.xclient.type = ClientMessage;
      event.xclient.window = windows[i];
      event.xclient.message_type = XInternAtom(display, "_NET_ACTIVE_WINDOW", False);
      event.xclient.format = 32;
      event.xclient.data.l[0] = 1;
      event.xclient.data.l[1] = CurrentTime;
      activated = XSendEvent(display, root, False,
                             SubstructureRedirectMask | SubstructureNotifyMask,
                             &event) != 0;
      XFlush(display);
      break;
    }
  }
  XFree(data);
  return activated;
}

#endif

#if _WIN32
HICON LoadSlintTrayIcon() {
  HMODULE module = GetModuleHandleW(nullptr);
  HICON icon = reinterpret_cast<HICON>(
      LoadImageW(module, L"IDI_ICON1", IMAGE_ICON, 0, 0, LR_DEFAULTSIZE));
  return icon ? icon : LoadIconW(nullptr, IDI_APPLICATION);
}
#endif


slint::SharedString LocalDateTime(int64_t seconds) {
  const auto timestamp = static_cast<std::time_t>(seconds);
  std::tm local{};
#ifdef _WIN32
  if (localtime_s(&local, &timestamp) != 0) return {};
#else
  if (!localtime_r(&timestamp, &local)) return {};
#endif
  char date[32]{};
  std::strftime(date, sizeof(date), "%Y-%m-%d %H:%M", &local);
  return UiText(date);
}






std::string FormatRemotePeerIdInput(std::string_view input) {
  std::string digits = gallery::Workspace::NormalizeId(std::string(input));
  digits.erase(std::remove_if(digits.begin(), digits.end(),
                              [](unsigned char c) {
                                return c < '0' || c > '9';
                              }),
               digits.end());
  if (digits.size() > 9) {
    digits.resize(9);
  }
  if (digits.size() > 3) {
    digits.insert(3, " ");
  }
  if (digits.size() > 7) {
    digits.insert(7, " ");
  }
  return digits;
}

std::string CompactPeerId(std::string id) {
  return gallery::Workspace::NormalizeId(id);
}








}  // namespace


void RegisterFontAwesome(slint::Window& window) {
  if (const auto error = window.window_handle().register_font_from_data(
          fa_solid_900_ttf, fa_solid_900_ttf_len)) {
    LOG_ERROR("Failed to register Font Awesome for Slint window: {}",
              error->data());
  }
}

const char* GuiApplication::AppVersion() { return CROSSDESK_VERSION; }

GuiApplication::GuiApplication(std::unique_ptr<ConfigCenter> config) {
  config_center_ = std::move(config);
}
GuiApplication::~GuiApplication() {
#if defined(__linux__) && !defined(__OHOS__)
  crossdesk_set_wayland_keyboard_observer(nullptr, nullptr);
#endif
}

int GuiApplication::Run(bool login_launch, bool apply_autostart_on_launch) {
  (void)apply_autostart_on_launch;
#ifndef __OHOS__
  // Publish the GUI endpoint before configuration/media initialization, so a
  // second launch can queue activation even while this window is starting.
  auto activation_receiver =
      std::make_unique<platform::InstanceActivationReceiver>();
  std::string activation_error;
  activation_receiver->Start(activation_error);
#endif
  path_manager_ = std::make_unique<PathManager>("CrossDesk");
  if (!path_manager_) {
    return -1;
  }
  exec_log_path_ = path_manager_->GetLogPath();
  dll_log_path_ = PathToUtf8(exec_log_path_);
  InitializeLogger();
#ifdef _WIN32
  RecoverVbCablePlaybackDefaults();
  session_microphone_defaults_.Recover();
#endif
#ifndef __OHOS__
  if (!activation_error.empty()) LOG_WARN("{}", activation_error);
#endif
  cache_path_ = PathToUtf8(path_manager_->GetCachePath());
  announcements_.SetStorageDirectory(path_manager_->GetCachePath() /
                                     "announcement_reads");
  if (!config_center_)
    config_center_ = std::make_unique<ConfigCenter>(path_manager_->GetCachePath() / "config.ini");
#if defined(__linux__) && !defined(__OHOS__)
  if (config_center_->IsIpDirectOnly() &&
      (HeadlessConsole::Instance().active() || std::getenv("CROSSDESK_HEADLESS_ACTIVE"))) {
    auto& console = HeadlessConsole::Instance();
    console.SetLanguage(static_cast<int>(config_center_->GetLanguage()));
    const auto message = console.Text("console_ip_only_unsupported");
    console.Notify(message);
    LOG_ERROR("{}", message);
    return -1;
  }
#endif
#ifdef _WIN32
  if (SupportsServiceAutostart() && SharedHostIdentity::Configured()) {
    // User-session features attach after unlock; the persistent host keeps
    // its transport, capture and input across this transition.
    if (IsUnattendedEnabled() && !IsCurrentSessionUserDesktopActive()) {
      LOG_INFO("Waiting for the unlocked user desktop before attaching GUI features");
      do {
        Sleep(250);
      } while (IsUnattendedEnabled() && !IsCurrentSessionUserDesktopActive());
    }
    std::string identity_error;
    if (!AttachExistingGuiIdentity(!login_launch, identity_error)) {
      // Startup has already retried transient I/O. A new process would reset
      // the retry budget and hide a persistent failure.
      platform::WindowsRuntimeDaemon::Instance().Shutdown(false);
      if (!login_launch) {
        std::wstring text =
            L"CrossDesk could not attach to the shared machine identity.\n\n";
        if (!identity_error.empty()) {
          const int needed = MultiByteToWideChar(
              CP_UTF8, 0, identity_error.data(),
              static_cast<int>(identity_error.size()), nullptr, 0);
          if (needed > 0) {
            std::wstring wide_error(static_cast<size_t>(needed), L'\0');
            MultiByteToWideChar(CP_UTF8, 0, identity_error.data(),
                                static_cast<int>(identity_error.size()),
                                wide_error.data(), needed);
            text += L"Reason: " + wide_error + L"\n\n";
          }
        }
        text += L"Correct the reported problem, then open CrossDesk again.";
        MessageBoxW(nullptr, text.c_str(), L"CrossDesk",
                    MB_OK | MB_ICONERROR | MB_SETFOREGROUND);
      }
      return -1;
    }
  }
#endif
  InitializeTrustedDevices(path_manager_->GetConfigPath() / "trusted-devices");
#ifdef __APPLE__
  StartMacPermissionMigration(false);
#endif

  LOG_INFO("CrossDesk version: {} (Slint UI)", CROSSDESK_VERSION);

  strncpy(signal_server_ip_self_, config_center_->GetSignalServerHost().c_str(),
          sizeof(signal_server_ip_self_) - 1);
  const int signal_port = config_center_->GetSignalServerPort();
  if (signal_port > 0 && signal_port <= 65535) {
    std::snprintf(signal_server_port_self_, sizeof(signal_server_port_self_),
                  "%d", signal_port);
  }

#if defined(__linux__) && !defined(__OHOS__)
  try {
    if (!InitializeSettings()) return -1;
  } catch (const std::system_error&) {
    // Credential I/O errors are logged by SettingsManager. Exit cleanly rather
    // than initializing a new identity or crashing with an uncaught exception.
    return -1;
  }
#elif defined(__APPLE__)
  if (!InitializeSettings()) {
    // Retrying the same inaccessible identity directory would loop on login.
    platform::MacRuntimeDaemon::Instance().Shutdown(false);
    if (!login_launch) {
      const auto message = localization::Literal(
          "无法加载或保存设备身份。请检查以下目录及其读写权限，然后重新打开 CrossDesk。",
          static_cast<int>(config_center_->GetLanguage())) + "\n\n" + cache_path_;
      SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR, "CrossDesk", message.c_str(), nullptr);
    }
    return -1;
  }
#else
  if (!InitializeSettings()) return -1;
#endif
#ifdef _WIN32
  // Older credential caches and trust stores are available after settings initialization.
  std::string autostart_migration_error;
  MigrateServiceAutostart(true, autostart_migration_error);
  // Upgrade an already-enabled standalone host before the GUI opens its peer.
  // Until an identity is attached the GUI can still run on its own identity,
  // e.g. before its first connection has obtained a device ID.
  if (SupportsServiceAutostart() && IsUnattendedEnabled() && !shared_identity_) {
    std::string error;
    if (!SetGuiAutostart(true, error)) {
      LOG_WARN("Could not upgrade the unattended host: {}", error);
      // A pre-existing, armed machine identity still owns the network peer.
      if (IsUnattendedEnabled() && SharedHostIdentity::Configured()) return -1;
    }
  }
  // [custom] Complete on-demand elevated autostart enable requested from an
  // unelevated (asInvoker) Settings toggle.
  if (apply_autostart_on_launch && SupportsServiceAutostart() &&
      IsAdministratorProcess() && !IsServiceAutostartEnabled()) {
    std::string enable_error;
    if (!SetGuiAutostart(true, enable_error)) {
      LOG_WARN("Could not complete elevated autostart enable: {}", enable_error);
      if (!enable_error.empty()) autostart_migration_error = enable_error;
    } else {
      enable_autostart_ = true;
      enable_autostart_last_ = true;
    }
  }
#endif
#if defined(__linux__) && !defined(__OHOS__)
  HeadlessConsole::Instance().BindServers([this](const auto& line) { return ServerCommand(line); });
  HeadlessConsole::Instance().BindSettings(
      config_center_.get(), [this] {
        std::lock_guard<std::mutex> lock(password_change_mutex_);
        return server_switching_ || HasActiveSession() || password_change_pending_ || credential_recovery_in_progress_;
      }, [this](SettingEffect effect) {
        ApplySettingsFromConfig(effect == SettingEffect::reconnect);
      });
#endif
#ifdef __APPLE__
  if (login_launch) SDL_SetHint(SDL_HINT_MAC_BACKGROUND_APP, "1");
#endif
  if (!InitializeSDL()) {
    return -1;
  }
#if _WIN32
  const auto backend = ConfigureWindowsSlintBackend(config_center_->GetSlintBackend());
  if (!backend.success) {
    LOG_ERROR("{}", backend.diagnostic);
    SDL_Quit();
    return -1;
  }
  LOG_INFO("Slint backend: {}; {}", backend.backend, backend.diagnostic);
#endif
  InitializeModules();
  update_checker_ = std::make_unique<UpdateChecker>(CROSSDESK_VERSION,
      [this] { return CheckUpdateViaProxy(config_center_->GetUpdateProxy()); });
#if CROSSDESK_HAS_UPDATER
  updater_ = std::make_unique<updater::Controller>(path_manager_->GetCachePath());
#endif
  InitializeUi();
#ifdef _WIN32
  if (!autostart_migration_error.empty()) {
    const auto& reason = localization::Literal(autostart_migration_error, localization_language_index_);
    const auto& retry = localization::Literal("Startup settings will be retried on the next launch",
                                              localization_language_index_);
    ui_->main->set_autostart_warning(UiText(
        (reason.empty() ? autostart_migration_error : reason) + " " + retry));
  }
#endif
  InitializeLan();
#ifndef __OHOS__
  ui_->activation_receiver = std::move(activation_receiver);
#endif
  // Configure the initial geometry before the native window becomes visible.
  // Subsequent ticks only acknowledge that placement and its resolved DPI.
  RestoreWindowGeometry(true);

  // The native tray icon is managed outside Slint, so Slint cannot count it
  // when deciding whether the last hidden window should stop the event loop.
  // Keep the loop alive until the tray's explicit Exit action requests quit.
#if defined(_WIN32) || defined(__APPLE__) || defined(__linux__)
  const bool tray_supported = ui_->tray != nullptr;
#else
  const bool tray_supported = false;
#endif
  const bool minimized_to_tray =
      login_launch && tray_supported && MinimizeMainWindowToTray();
  if (ui_->login_launch_tray.Begin(login_launch, tray_supported,
                                   minimized_to_tray,
                                   std::chrono::steady_clock::now()) ==
      LoginLaunchTrayPolicy::Action::kShowMainWindow) {
    PresentInitialMainWindow();
  }
  UpdateTickInterval();
  slint::run_event_loop(slint::EventLoopMode::RunUntilQuit);
  Cleanup();
#ifdef _WIN32
  if (stop_service_on_tray_exit_) {
    // A reconnect may have queued a service start. Finish it before the final stop.
    session_cleanup_queue_.Stop();
    while (!StopInstalledServiceForTrayExit()) {
      const auto message = localization::GetTrayServiceStopError(localization_language_index_);
      if (MessageBoxW(nullptr, message, L"CrossDesk",
                      MB_RETRYCANCEL | MB_ICONERROR | MB_SETFOREGROUND) != IDRETRY) break;
    }
  }
#endif
  return 0;
}

void GuiApplication::InitializeLogger() { InitLogger(exec_log_path_); }

bool GuiApplication::InitializeSettings() {
  try {
    settings_.Load();
  } catch (const std::system_error& error) {
    LOG_ERROR("Cannot initialize device identities in '{}': {} ({})",
              cache_path_, error.what(), error.code().value());
    return false;
  } catch (...) {
    LOG_ERROR("Cannot read or initialize device identities in '{}'. Existing credentials were preserved.",
              cache_path_);
    return false;
  }
  settings_.UpgradeHistory();
  settings_.SelectHistoryServer();
  settings_.ApplyPreviewPreference();
  ReloadRecentConnections();
  if (!remote_display_settings_.Load(
          path_manager_->GetCachePath() / "remote_display_resolutions.json"))
    LOG_WARN("Could not load remembered remote display settings");
  localization_language_index_ =
      localization::detail::ClampLanguageIndex(language_button_value_);
  localization_language_ =
      static_cast<ConfigCenter::LANGUAGE>(language_button_value_);
  SyncPrivacyScreenSettings();
  return true;
}

bool GuiApplication::InitializeSDL() {
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  ConfigureLinuxCudaGraphics();
  // Standard Wayland top-level windows cannot choose an absolute screen
  // position. Use the session's XWayland compatibility server for the GUI so
  // auxiliary windows such as the controlled-side status window can be
  // placed deterministically. Capture and input still detect the surrounding
  // Wayland session through XDG_SESSION_TYPE and continue to use the portal.
  const char* requested_video_driver = std::getenv("SDL_VIDEODRIVER");
  const bool video_driver_allows_x11 =
      requested_video_driver == nullptr || requested_video_driver[0] == '\0' ||
      std::strcmp(requested_video_driver, "x11") == 0;
  use_xwayland_gui_ = IsWaylandSession() &&
                      HasNonEmptyEnvironmentVariable("DISPLAY") &&
                      video_driver_allows_x11;
  if (use_xwayland_gui_) {
    setenv("SDL_VIDEODRIVER", "x11", 1);
    LOG_INFO(
        "Wayland session detected; using XWayland for positioned GUI "
        "windows while retaining Wayland portal capture and input");
  }
#endif
  // SDL disables the screensaver by default. A background remote desktop app
  // should leave automatic display sleep under the user's system settings.
#ifndef __OHOS__
  SDL_SetHint(SDL_HINT_VIDEO_ALLOW_SCREENSAVER, "1");
#endif
  if (!SDL_Init(SDL_INIT_VIDEO | SDL_INIT_AUDIO)) {
    LOG_ERROR("SDL initialization failed: {}", SDL_GetError());
    return false;
  }
#ifdef _WIN32
  // Slint owns the visible windows. SDL needs a window of its own to take
  // ownership of the Win32 clipboard. SDL_Quit destroys it with the video driver.
  if (!SDL_CreateWindow("CrossDesk Clipboard", 1, 1, SDL_WINDOW_HIDDEN)) {
    LOG_WARN("Failed to create clipboard owner window: {}", SDL_GetError());
  }
#endif
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  const char* active_video_driver = SDL_GetCurrentVideoDriver();
  // Keep native decorations for windows created directly on Wayland.
  use_x11_custom_titlebar_ =
      active_video_driver != nullptr &&
      std::strcmp(active_video_driver, "x11") == 0;
#endif

  if (const SDL_DisplayMode* mode = SDL_GetCurrentDisplayMode(0)) {
    screen_width_ = mode->w;
    screen_height_ = mode->h;
  }
  clipboard_.Initialize(config_center_->IsClipboardSyncEnabled());
  return true;
}

void GuiApplication::InitializeModules() {
  if (modules_inited_) {
    return;
  }
  devices_.Initialize();
  CreateConnectionPeer();
  modules_inited_ = true;
}

void GuiApplication::InitializeUi() {
#if defined(__linux__) && !defined(__OHOS__)
  crossdesk_set_wayland_keyboard_observer(
      [](void* context, uint64_t surface, uint32_t seat, WaylandKeyEvent kind,
         uint32_t value, uint64_t order) {
        static_cast<KeyboardController*>(context)->ObserveWaylandKey(
            surface, seat, kind, value, order);
      },
      &keyboard_);
#endif
#if defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  // The first component fixes the backend for the lifetime of this process.
  const char* requested_slint_backend = std::getenv("SLINT_BACKEND");
  if (requested_slint_backend && *requested_slint_backend) {
    LOG_INFO("Using requested Slint backend: {}", requested_slint_backend);
  } else {
    auto preference = config_center_->GetSlintBackend();
#ifdef __APPLE__
    // Prefer the bundled Skia (Metal) renderer on macOS.
    if (preference == SlintBackendPreference::automatic) preference = SlintBackendPreference::gpu;
#endif
    if (preference != SlintBackendPreference::automatic) {
      const char* backend = SlintBackendName(preference);
      if (setenv("SLINT_BACKEND", backend, 1) == 0) {
        LOG_INFO("Using Slint backend: {}", backend);
      } else {
        LOG_WARN("Unable to select Slint backend: {}", backend);
      }
    }
  }
#endif
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  // Detect the desktop session before temporarily hiding Wayland variables
  // for the XWayland GUI backend below.
  const bool is_wayland_session = IsWaylandSession();
  // Winit prefers Wayland whenever WAYLAND_DISPLAY/WAYLAND_SOCKET is present.
  // Hide them only while Slint selects its process-wide window backend, then
  // restore the environment before the rest of the application starts.
  std::optional<ScopedUnsetEnvironmentVariable> wayland_display_guard;
  std::optional<ScopedUnsetEnvironmentVariable> wayland_socket_guard;
  if (use_xwayland_gui_) {
    wayland_display_guard.emplace("WAYLAND_DISPLAY");
    wayland_socket_guard.emplace("WAYLAND_SOCKET");
  }
  // Match crossdesk.desktop even when the Debian launcher runs crossdesk-bin.
  // Set this before creating any windows so X11 and Wayland share the same id.
  slint::set_xdg_app_id("crossdesk");
#endif
  ui_ = std::make_unique<SlintUi>();
#ifdef _WIN32
  // The probe runs in a different process. Identify the actual main window's
  // GL renderer on its first draw after Windows has shown the HWND.
  ui_->main->window().set_rendering_notifier(
      [weak = slint::ComponentWeakHandle(ui_->main), logged = false](
          slint::RenderingState state, slint::GraphicsAPI api) mutable {
        if (logged || state != slint::RenderingState::AfterRendering ||
            api != slint::GraphicsAPI::NativeOpenGL) return;
        const auto main = weak.lock();
        if (!main || !IsWindowVisible((*main)->window().win32_hwnd())) return;
        logged = true;
        const auto* renderer = reinterpret_cast<const char*>(glGetString(GL_RENDERER));
        const auto* version = reinterpret_cast<const char*>(glGetString(GL_VERSION));
        LOG_INFO("Slint main window first draw after show: renderer={}, OpenGL={}",
                 renderer ? renderer : "unknown", version ? version : "unknown");
      });
#endif
  ApplyWindowThemes();
  drain_keyboard_ = std::make_shared<std::function<void()>>([this] {
    if (exit_ || !start_keyboard_capturer_ || !keyboard_capturer_is_started_) return;
#if defined(__linux__) && !defined(__OHOS__)
    SyncXWaylandWindowActivation();
#else
    if (ui_->gallery_control_id.empty()) {
      if (auto* stream = FindStreamView(controlled_remote_id_))
        SetStreamKeyboardFocus(*stream, true, ui_->input_display);
    } else {
      SyncStreamKeyboardFocus();
    }
#endif
    if (start_keyboard_capturer_ && focus_on_stream_window_)
      devices_.DrainCapturedKeyboardInput();
  });
  auto wake_keyboard = [weak = std::weak_ptr(drain_keyboard_)] {
    slint::invoke_from_event_loop([weak] {
      if (const auto drain = weak.lock()) (*drain)();
    });
  };
#ifdef _WIN32
  ui_->window_shortcut.SetKeyboardWakeup(std::move(wake_keyboard));
#else
  devices_.SetKeyboardWakeup(std::move(wake_keyboard));
#endif
#if defined(__linux__) && !defined(__OHOS__)
  // Headless sessions already report the corrections in the log.
  if (!HeadlessConsole::Instance().active() && !std::getenv("CROSSDESK_HEADLESS_ACTIVE"))
#endif
  {
    std::string details;
    for (const auto& correction : config_center_->TakeInvalidStartingBitrates()) {
      if (!details.empty()) details += "\n";
      details += correction.key + " = ";
      if (!correction.entered.empty()) details += correction.entered + " → ";
      details += std::to_string(correction.fallback_bps) + " bps";
    }
    ui_->main->set_config_warning(UiText(details));
  }
  for (const auto& window : {ui_->main, ui_->wall}) {
    window->set_ip_direct_enabled(config_center_->IsIpDirectEnabled());
    window->set_update_server_host(kUpdateServerHost);
  }
  ui_->main->set_lan_mode(config_center_->GetConnectionMode() ==
                          ConfigCenter::CONNECTION_MODE::DIRECT_IP);
#if _WIN32
  ui_->session_end.Start();
  ui_->window_shortcut.SetDeskHubCapsLockHandler(
      [this](HWND target, bool down, bool repeat) {
        if (!ui_ || exit_ || ui_->gallery_control_id.empty() ||
            ui_->gallery_transition.Active() || privacy_.Snapshot().input_blocked ||
            target != GetForegroundWindow() ||
            target != ui_->wall->window().win32_hwnd())
          return false;
        if (!repeat) keyboard_.SendKeyCommand(VK_CAPITAL, down);
        return true;
      });
  if (!ui_->window_shortcut.Start([this](HWND target) {
        if (!ui_ || exit_ || !target || target != GetForegroundWindow()) return false;
        for (auto& [_, view] : ui_->streams) {
          if (view.Visible() && target == view.window->window().win32_hwnd())
            return RequestWindowFullscreen(view);
        }
        return false;
      }, [this](const MSG& release) { devices_.ObserveWindowKeyRelease(release); })) {
    LOG_WARN("Could not install the window keyboard message hook");
  }
#endif
  ui_->main->set_release_welcome_pending(false);
#if defined(__APPLE__)
  SetMacStreamImmersiveFullscreen(config_center_->IsMacosImmersiveFullscreenEnabled());
  ui_->video_scheduler.Start([this](double queued_ms) {
    for (auto& [_, view] : ui_->streams)
      if (view.Visible() && view.session->frame_dirty_)
        view.session->video_latency_->RecordFrameWake(queued_ms);
    PresentPendingVideoFrame();
  });
  std::atomic_store_explicit(&video_frame_wakeup_,
      std::make_shared<const std::function<void()>>(
          ui_->video_scheduler.Notifier()), std::memory_order_release);
#else
  // Wake the event loop as decoded frames arrive, including on high-rate
  // streams. The timer also handles redraws when no new frames arrive.
  std::atomic_store_explicit(&video_frame_wakeup_,
      std::make_shared<const std::function<void()>>(
          [this] { RequestVideoPresent(); }), std::memory_order_release);
#endif
  // Keep the native Windows frame. On some OpenGL drivers winit's undecorated
  // window draws at the caption inset while mouse events use the client origin.
#if defined(__linux__) && !defined(__OHOS__)
  // COSMIC ignores position changes on mapped XWayland windows. Let winit
  // initiate the move on its own X connection so it can release the grab.
  if (use_xwayland_gui_) {
    if (!ui_->x11_focus_display) ui_->x11_focus_display = XOpenDisplay(nullptr);
    ui_->native_titlebar_move = X11SupportsWindowMove(ui_->x11_focus_display);
  }
  ui_->ConfigureLinuxTitlebar(ui_->main, use_x11_custom_titlebar_);
  ui_->ConfigureLinuxTitlebar(ui_->wall, use_x11_custom_titlebar_);
  // Set this only at startup so dismissing the notice lasts until exit.
  ui_->main->set_wayland_notice_open(is_wayland_session);
#endif
  ui_->main->set_release_note_blocks(ui_->release_note_blocks_model);
  RegisterFontAwesome(ui_->main->window());
  ui_->main->set_recent_connections(ui_->recent_model);
  LoadHistoryWorkspace();
  ui_->wall->set_gallery_tiles(ui_->gallery_model);
  ui_->wall->set_gallery_selected_devices(ui_->gallery_selected_model);
  ui_->wall->set_gallery_network_devices(ui_->gallery_network_model);
  ui_->wall->set_gallery_mode(true);
  ui_->wall->set_release_note_blocks(ui_->release_note_blocks_model);
  ui_->wall->set_update_open(false);
  RegisterFontAwesome(ui_->wall->window());
  // The first DeskHub window is 960 x 720 logical pixels including its titlebar.
  // Slint sizes the client area, which excludes native window decorations.
  auto default_gallery_size =
      slint::LogicalSize(slint::Size<float>{960.0f, 720.0f});
#if defined(_WIN32)
  default_gallery_size =
      WindowsGalleryClientSize(ui_->wall->window(), default_gallery_size);
#elif defined(__APPLE__)
  default_gallery_size.height -= MainWindowInitialPositionYOffset();
#endif
  ui_->gallery_window.wall_size = default_gallery_size;
  try {
    std::ifstream file(std::filesystem::path(cache_path_) / "deskhub.json.window");
    if (file) {
      const auto saved = nlohmann::json::parse(file);
      const int width = std::clamp(
          saved.value("width", int(default_gallery_size.width)), 640, 7680);
      const int height = std::clamp(
          saved.value("height", int(default_gallery_size.height)), 486, 4320);
      ui_->gallery_window.wall_size =
          slint::LogicalSize(slint::Size<float>{float(width), float(height)});
      ui_->gallery_window.wall_fullscreen = saved.value("fullscreen", false);
      ui_->gallery_window.wall_maximized = saved.value("maximized", false);
#if defined(__APPLE__)
      // Older state used Slint's cached zoom flag, which could misclassify the
      // fixed-size connection window as maximized. Keep its geometry/fullscreen
      // state, but only trust the maximized flag written by the native check.
      if (saved.value("version", 1) < 2)
        ui_->gallery_window.wall_maximized = false;
#endif
      if (saved.contains("wall_x"))
        ui_->gallery_window.wall_position =
            slint::LogicalPosition({saved.at("wall_x").get<float>(),
                                    saved.at("wall_y").get<float>()});
      if (saved.contains("connection_x"))
        ui_->connection_window.connection_position =
            slint::LogicalPosition({saved.at("connection_x").get<float>(),
                                    saved.at("connection_y").get<float>()});
      const float tile_width = saved.value("tile_width", 216.0f);
      if (std::isfinite(tile_width))
        // The rendered grid constrains the restored width to available space.
        ui_->wall->set_gallery_tile_width(std::max(tile_width, 184.0f));
      const float focus_rail_height = saved.value("focus_rail_height", 70.875f);
      if (std::isfinite(focus_rail_height))
        ui_->wall->set_gallery_focus_rail_height(std::max(focus_rail_height, 54.0f));
      ui_->connection_window.BeginRestore();
    }
  } catch (...) {
    LOG_WARN("Could not restore DeskHub window state");
  }
  ResetSettingsUi();
  ResetSettingsUi(true);
  ui_->main->set_controllers(ui_->controller_model);
  ui_->main->on_controller_selected([this](int index) {
    if (index >= 0 && index < static_cast<int>(ui_->controller_ids.size()))
      selected_server_remote_id_ = ui_->controller_ids[index];
  });
  ui_->main->on_send_controller_file([this](slint::SharedString id) {
    OpenFileManager(std::string(id));
  });
  ui_->main->on_disconnect_controller([this](slint::SharedString id) {
    CloseServerController(std::string(id));
  });
  ui_->main->on_disconnect_all_controllers([this] {
    const auto ids = ui_->controller_ids;
    for (const auto& id : ids) CloseServerController(id);
  });
  BindMainCallbacks();
  BindMainCallbacks(true);
  InitializeSystemTray();
  UpdateLocalization();
  SyncMainWindow();
}

void GuiApplication::PresentInitialMainWindow() {
  if (!ui_) {
    return;
  }
  ui_->login_launch_tray.Cancel();
  ui_->main->show();
#if _WIN32
  ConfigureWindowsWindowIcons(ui_->main->window().win32_hwnd());
#elif defined(__APPLE__)
  ConfigureMainWindowChrome(ui_->main->window().appkit_view());
  PrepareNativeFileDialog();
#endif
}

void GuiApplication::ShowMainWindow(const std::string& activation_token) {
#if !defined(__linux__) || defined(__OHOS__)
  (void)activation_token;
#endif
  if (!ui_) {
    return;
  }
  ui_->login_launch_tray.Cancel();
  ui_->main->show();
  ui_->main->window().set_minimized(false);
#if _WIN32
  const HWND window = ui_->main->window().win32_hwnd();
  ConfigureWindowsWindowIcons(window);
  ShowWindow(window, IsIconic(window) ? SW_RESTORE : SW_SHOW);
  SetForegroundWindow(window);
#endif
#if defined(__APPLE__)
  ConfigureMainWindowChrome(ui_->main->window().appkit_view());
  MacActivateWindow(ui_->main->window().appkit_view());
  // A window restored from the tray may only obtain its NSWindow after the
  // callback returns, so let the regular UI tick configure it.
  ui_->main_native_titlebar_attempts = 30;
#elif defined(__linux__) && !defined(__OHOS__)
  // Mapping/unminimizing through Slint is asynchronous. Retry native lookup
  // after the window manager has updated its client list and geometry.
  ui_->main_activation_attempts = 30;
  ui_->main_activation_token = activation_token;
#endif
}

void GuiApplication::InitializeSystemTray() {
#if defined(_WIN32) || defined(__APPLE__) || defined(__linux__)
  if (!ui_) {
    return;
  }
  auto show_window = [this] { ShowMainWindow(); };
  auto hide_window = [this] {
    if (ui_) {
      ui_->main->hide();
    }
  };
  auto open_settings = [this, show_window] {
    if (!ui_) {
      return;
    }
    show_window();
    ui_->main->set_settings_open(true);
  };
  auto exit_app = [this] {
#if _WIN32
    stop_service_on_tray_exit_ = SupportsServiceAutostart();
    platform::WindowsRuntimeDaemon::Instance().Shutdown(false);
#endif
    exit_ = true;
  };
#if _WIN32
  ui_->tray = std::make_unique<WinTray>(
      std::move(show_window), std::move(hide_window),
      std::move(open_settings), std::move(exit_app), LoadSlintTrayIcon(),
      L"CrossDesk", localization_language_index_);
#elif defined(__APPLE__)
  ui_->tray = std::make_unique<MacTray>(
      std::move(show_window), std::move(hide_window), std::move(open_settings),
      std::move(exit_app), "CrossDesk", localization_language_index_);
#elif defined(__OHOS__)
  ui_->tray = std::make_unique<HarmonyTray>(
      std::move(show_window), std::move(hide_window), std::move(open_settings),
      std::move(exit_app), "CrossDesk", localization_language_index_);
#elif (defined(__linux__) && !defined(__OHOS__))
  ui_->tray = std::make_unique<LinuxTray>(
      std::move(show_window), std::move(hide_window),
      std::move(open_settings), std::move(exit_app), "CrossDesk",
      localization_language_index_);
#endif
#endif
}

bool GuiApplication::MinimizeMainWindowToTray() {
  if (!ui_) {
    return false;
  }
#if defined(_WIN32) || defined(__APPLE__) || defined(__linux__)
  return ui_->tray && ui_->tray->MinimizeToTray();
#else
  return false;
#endif
}

void GuiApplication::ApplyWindowThemes() {
  const auto preference = config_center_->GetThemePreference();
#if defined(__APPLE__)
  SetMacApplicationTheme(preference);
#endif
  ui_theme::Apply(ui_->main, preference);
  ui_theme::Apply(ui_->wall, preference);
#if _WIN32
  ConfigureWindowsNativeTitlebar(ui_->main);
  if (ui_->wall->window().is_visible()) {
    ConfigureWindowsNativeTitlebar(ui_->wall);
  }
#endif
  for (const auto& [_, stream] : ui_->streams) {
    ui_theme::Apply(stream.window, preference);
    for (const auto& [_, display] : stream.display_windows)
      ui_theme::Apply(display.window, preference);
  }
  for (const auto& [_, browser] : ui_->file_browsers)
    browser->SetTheme(preference);
  if (ui_->transfer_window) ui_theme::Apply(*ui_->transfer_window, preference);
  if (ui_->clipboard_notification) ui_theme::Apply(*ui_->clipboard_notification, preference);
}

void GuiApplication::ResetSettingsUi(bool gallery_window) {
  if (!ui_) {
    return;
  }
#if _WIN32
  if (ui_->receive_folder_dialog &&
      ui_->receive_folder_dialog->gallery == gallery_window) {
    CancelReceiveFolderDialog();
  }
#endif
  auto& main = ui_->Window(gallery_window);
  // Map stored ConfigCenter::LANGUAGE (including kSystemLanguage) to dropdown index.
  main->set_language_index(
      ui_localization::LanguageOptionIndex(language_button_value_));
  main->set_theme_index(static_cast<int>(config_center_->GetThemePreference()));
  main->set_slint_backend_index(static_cast<int>(config_center_->GetSlintBackend()));
  main->set_codec_index(video_encode_format_button_value_);
  main->set_network_mode_index(config_center_->IsIpDirectOnly() ? 1 :
                               config_center_->IsIpDirectEnabled() ? 2 : 0);
  main->set_can_change_ip_only(CanChangeIpOnlyPolicy());
  main->set_settings_save_error("");
  try {
    bool listen_all = true;
    if (lan_) {
      listen_all = lan_->identity().listen_all();
    } else {
      const auto directory = LanDirectory();
      if (std::filesystem::exists(directory / "identity.json")) {
        lan::Identity identity(directory);
        identity.Load();
        listen_all = identity.listen_all();
      }
    }
    main->set_lan_listen_all(listen_all);
    main->set_lan_listen_all_draft(listen_all);
  } catch (const std::exception& error) {
    main->set_settings_save_error(
        main->global<ui::LanStrings>().invoke_error_message(UiText(error.what())));
  }
  main->set_force_relay_enabled(config_center_->IsForceRelay());
  ResetServerDraft(gallery_window);
#ifdef _WIN32
  // The machine setting can also be changed by the CLI or another admin.
  enable_autostart_ = config_center_->IsEnableAutostart();
  main->set_vb_cable_setup_visible(true);
  main->set_capture_all_audio_outputs_available(ProcessAudioLoopback::IsSupported());
  main->set_capture_all_audio_outputs(config_center_->IsCaptureAllAudioOutputsEnabled());
  RefreshVbCableEndpoint();
#endif
  main->set_autostart_enabled(enable_autostart_);
  main->set_keep_awake_index(static_cast<int>(config_center_->GetKeepAwakeMode()));
#if defined(__OHOS__)
  main->set_autostart_system_managed(true);
#endif
  main->set_daemon_enabled(enable_daemon_);
  main->set_save_remote_previews(config_center_->IsSaveRemotePreviews());
#if CROSSDESK_HAS_UPDATER
  // [custom] Updates are strictly manual (user-initiated check & download/install);
  // keep automatic background download/install toggles hidden in Settings.
  main->set_auto_download_updates_supported(false);
  main->set_auto_install_updates_supported(false);
  main->set_auto_download_updates(false);
  main->set_auto_install_updates(false);
#endif
  main->set_desktop_realtime_rate_control(config_center_->IsDesktopRealtimeRateControlEnabled());
  main->set_clipboard_sync_enabled(config_center_->IsClipboardSyncEnabled());
  main->set_use_remote_cursor(config_center_->UseRemoteCursor());
  main->set_pause_video_when_minimized(config_center_->IsPauseVideoWhenMinimized());
  main->set_mute_local_audio_available(SpeakerCapturer::SupportsMutedOutput());
  main->set_mute_local_audio(config_center_->IsMuteLocalAudio());
  main->set_privacy_on_connect_enabled(
      config_center_->IsEnablePrivacyScreen());
  main->set_privacy_local_unlock_allowed(config_center_->IsPrivacyLocalUnlockAllowed());
#ifdef __APPLE__
  main->set_auto_virtual_display_available(true);
  main->set_auto_virtual_display(config_center_->IsAutoVirtualDisplay());
  main->set_immersive_fullscreen_available(true);
  main->set_immersive_fullscreen(config_center_->IsMacosImmersiveFullscreenEnabled());
#endif
  main->set_lock_on_disconnect_enabled(config_center_->IsLockOnDisconnect());
  main->set_trusted_devices_only(config_center_->IsTrustedDevicesOnly());
#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  main->set_privacy_setting_available(true);
  main->set_lock_on_disconnect_available(true);
#else
  main->set_privacy_setting_available(false);
  main->set_lock_on_disconnect_available(false);
#endif
#if defined(_WIN32) || defined(__APPLE__)
  const auto mode = config_center_->GetPrivacyScreenMode();
  const auto& modes = kPrivacyScreenModes;
  const auto selected = std::find(std::begin(modes), std::end(modes), mode);
  main->set_privacy_mode_index(selected == std::end(modes) ? 0 : static_cast<int>(selected - modes));
#endif
#if defined(__OHOS__)
  // The sandbox default is not the system desktop. Show the actual receive
  // location until a public directory has been selected and authorized.
  main->set_file_save_path(UiText(file_transfer_save_path_buf_[0]
      ? std::string(file_transfer_save_path_buf_)
      : FileReceiver().OutputDir().string()));
#else
  main->set_file_save_path(file_transfer_save_path_buf_);
#endif
  const auto proxy = config_center_->GetProxySettings();
  main->set_proxy_mode_index(static_cast<int>(proxy.mode));
  main->set_system_proxy_display(UiText(proxy.mode == ProxyMode::System ? proxy.url : ""));
  main->set_legacy_proxy_available(proxy.mode == ProxyMode::SignalingOnly);
  main->set_signaling_proxy(UiText(proxy.url));
  main->set_proxy_username(UiText(proxy.username));
  main->set_proxy_password("");
  main->set_proxy_has_password(!proxy.credential.empty());

  main->set_self_host_settings_error("");
  main->set_gallery_resolution_index(ui_->gallery.stream_settings.resolution);
  main->set_gallery_frame_rate_index(ui_->gallery.stream_settings.FrameRateIndex());
  main->set_gallery_resolution_draft(ui_->gallery.stream_settings.resolution);
  main->set_gallery_frame_rate_draft(ui_->gallery.stream_settings.FrameRateIndex());
  main->set_gallery_bandwidth_index(ui_->gallery.stream_settings.BandwidthIndex());
  main->set_gallery_bandwidth_draft(ui_->gallery.stream_settings.BandwidthIndex());
  main->set_gallery_settings_error("");
}

void GuiApplication::BindMainCallbacks(bool gallery_window) {
  auto* main = ui_->Window(gallery_window).operator->();
  main->on_gallery_pointer([this, main](slint::PointerEventButton button,
                                 slint::PointerEventKind kind, float x,
                                 float y) {
    if (!ui_->gallery_control_id.empty() && !ui_->gallery_transition.Active())
      SendPointerInput(static_cast<int>(button), static_cast<int>(kind), x, y,
                       main->get_gallery_pointer_shift());
  });
  main->on_gallery_scroll([this, main](float dx, float dy, float x, float y) {
    if (!ui_->gallery_control_id.empty() && !ui_->gallery_transition.Active())
      SendScrollInput(dx, dy, x, y, main->get_gallery_pointer_shift(),
                      IsPreciseScrollEvent(main->window()));
  });
  main->on_gallery_key([this](slint::SharedString text, bool pressed,
                             bool ctrl, bool alt, bool shift, bool meta) {
    if (!ui_->gallery_control_id.empty() && !ui_->gallery_transition.Active())
      SendKeyInput(std::string(text), pressed, ctrl, alt, shift, meta);
  });
  main->on_open_gallery([this] { ShowGalleryWindow(); });
  main->on_connection_mode_changed([this, main](bool lan_mode) {
    if (!IdConnectionsAllowed()) return;
    const auto mode = lan_mode ? ConfigCenter::CONNECTION_MODE::DIRECT_IP
                               : ConfigCenter::CONNECTION_MODE::DEVICE_ID;
    if (config_center_->SetConnectionMode(mode) != 0) {
      LOG_WARN("Could not save connection mode preference");
      main->set_offline_warning(UiText(
          localization::Literal("无法保存连接模式，下次启动可能不会恢复当前模式。", localization_language_index_)));
    }
  });
  main->on_toggle_gallery_fullscreen(
      [this] { ToggleGalleryFullscreen(); });
  main->on_gallery_action(
      [this, main](slint::SharedString action, slint::SharedString value) {
        GalleryAction(std::string(action), std::string(value),
                      main->get_gallery_mode());
      });
  main->on_gallery_swap([this, main](slint::SharedString source,
                                     slint::SharedString target) {
    if (!main->get_gallery_mode()) return true;
    auto updated = ui_->gallery;
    if (!updated.SwapPositions(std::string(source), std::string(target),
                               ui_->gallery_ids))
      return true;
    if (!updated.Save(ui_->gallery_path)) return false;
    ui_->gallery = std::move(updated);
    ui_->gallery_synced = {};
    SyncGallery();
    return true;
  });
  main->on_gallery_add_device(
      [this](slint::SharedString id, slint::SharedString password,
             slint::SharedString group, bool remember) {
        return AddGalleryDevice(std::string(id), std::string(password),
                                std::string(group), remember);
      });
  main->on_gallery_add_ip(
      [this](slint::SharedString endpoint, slint::SharedString password,
             slint::SharedString group, bool remember) {
        return AddGalleryDevice(std::string(endpoint), std::string(password),
                                std::string(group), remember, true);
      });
  main->on_gallery_import_recent([this](slint::SharedString group) {
    return ImportGalleryRecent(std::string(group));
  });
  main->on_device_group_action(
      [this, main](slint::SharedString action, slint::SharedString value) {
        DeviceGroupAction(std::string(action), std::string(value),
                          main->get_gallery_mode());
      });
  main->on_device_group_save([this, main](slint::SharedString group) {
    return SaveDeviceGroups(std::string(group), main->get_gallery_mode());
  });
  main->on_recent_group_selected([this](int index) {
    if (index == 1) ui_->recent_group_filter = "";
    else if (index >= 2 && index - 2 < int(ui_->recent_filter_groups.size()))
      ui_->recent_group_filter = ui_->recent_filter_groups[index - 2];
    else ui_->recent_group_filter.reset();
    SyncMainWindow();
  });
  main->on_recent_direction_selected([this] { SyncMainWindow(); });
  main->on_rename_group(
      [this, main](slint::SharedString old_name, slint::SharedString new_name) {
        return RenameGroup(std::string(old_name), std::string(new_name),
                           main->get_gallery_mode());
      });
  main->on_delete_group([this](slint::SharedString name) {
    return DeleteGroup(std::string(name));
  });
  main->on_delete_announcement([this](slint::SharedString id,
                                          slint::SharedString revision) {
    const auto parse = [](const slint::SharedString& value)
        -> std::optional<int64_t> {
      const std::string_view text(value.data());
      int64_t number = 0;
      const auto result =
          std::from_chars(text.data(), text.data() + text.size(), number);
      if (result.ec != std::errc{} ||
          result.ptr != text.data() + text.size() || number <= 0)
        return std::nullopt;
      return number;
    };
    const auto announcement_id = parse(id);
    const auto announcement_revision = parse(revision);
    if (!announcement_id || !announcement_revision) return;
    announcements_.Dismiss(*announcement_id, *announcement_revision);
    SyncAnnouncements();
  });
  main->on_refresh_announcements([this] { announcements_.Refresh(); });
  main->on_read_all_announcements([this] {
    announcements_.ReadAll();
    SyncAnnouncements();
  });
  main->on_open_announcement_link([this](slint::SharedString link) {
    const std::string url(link);
    if (announcement_text::IsWebUrl(url)) OpenUrl(url);
  });
  main->on_load_more_announcements([this] {
    announcements_.LoadMore();
    SyncAnnouncements();
  });
  main->on_open_announcement([this](slint::SharedString id,
                                         slint::SharedString revision) {
    const auto snapshot = announcements_.Get();
    for (const auto& item : snapshot.items) {
      if (std::to_string(item["id"].get<int64_t>()) != id.data() ||
          std::to_string(item["revision"].get<int64_t>()) != revision.data())
        continue;
      ui_->announcement_selected_id = id.data();
      ui_->announcement_selected_revision = revision.data();
      ui_->announcement_version = UINT64_MAX;
      announcements_.Read(item["id"], item["revision"]);
      SyncAnnouncements();
      break;
    }
  });
  main->window().on_close_requested([this, main] {
    // Closing DeskHub disconnects its remote sessions. The connection window
    // still minimizes to the tray without terminating the application.
    if (main->get_gallery_mode()) CloseGalleryWindow();
    else MinimizeMainWindowToTray();
    return slint::CloseRequestResponse::HideWindow;
  });
  main->on_main_title_drag([this, main](int phase, float x, float y) {
    if (ui_) {
      DragWindow(ui_->Window(main->get_gallery_mode()), phase, x, y,
                 main->get_gallery_mode() ? ui_->gallery_drag : ui_->main_drag);
    }
  });
  main->on_minimize_main_window([this, main] {
    if (ui_) {
      main->window().set_minimized(true);
    }
  });
  main->on_close_main_window([this, main] {
    if (!ui_) {
      return;
    }
    if (main->get_gallery_mode()) CloseGalleryWindow();
    else MinimizeMainWindowToTray();
    main->hide();
  });
  main->on_copy_local_id([this] {
    if (server_switching_ || !client_id_[0]) return false;
    if (!SDL_SetClipboardText(client_id_)) {
      LOG_WARN("Copy local id failed: {}", SDL_GetError());
      return false;
    }
    return true;
  });
  main->on_is_invite([](slint::SharedString input) {
    return !TemporaryPassword::Normalize(std::string_view(input)).empty();
  });
  main->on_parse_invite_uses([](slint::SharedString value) {
    const std::string_view text(value);
    int uses = 0;
    const auto end = text.data() + text.size();
    const auto result = std::from_chars(text.data(), end, uses);
    return result.ec == std::errc{} && result.ptr == end && uses > 0 &&
           uses <= TemporaryPassword::max_uses ? uses : 0;
  });
  main->on_manage_invite([this, main](slint::SharedString action, int minutes, int uses) {
    ManageInvite(main->get_lan_mode(), std::string(action), minutes, uses);
    SyncTemporaryPassword();
  });
  main->on_copy_password([this](slint::SharedString password) {
    return !server_switching_ && !password.empty() && clipboard_.SetLocalTextWithoutSync(std::string(password));
  });
  main->on_signal_reconnect_requested([this](bool register_device) {
    if (!server_switching_ && (!HasRegistration() ||
        (managed_host_frontend_ && config_center_->IsSelfHosted() && !client_id_[0]))) {
      SwitchServer(config_center_->ActiveServer());
      return;
    }
#ifdef _WIN32
    if (DetachedHostFrontend() && service_host_in_other_session_) {
      offline_warning_text_ = localization::host_other_session[localization_language_index_];
      show_offline_warning_window_ = true;
      return;
    }
#endif
    LOG_INFO("Signal reconnect requested from the status bar");
    if (ForceSignalReconnect(register_device) != 0) {
      LOG_WARN("Signal reconnect could not be started");
      offline_warning_text_ = localization::host_reconnect_failed[localization_language_index_];
      show_offline_warning_window_ = true;
    }
  });
  main->on_toggle_password_visibility([this, main] {
    show_password_ = !show_password_;
    main->set_password_visible(show_password_);
  });
  main->on_reset_password([this, main](slint::SharedString value) {
    const std::string password(value);
    if (!main->get_lan_mode()) return RequestPasswordChange(password);
    if (!lan::ValidPassword(password)) return false;
    if (!LanAvailable()) return true;  // The initialization error is shown on the main view.
    try {
      lan_error_.clear();
      lan_->SetPassword(password);
      main->set_lan_password_pending(lan_->password_pending());
    } catch (const std::exception& error) {
      lan_error_ = error.what();
    }
    return true;
  });
  main->on_refresh_password([this] {
    const auto password = GenerateRandomPassword(password_saved_);
    if (!password) {
      LOG_ERROR("Could not generate a random password");
      offline_warning_text_ = localization::failed[localization_language_index_];
      show_offline_warning_window_ = true;
      return;
    }
    RequestPasswordChange(*password);
  });
  main->on_lan_select_address([this, main](slint::SharedString address) {
    if (!LanAvailable()) {
      main->set_lan_endpoint_error(UiText(lan_error_.empty() ? "Busy" : lan_error_));
      return false;
    }
    try {
      lan_->identity().SelectAddress(std::string(address));
      const auto port =
          UiText(std::to_string(lan_->PortFor(std::string(address))));
      main->set_lan_listener_ip(address);
      main->set_lan_listener_ipv6(std::string(address).find(':') !=
                                  std::string::npos);
      main->set_lan_listener_port(port);
      main->set_lan_local_port(port);
      main->set_lan_port_dirty(false);
      main->set_lan_endpoint_error("");
      return true;
    } catch (const std::exception& error) {
      main->set_lan_endpoint_error(UiText(error.what()));
      return false;
    }
  });
  main->on_lan_configure([this, main](slint::SharedString address,
                                      slint::SharedString port) {
    if (!LanAvailable()) {
      main->set_lan_endpoint_error(UiText(lan_error_.empty() ? "Busy" : lan_error_));
      return false;
    }
    try {
      const auto port_number = lan::ParsePort(std::string(port));
      lan_->Configure(std::string(address), port_number);
      const auto normalized_port = UiText(std::to_string(port_number));
      main->set_lan_listener_ip(address);
      main->set_lan_listener_ipv6(std::string(address).find(':') !=
                                  std::string::npos);
      main->set_lan_listener_port(normalized_port);
      main->set_lan_local_port(normalized_port);
      main->set_lan_port_dirty(false);
      lan_error_.clear();
      main->set_lan_endpoint_error("");
      return true;
    } catch (const std::exception& error) {
      main->set_lan_endpoint_error(UiText(error.what()));
      return false;
    }
  });
  main->on_lan_reset_password([this] {
    if (LanAvailable()) {
      lan_error_.clear();
      lan_->ResetPassword();
    }
  });
  main->on_lan_copy_text([this](slint::SharedString value) {
    if (!SDL_SetClipboardText(std::string(value).c_str())) {
      lan_error_ = "Cannot copy text";
      return false;
    }
    return true;
  });
  main->on_lan_prepare_connect([this, main, gallery_window](slint::SharedString endpoint, bool use_saved_password) {
    if (ui_->Window(!gallery_window)->get_lan_open() || lan_connecting_)
      return UiText("Busy");
    try {
      const auto [address, port] = lan::ParseEndpoint(Trim(std::string(endpoint)), 52888);
      if (!LanAvailable()) return UiText(lan_error_.empty() ? "Busy" : lan_error_);
      lan_expected_key_.clear();
      lan_saved_password_ = false;
      main->set_lan_key_change("");
      main->set_lan_prompt_endpoint(UiText(lan::FormatEndpoint(address, port)));
      main->set_lan_remote_address(UiText(address));
      main->set_lan_remote_port(UiText(std::to_string(port)));
      main->set_lan_retry_after(lan_->RetryAfter(address, port));
      // History is newest first. Match both address and port, and only use
      // the latest matching record when an endpoint has been reused.
      for (const auto& [_, recent] : recent_connections_) {
        if (recent.lan.address != address ||
            recent.lan.port != port)
          continue;
        lan_expected_key_ = recent.lan.fingerprint;
        const auto origin = gallery_window ? Thumbnail::ConnectionOrigin::Background
                                           : Thumbnail::ConnectionOrigin::Foreground;
        const auto password = use_saved_password && recent.remember_password
            ? thumbnail_->LoadConnectionPassword(recent.remote_id, origin, lan_expected_key_) : "";
        if (!password.empty()) {
          lan_saved_password_ = true;
          main->set_lan_access_password(UiText(password));
          main->set_lan_remember_password(true);
        }
        break;
      }
      lan_error_.clear();
      main->set_lan_message("");
      return slint::SharedString{};
    } catch (const std::exception& error) {
      return UiText(error.what());
    }
  });
  main->on_lan_cancel_connect([this, main] {
    if (lan_ && lan_connecting_) lan_->Close(lan_connecting_);
    lan_connecting_.reset();
    main->set_lan_connecting(false);
    lan_error_.clear();
    main->set_lan_message("");
  });
  main->on_lan_connect([this, main](slint::SharedString address,
                              slint::SharedString port,
                              slint::SharedString password, bool remember, bool view_only) {
    try {
      ConnectLan(std::string(address), lan::ParsePort(std::string(port)),
                 std::string(password), remember,
                 {main->get_gallery_mode(), view_only});
      if (lan_connecting_) main->set_lan_key_change("");
    } catch (const std::exception& error) {
      lan_error_ = error.what();
    }
    main->set_lan_connecting(lan_connecting_ != nullptr);
    main->set_lan_message(UiText(lan_error_));
  });
  const auto connect = [this, main](slint::SharedString id) {
    ConnectFromUi(std::string(id), main->get_connect_view_only());
  };
  main->on_connect_requested(connect);
  main->on_format_remote_id([](slint::SharedString value) {
    return UiText(FormatRemotePeerIdInput(std::string_view(value)));
  });
  main->on_recent_connect(connect);
  main->on_recent_view_only(
      [this](slint::SharedString id) { ConnectFromUi(std::string(id), true); });
  main->on_recent_disconnect([this](slint::SharedString id) {
    const std::string remote_id(id);
    if (auto props = FindRemoteSession(remote_id);
        props && props->connection_status_ == MiniRtcConnectionConnected &&
        !props->closing_) {
      DisconnectSession(props->remote_id_);
      SyncMainWindow();
    }
  });
  main->on_recent_edit_alias(
      [this](slint::SharedString id, slint::SharedString alias) {
        const std::string remote_id(id);
        const std::string trimmed = Trim(std::string(alias));
        if (trimmed.empty()) {
          settings_.EraseRecentConnectionAlias(remote_id);
        } else {
          settings_.SetRecentConnectionAlias(remote_id, trimmed);
        }
        settings_.SaveRecentConnectionAliases();
        reload_recent_connections_ = true;
        ui_->gallery_synced = {};
      });
  main->on_save_recent_password([this](slint::SharedString id, bool lock_screen,
                                       slint::SharedString input, bool blank) -> slint::SharedString {
    const auto error = [this](const char* message) {
      return UiText(localization::Literal(message, localization_language_index_));
    };
    const std::string remote_id(id);
    const auto row = std::find_if(recent_connections_.begin(), recent_connections_.end(),
        [&](const auto& entry) {
          return entry.second.remote_id == remote_id && entry.second.controller_id.empty();
        });
    if (!thumbnail_ || row == recent_connections_.end())
      return error("无法保存密码，请检查系统凭据库后重试。");
    if (blank && (!lock_screen || row->second.platform != HostPlatform::Windows))
      return error("此设备暂不支持自动解锁。");
    unlock::Password password;
    password.blank = blank;
    password.text.assign(input.data(), input.size());
    if (lock_screen) {
      if ((row->second.platform != HostPlatform::Windows && row->second.platform != HostPlatform::Linux &&
           row->second.platform != HostPlatform::Unknown) ||
          !unlock::EditPassword(thumbnail_->UnlockHistoryKey(remote_id), password))
        return error("无法保存密码，请检查系统凭据库后重试。");
    } else {
      if (!row->second.lan.address.empty() && !lan::ValidPassword(password.text))
        return error("访问密码必须为 6 位英文字母或数字，区分大小写。");
      if (password.text.empty() || password.text.size() > 6 ||
          password.text.find_first_not_of("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz") != std::string::npos)
        return error("请输入 1–6 位英文字母或数字密码");
      const auto result = thumbnail_->EditConnectionPassword(remote_id, password.text);
      if (result == Thumbnail::PasswordEditResult::MissingFingerprint)
        return error("请先通过此域名连接并勾选「保存密码」，以确认设备身份。");
      if (result != Thumbnail::PasswordEditResult::Saved)
        return error("无法保存密码，请检查系统凭据库后重试。");
      ReloadRecentConnections();
    }
    return {};
  });
  main->on_recent_delete([this](slint::SharedString id) {
    const std::string remote_id(id);
    const auto connection = std::find_if(
        recent_connections_.begin(), recent_connections_.end(),
        [&](const auto& entry) { return entry.second.remote_id == remote_id; });
    if (connection != recent_connections_.end()) {
      if (thumbnail_->DeleteThumbnail(connection->first) != 0) return;
      if (ui_->gallery.HasAssignments(remote_id) && !ui_->gallery.Contains(remote_id)) {
        auto updated = ui_->gallery;
        updated.Forget(remote_id);
        if (updated.Save(ui_->gallery_path)) ui_->gallery = std::move(updated);
      }
      settings_.EraseRecentConnectionAlias(remote_id);
      settings_.SaveRecentConnectionAliases();
      reload_recent_connections_ = true;
    }
  });
  main->on_browse_save_path([this, main, gallery_window] {
    const auto& title =
        localization::file_transfer_save_path[localization_language_index_];
#if _WIN32
    if (exit_ || ui_->file_dialog_open) return;
    const HWND owner = main->window().win32_hwnd();
    if (!owner) return;
    try {
      std::stop_source stop;
      std::packaged_task<std::string()> select(
          [owner, title, initial_folder = std::string(main->get_file_save_path()),
           token = stop.get_token()] {
            return ChooseWindowsFolder(owner, title, initial_folder, token);
          });
      auto result = select.get_future();
      std::thread(std::move(select)).detach();
      ui_->receive_folder_dialog.emplace(gallery_window, std::move(stop),
                                         std::move(result));
      main->set_receive_folder_pending(true);
      ui_->file_dialog_open = true;
    } catch (const std::system_error& error) {
      LOG_WARN("Failed to start the Windows folder picker: {}", error.what());
    }
#else
    (void)gallery_window;
    const char* folder = tinyfd_selectFolderDialog(
        title.c_str(),
        file_transfer_save_path_buf_[0] ? file_transfer_save_path_buf_
                                        : nullptr);
    if (folder) {
      main->set_file_save_path(folder);
    }
#endif
  });
  BindTrustedDeviceCallbacks(gallery_window);
  main->on_check_proxy([this, main] {
    if (ui_->proxy_check.valid()) return;
    const auto mode = static_cast<ProxyMode>(main->get_proxy_mode_index());
    auto endpoint = mode == ProxyMode::System ? FixedSystemProxy() :
        ConfigCenter::NormalizeNetworkProxy(std::string(main->get_signaling_proxy()));
    if (!endpoint || endpoint->empty()) {
      main->set_proxy_check_result(UiText((mode == ProxyMode::System ? localization::proxy_system_missing :
          localization::network_proxy_invalid)[localization_language_index_]));
      return;
    }
    const auto current = config_center_->GetProxySettings();
    const std::string user = mode == ProxyMode::Manual ? std::string(main->get_proxy_username()) : "";
    std::string password = mode == ProxyMode::Manual ? std::string(main->get_proxy_password()) : "";
    if (!user.empty() && password.empty() && current.username == user && current.url == *endpoint &&
        !config_center_->GetProxyPassword(current, password)) {
      main->set_proxy_check_result(UiText(localization::network_proxy_invalid[localization_language_index_]));
      return;
    }
    const bool self_hosted = main->get_self_hosted_enabled();
    const auto host = self_hosted ? std::string(main->get_server_host()) : config_center_->GetDefaultServerHost();
    const int port = self_hosted ? ParsePort(main->get_server_port()).value_or(0) :
        mode == ProxyMode::SignalingOnly ? config_center_->GetDefaultSignalServerPort() : ConfigCenter::PublicProxySignalPort();
    if (mode == ProxyMode::System) main->set_system_proxy_display(UiText(*endpoint));
    MiniRtcSignalServerAddress parsed{};
    if (MiniRtcParseSignalServerAddress(host.data(), host.size(), &parsed) != 0 || port < 1 || port > 65535) {
      main->set_proxy_check_result(UiText(localization::proxy_unreachable[localization_language_index_]));
      return;
    }
    ui_->proxy_check_target = std::string(parsed.host) + ":" + std::to_string(parsed.port ? parsed.port : port);
    ui_->proxy_check_gallery = main->get_gallery_mode();
    ui_->proxy_check_revision = main->get_proxy_draft_version();
    ui_->main->set_proxy_check_pending(true);
    ui_->Window(true)->set_proxy_check_pending(true);
    main->set_proxy_check_result("");
    ui_->proxy_check = std::async(std::launch::async, [url = *endpoint, user, password = std::move(password), host, port] {
      const MiniRtcNetworkProxy proxy{sizeof(proxy), MiniRtcNetworkProxyVersion, url.c_str(), user.c_str(), password.c_str()};
      return MiniRtcCheckNetworkProxy(&proxy, host.c_str(), port);
    });
  });
  main->on_save_settings([this, main] {
    return SaveSettingsFromUi(main->get_gallery_mode());
  });
  main->on_cancel_settings([this, main] {
    ResetSettingsUi(main->get_gallery_mode());
  });
#if defined(__OHOS__)
  main->on_refresh_autostart_status([] { RefreshHarmonyAutostartStatus(); });
#endif
  main->on_select_server([this, gallery_window](int index) {
    SelectDraftServer(gallery_window, index);
  });
  main->on_edit_server([this, gallery_window](int index) {
    EditDraftServer(gallery_window, index);
  });
  main->on_save_self_hosted_settings([this, gallery_window] {
    return ValidateSelfHostedSettingsFromUi(gallery_window);
  });
  main->on_remove_server([this, main, gallery_window] {
    auto& draft = server_drafts_[gallery_window];
    const int index = main->get_server_edit_index();
    if (index <= 0 || index >= static_cast<int>(draft.size()) ||
        draft[index].Key() == config_center_->ActiveServer().Key()) return;
    const int selected = main->get_server_index();
    draft.erase(draft.begin() + index);
    server_draft_dirty_[gallery_window] = true;
    RefreshServerDraft(gallery_window, selected == index ? -1 : selected - (selected > index));
  });
  main->on_cancel_self_hosted_settings([this, main, gallery_window] {
    SelectDraftServer(gallery_window, main->get_server_index());
  });
  main->on_server_action([this](int action) {
    const auto& change = server_switch_;
    if (!action) return CancelServerSwitch();
    if (change.state != SwitchState::Confirm && change.state != SwitchState::Rejected) return;
    const auto choice = action == 2 ? SwitchAction::Register :
        change.state == SwitchState::Confirm || change.action == SwitchAction::Reuse
            ? SwitchAction::Reuse : SwitchAction::Select;
    SwitchServer(change.target, choice, change.expected_id);
  });
  main->on_cancel_update([this] {
#if CROSSDESK_HAS_UPDATER
    const auto& latest = update_checker_->latest();
    if (updater_ && latest) updater_->Defer(latest->update_envelope);
    if (updater_ && updater_->busy() && !updater_->downloading_in_background()) updater_->Cancel();
#endif
  });
  main->on_open_manual_download([this] {
    const auto& latest = update_checker_->latest();
    OpenUrl(latest && !latest->download_url.empty() ? latest->download_url
                                                   : updater::kReleasesPageUrl);
  });
  main->on_open_download([this, main] {
#if CROSSDESK_HAS_UPDATER
    const auto& latest = update_checker_->latest();
    if (updater_ && updater_->busy()) return;
    if (updater_ && latest && updater_->Available(latest->update_envelope, latest->version)) {
      // A manual choice, including dismissing the confirmation, takes
      // precedence over this launch's idle timer.
      updater_->Defer(latest->update_envelope);
      ui_->confirming_update = latest->update_envelope;
      main->set_about_open(false);
      main->set_update_open(true);
      main->set_update_confirm_open(true);
      return;
    }
#endif
    main->invoke_open_manual_download();
  });
  main->on_confirm_update([this, main] {
    if (!main->get_update_confirm_open()) return;
    for (const auto& window : {ui_->main, ui_->wall})
      window->set_update_confirm_open(false);
#if CROSSDESK_HAS_UPDATER
    const auto& latest = update_checker_->latest();
    if (!updater_ || updater_->busy() || !latest || !update_checker_->update_available() ||
        ui_->confirming_update != latest->update_envelope ||
        !updater_->Available(latest->update_envelope, latest->version)) return;
    updater_->Start(latest->update_envelope, config_center_->GetUpdateProxy());
    // Disable both windows immediately, before the next polling tick.
    for (const auto& window : {ui_->main, ui_->wall}) {
      window->set_update_download_state(ui::UpdateDownloadState::Idle);
      window->set_update_install_busy(updater_->busy());
      window->set_update_install_failed(
          updater_->state() == updater::Controller::State::Failed);
      window->set_update_install_status("");
    }
#endif
  });
  about::Populate(ui_->Window(gallery_window));
  main->on_open_about_link([this](slint::SharedString url) {
    const std::string link(url);
    if (link.starts_with("https://")) OpenUrl(link);
  });
  main->on_open_website([this] {
    // [custom] Point website link in update modal to custom GitHub Releases page.
    OpenUrl(updater::kReleasesPageUrl);
  });
  main->on_prepare_vb_cable([this] {
#ifdef _WIN32
    std::lock_guard lock(incoming_microphone_mutex_);
    StartVbCableSetupLocked();
#endif
  });
  main->on_open_feedback_github([] {});
  main->on_copy_diagnostics([this](bool failure) {
    const auto text = DiagnosticReport(failure);
    if (text.empty()) return false;
    return SDL_SetClipboardText(text.c_str());
  });
  main->on_export_diagnostic_logs([this] { ExportDiagnosticLogs(); });
  main->on_dismiss_release_welcome([this] {
    ui_->main->set_release_welcome_open(false);
    // Retry if the initial write failed while the dialog was on screen.
    if (config_center_->GetLastPresentedRelease() != CROSSDESK_VERSION &&
        config_center_->SetLastPresentedRelease(CROSSDESK_VERSION) != 0) {
      LOG_WARN("Could not persist the displayed release version");
    }
  });
  main->on_check_for_updates([this] {
    // [custom] Allow manual update checks against custom GitHub Releases manifest.
    update_checker_->RequestCheck();
    SyncMainWindow();
  });
  main->on_connection_cancel([this] {
    DisconnectSession(ui_->connection_dialog_remote_id);
    re_enter_remote_id_ = true;
    show_connection_status_window_ = false;
  });
  main->on_connection_retry([this] {
    const auto id = ui_->connection_dialog_remote_id;
    const auto props = FindRemoteSession(id);
    const auto error = reconnect_errors_.find(id);
    if (error == reconnect_errors_.end() && (!props || !props->join_error_)) return;
    const auto mode = error != reconnect_errors_.end() ? error->second.mode
        : RemoteSession::StartMode{ui_->connection_dialog_gallery, props->view_only_.load()};
    ConnectTo(id, props ? props->remote_password_ : "", props && props->remember_password_,
              true, mode);
    SyncConnectionDialog();
  });
  main->on_connection_acknowledge([this] {
    const auto& id = ui_->connection_dialog_remote_id;
    const auto props = FindRemoteSession(id);
    if (reconnect_errors_.count(id) ||
        (props && (props->join_error_ || props->connection_status_ == MiniRtcConnectionNoSuchTransmissionId ||
                   props->connection_status_ == MiniRtcConnectionRemoteUnavailable))) {
      DisconnectSession(id);
      re_enter_remote_id_ = true;
    }
    show_connection_status_window_ = false;
  });
  main->on_connection_submit_password([this](slint::SharedString value,
                                             bool remember) {
    const auto props = FindRemoteSession(ui_->connection_dialog_remote_id);
    const std::string password(value);
    const bool temporary = !TemporaryPassword::Normalize(password).empty();
    if (!props || password.empty() || (password.size() > 6 && !temporary)) {
      return;
    }
    if (!props->connection_auth_.Begin(password)) return;
    std::memset(props->remote_password_, 0, sizeof(props->remote_password_));
    std::memcpy(props->remote_password_, password.data(), password.size());
    props->remember_password_ = remember && !temporary;
    props->rejoin_ = true;
    need_to_rejoin_ = true;
  });
  main->on_open_permissions([this, main] {
#ifdef __APPLE__
    mac_permission_dialog_dismissed_ = false;
    mac_permission_dialog_requested_ = true;
    show_request_permission_window_ = true;
    if (main->get_gallery_mode()) ShowMainWindow();
#endif
  });
  main->on_dismiss_permissions([this] {
#ifdef __APPLE__
    mac_permission_dialog_dismissed_ = true;
    mac_permission_dialog_requested_ = false;
    show_request_permission_window_ = false;
#endif
  });
  main->on_retry_permission_migration([this] {
#ifdef __APPLE__
    StartMacPermissionMigration(true);
#endif
  });
  main->on_request_screen_recording_permission([this] {
#ifdef __APPLE__
    OpenScreenRecordingPreferences();
    mac_screen_recording_permission_requested_ = true;
    RefreshMacPermissionStatus(true);
#endif
  });
  main->on_install_virtual_microphone([this] {
#ifdef __APPLE__
    OpenMacMicrophoneInstaller();
#endif
  });
  main->on_request_accessibility_permission([this] {
#ifdef __APPLE__
    OpenAccessibilityPreferences();
    mac_accessibility_permission_requested_ = true;
    RefreshMacPermissionStatus(true);
#endif
  });
  main->on_open_portable_service([this] {
#if _WIN32 && CROSSDESK_PORTABLE
    if (portable_service_install_state_.load(std::memory_order_acquire) ==
        PortableServiceInstallState::installing) return;
    JoinPortableWindowsServiceInstallThread();
    portable_service_prompt_checked_ = false;
    CheckPortableWindowsService();
    portable_service_needs_repair_ =
        portable_service_needs_repair_ || portable_service_installed_;
    portable_service_install_state_.store(PortableServiceInstallState::idle,
                                          std::memory_order_release);
    show_portable_service_install_window_ = true;
    ShowMainWindow();
#endif
  });
  main->on_install_portable_service([this, main] {
#if _WIN32 && CROSSDESK_PORTABLE
    portable_service_do_not_remind_ = false;
    main->set_portable_service_do_not_remind(false);
    if (main->get_gallery_mode()) ui_->main->show();
    StartPortableWindowsServiceInstall();
#endif
  });
  main->on_cancel_portable_service([this, main] {
#if _WIN32 && CROSSDESK_PORTABLE
    if (portable_service_install_state_.load(std::memory_order_acquire) ==
        PortableServiceInstallState::installing) {
      return;
    }
    portable_service_do_not_remind_ =
        main->get_portable_service_do_not_remind();
    if (portable_service_do_not_remind_ && !portable_service_needs_repair_) {
      portable_service_prompt_suppressed_ = true;
      config_center_->SetPortableServicePromptSuppressed(true);
      show_portable_service_prompt_suppressed_window_ = true;
    }
    show_portable_service_install_window_ = false;
#endif
  });
  main->on_acknowledge_portable_service([this] {
#if _WIN32 && CROSSDESK_PORTABLE
    show_portable_service_install_window_ = false;
    portable_service_installed_ =
        portable_service_install_state_.load(std::memory_order_acquire) ==
        PortableServiceInstallState::succeeded;
    JoinPortableWindowsServiceInstallThread();
#endif
  });
  main->on_acknowledge_portable_service_suppressed([this] {
#if _WIN32 && CROSSDESK_PORTABLE
    show_portable_service_prompt_suppressed_window_ = false;
#endif
  });
}

bool GuiApplication::SaveClipboardSyncSetting(bool enabled) {
  if (config_center_->IsClipboardSyncEnabled() == enabled) return true;
  if (config_center_->SetClipboardSyncEnabled(enabled) != 0) return false;
  clipboard_.SetSyncEnabled(enabled);
  RefreshHostCapabilities();
  for (const auto& window : {ui_->main, ui_->wall})
    window->set_clipboard_sync_enabled(enabled);
  for (auto& [_, view] : ui_->streams) {
    view.window->set_clipboard_globally_enabled(enabled);
    view.window->set_clipboard_save_error("");
  }
  return true;
}


void GuiApplication::UpdateTickInterval() {
  const auto visible = [](const auto& window) {
    return window->window().is_visible() && !window->window().is_minimized();
  };
  const bool active = exit_ || visible(ui_->wall) ||
      !ui_->streams.empty() || !ui_->file_browsers.empty() ||
      !ui_->batch_operations.empty() || show_connection_status_window_ ||
      !session_cleanup_tasks_.empty() || !controller_cleanup_tasks_.empty() ||
      connection_peer_cleanup_.valid() || lan_connecting_ != nullptr ||
      ui_->proxy_check.valid() || HasActiveSession();
  // Slint handles animations and input on its own vsync loop; idle background
  // polling (tray, LAN, instance activation) only needs 100 ms.
  const auto interval = active ? 16ms : 100ms;
  if (ui_->timer.interval() != interval)
    ui_->timer.start(slint::TimerMode::Repeated, interval, [this] { Tick(); });
}

void GuiApplication::Tick() {
#if _WIN32
  if (ui_) {
    ui_->session_end.Start();  // Retry a transient native-window creation failure.
    if (ui_->session_end.Ending()) exit_ = true;
    if (ui_->session_end.ConsumeResume()) devices_.OnSystemResume();
  }
#endif
  if (exit_) {
    UpdateTickInterval();
    BeginShutdown();
    if (ShutdownDrained()) slint::quit_event_loop();
    return;
  }
  if (ui_->proxy_check.valid() && ui_->proxy_check.wait_for(0ms) == std::future_status::ready) {
    const int code = ui_->proxy_check.get();
    auto& window = ui_->Window(ui_->proxy_check_gallery);
    ui_->main->set_proxy_check_pending(false);
    ui_->Window(true)->set_proxy_check_pending(false);
    if (window->get_settings_open() && window->get_proxy_draft_version() == ui_->proxy_check_revision) {
      std::string result = (code == MiniRtcProxyWssReady ? localization::proxy_ready :
          localization::proxy_unreachable)[localization_language_index_];
      if (code > 0) result += " (CONNECT HTTP " + std::to_string(code) + ")";
      if (code == MiniRtcProxyCertificateFailed) result += " (TLS)";
      if (code == MiniRtcProxyTimeout) result += " (15 s)";
      if (code <= -1000) result += " (SOCKS5 " + std::to_string(-1000 - code) + ")";
      window->set_proxy_check_result(UiText(result + " · " + ui_->proxy_check_target));
    }
  }
  PollDiagnosticExport();
#ifdef _WIN32
  PollReceiveFolderDialog();
  TickLocalHost();
#endif
  TickLan();
  TickControllerTrust();
  TickMicrophone();
  auto& lan_dialog = ui_->Window(ui_->wall->get_lan_open());
  if (LanAvailable()) {
    const auto address = lan_->identity().settings().value("address", "");
    ui_->main->set_lan_listen_all(lan_->identity().listen_all());
    ui_->main->set_lan_password_pending(lan_->password_pending());
    ui_->main->set_lan_listening(lan_->listening());
    if (lan_connecting_ && lan_connecting_->authorized) {
      lan_dialog->set_lan_open(false);
      lan_connecting_.reset();
    } else if (lan_connecting_ && lan_connecting_->closing) {
      const auto& observed = lan_connecting_->observed_host_key;
      if (!observed.empty()) {
        lan_dialog->set_lan_key_change(
            UiText(lan_expected_key_ + "\n↓\n" + observed));
        lan_dialog->set_lan_access_password("");
        lan_expected_key_ = observed;
        lan_saved_password_ = false;
        lan_error_ = "HostKeyChanged";
      }
      lan_connecting_.reset();
    }
    lan_dialog->set_lan_connecting(lan_connecting_ != nullptr);
    int retry_after = 0;
    if (lan_dialog->get_lan_open()) {
      try {
        retry_after = lan_->RetryAfter(
            std::string(lan_dialog->get_lan_remote_address()),
            lan::ParsePort(std::string(lan_dialog->get_lan_remote_port())));
      } catch (const std::exception&) {
        // An incomplete address has no cooldown; input validation handles it.
      }
    }
    lan_dialog->set_lan_retry_after(retry_after);
    if (auto password = lan_->TakeNewPassword(); !password.empty())
      ui_->main->set_lan_new_password(UiText(password));
    const auto& available_interfaces = lan_->interfaces();
    const auto previous = ui_->main->get_lan_interfaces();
    bool changed = !previous || previous->row_count() != available_interfaces.size();
    for (size_t i = 0; !changed && i < available_interfaces.size(); ++i)
      changed = std::string_view(previous->row_data(i).value()) !=
                available_interfaces[i].address;
    if (changed) {
      std::vector<slint::SharedString> addresses;
      addresses.reserve(available_interfaces.size());
      std::vector<slint::SharedString> labels;
      labels.reserve(available_interfaces.size());
      for (const auto& network_interface : available_interfaces) {
        const auto& ip = network_interface.address;
        addresses.push_back(UiText(ip));
        labels.push_back(
            UiText(ip.find(':') == std::string::npos ? ip : "[" + ip + "]"));
      }
      ui_->main->set_lan_interface_labels(
          std::make_shared<slint::VectorModel<slint::SharedString>>(
              std::move(labels)));
      ui_->main->set_lan_interfaces(
          std::make_shared<slint::VectorModel<slint::SharedString>>(std::move(addresses)));
    }
    // Keep the current displayed address while it remains available, including
    // when a previously missing preferred address returns during a port edit.
    const auto previous_address = std::string(ui_->main->get_lan_listener_ip());
    auto display_address = previous_address.empty() ? address : previous_address;
    int interface_index = -1;
    for (size_t i = 0; i < available_interfaces.size(); ++i)
      if (available_interfaces[i].address == display_address) {
        interface_index = static_cast<int>(i);
        break;
      }
    if (interface_index < 0) {
      interface_index = available_interfaces.empty() ? -1 : 0;
      display_address = interface_index == 0
          ? available_interfaces.front().address : "";
    }
    const auto port =
        UiText(std::to_string(lan_->PortFor(display_address)));
    if (previous_address != display_address) {
      // A disappearing address must not transfer its unfinished port edit to
      // another interface. Explicit selection commits the old edit first.
      if (!previous_address.empty() && ui_->main->get_lan_port_dirty()) {
        ui_->main->set_lan_access_warning_endpoint(UiText(previous_address));
        ui_->main->set_lan_access_warning("Selected LAN interface is unavailable");
      }
      ui_->main->set_lan_port_dirty(false);
      ui_->main->set_lan_endpoint_error("");
      ui_->main->set_lan_local_port(port);
    }
    ui_->main->set_lan_listener_ip(UiText(display_address));
    ui_->main->set_lan_listener_ipv6(display_address.find(':') !=
                                     std::string::npos);
    ui_->main->set_lan_listener_port(port);
    ui_->main->set_lan_interface_index(interface_index);
    ui_->main->set_lan_interface_draft_index(interface_index);
    if (!ui_->main->get_lan_port_editing() && !ui_->main->get_lan_port_dirty())
      ui_->main->set_lan_local_port(port);
    ui_->main->set_lan_listener_error(UiText(
        display_address.empty() && !lan_->identity().listen_all()
                                ? "Selected LAN interface is unavailable"
                                : lan_->ListenerError(display_address)));
    // Show failures one address at a time, without interrupting edits or another
    // dialog. A working listener must not clear another address's error.
    if (ui_->main->get_lan_mode() && ui_->main->get_can_show_release_welcome() &&
        !ui_->main->get_lan_port_editing() && !ui_->main->get_lan_port_dirty()) {
      if (auto issue = lan_->TakeListenerWarning()) {
        ui_->main->set_lan_access_warning_endpoint(
            UiText(lan::FormatEndpoint(issue->address, issue->port)));
        ui_->main->set_lan_access_warning(UiText(issue->error));
      }
    }
  }
  const auto lan_message = lan_error_.rfind("ConnectionFailed", 0) == 0
                               ? std::string("ConnectionFailed")
                               : lan_error_;
  lan_dialog->set_lan_message(UiText(lan_message));
  HandleSessionCleanup();
  HandlePasswordChangeResult();
  HandleCredentialRecovery();
  TickServerSwitch();
  if (!HasRegistration() && (managed_host_frontend_ || IdConnectionsAllowed())) {
    signal_connection_indicator_.Reset();
    CreateConnectionPeer();
  }
  TickSignalReconnect();
#if defined(__linux__) && !defined(__OHOS__)
  HeadlessConsole::Instance().Poll(
      signal_connected_.load(),
      [this](const std::string& password) { RequestPasswordChange(password); },
      [this] {
        const auto password = GenerateRandomPassword(password_saved_);
        if (password) RequestPasswordChange(*password);
        else HeadlessConsole::Instance().NotifyKey("console_random_failed");
      },
      [this] { exit_ = true; });
#endif

  auto clipboard_update = ClipboardController::LocalUpdate::Poll;
  SDL_Event event;
#if defined(__APPLE__)
  // Slint's winit backend owns the macOS AppKit event loop. SDL_PollEvent()
  // implicitly pumps Cocoa events, so calling it from this Slint timer would
  // re-enter winit's event handler and abort the process. Only drain events
  // that are already in SDL's queue; clipboard changes are polled below and
  // tray/window actions use direct Slint callbacks on macOS.
  while (SDL_PeepEvents(&event, 1, SDL_GETEVENT, SDL_EVENT_FIRST,
                        SDL_EVENT_LAST) > 0) {
#else
  while (SDL_PollEvent(&event)) {
#endif
    if (event.type == SDL_EVENT_QUIT) {
      exit_ = true;
#ifndef __OHOS__
#ifdef _WIN32
    } else if (event.type == SDL_EVENT_AUDIO_DEVICE_ADDED) {
      RefreshVbCableEndpoint();
      if (event.adevice.recording) session_microphone_defaults_.Refresh();
      else RecoverVbCablePlaybackDefaults();
#endif
    } else if (event.type == SDL_EVENT_AUDIO_DEVICE_REMOVED) {
#ifdef _WIN32
      RefreshVbCableEndpoint();
#endif
      HandleMicrophoneDeviceRemoved(event.adevice.which);
#endif
    } else if (event.type == SDL_EVENT_CLIPBOARD_UPDATE) {
#ifdef __OHOS__
      // Harmony's pasteboard reports content changes without an SDL owner.
      clipboard_update = ClipboardController::LocalUpdate::ExternalChange;
#else
      if (!event.clipboard.owner)
        clipboard_update = ClipboardController::LocalUpdate::ExternalChange;
      else if (clipboard_update == ClipboardController::LocalUpdate::Poll)
        clipboard_update = ClipboardController::LocalUpdate::Check;
#endif
    }
  }
  clipboard_.HandleLocalUpdate(clipboard_update);
  clipboard_.ApplyPendingRemoteText();
  ProcessAutomationRequests();
#ifndef __OHOS__
  std::string activation_token;
  bool activation_requested =
      ui_->activation_receiver && ui_->activation_receiver->TakeRequest(&activation_token);
#ifdef __APPLE__
  if (ui_->tray) {
    // Winit has finished ordering pre-existing windows by the first Slint tick.
    ui_->tray->CreatePendingStatusItem();
    const auto reopen = ui_->tray->TakeReopenRequest();
    if (reopen == MacTray::ReopenRequest::MainWindow) activation_requested = true;
    if (reopen == MacTray::ReopenRequest::Dock && !activation_requested)
      ShowWindowForDockReopen();
  }
#endif
  if (activation_requested) ShowMainWindow(activation_token);
#endif
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  if (ui_->main_activation_attempts > 0) {
    --ui_->main_activation_attempts;
    const auto& window = ui_->main->window();
    if (window.wayland_surface()) {
      if (platform::ActivateWaylandWindow(window.wayland_display(),
              window.wayland_surface(), ui_->main_activation_token))
        ui_->main_activation_attempts = 0;
    } else {
      if (!ui_->x11_focus_display) ui_->x11_focus_display = XOpenDisplay(nullptr);
      if (X11ActivateWindow(ui_->x11_focus_display, "CrossDesk"))
        ui_->main_activation_attempts = 0;
    }
    if (ui_->main_activation_attempts == 0) ui_->main_activation_token.clear();
  }
  if (ui_->tray) {
    ui_->tray->ProcessEvents();
  }
#elif defined(_WIN32)
  if (ui_->tray) {
    ui_->tray->ProcessEvents();
  }
#endif
  if (ui_->login_launch_tray.pending()) {
    bool tray_ready_now = false;
#if defined(_WIN32) || defined(__APPLE__)
    tray_ready_now = ui_->tray && ui_->tray->IsReady();
#endif
    const auto poll_time = std::chrono::steady_clock::now();
    if (ui_->login_launch_tray.Poll(poll_time, tray_ready_now) ==
        LoginLaunchTrayPolicy::Action::kRetryMinimizeToTray) {
      if (ui_->login_launch_tray.CompleteRetry(MinimizeMainWindowToTray(),
                                               poll_time) ==
          LoginLaunchTrayPolicy::Action::kShowMainWindow) {
        LOG_WARN(
            "System tray did not become ready during login startup; showing "
            "main window");
        PresentInitialMainWindow();
      }
    }
  }
  const auto now = std::chrono::steady_clock::now();

  if (!unattended_host_ && now - ui_->system_proxy_checked >= 30s) {
    ui_->system_proxy_checked = now;
    const auto active = config_center_->GetProxySettings();
    if (active.mode == ProxyMode::System && !HasActiveSession() && !config_center_->IsIpDirectOnly()
#ifdef _WIN32
        && (!managed_host_frontend_ || (pending_local_config_.is_null() && !local_host_status_.config_dirty))
#endif
        ) {
      const auto current = FixedSystemProxy();
      if (current && *current != active.url &&
          config_center_->SetProxySettings({ProxyMode::System, *current}) == 0) {
        if (PublishSharedIdentity(true)) ApplySettingsFromConfig(true);
        else config_center_->SetProxySettings(active);
      }
    }
  }
  if (now - last_rejoin_check_time_ >= 1s) {
    last_rejoin_check_time_ = now;
    PollPendingIdJoins();
    if (need_to_rejoin_) HandlePendingRejoins();
  }

#ifdef __APPLE__
  if (!ui_->keychain_preparation_started && ui_->main->window().is_visible() &&
      !ui_->main->window().is_minimized()) {
    ui_->keychain_preparation_started = true;
    std::vector<std::string> remembered;
    for (const auto& [_, record] : recent_connections_)
      if (record.remember_password && record.controller_id.empty()) remembered.push_back(record.remote_id);
    ui_->keychain_preparation = std::async(std::launch::async,
        [store = thumbnail_, cache = cache_path_, ids = std::move(remembered)] {
          return store->PrepareMacKeychain(cache, ids);
        });
  }
  if (ui_->keychain_preparation.valid() && ui_->keychain_preparation.wait_for(0ms) ==
      std::future_status::ready && ui_->keychain_preparation.get())
    reload_recent_connections_ = true;
#endif
  const bool was_reloading_recent_connections = reload_recent_connections_;
  HandleRecentConnections();
  if (was_reloading_recent_connections && !reload_recent_connections_) {
    ui_->recent_model_signature.clear();
    ui_->recent_preview_images.clear();
  }
  HandleConnectionStatusChange();
  HandlePendingPresenceProbe();
  HandlePresenceProbeTimeout();
  HandlePrivacy();
  if (privacy_settings_changed_) {
    for (const auto& window : {ui_->main, ui_->wall})
      window->set_privacy_local_unlock_allowed(config_center_->IsPrivacyLocalUnlockAllowed());
    privacy_settings_changed_ = false;
  }
  HandleScreenLock();
  HandleWindowsServiceIntegration();
#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
  SyncXWaylandWindowActivation();
#else
  SyncStreamKeyboardFocus();
#endif
  auto* focused_stream = focus_on_stream_window_ ? FindStreamView(controlled_remote_id_) : nullptr;
#ifdef _WIN32
  // Another window may receive the up after taking mouse capture without
  // changing keyboard focus. Repair only buttons confirmed physically up.
  using Button = slint::PointerEventButton;
  const auto recover_release = [&](Button button, int vk) {
    const int id = static_cast<int>(button);
    if (!ui_->pressed_mouse_buttons.count(id) || GetCapture() ||
        GetAsyncKeyState(vk) < 0 || !IsDesktopReceivingInput(GetThreadDesktop(GetCurrentThreadId())))
      return;
    const bool main_stream = focused_stream && ui_->input_display < 0;
    FlushPointerMove();
    ReleasePressedMouseButtons(main_stream && focused_stream->window->get_game_mouse_active(), id);
    if (main_stream) focused_stream->window->invoke_set_remote_button(button, false);
  };
  if (!ui_->pressed_mouse_buttons.empty()) {
    recover_release(Button::Right, GetSystemMetrics(SM_SWAPBUTTON) ? VK_LBUTTON : VK_RBUTTON);
    recover_release(Button::Back, VK_XBUTTON1);
    recover_release(Button::Forward, VK_XBUTTON2);
  }
#endif
  if (focused_stream) {
    UpdateStreamKeyboardCapture(*focused_stream);
#ifndef __OHOS__
    const auto& drag = focused_stream->file_drag;
    if (drag && ((drag->drop_target.valid() && now >= drag->release_deadline) ||
        (focused_stream->sensitivity_capture != StreamView::SensitivityCapture::Active &&
         keyboard_.TakeEscapePress()))) CancelFileDrag(*focused_stream, true);
#endif
  }
  if (devices_.TakeFullscreenToggle() && focused_stream && ui_->gallery_control_id.empty()) {
    if (ui_->input_display < 0) {
      focused_stream->window->invoke_toggle_fullscreen();
    } else {
      focused_stream->display_windows.at(ui_->input_display).window->invoke_toggle_fullscreen();
    }
  }
#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  devices_.SetKeyboardLayoutMode(start_keyboard_capturer_ ? CurrentKeyboardLayoutMode()
                                                         : KeyboardLayoutMode::Physical);
#endif
  keyboard_.FlushPendingPaste();
  devices_.UpdateInteractions(WindowFullscreenKeyDown(),
                              !ui_->gallery_control_id.empty() &&
                                  !ui_->gallery_transition.Active());
  if (devices_.TakeLocalMuteFailure())
    ui_->main->set_offline_warning(UiText(localization::mute_local_audio_failed[localization_language_index_]));
  ShareLocalCursorState();

  CloseDisconnectedSessions();
  UpdateLocalization();
  SyncMainWindow();
  SyncGallery();
  SyncConnectionDialog();
  SyncPlatformDialogs();
  SyncStreamWindows();
  SyncSessionVideoStats();
  UpdateVideoFrameScheduler();
  SyncIncomingControllers();
  SyncTrustedDevices();
  for (auto it = ui_->file_browsers.begin(); it != ui_->file_browsers.end();) {
    if (!it->second->Tick()) it = ui_->file_browsers.erase(it);
    else {
      if (it->second->Visible())
        it->second->SetPeerName(SessionDisplayName(it->first));
      ++it;
    }
  }
  SyncClipboardNotification();
  SyncFileTransferNotifications();
  // Process queued connection requests and transfer updates before deciding
  // whether an automatic installation can start or commit on this tick.
  PollUpdateCheck();
#if defined(__APPLE__)
  // Native hide/show may complete after its callback. Re-evaluate after all
  // session windows have been synchronized, including the last session close.
  if (ui_->tray) ui_->tray->SyncDockVisibility();
#endif
  UpdateTickInterval();
}

void GuiApplication::PollUpdateCheck() {
  // [custom] Poll manual update checks and manual in-app updater progress only.
  // UpdateChecker is manual-only (never auto-polls) and automatic background
  // download/install are disabled below.
  const bool checked = update_checker_->Poll();
#if CROSSDESK_HAS_UPDATER
  if (updater_) {
    // The event loop is running and initialization has completed.
    static bool startup_confirmed = false;
    if (!startup_confirmed) {
      updater_->ConfirmStartup();
      startup_confirmed = true;
    }
    const auto& latest = update_checker_->latest();
    const bool can_install = update_checker_->update_available() && latest &&
        updater_->Available(latest->update_envelope, latest->version);
    const bool scheduled = updater_->ScheduleAutomatic(
        can_install ? &latest->update_envelope : nullptr,
        {false, false, false,
         ui_->main->get_update_confirm_open() || ui_->wall->get_update_confirm_open()},
        [this] { return config_center_->GetUpdateProxy(); });
    bool allow_commit = true;
#ifdef _WIN32
    // Wait for the service host to observe the maintenance lock. It cannot
    // take new connections while the GUI exits and Windows requests UAC.
    if (updater_->installing_when_idle() && managed_host_frontend_)
      allow_commit = local_host_status_.values.value("update_maintenance", false);
#endif
    if (updater_->Poll(allow_commit)) {
      exit_ = true;
      BeginShutdown();
      return;
    }
    const bool retrying = updater_->state() == updater::Controller::State::WaitingToRetry;
    const bool failed = updater_->state() == updater::Controller::State::Failed;
    const int language = localization::detail::ClampLanguageIndex(localization_language_index_);
    const int progress = updater_->progress();
    auto download_state = ui::UpdateDownloadState::Idle;
    std::string status;
    if (updater_->downloading_in_background() ||
        (updater_->installing_when_idle() && updater_->state() == updater::Controller::State::Downloading)) {
      download_state = ui::UpdateDownloadState::Downloading;
      status = localization::update_downloading[language] + " " + std::to_string(progress) + "%";
    } else if (updater_->busy()) {
      status = localization::update_preparing[language];
      if (updater_->state() == updater::Controller::State::Downloading)
        status += " " + std::to_string(progress) + "%";
    } else if (updater_->state() == updater::Controller::State::Downloaded && can_install) {
      // Receiving 100% of the bytes is not sufficient. The worker must have
      // verified and published the package before offering installation.
      download_state = ui::UpdateDownloadState::Downloaded;
      status = localization::update_downloaded[language];
      if (scheduled) status += " " + localization::auto_install_updates_hint[language];
    } else if (scheduled) {
      status = localization::auto_install_updates_hint[language];
    } else if (retrying) {
      status = localization::update_download_retry[language] + "\n" + updater_->error();
    } else if (failed) {
      status = (can_install ? localization::update_install_failed[language]
                            : localization::update_install_failed_manual[language]) +
               "\n" + updater_->error();
    }
    for (const auto& main : {ui_->main, ui_->wall}) {
      if (checked && (!can_install || ui_->confirming_update != latest->update_envelope))
        main->set_update_confirm_open(false);
      main->set_update_download_progress(progress);
      main->set_update_download_state(download_state);
      main->set_update_install_available(can_install);
      main->set_update_install_busy(updater_->busy());
      main->set_update_install_failed(failed || retrying);
      main->set_update_install_status(UiText(status));
    }
  }
#endif
  // The first tick runs after show()/event-loop startup. Poll never waits for
  // networking and all application/model changes remain on this UI thread.
  if (!checked ||
      (update_checker_->status() != UpdateChecker::Status::Available &&
       update_checker_->status() != UpdateChecker::Status::UpToDate)) {
    return;
  }
  const auto& info = *update_checker_->latest();
  latest_version_ = "v" + info.version;
  release_name_ = info.release_name;
  release_notes_ = info.release_notes;
  release_date_ = info.release_date;
  update_available_ = update_checker_->update_available();
  std::vector<ui::ReleaseNoteBlock> blocks;
  for (const auto& parsed : release_notes_text::Parse(release_notes_)) {
    ui::ReleaseNoteBlock block;
    block.content = parsed.content;
    block.section_gap = parsed.section_gap;
    blocks.push_back(std::move(block));
  }
  ui_->release_note_blocks_model->set_vector(std::move(blocks));
}

void GuiApplication::ShareLocalCursorState() {
  constexpr auto kCursorEchoSuppressionInterval = 300ms;
  constexpr auto kCursorStateHeartbeatInterval = 500ms;
  constexpr auto kCursorPositionShareInterval = 16ms;
  constexpr float kCursorPositionEpsilon = 0.00005f;

  struct Controller {
    std::string id;
    uint64_t epoch;
    bool supports_bitmap;
  };
  std::vector<Controller> connected_controllers;
  {
    std::shared_lock lock(connection_status_mutex_);
    connected_controllers.reserve(connection_status_.size());
    for (const auto& [remote_id, status] : connection_status_) {
      if (UsesHostMirror(remote_id)) continue;
      if (status == MiniRtcConnectionConnected) {
        const auto epoch = controller_connection_epochs_.find(remote_id);
        if (epoch != controller_connection_epochs_.end())
          connected_controllers.push_back({remote_id, epoch->second,
                                           cursor_image_controllers_.contains(remote_id)});
      }
    }
  }
  if (!is_server_mode_ || connected_controllers.empty()) {
    cursor_delivery_states_.clear();
    return;
  }

  CursorState sampled{};
  std::shared_ptr<const CapturedCursorImage> bitmap;
  const bool needs_bitmap = std::any_of(connected_controllers.begin(), connected_controllers.end(),
                                       [](const auto& controller) { return controller.supports_bitmap; });
  const bool sample_ok = cursor_state_provider_.Sample(
      devices_.display_info_list(), selected_display_, &sampled, needs_bitmap ? &bitmap : nullptr);
  if (!sample_ok) {
    sampled.render_mode = CursorRenderMode::unknown;
    if (sampled.hidden_reason == CursorHiddenReason::unspecified) {
      sampled.hidden_reason = CursorHiddenReason::sampling_failed;
    }
  } else if (sampled.render_mode == CursorRenderMode::legacy) {
    // Providers without platform-specific presentation metadata only need to
    // sample visible/shape; normalize that common case once for every peer.
    sampled.render_mode = sampled.visible ? CursorRenderMode::separate
                                          : CursorRenderMode::hidden;
    sampled.hidden_reason = sampled.visible ? CursorHiddenReason::unspecified
                                            : CursorHiddenReason::system_hidden;
  }

  const std::string* encoded_image = nullptr;
  if (sample_ok && sampled.visible && sampled.render_mode == CursorRenderMode::separate && bitmap) {
    if (last_captured_cursor_image_ != bitmap) {
      last_captured_cursor_image_ = bitmap;
      last_captured_cursor_image_id_ = CursorImageId(*bitmap);
    }
    const auto id = last_captured_cursor_image_id_;
    if (!encoded_cursor_images_.Touch(id))
      encoded_cursor_images_.Insert(id, EncodeCursorImage(*bitmap, id));
    encoded_image = encoded_cursor_images_.Find(id);
    if (!encoded_image->empty()) sampled.image_id = id;
  }

  const auto now = std::chrono::steady_clock::now();

  std::unordered_map<std::string, std::chrono::steady_clock::time_point>
      last_input_times;
  {
    std::lock_guard lock(remote_pointer_input_mutex_);
    for (const auto& controller : connected_controllers) {
      const auto& remote_id = controller.id;
      const auto input_it = last_remote_pointer_input_time_.find(remote_id);
      if (input_it != last_remote_pointer_input_time_.end()) {
        last_input_times.emplace(remote_id, input_it->second);
      }
    }
  }

  std::unordered_set<std::string> connected_ids;
  for (const auto& controller : connected_controllers) connected_ids.insert(controller.id);
  std::erase_if(cursor_delivery_states_, [&](const auto& entry) {
    return connected_ids.find(entry.first) == connected_ids.end();
  });

  struct CursorRecipient {
    std::string remote_id;
    bool include_position = true;
    uint64_t image_id = 0;
  };
  std::vector<CursorRecipient> recipients;
  for (const auto& [remote_id, epoch, supports_bitmap] : connected_controllers) {
    auto& delivery = cursor_delivery_states_[remote_id];
    if (delivery.connection_epoch != epoch) {
      delivery = {};
      delivery.connection_epoch = epoch;
    }
    const auto input_it = last_input_times.find(remote_id);
    const bool suppress_position =
        input_it != last_input_times.end() &&
        input_it->second != std::chrono::steady_clock::time_point{} &&
        now - input_it->second < kCursorEchoSuppressionInterval;
    delivery.feedback_pending =
        delivery.feedback_pending || suppress_position;

    const auto image_id = supports_bitmap ? sampled.image_id : 0;
    const CursorState& previous = delivery.last_sent;
    const bool shape_changed =
        image_id != previous.image_id ||
        !delivery.has_sent || sampled.render_mode != previous.render_mode ||
        sampled.hidden_reason != previous.hidden_reason ||
        (sample_ok &&
         (sampled.visible != previous.visible || sampled.shape != previous.shape ||
          std::abs(sampled.visual_offset_x - previous.visual_offset_x) >
              kCursorPositionEpsilon ||
          std::abs(sampled.visual_offset_y - previous.visual_offset_y) >
              kCursorPositionEpsilon));
    // Preserve sub-point cursor motion. At 10x client zoom, the old roughly
    // one-logical-pixel threshold became several visible phone points.
    const bool position_changed =
        sample_ok &&
        (!delivery.has_sent || sampled.position_valid != previous.position_valid ||
         sampled.display_id != previous.display_id ||
         (sampled.position_valid && previous.position_valid &&
          (std::abs(sampled.x - previous.x) > kCursorPositionEpsilon ||
           std::abs(sampled.y - previous.y) > kCursorPositionEpsilon)));
    const bool position_update_due =
        position_changed &&
        (delivery.last_sent_time.time_since_epoch().count() == 0 ||
         now - delivery.last_sent_time >= kCursorPositionShareInterval);
    const bool heartbeat_due =
        delivery.last_sent_time.time_since_epoch().count() == 0 ||
        now - delivery.last_sent_time >= kCursorStateHeartbeatInterval;
    // Position feedback waits for a good sample and the echo-suppression
    // interval. Appearance changes and heartbeats are independent of both.
    const bool include_position = sample_ok && !suppress_position;
    if (shape_changed || heartbeat_due ||
        (include_position && (delivery.feedback_pending || position_update_due))) {
      recipients.push_back({remote_id, include_position, image_id});
    }
  }
  if (recipients.empty()) return;

  sampled.seq = ++cursor_state_sequence_;
  for (const auto& recipient : recipients) {
    auto& delivery = cursor_delivery_states_[recipient.remote_id];
    CursorState outgoing = sampled;
    outgoing.image_id = recipient.image_id;
    if (!sample_ok) {
      // Explicitly report unknown to new receivers, but retain the last
      // presentation for peers that only understand visible/shape.
      outgoing = delivery.has_sent ? delivery.last_sent : CursorState{};
      if (!delivery.has_sent) {
        outgoing.visible = true;
        outgoing.shape = RemoteCursorShape::default_cursor;
      }
      outgoing.seq = sampled.seq;
      outgoing.image_id = 0;
      outgoing.render_mode = sampled.render_mode;
      outgoing.hidden_reason = sampled.hidden_reason;
    }
    outgoing.position_update = recipient.include_position;
    if (!recipient.include_position) {
      // Keep legacy receivers at their last acknowledged position as well.
      // New receivers honor position_update=false and leave their optimistic
      // local position untouched.
      outgoing.position_valid =
          delivery.has_sent && delivery.last_sent.position_valid;
      outgoing.x = delivery.has_sent ? delivery.last_sent.x : 0.5f;
      outgoing.y = delivery.has_sent ? delivery.last_sent.y : 0.5f;
      outgoing.display_id = delivery.has_sent
                                ? delivery.last_sent.display_id
                                : -1;
    }

    if (outgoing.image_id != 0 && !delivery.sent_images.Find(outgoing.image_id)) {
      const int result = SendControllerData(recipient.remote_id, encoded_image->data(),
                                            encoded_image->size(), kCursorImageStream);
      if (result == 0) {
        delivery.sent_images.Insert(outgoing.image_id, true);
        LOG_DEBUG("Sent cursor image: id={}, bytes={}", outgoing.image_id, encoded_image->size());
      } else {
        LOG_WARN("Send cursor image failed, ret={}", result);
        outgoing.image_id = 0;
      }
    }

    RemoteAction action{};
    action.type = ControlType::cursor_state;
    action.cs = outgoing;
    const std::string message = action.to_json();
    const int result = SendControllerData(recipient.remote_id, message.c_str(),
                                          message.size(), mouse_label_.c_str());
    if (result != 0) {
      LOG_WARN("Send cursor state failed, ret={}", result);
      continue;
    }

    if (!delivery.has_sent ||
        delivery.last_sent.render_mode != outgoing.render_mode ||
        delivery.last_sent.hidden_reason != outgoing.hidden_reason) {
      LOG_INFO("Send cursor presentation: mode={}, reason={}",
               static_cast<int>(outgoing.render_mode),
               static_cast<int>(outgoing.hidden_reason));
    }
    delivery.last_sent = outgoing;
    delivery.has_sent = true;
    if (recipient.include_position) {
      delivery.feedback_pending = false;
    }
    delivery.last_sent_time = now;
  }
}

void GuiApplication::ManageInvite(bool direct, const std::string& operation, int minutes, int uses) {
  if (operation == "issue" &&
      (!TemporaryPassword::ValidDuration(minutes) || !TemporaryPassword::ValidUses(uses))) return;
  if (operation != "issue" && operation != "revoke" && operation != "status") return;
  if (direct) {
    if (!LanAvailable()) return;
    try {
      if (operation == "revoke") lan_->RevokeInvite();
      else if (operation == "issue") lan_->IssueInvite(minutes, uses);
    } catch (const std::exception&) {
      ui_->main->set_invite_dialog_open(false);
      offline_warning_text_ = localization::Literal("临时密码操作失败，请确认连接正常且服务支持临时密码。",
                                                    localization_language_index_);
      show_offline_warning_window_ = true;
    }
    return;
  }
  if (!IdConnectionsAllowed() || !HasRegistration() || !signal_connected_) return;
  auto& state = cloud_invite_;
  const auto& action = operation;
  nlohmann::json request{{"type", "device_invite"}, {"action", action}};
  {
    std::lock_guard lock(state.mutex);
    if (!state.request.empty() && state.action != "status") return;
    if (state.device != client_id_ || state.host != params_.signal_server_ip ||
        state.port != params_.signal_server_port) return;
    state.action = action;
    state.request = CreatePasswordChangeRequestId(++state.sequence);
    state.sent = TemporaryPassword::Clock::now();
    state.wall_sent = TemporaryPassword::WallClock::now();
    request["request_id"] = state.request;
    if (action == "revoke") request["invite_id"] = state.active.id;
    if (action == "issue") {
      // Older servers already support these two reusable durations.
      if (uses == 1 && minutes == 10) {
        request["mode"] = "once";
      } else if (uses != TemporaryPassword::unlimited) {
        // A distinct mode makes older servers reject unsupported quotas.
        request["mode"] = "limited";
        request["max_uses"] = uses;
        request["duration_minutes"] = minutes;
      } else if (minutes == 5 || minutes == 10)
        request["mode"] = minutes == 5 ? "five" : "ten";
      else {
        request["mode"] = "timed";
        request["duration_minutes"] = minutes;
      }
    }
  }
  const auto wire = request.dump();
  if (SendRegistrationMessage(wire.data(), wire.size()) != 0) {
    std::lock_guard lock(state.mutex);
    state.request.clear();
    state.error = action != "status";
  }
}

void GuiApplication::SyncTemporaryPassword() {
  const auto& main = ui_->main;
  const bool online = IdConnectionsAllowed() && HasRegistration() && signal_connected_ && client_id_[0];
  const bool direct = main->get_lan_mode();
  TemporaryPassword invite;
  bool pending = false;
  bool query_status = false;
  if (online && !invite_was_online_) refresh_cloud_invite_ = true;
  invite_was_online_ = online;
  {
    auto& state = cloud_invite_;
    std::lock_guard lock(state.mutex);
    if (state.device != client_id_ || state.host != params_.signal_server_ip ||
        state.port != params_.signal_server_port) {
      state.device = client_id_;
      state.host = params_.signal_server_ip;
      state.port = params_.signal_server_port;
      state.active = {};
      state.request.clear();
      state.error = false;
      refresh_cloud_invite_ = true;
    }
    if (!state.request.empty() && (!online || TemporaryPassword::Clock::now() - state.sent > std::chrono::seconds(10))) {
      state.error = state.action != "status";
      if (state.error) refresh_cloud_invite_ = true;
      state.request.clear();
    }
    if (state.error) {
      main->set_invite_dialog_open(false);
      offline_warning_text_ = localization::Literal("临时密码操作失败，请确认连接正常且服务支持临时密码。",
                                                    localization_language_index_);
      show_offline_warning_window_ = true;
      state.error = false;
    }
    if (!state.active.Remaining()) state.active = {};
    // Keep a reconnect refresh queued until any issue or revoke has finished.
    query_status = online && state.request.empty() && refresh_cloud_invite_.exchange(false);
    if (!online || query_status) state.confirmed = false;
    if (!direct) {
      invite = state.active;
      pending = !state.request.empty() && state.action != "status";
      if (!state.confirmed) invite.code.clear();
    }
  }
  if (query_status) ManageInvite(false, "status");
  if (direct && lan_) invite = lan_->invite();
  const int seconds = invite.Remaining();
  const bool available = direct ? LanAvailable() && lan_->listening() : online;
  main->set_invite_available(available);
  if (!available) main->set_invite_dialog_open(false);
  main->set_invite_pending(pending);
  main->set_invite_id(UiText(seconds ? invite.id : ""));
  const std::string display = seconds && invite.code.size() == 8
      ? invite.code.substr(0, 4) + "-" + invite.code.substr(4) : "";
  main->set_invite_code(UiText(display));
  if (seconds) {
    const auto tr = [this](const char* key) { return localization::Literal(key, localization_language_index_); };
    auto status = tr("可重复");
    if (invite.remaining_uses > 0) {
      status = tr("剩余 {0} 次");
      const auto placeholder = status.find("{0}");
      if (placeholder != std::string::npos)
        status.replace(placeholder, 3, std::to_string(invite.remaining_uses));
    }
    main->set_invite_status(UiText(status));
    char time[24];
    if (seconds >= 3600)
      std::snprintf(time, sizeof(time), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    else
      std::snprintf(time, sizeof(time), "%02d:%02d", seconds / 60, seconds % 60);
    main->set_invite_countdown(UiText(time));
  }
}

bool GuiApplication::RequestPasswordChange(const std::string &password) {
  if (server_switching_) return false;
  if (!IdConnectionsAllowed()) return false;
#ifdef _WIN32
  if (managed_host_frontend_) {
    if (password.size() != 6 || password.find_first_not_of(
        "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz") != std::string::npos)
      return false;
    if (!SendLocalHostCommand({{"op", "password"}, {"password", password}})) {
      offline_warning_text_ = service_host_in_other_session_
          ? localization::host_other_session[localization_language_index_]
          : localization::signal_disconnected[localization_language_index_];
      show_offline_warning_window_ = true;
    }
    return true;
  }
#endif
  const auto notify = [](const std::string& message) {
#if defined(__linux__) && !defined(__OHOS__)
    HeadlessConsole::Instance().NotifyKey(message.c_str());
#else
    (void)message;
#endif
  };
  if (password.size() != 6 ||
      password.find_first_not_of("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz") !=
          std::string::npos) {
    notify("console_password_invalid");
    return false;
  }

  if (!HasRegistration() || !signal_connected_) {
    offline_warning_text_ =
        localization::signal_disconnected[localization_language_index_];
    show_offline_warning_window_ = true;
    notify("console_password_offline");
    return true;
  }

  std::string request_id;
  {
    std::lock_guard<std::mutex> lock(password_change_mutex_);
    if (password_change_pending_) {
      notify("console_password_pending");
      return true;
    }
    request_id =
        CreatePasswordChangeRequestId(++next_password_change_request_id_);
    password_change_pending_ = true;
    password_change_result_ready_ = false;
    password_change_succeeded_ = false;
    password_change_result_uncertain_ = false;
    password_change_recovery_ = false;
    password_change_requested_at_ = std::chrono::steady_clock::now();
    pending_password_change_request_id_ = request_id;
    pending_local_password_ = password;
    password_change_error_.clear();
  }

  const bool self_hosted = config_center_->IsSelfHosted();
  const std::string server_host =
      self_hosted ? config_center_->GetSignalServerHost()
                  : config_center_->GetDefaultServerHost();
  const int server_port =
      self_hosted ? config_center_->GetSignalServerPort()
                  : config_center_->GetDefaultSignalServerPort();
  const std::string pending_identity = std::string(client_id_) + "@" + password;
  if (!settings_.StagePendingPasswordChange(
          pending_identity, self_hosted, server_host, server_port, request_id)) {
    std::lock_guard<std::mutex> lock(password_change_mutex_);
    password_change_pending_ = false;
    pending_password_change_request_id_.clear();
    pending_local_password_.clear();
    password_change_error_.clear();
    offline_warning_text_ = localization::failed[localization_language_index_];
    show_offline_warning_window_ = true;
    LOG_ERROR("Could not durably stage password change");
    notify("console_password_stage_failed");
    return true;
  }

  const nlohmann::json request = {{"type", "change_password"},
                                {"request_id", request_id},
                                {"new_password", password}};
  const std::string message = request.dump();
  if (SendRegistrationMessage(message.data(), message.size()) != 0) {
    {
      std::lock_guard<std::mutex> lock(password_change_mutex_);
      password_change_pending_ = false;
      pending_password_change_request_id_.clear();
      pending_local_password_.clear();
      offline_warning_text_ =
          localization::signal_disconnected[localization_language_index_];
      show_offline_warning_window_ = true;
    }
    if (!settings_.ClearPendingPasswordChange()) {
      LOG_WARN("Could not clear unsent pending password change");
    }
    notify("console_password_send_failed");
  } else {
    notify("console_password_submitted");
  }
  return true;
}

void GuiApplication::HandlePasswordChangeResult() {
  if (managed_host_frontend_ || !IdConnectionsAllowed()) return;
  bool succeeded = false;
  bool uncertain = false;
  std::string error;

  {
    std::lock_guard<std::mutex> lock(password_change_mutex_);
    if (password_change_pending_ && !password_change_result_ready_ &&
        std::chrono::steady_clock::now() - password_change_requested_at_ >=
            std::chrono::seconds(10)) {
      password_change_result_ready_ = true;
      password_change_succeeded_ = false;
      password_change_result_uncertain_ = true;
      password_change_error_ = "Server did not respond";
    }

    if (!password_change_result_ready_) {
      return;
    }

    succeeded = password_change_succeeded_;
    uncertain = password_change_result_uncertain_;
    error = password_change_error_;
    password_change_pending_ = false;
    password_change_result_ready_ = false;
    password_change_succeeded_ = false;
    password_change_result_uncertain_ = false;
    password_change_recovery_ = false;
    pending_password_change_request_id_.clear();
    pending_local_password_.clear();
    password_change_error_.clear();
  }

  if (!succeeded) {
#if defined(__linux__) && !defined(__OHOS__)
    HeadlessConsole::Instance().NotifyKey(
        uncertain ? "console_password_uncertain" : "console_password_rejected");
#endif
    if (uncertain) {
      LOG_WARN("Password change outcome is unknown; re-authenticating");
    } else {
      LOG_WARN("Password change failed");
      if (!settings_.ClearPendingPasswordChange()) {
        LOG_WARN("Could not clear rejected pending password change");
      }
    }
    offline_warning_text_ = localization::failed[localization_language_index_];
    if (!error.empty()) {
      offline_warning_text_ += ": " + error;
    }
    show_offline_warning_window_ = true;
    if (uncertain && HasRegistration()) {
      CloseConnectionPeer();
    }
    return;
  }

  if (!settings_.PromotePendingPasswordChange()) {
    // The pending credential was persisted before the request was sent, so it
    // remains sufficient for recovery even when promotion cannot be written.
    LOG_WARN("Password changed on server; pending recovery record retained");
  }

  LOG_INFO("Password changed successfully");
#if defined(__linux__) && !defined(__OHOS__)
  HeadlessConsole::Instance().NotifyKey("console_password_confirmed");
#endif
  if (HasRegistration()) {
    CloseConnectionPeer();
  }
}

void GuiApplication::HandleCredentialRecovery() {
  if (managed_host_frontend_ || !IdConnectionsAllowed()) return;
  CredentialRecoveryAction action;
  {
    std::lock_guard<std::mutex> lock(password_change_mutex_);
    action = std::exchange(credential_recovery_action_, CredentialRecoveryAction::Idle);
    if (action == CredentialRecoveryAction::RetryActive) {
      credential_recovery_attempt_pending_ = false;
    }
  }

  if (action == CredentialRecoveryAction::ResumePending) {
    // Key authentication proves device ownership, not which password committed.
    // Replay the durable request and promote only its successful server reply.
    const bool self_hosted = config_center_->IsSelfHosted();
    std::string request_id;
    const auto identity = settings_.PendingPasswordChangeIdentity(self_hosted,
        self_hosted ? config_center_->GetSignalServerHost() : config_center_->GetDefaultServerHost(),
        self_hosted ? config_center_->GetSignalServerPort() : config_center_->GetDefaultSignalServerPort(),
        &request_id);
    const auto at = identity.find('@');
    if (!HasRegistration() || !signal_connected_ || at == std::string::npos || request_id.empty() ||
        identity.substr(0, at) != client_id_) return;
    const auto password = identity.substr(at + 1);
    {
      std::lock_guard lock(password_change_mutex_);
      if (password_change_pending_) return;
      password_change_pending_ = true;
      password_change_result_ready_ = false;
      password_change_succeeded_ = false;
      password_change_result_uncertain_ = false;
      password_change_recovery_ = true;
      password_change_requested_at_ = std::chrono::steady_clock::now();
      pending_password_change_request_id_ = request_id;
      pending_local_password_ = password;
      password_change_error_.clear();
    }
    const auto message = nlohmann::json{{"type", "change_password"},
        {"request_id", request_id}, {"new_password", password}}.dump();
    if (SendRegistrationMessage(message.data(), message.size()) != 0) {
      std::lock_guard lock(password_change_mutex_);
      password_change_result_ready_ = true;
      password_change_result_uncertain_ = true;
      password_change_error_ = "Password recovery connection unavailable";
    }
    return;
  }

  if (action == CredentialRecoveryAction::RetryActive) {
    LOG_INFO("Pending credential was not accepted; retrying active credential");
    if (HasRegistration()) {
      CloseConnectionPeer();
    }
    return;
  }

  if (action == CredentialRecoveryAction::PromotePending) {
#if defined(__linux__) && !defined(__OHOS__)
    HeadlessConsole::Instance().NotifyKey("console_password_recovered");
#endif
    if (!settings_.PromotePendingPasswordChange()) {
      LOG_WARN("Recovered credential is active but promotion remains pending");
    } else {
      LOG_INFO("Recovered password change with pending credential");
    }
  } else if (action == CredentialRecoveryAction::ClearPending) {
#if defined(__linux__) && !defined(__OHOS__)
    HeadlessConsole::Instance().NotifyKey("console_password_retained");
#endif
    if (!settings_.ClearPendingPasswordChange()) {
      LOG_WARN("Active credential recovered but pending record could not be "
               "cleared");
    } else {
      LOG_INFO("Password change was not committed; retained active credential");
    }
  } else {
    return;
  }

  std::lock_guard<std::mutex> lock(password_change_mutex_);
  credential_recovery_in_progress_ = false;
  credential_recovery_attempt_pending_ = false;
}

void GuiApplication::UpdateLocalization() {
  const int language =
      localization::detail::ClampLanguageIndex(localization_language_index_);
  if (!ui_ || ui_->localized_language == language) {
    return;
  }
  const auto& locale = localization::GetSupportedLanguages()[language].code;
#if _WIN32
  ConfigureWindowsSlintFontFallback(locale);
  const bool available = SupportsServiceAutostart();
  for (const auto& main : {ui_->main, ui_->wall}) {
    main->set_service_autostart_platform(true);
    main->set_autostart_available(available);
    main->set_service_autostart_hint(UiText(localization::Literal(available
        ? "开机后无需登录即可连接；登录后继续使用同一 ID、密码和完整功能。建议为无人值守设备开启“连接断开后锁屏”。"
        : "开机自启需要安装版 Release；便携版和 Debug 不支持无人值守服务。", language)));
  }
#endif
  about::SetInstalledReleaseNotes(ui_->main, locale);
  ui_localization::ApplyMainWindowStrings(ui_->main, language);
  ui_localization::ApplyServerStrings(ui_->main, language);
  ui_localization::ApplyStreamWindowStrings(ui_->main, language);
  ui_localization::ApplyMainWindowStrings(ui_->wall, language);
  ui_localization::ApplyStreamWindowStrings(ui_->wall, language);
  for (auto& [_, view] : ui_->streams) {
    ui_localization::ApplyStreamWindowStrings(view.window, language);
    for (auto& [slot, display] : view.display_windows) {
      ui_localization::ApplyStreamWindowStrings(display.window, language);
#if defined(__APPLE__)
      display.titlebar_ready = false;
#endif
    }
  }
  for (auto& [_, browser] : ui_->file_browsers)
    browser->UpdateActionLabels(language);
  ui_->localized_language = language;
}

void GuiApplication::SyncAnnouncements() {
  if (IdConnectionsAllowed() && signal_connected_) {
    announcements_.Configure(params_.signal_server_ip,
                             params_.signal_server_port, client_id_);
  }
  const auto request = announcements_.TakePendingRequest();
  if (!request.is_null()) {
    const auto payload = request.dump();
    if (!IdConnectionsAllowed() || !HasRegistration() ||
        SendRegistrationMessage(payload.data(), payload.size()) != 0)
      announcements_.Failed(request["request_id"]);
  }
  if (ui_->announcement_version == announcements_.Version()) return;
  const auto state = announcements_.Get();
  ui_->announcement_version = state.version;
  for (const auto& main : {ui_->main, ui_->wall}) {
    main->set_announcement_unread(state.unread);
    main->set_announcement_total(state.total);
    main->set_announcement_loading(state.loading);
    main->set_announcement_failed(state.failed);
    main->set_announcement_read_save_failed(state.read_save_failed);
    main->set_announcement_delete_failed(state.delete_failed);
    main->set_announcement_loaded(state.loaded);
    std::vector<ui::AnnouncementItem> rows;
    bool selected_found = false;
    for (const auto& item : state.items) {
      ui::AnnouncementItem row;
      const auto id = std::to_string(item["id"].get<int64_t>());
      const auto revision = std::to_string(item["revision"].get<int64_t>());
      row.id = UiText(id);
      row.revision = UiText(revision);
      row.title = UiText(item["title"].get<std::string>());
      row.date = LocalDateTime(item["updated_at"].get<int64_t>());
      row.read = item["read"].get<bool>();
      if (id == ui_->announcement_selected_id &&
          revision == ui_->announcement_selected_revision) {
        selected_found = true;
        main->set_announcement_selected_id(row.id);
        main->set_announcement_selected_revision(row.revision);
        main->set_announcement_selected_title(row.title);
        main->set_announcement_selected_body(
            announcement_text::Format(item["body"].get<std::string>()));
        main->set_announcement_selected_date(row.date);
        main->set_announcement_selected_read(row.read);
      }
      rows.push_back(std::move(row));
    }
    if (!selected_found) {
      ui_->announcement_selected_id.clear();
      main->set_announcement_selected_id("");
      main->set_announcement_selected_revision("");
      main->set_announcement_selected_body(slint::StyledText{});
    }
    main->set_announcements(
        std::make_shared<slint::VectorModel<ui::AnnouncementItem>>(
            std::move(rows)));
  }
}

void GuiApplication::SyncMainWindow() {
  if (!ui_) {
    return;
  }
  SyncTemporaryPassword();
  SyncAnnouncements();
#if _WIN32
  ConfigureWindowsWindowIcons(ui_->main->window().win32_hwnd());
  ConfigureWindowsNativeTitlebar(ui_->main);
  if (ui_->wall->window().is_visible()) {
    ConfigureWindowsNativeTitlebar(ui_->wall);
  }
#endif
#if defined(__APPLE__)
  if (ui_->main_native_titlebar_attempts > 0) {
    if (ConfigureMainWindowChrome(ui_->main->window().appkit_view())) {
      ui_->main_native_titlebar_attempts = 0;
    } else {
      --ui_->main_native_titlebar_attempts;
    }
  }
  if (ui_->gallery_native_titlebar_attempts > 0) {
    if (ConfigureMainWindowChrome(ui_->wall->window().appkit_view(), true))
      ui_->gallery_native_titlebar_attempts = 0;
    else
      --ui_->gallery_native_titlebar_attempts;
  }
#endif
  if (re_enter_remote_id_) {
    ui_->main->invoke_reset_remote_id();
    re_enter_remote_id_ = false;
  }
  SyncServerControls();
  ui_->main->set_local_id(server_switching_ ? slint::SharedString{} : UiText(FormatPeerId(client_id_)));
  ui_->main->set_local_password(server_switching_ ? "" : password_saved_);
  ui_->main->set_password_visible(show_password_);
  {
    std::lock_guard<std::mutex> lock(password_change_mutex_);
    ui_->main->set_password_change_pending(password_change_pending_);
  }
  SyncIpOnlyPolicyUi();
  const bool signal_online = IdConnectionsAllowed() && signal_connected_.load();
  bool server_restarting = signal_status_ == MiniRtcSignalServerRestarting;
#ifdef _WIN32
  auto host_presence = ui::HostPresence::Unused;
  if (managed_host_frontend_) {
    const bool host_attached = local_host_ && local_host_->Connected() && local_host_status_.values.contains("online");
    const auto online = host_attached ? std::optional<bool>(signal_online) : service_host_online_;
    if (!host_attached) server_restarting = online && !*online && service_host_restarting_;
    host_presence = !online ? ui::HostPresence::Checking
                            : *online ? ui::HostPresence::Online : ui::HostPresence::Offline;
  }
#endif
  const bool identity_rejected = CanRegisterDevice();
  const bool signal_reconnecting = signal_connection_indicator_.Update(signal_online);
  for (const auto& main : {ui_->main, ui_->wall}) {
#if defined(__OHOS__)
    // Only the operating system owns this setting. Never bind it to the local
    // saved checkbox or wait for an ArkTS request in this 16 ms GUI tick.
    switch (GetHarmonyAutostartStatus()) {
      case HarmonyAutostartStatus::checking: main->set_autostart_status(ui::AutostartStatus::Checking); break;
      case HarmonyAutostartStatus::enabled: main->set_autostart_status(ui::AutostartStatus::Enabled); break;
      case HarmonyAutostartStatus::disabled: main->set_autostart_status(ui::AutostartStatus::Disabled); break;
      case HarmonyAutostartStatus::unsupported: main->set_autostart_status(ui::AutostartStatus::Unsupported); break;
      case HarmonyAutostartStatus::failed: main->set_autostart_status(ui::AutostartStatus::Failed); break;
    }
#endif
#ifdef _WIN32
    main->set_host_presence(host_presence);
#endif
    main->set_signal_connected(signal_online);
    main->set_identity_rejected(identity_rejected);
    main->set_signal_reconnecting(signal_reconnecting);
    main->set_server_restarting(IdConnectionsAllowed() && server_restarting);
    main->set_signal_tls_error(signal_status_ ==
                                    MiniRtcSignalTlsCertError);
    main->set_update_available(update_available_);
    switch (update_checker_->status()) {
      case UpdateChecker::Status::Idle:
        main->set_update_check_status(ui::UpdateCheckStatus::Idle);
        break;
      case UpdateChecker::Status::Checking:
        main->set_update_check_status(ui::UpdateCheckStatus::Checking);
        break;
      case UpdateChecker::Status::UpToDate:
        main->set_update_check_status(ui::UpdateCheckStatus::UpToDate);
        break;
      case UpdateChecker::Status::Available:
        main->set_update_check_status(ui::UpdateCheckStatus::Available);
        break;
      case UpdateChecker::Status::Failed:
        main->set_update_check_status(ui::UpdateCheckStatus::Failed);
        break;
      case UpdateChecker::Status::CertificateError:
        main->set_update_check_status(ui::UpdateCheckStatus::CertificateError);
        break;
    }
    main->set_current_version(CROSSDESK_VERSION);
    main->set_latest_version(UiText(latest_version_));
    main->set_release_name(UiText(release_name_));
    main->set_release_date(UiText(release_date_));
    main->set_settings_session_active(HasActiveSession() || server_switching_);
  }
  if (show_offline_warning_window_) {
    ui_->main->set_offline_warning(UiText(offline_warning_text_));
    show_offline_warning_window_ = false;
  }
  if (password_save_warning_) {
    const auto window = ui_->Window(ui_->wall->window().is_visible());
    if (window->get_offline_warning().empty() && password_save_warning_.exchange(false))
      window->set_offline_warning(UiText(localization::Literal(
          "无法保存密码，请检查系统凭据库后重试。", localization_language_index_)));
  }

  // Keep this filter separate from DeskHub's current group, keyed by name so
  // adding/removing groups does not silently select a different one by index.
  const auto tr_group = [this](const char* zh) {
    return UiText(localization::Literal(zh, localization_language_index_).c_str());
  };
  std::vector<slint::SharedString> recent_groups{
      tr_group("全部设备"),
      tr_group("未分组")};
  const bool lan_mode = ui_->main->get_lan_mode();
  const bool incoming = ui_->main->get_recent_incoming();
  int recent_group_index = 0;
  if (ui_->recent_group_filter) {
    if (ui_->recent_group_filter->empty()) recent_group_index = 1;
    else {
      const auto found = std::find(ui_->gallery.groups.begin(),
                                  ui_->gallery.groups.end(), *ui_->recent_group_filter);
      if (found == ui_->gallery.groups.end()) ui_->recent_group_filter.reset();
      else recent_group_index = int(found - ui_->gallery.groups.begin()) + 2;
    }
  }
  ui_->recent_filter_groups = ui_->gallery.groups;
  for (const auto& group : ui_->recent_filter_groups)
    recent_groups.push_back(UiText(group));
  const auto old_recent_groups = ui_->main->get_recent_groups();
  bool recent_groups_changed = !old_recent_groups ||
      old_recent_groups->row_count() != recent_groups.size();
  if (!recent_groups_changed)
    for (size_t i = 0; i < recent_groups.size(); ++i)
      recent_groups_changed |= old_recent_groups->row_data(i) != recent_groups[i];
  if (recent_groups_changed) {
    ui_->main->set_recent_groups(
        std::make_shared<slint::VectorModel<slint::SharedString>>(recent_groups));
    for (const auto& window : {ui_->main, ui_->wall}) {
      if (!window->get_rename_group_open()) continue;
      const std::string target(window->get_rename_group_target());
      if (!target.empty() && !ui_->gallery.HasGroup(target)) {
        window->invoke_invalidate_group_rename(tr_group(
            GroupNameErrorMessage(gallery::Workspace::GroupNameError::kNotFound)));
      }
    }
  }
  ui_->main->set_recent_group_index(recent_group_index);

  // Derive group labels from the shared workspace, including devices with
  // multiple memberships. No separate grouping metadata is stored in history.
  std::unordered_map<std::string, std::string> group_labels;
  for (const auto& member : ui_->gallery.members) {
    if (member.group.empty()) continue;
    auto& label = group_labels[member.id];
    if (!label.empty()) label += " · ";
    label += member.group;
  }
  const auto is_connected = [this](const std::string& id) {
    const auto props = FindRemoteSession(id);
    return props && props->connection_status_ == MiniRtcConnectionConnected &&
           !props->closing_;
  };
  const auto preview_size = ui_->recent_preview_resolution.Update(
      gallery::PreviewResolution::Viewport(
          ui_->main->get_recent_preview_width(),
          ui_->main->get_recent_preview_height(),
          ui_->main->window().scale_factor()),
      gallery::PreviewResolutionDebouncer::Clock::now());
  const bool save_previews = config_center_->IsSaveRemotePreviews();
  if (!(preview_size == ui_->recent_preview_size) || !save_previews) {
    ui_->recent_preview_size = preview_size;
    ui_->recent_preview_images.clear();
  }
  const auto matches_view = [&](const Thumbnail::RecentConnection& connection) {
    const bool is_lan = connection.incoming_lan || !connection.lan.address.empty();
    return lan_mode == is_lan && incoming == !connection.controller_id.empty() &&
           (incoming ||
            ui_->gallery.MatchesGroup(connection.remote_id, ui_->recent_group_filter));
  };
  std::ostringstream signature_builder;
  signature_builder << save_previews << '\n'
                    << preview_size.width << ':' << preview_size.height << '\n'
                    << lan_mode << ':' << incoming << '\n'
                    << bool(ui_->recent_group_filter) << '\0'
                    << ui_->recent_group_filter.value_or("") << '\n';
  for (const auto& [key, connection] : recent_connections_) {
    if (!matches_view(connection)) continue;
    signature_builder << key << '\0' << connection.remote_id << '\0'
                      << connection.lan.address << ':' << connection.lan.port << '\0'
                      << connection.remote_host_name << '\0'
                      << static_cast<int>(connection.platform) << '\0'
                      << settings_.RecentConnectionDisplayName(connection) << '\0';
    if (incoming) {
      signature_builder << connection.controller_id << '\0' << connection.connected_at << '\n';
      continue;
    }
    signature_builder << group_labels[connection.remote_id] << '\0'
                      << device_presence_cache_.IsOnline(connection.remote_id)
                      << '\0' << is_connected(connection.remote_id)
                      << '\n';
  }
  const std::string signature = signature_builder.str();
  if (ui_->recent_model_signature == signature) {
    return;
  }
  ui_->recent_model_signature = signature;

  std::vector<ui::RecentConnection> model;
  model.reserve(recent_connections_.size());
  for (const auto& [_, connection] : recent_connections_) {
    if (!matches_view(connection)) continue;
    // Slint-generated scalar fields have no defaults. With no image,
    // has_thumbnail must remain false so the remote platform is rendered.
    ui::RecentConnection item{};
    item.remote_id = UiText(connection.remote_id);
    item.host_name = UiText(connection.remote_host_name);
    item.display_name = UiText(settings_.RecentConnectionDisplayName(connection));
    // Count UTF-8 leading bytes to keep the last eight code points of a long name.
    const char* const name_begin = item.display_name.begin();
    const char* suffix = item.display_name.end();
    int suffix_length = 0;
    while (suffix != name_begin && suffix_length < 8) {
      --suffix;
      if ((static_cast<unsigned char>(*suffix) & 0xC0) != 0x80) ++suffix_length;
    }
    if (suffix != name_begin) item.name_suffix = suffix;
    item.platform = UiText(HostPlatformName(connection.platform));
    item.lan = lan_mode;
    item.incoming = incoming;
    if (incoming) {
      item.source = UiText(connection.controller_id);
      item.last_connected = LocalDateTime(connection.connected_at);
      model.push_back(std::move(item));
      continue;
    }
    item.group_names = UiText(group_labels[connection.remote_id]);
    if (item.lan)
      item.endpoint = UiText(lan::FormatEndpoint(connection.lan.address,
                                                 connection.lan.port));
    item.online =
        !item.lan && device_presence_cache_.IsOnline(connection.remote_id);
    item.connected = is_connected(connection.remote_id);
    if (save_previews && !connection.image_path.empty()) {
      const auto path = connection.image_path.string();
      auto cached = ui_->recent_preview_images.find(path);
      if (cached == ui_->recent_preview_images.end()) {
        std::vector<unsigned char> rgba;
        int image_width = 0, image_height = 0;
        if (thumbnail_->DecodeImage(connection.image_path, preview_size.width,
                                    preview_size.height, &rgba, &image_width,
                                    &image_height)) {
          slint::SharedPixelBuffer<slint::Rgba8Pixel> pixels(image_width,
                                                           image_height);
          std::memcpy(pixels.begin(), rgba.data(), rgba.size());
          cached = ui_->recent_preview_images.emplace(
              path, slint::Image(std::move(pixels))).first;
        }
      }
      if (cached != ui_->recent_preview_images.end()) {
        item.thumbnail = cached->second;
        item.has_thumbnail = true;
      }
    }
    model.push_back(std::move(item));
  }
  // LoadThumbnail already orders connections by last update time. Keep that
  // order within each presence group while placing online devices first.
  std::stable_partition(
      model.begin(), model.end(),
      [](const ui::RecentConnection& connection) { return connection.online; });
  ui_->recent_model->set_vector(std::move(model));
}

void GuiApplication::SyncConnectionDialog() {
  const bool gallery_dialog = !ui_->gallery_auth_id.empty();
  const auto& id = gallery_dialog ? ui_->gallery_auth_id : connection_dialog_target_;
  const auto props = FindRemoteSession(id);
  const bool waiting_cleanup = pending_reconnects_.count(id);
  const auto cleanup_error = reconnect_errors_.find(id);
  const char* error = cleanup_error != reconnect_errors_.end() ? cleanup_error->second.message
                                                              : props ? props->join_error_ : nullptr;
  if (!show_connection_status_window_ || (!props && !waiting_cleanup && !error) ||
      (props && props->connection_status_ == MiniRtcConnectionConnected)) {
    if (props && props->connection_status_ == MiniRtcConnectionConnected) ui_->gallery_auth_id.clear();
    show_connection_status_window_ = false;
    for (const auto& window : {ui_->main, ui_->wall}) {
      window->set_connection_pending(false);
      window->set_connection_dialog_open(false);
    }
    ui_->connection_password_initialized = false;
    return;
  }

  if (ui_->connection_dialog_gallery != gallery_dialog || ui_->connection_dialog_remote_id != id)
    ui_->connection_password_initialized = false;
  ui_->connection_dialog_gallery = gallery_dialog;
  ui_->connection_dialog_remote_id = id;
  auto& dialog = ui_->Window(gallery_dialog);
  auto& other = ui_->Window(!gallery_dialog);
  other->set_connection_pending(false);
  other->set_connection_dialog_open(false);
  const auto status = props ? props->connection_status_.load() : MiniRtcConnectionClosed;
  const auto auth = props ? props->connection_auth_.Get() : ConnectionAuthState::Snapshot{};
  const bool password_required = !waiting_cleanup && !error && (auth.password_required ||
      (status == MiniRtcConnectionIncorrectPassword && auth.validating));
  const bool pending = waiting_cleanup || (!error && !password_required &&
      (status == MiniRtcConnectionConnecting || status == MiniRtcConnectionGathering));
  std::string text;
  if (waiting_cleanup) {
    text = localization::Literal("正在清理上一次连接…", localization_language_index_);
  } else if (error) {
    text = localization::Literal(error, localization_language_index_);
  } else if (password_required) {
    text = auth.validating
               ? localization::validate_password[localization_language_index_]
           : auth.incorrect_password
               ? localization::reinput_password[localization_language_index_]
               : localization::Literal("请输入对方的固定密码或临时密码", localization_language_index_);
  } else if (auth.unresponsive) {
    text = localization::join_unresponsive[localization_language_index_];
  } else if (pending && props->join_handed_off_) {
    text = localization::p2p_connecting[localization_language_index_];
  } else if (pending && auth.checking_delivery) {
    text = localization::join_checking[localization_language_index_];
  } else if (pending && auth.received) {
    text = localization::join_received[localization_language_index_];
  } else if (auth.error == MiniRtcJoinFailureKindThrottled) {
    text = localization::connection_auth_throttled[localization_language_index_];
  } else if (auth.error == MiniRtcJoinFailureKindBusy) {
    text = localization::connection_service_busy[localization_language_index_];
  } else if (auth.error == MiniRtcJoinFailureKindNotAuthenticated) {
    text = localization::connection_not_authenticated[localization_language_index_];
  } else {
    text = props->lan_session_ && !props->lan_session_->error.empty()
               ? props->lan_session_->error
               : ConnectionStatusText(status, localization_language_index_);
  }
  if (auth.retry_after > 0) {
    char retry_text[256];
    std::snprintf(retry_text, sizeof(retry_text),
        localization::connection_retry_after[localization_language_index_].c_str(),
        auth.retry_after);
    text += "\n" + std::string(retry_text);
  }

  dialog->set_connection_dialog_open(true);
  dialog->set_connection_status_text(UiText(text));
  dialog->set_connection_pending(pending);
  dialog->set_connection_password_required(password_required);
  dialog->set_connection_validating(password_required && auth.validating);
  dialog->set_connection_retry_label(error && !waiting_cleanup
      ? UiText(localization::Literal("重试", localization_language_index_)) : slint::SharedString{});
  if (password_required && !auth.validating &&
      !ui_->connection_password_initialized) {
    dialog->set_connection_password(props->remote_password_);
    dialog->set_connection_remember_password(props->remember_password_);
    ui_->connection_password_initialized = true;
  } else if (!password_required) {
    ui_->connection_password_initialized = false;
  }
}

void GuiApplication::SyncPlatformDialogs() {
#ifdef _WIN32
  for (const auto& window : {ui_->main, ui_->wall}) {
    if (!window->get_settings_open()) continue;
    const auto state = vb_cable_state_.load();
    const auto& label = state == VbCableSetup::ready ? localization::windows_service_installed :
        state == VbCableSetup::installing ? localization::vb_cable_installing :
        state == VbCableSetup::restart_required ? localization::vb_cable_restart :
        state == VbCableSetup::check_device ? localization::vb_cable_check_device :
        state == VbCableSetup::failed ? localization::vb_cable_retry : localization::install_vb_cable;
    window->set_vb_cable_action(UiText(label[localization_language_index_]));
    window->set_vb_cable_action_enabled(state != VbCableSetup::ready &&
        state != VbCableSetup::installing && state != VbCableSetup::restart_required);
  }
#endif
#if _WIN32 && CROSSDESK_PORTABLE
  CheckPortableWindowsService();
  const PortableServiceInstallState state =
      portable_service_install_state_.load(std::memory_order_acquire);
  if (state == PortableServiceInstallState::succeeded) {
    portable_service_installed_ = true;
  }
  ui_->main->set_portable_service_settings_visible(true);
  ui_->main->set_portable_service_dialog_open(
      show_portable_service_install_window_);
  ui_->main->set_portable_service_suppressed_notice_open(
      show_portable_service_prompt_suppressed_window_);
  ui_->main->set_portable_service_installed(portable_service_installed_);
  ui_->wall->set_portable_service_settings_visible(true);
  ui_->wall->set_portable_service_installed(portable_service_installed_);
  ui_->main->set_portable_service_needs_repair(portable_service_needs_repair_);
  ui_->wall->set_portable_service_needs_repair(portable_service_needs_repair_);
  ui_->wall->set_portable_service_installing(
      state == PortableServiceInstallState::installing);
  ui_->main->set_portable_service_installing(
      state == PortableServiceInstallState::installing);
  ui_->main->set_portable_service_succeeded(
      state == PortableServiceInstallState::succeeded);
  const std::string* status = nullptr;
  if (state == PortableServiceInstallState::installing) {
    status = &(portable_service_needs_repair_
                   ? localization::windows_service_repairing
                   : localization::installing_windows_service)[localization_language_index_];
  } else if (state == PortableServiceInstallState::succeeded) {
    status = &(portable_service_needs_repair_
                   ? localization::windows_service_repair_success
                   : localization::windows_service_install_success)[localization_language_index_];
  } else if (state == PortableServiceInstallState::failed) {
    status = &(portable_service_needs_repair_
                   ? localization::windows_service_repair_failed
                   : localization::windows_service_install_failed)[localization_language_index_];
  }
  ui_->main->set_portable_service_status(status ? UiText(*status)
                                                : slint::SharedString{});
  if (show_portable_service_install_window_) {
    if (!ui_->portable_service_dialog_initialized) {
      ui_->main->set_portable_service_do_not_remind(
          portable_service_do_not_remind_);
      ui_->portable_service_dialog_initialized = true;
    }
  } else {
    ui_->portable_service_dialog_initialized = false;
  }
#else
  ui_->main->set_portable_service_settings_visible(false);
  ui_->main->set_portable_service_dialog_open(false);
  ui_->main->set_portable_service_suppressed_notice_open(false);
#endif
#ifdef __APPLE__
  RefreshMacPermissionStatus(false);
  const bool permissions_missing = !mac_screen_recording_permission_granted_ ||
                                   !mac_accessibility_permission_granted_;
  show_request_permission_window_ = !mac_permission_dialog_dismissed_ &&
      (mac_permission_dialog_requested_ || permissions_missing ||
       mac_microphone_state_ != MacMicrophoneState::ready);
  ui_->main->set_microphone_installer_available(mac_microphone_installer_available_);
  ui_->main->set_microphone_installed(mac_microphone_state_ != MacMicrophoneState::missing);
  ui_->main->set_microphone_restart_required(mac_microphone_state_ == MacMicrophoneState::restart_required);
  ui_->main->set_mac_permission_settings_visible(true);
  ui_->wall->set_mac_permission_settings_visible(true);
  ui_->main->set_permission_migration_running(permissions_missing && mac_permission_migration_task_.valid());
  ui_->main->set_permission_migration_failed(permissions_missing && mac_permission_migration_failed_);
  ui_->main->set_permission_dialog_open(show_request_permission_window_);
  ui_->main->set_screen_recording_granted(
      mac_screen_recording_permission_granted_);
  ui_->main->set_accessibility_granted(mac_accessibility_permission_granted_);
#else
  ui_->main->set_permission_dialog_open(false);
#endif
}

#if (defined(__linux__) && !defined(__OHOS__)) && !defined(__APPLE__)
void GuiApplication::SyncXWaylandWindowActivation() {
  if (!use_xwayland_gui_) {
    SyncStreamKeyboardFocus();
    return;
  }

  const auto now = std::chrono::steady_clock::now();
  if (now - ui_->last_x11_activation_poll < 100ms) {
    return;
  }
  ui_->last_x11_activation_poll = now;

  if (!ui_->x11_focus_display) {
    ui_->x11_focus_display = XOpenDisplay(nullptr);
  }
  Display* display = ui_->x11_focus_display;
  const ::Window active_window = X11GetActiveWindow(display);
  const auto pid = active_window ? X11GetWindowProcessId(display, active_window) : std::nullopt;
  const auto title = active_window && (!pid || *pid == static_cast<unsigned long>(getpid()))
                         ? X11WindowTitle(display, active_window) : std::string{};
  ui_->main->set_window_active(title == "CrossDesk");
  const bool wall_active = title == std::string(ui_->wall->get_window_title());
  ui_->wall->set_window_active(wall_active);
  if (!wall_active && !ui_->gallery_control_id.empty()) ReleaseControl();
  for (auto& [_, view] : ui_->streams) {
    const bool active = view.Visible() && title == std::string(view.window->get_session_title());
    view.window->set_window_active(active);
    SetStreamKeyboardFocus(view, active);
    for (auto& [slot, display] : view.display_windows) {
      const bool active_display = title == std::string(display.window->get_display_title());
      display.window->set_window_active(active_display);
      SetStreamKeyboardFocus(view, active_display, slot);
    }
  }
}
#endif




void GuiApplication::ConnectFromUi(const std::string& input, bool view_only) {
  if (server_switching_) return;
  ui_->gallery_auth_id.clear();
  if (input.rfind("lan-", 0) == 0) {
    if (!LanAvailable()) return;
    if (auto existing = FindRemoteSession(input);
        existing && existing->connection_established_) {
      if (view_only && !existing->view_only_) SetSessionViewOnly(existing, true);
      ShowStreamWindow(existing);
      return;
    }
    for (const auto& [_, recent] : recent_connections_)
      if (recent.remote_id == input && !recent.lan.address.empty()) {
        ui_->main->invoke_request_lan_connection(
            UiText(lan::FormatEndpoint(recent.lan.address, recent.lan.port)), "", false, view_only);
        return;
      }
    return;
  }
  if (!IdConnectionsAllowed()) {
    ui_->main->set_connection_input_error(UiText(localization::ip_only_id_disabled[localization_language_index_]));
    return;
  }
  const std::string remote_id = CompactPeerId(input);
  if (!gallery::Workspace::ValidId(remote_id)) {
    ui_->main->set_connection_input_error(
        UiText(localization::Literal("请输入有效的 9 位设备 ID", localization_language_index_)));
    return;
  }
  ui_->main->set_connection_input_error("");
  if (auto existing = FindRemoteSession(remote_id); existing && !existing->closing_) {
    if (view_only && !existing->view_only_) SetSessionViewOnly(existing, true);
    if (existing->connection_established_) {
      ShowStreamWindow(existing);
      return;
    }
  }

  const auto password = thumbnail_->LoadConnectionPassword(remote_id, Thumbnail::ConnectionOrigin::Foreground);
  ConnectTo(remote_id, password.c_str(), !password.empty(), false, {.view_only = view_only});
}


void GuiApplication::OpenFileDialog(const std::string& title,
                                   std::function<void(std::string)> completion) {
  if (!ui_ || exit_) return;
  if (ui_->file_dialog_open) {
    completion({});
    return;
  }
  ui_->file_dialog_open = true;
  std::weak_ptr<void> lifetime = ui_->file_dialog_lifetime;
  auto finished = [this, lifetime, completion = std::move(completion)](std::string path) {
    // Native callbacks can arrive after cancellation during application exit.
    if (lifetime.expired()) return;
    ui_->file_dialog_open = false;
    if (!exit_) completion(std::move(path));
  };
#if defined(__APPLE__)
  OpenNativeFileDialog(title, std::move(finished));
#else
  const char* path =
      tinyfd_openFileDialog(title.c_str(), "", 0, nullptr, nullptr, 0);
  finished(path ? path : "");
#endif
}

#if _WIN32
void GuiApplication::CancelReceiveFolderDialog() {
  auto& picker = ui_->receive_folder_dialog;
  if (!picker) return;
  picker->stop.request_stop();
  ui_->Window(picker->gallery)->set_receive_folder_pending(false);
  picker.reset();
  ui_->file_dialog_open = false;
}

void GuiApplication::PollReceiveFolderDialog() {
  auto& picker = ui_->receive_folder_dialog;
  if (!picker || picker->result.wait_for(0ms) != std::future_status::ready) return;

  auto& window = ui_->Window(picker->gallery);
  try {
    const auto path = picker->result.get();
    if (window->get_settings_open() && !path.empty()) {
      window->set_file_save_path(UiText(path));
    }
  } catch (const std::exception& error) {
    LOG_WARN("Windows folder selection failed: {}", error.what());
  }
  window->set_receive_folder_pending(false);
  picker.reset();
  ui_->file_dialog_open = false;
}
#endif

std::string GuiApplication::DiagnosticReport(bool failure) const {
  const bool custom = config_center_->IsSelfHosted();
  const auto host = custom ? config_center_->GetSignalServerHost() : config_center_->GetDefaultServerHost();
  const int port = custom ? config_center_->GetSignalServerPort() : config_center_->GetDefaultSignalServerPort();
  char report[2048]{};
  if (MiniRtcReadDiagnosticReport(DiagnosticDirectory().c_str(), host.c_str(), port,
                                  failure, report, sizeof(report)) != 0) return {};
  return std::string("CrossDesk ") + CROSSDESK_VERSION + " (" + SDL_GetPlatform() + ")\n" + report;
}

void GuiApplication::ExportDiagnosticLogs() {
  if (!ui_ || exit_ || ui_->file_dialog_open || ui_->diagnostic_export.valid()) return;
  ui_->file_dialog_open = true;
  for (const auto& window : {ui_->main, ui_->wall}) {
    window->set_feedback_exporting(true);
    window->set_feedback_status("");
    window->set_feedback_saved_path("");
    window->set_feedback_succeeded(false);
  }
  const auto filename = feedback::DiagnosticFileName();
  const auto title = localization::Literal("导出诊断日志", localization_language_index_);
  std::weak_ptr<void> lifetime = ui_->file_dialog_lifetime;
  auto finished = [this, lifetime](std::string path) {
    if (lifetime.expired()) return;
    ui_->file_dialog_open = false;
    if (exit_) return;
    if (path.empty()) {
      for (const auto& window : {ui_->main, ui_->wall}) window->set_feedback_exporting(false);
      return;
    }
    try {
      auto destination = PathFromUtf8(path);
      auto extension = destination.extension().string();
      std::transform(extension.begin(), extension.end(), extension.begin(),
                     [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
      if (extension != ".zip") {
        destination += ".zip";
        path += ".zip";
        // The save dialog only confirms replacement of the original path.
        if (std::filesystem::exists(destination)) throw std::runtime_error("Destination exists");
      }
#ifdef __OHOS__
      // The folder picker cannot confirm replacement of an existing archive.
      if (std::filesystem::exists(destination)) throw std::runtime_error("Destination exists");
#endif
      ui_->diagnostic_saved_path = path;
      get_logger()->flush();
      feedback::DiagnosticLogDirectories directories{};
      directories.application = exec_log_path_;
      directories.transport = dll_log_path_;
#ifdef _WIN32
      directories.user_profile = platform::GetLogPath("CrossDesk");
      if (managed_host_frontend_) {
        directories.host = PathFromUtf8(local_host_status_.diagnostic_log_directory);
        directories.host_components = PathFromUtf8(local_host_status_.diagnostic_component_directory);
        directories.using_last_host_directories = !local_host_ || !local_host_->Connected() ||
            !local_host_status_.values.contains("diagnostic_log_directory");
      }
#endif
      ui_->diagnostic_export = std::async(std::launch::async,
          [directories = std::move(directories), destination] {
            return feedback::ExportDiagnostics(directories, destination, CROSSDESK_VERSION);
          });
    } catch (...) {
      for (const auto& window : {ui_->main, ui_->wall}) {
        window->set_feedback_exporting(false);
        window->set_feedback_status(UiText(localization::Literal(
            "无法保存诊断包，请选择其他位置重试。", localization_language_index_)));
      }
    }
  };
#if defined(__APPLE__)
  SaveNativeFileDialog(title, filename, std::move(finished));
#elif defined(__OHOS__)
  const char* folder = tinyfd_selectFolderDialog(title.c_str(), "");
  finished(folder ? std::string(folder) + "/" + filename : "");
#else
  const char* filters[] = {"*.zip"};
  const char* path = tinyfd_saveFileDialog(title.c_str(), filename.c_str(), 1,
                                         filters, "ZIP archive");
  finished(path ? path : "");
#endif
}

void GuiApplication::PollDiagnosticExport() {
  if (!ui_->diagnostic_export.valid() ||
      ui_->diagnostic_export.wait_for(0ms) != std::future_status::ready) return;
  feedback::ExportResult result{feedback::ExportError::write_failed};
  try { result = ui_->diagnostic_export.get(); } catch (...) {}
  const char* message = "无法保存诊断包，请选择其他位置重试。";
  switch (result.error) {
    case feedback::ExportError::none:
      message = "诊断日志已导出，请将 ZIP 附到 GitHub Issue。"; break;
    case feedback::ExportError::no_logs:
      message = "没有找到可导出的日志。"; break;
    case feedback::ExportError::read_failed:
      message = "无法读取日志，请稍后重试。"; break;
    case feedback::ExportError::write_failed: break;
  }
  const bool succeeded = result.error == feedback::ExportError::none;
  for (const auto& window : {ui_->main, ui_->wall}) {
    window->set_feedback_exporting(false);
    window->set_feedback_succeeded(succeeded);
    window->set_feedback_status(UiText(localization::Literal(message, localization_language_index_)));
    window->set_feedback_saved_path(UiText(succeeded ? ui_->diagnostic_saved_path : ""));
  }
}

bool GuiApplication::OpenUrl(const std::string& url) {
  return SDL_OpenURL(url.c_str());
}

void GuiApplication::SyncAudioPlayback() {
  const bool wall_open = ui_ && ui_->wall->window().is_visible();

  std::lock_guard delivery_lock(audio_delivery_mutex_);
  std::shared_lock lock(remote_sessions_mutex_);
  for (const auto& [id, props] : remote_sessions_) {
    const bool allowed = !props->closing_ &&
        props->connection_status_ == MiniRtcConnectionConnected &&
        props->audio_capture_button_pressed_ &&
        (props->stream_window_open_ || (wall_open && props->wall_managed_));
    if (props->audio_allowed_.exchange(allowed) != allowed)
      props->preview_needs_sync_ = true;
    if (!allowed) devices_.ClearAudio(id);
  }
}

void GuiApplication::ReleasePressedInput(bool preserve_local_ui) {
  {
    std::shared_lock lock(remote_sessions_mutex_);
    for (const auto& [_, session] : remote_sessions_) session->scroll_ = {};
  }
  ResetPointerMotion();
  keyboard_.ForceReleasePressedKeys();
  auto* view = FindStreamView(controlled_remote_id_);
#ifndef __OHOS__
  if (view) view->file_drag.reset();
#endif
  if (view && ui_->gallery_control_id.empty()) EndGameMouse(*view);
  ReleasePressedMouseButtons();
  if (view && ui_->gallery_control_id.empty()) {
    if (preserve_local_ui) view->window->invoke_reset_pressed_input();
    else view->window->invoke_reset_input_state();
  }
}

void GuiApplication::ReleasePressedMouseButtons(bool relative, int only_button) {
  for (int button : ui_->pressed_mouse_buttons) {
    if (only_button && button != only_button) continue;
    RemoteAction action{};
    action.type = ControlType::mouse;
    action.m = {};
    action.m.relative = relative;
    action.mouse_display = ui_->pointer_display;
    action.m.x = ui_->pointer_x;
    action.m.y = ui_->pointer_y;
    const auto flag = PointerButtonFlag(button, false);
    if (!flag) continue;
    action.m.flag = *flag;
    SendRemoteInput(action);
  }
  if (only_button) ui_->pressed_mouse_buttons.erase(only_button);
  else ui_->pressed_mouse_buttons.clear();
}

void GuiApplication::ReleaseControl(bool preserve_local_ui) {
  ui_->pending_move.reset();
  ui_->pointer_timer.stop();
  ui_->next_pointer_send = {};
  if (ui_->releasing_input) return;
  ui_->releasing_input = true;
  clipboard_.SetInputCaptured(nullptr);
  focus_on_stream_window_ = false;
  const auto gallery_target = ui_->gallery_control_id;
  devices_.StopKeyboardCapturer();
#if defined(__linux__) && !defined(__OHOS__)
  keyboard_.SetWaylandSurface(nullptr);
  devices_.SetXWaylandKeyboardWindow(0);
#endif
  ReleasePressedInput(preserve_local_ui);
  gallery_group_control_id_.clear();
  ui_->wall->set_gallery_group_controlling(false);
  ui_->wall->set_gallery_remote_cursor_shape(
      static_cast<int>(RemoteCursorShape::default_cursor));
  if (!ui_->gallery_control_id.empty()) {
    ui_->gallery_control_id.clear();
    ui_->wall->set_gallery_controlling(false);
  }
  if (auto props = FindRemoteSession(controlled_remote_id_)) {
    ++props->input_generation_;
    props->legacy_display_input_.DiscardPending();
    props->clipboard_focused_ = false;
    if (props->remote_id_ == gallery_target) {
      props->control_mouse_ = ui_->gallery_previous_mouse_control;
      props->enable_mouse_control_ = props->control_mouse_;
    }
  }
  controlled_remote_id_.clear();
  ui_->input_display = -1;
  start_keyboard_capturer_ = false;
  ui_->releasing_input = false;
}


void GuiApplication::RestoreWindowGeometry(bool before_show,
                                           bool gallery_window) {
  if (!ui_) return;
  auto& placement = gallery_window ? ui_->gallery_window : ui_->connection_window;
  if (!placement.RestoringNormal()) return;
  auto& component = ui_->Window(gallery_window);
  auto& window = component->window();
  const auto current_size = window.size();
  const bool wall_mode = gallery_window;
  const float compact_width = component->get_minimum_window_width();
  const float compact_height = component->get_minimum_window_height();
  const float scale = std::max(window.scale_factor(), 1.0f);
  auto target_size = placement.RestoreSize(wall_mode, scale, compact_height, compact_width);
  auto restore_position = placement.RestorePosition(wall_mode, scale, before_show);
  if (restore_position) {
#if defined(__APPLE__)
    // Express the SDL desktop (AppKit points) and the requested anchor in
    // the same pixel units as the client size for this observation.
    const float bounds_scale = scale;
#else
    constexpr float bounds_scale = 1;
#endif
    const float x = restore_position->x * scale;
    const float y = restore_position->y * scale;
    // Clamp the requested geometry, never a stale size read immediately
    // after set_size while the compositor is still applying constraints.
    auto safe_size = target_size;
    SDL_Rect available{};
    int display_count = 0;
    SDL_DisplayID* displays = SDL_GetDisplays(&display_count);
    bool found = false;
    for (int i = 0; displays && i < display_count; ++i) {
      SDL_Rect bounds{};
      if (!SDL_GetDisplayUsableBounds(displays[i], &bounds)) continue;
      bounds.x *= bounds_scale;
      bounds.y *= bounds_scale;
      bounds.w *= bounds_scale;
      bounds.h *= bounds_scale;
      if (!available.w) available = bounds;
      const float inset = 60 * bounds_scale;
      if (x < bounds.x + bounds.w - inset && x + safe_size.width > bounds.x + inset &&
          y >= bounds.y && y < bounds.y + bounds.h - inset) {
        available = bounds;
        found = true;
        break;
      }
    }
    SDL_free(displays);
    // Preserve a reachable window's anchor, including intentional edge
    // placement. Only recover coordinates when its display is unavailable.
    if (!found && available.w > 0 && available.h > 0) {
      const auto margin = uint32_t(32 * scale);
      const auto minimum = placement.RestoreSize(false, scale,
                                               compact_height, compact_width);
      safe_size.width = std::max(minimum.width,
          std::min(safe_size.width, uint32_t(available.w)));
      safe_size.height = std::max(minimum.height, std::min(
          safe_size.height, uint32_t(std::max(1, available.h - int(margin)))));
      restore_position->x = std::clamp(x, float(available.x),
          float(available.x + std::max(0, available.w - int(safe_size.width)))) / scale;
      restore_position->y = std::clamp(y, float(available.y),
          float(available.y + std::max(0, available.h - int(safe_size.height) - int(margin)))) / scale;
      if (wall_mode) target_size = safe_size;
    }
  }
  if (before_show) {
    float initial_y_offset = 0;
#if defined(__APPLE__)
    initial_y_offset = MainWindowInitialPositionYOffset();
#endif
    placement.PrepareForShow(window, wall_mode, target_size, restore_position,
                            initial_y_offset);
    return;
  }
  const bool normal_restored = placement.NormalSizeRestored(current_size, target_size);
  if (!normal_restored && current_size != target_size) window.set_size(target_size);
  if (restore_position) {
    const slint::PhysicalPosition target({
        int32_t(std::lround(restore_position->x * scale)),
        int32_t(std::lround(restore_position->y * scale))});
    if (window.position() != target) {
#if defined(__APPLE__)
      window.set_position(*restore_position);
#else
      window.set_position(target);
#endif
    }
  }
  if (normal_restored && wall_mode) {
    if (placement.wall_maximized &&
        !placement.wall_fullscreen) {
#if defined(__APPLE__)
      MaximizeGalleryWindowWithoutAnimation();
#else
      window.set_maximized(true);
#endif
    }
    if (placement.wall_fullscreen) {
#if defined(__APPLE__)
      ConfigureMainWindowChrome(window.appkit_view(), true);
      SetGalleryWindowFullscreen(true);
#elif defined(_WIN32)
      ui_->wall_fullscreen.Set(*component, true);
#else
      window.set_fullscreen(true);
#endif
    }
  }
}

void GuiApplication::SyncWindowGeometry(bool gallery_window) {
  auto& component = ui_->Window(gallery_window);
  auto& window = component->window();
  if (!window.is_visible() || window.is_minimized()) return;
  const auto current_size = window.size();
  auto& placement = gallery_window ? ui_->gallery_window : ui_->connection_window;
  const bool wall_mode = gallery_window;
  const bool transitioning = gallery_window && ui_->gallery_transition.Active();
  const float compact_width = component->get_minimum_window_width();
  const float compact_height = component->get_minimum_window_height();
#if defined(__APPLE__)
  const bool fullscreen = gallery_window && IsGalleryWindowFullscreen();
  const bool maximized = gallery_window && IsGalleryWindowMaximized();
#else
  const bool fullscreen = window.is_fullscreen();
  const bool maximized = window.is_maximized();
#endif
#if defined(_WIN32)
  if (gallery_window)
    component->set_fullscreen_top_padding(ui_->wall_fullscreen.Update(window.win32_hwnd(), fullscreen));
#endif
  if (!transitioning && placement.RecoverSizeMismatch(wall_mode, window.position(), current_size,
                                 window.scale_factor(), window.is_visible(),
                                 window.is_minimized(), fullscreen, maximized,
                                 compact_height, compact_width)) {
    ui_->restore_ticks[gallery_window] = 0;
    const auto target = placement.RestoreSize(wall_mode, window.scale_factor(),
                                               compact_height, compact_width);
    LOG_WARN("DeskHub window size mismatch: wall={} client={}x{} scale={}; restoring={}x{}",
             wall_mode, current_size.width, current_size.height,
             window.scale_factor(), target.width, target.height);
  }
  if (placement.Restoring() && ++ui_->restore_ticks[gallery_window] == 120) {
    const auto target = placement.RestoreSize(wall_mode, window.scale_factor(),
                                            compact_height, compact_width);
    LOG_WARN("DeskHub window restore delayed: wall={} client={}x{} target={}x{} scale={} fullscreen={} maximized={}",
             wall_mode, current_size.width, current_size.height, target.width,
             target.height, window.scale_factor(), fullscreen, maximized);
  }
  if (placement.RestoringNormal()) {
    RestoreWindowGeometry(false, gallery_window);
  } else if (placement.Restoring()) {
    if (placement.FinishRestore(wall_mode, current_size, fullscreen, maximized))
      LOG_INFO("DeskHub window restored: {}; client={}x{} scale={} fullscreen={} maximized={}",
               wall_mode ? "wall" : "connection", current_size.width,
               current_size.height, window.scale_factor(), fullscreen, maximized);
  } else if (window.is_visible() && !window.is_minimized() && !transitioning) {
    placement.Observe(wall_mode, window.position(), current_size, window.scale_factor(),
                      fullscreen, maximized, compact_height, compact_width);
  }
}


void GuiApplication::Cleanup() {
  drain_keyboard_.reset();
  // Deactivate queued presentation work before sessions/renderers are released.
  // This covers every platform: the wakeup may be invoked from a decoder thread
  // that outlives the window.
  video_present_enabled_.store(false, std::memory_order_relaxed);
  std::atomic_store_explicit(&video_frame_wakeup_,
      std::shared_ptr<const std::function<void()>>{}, std::memory_order_release);
#if defined(__APPLE__)
  if (ui_) ui_->video_scheduler.Stop();
#endif
  BeginShutdown();
  while (!ShutdownDrained())
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
  virtual_microphone_.Close();
  remote_input_.Stop();
#if _WIN32
  windows_rdp_handoff_allowed_->store(false, std::memory_order_relaxed);
  windows_rdp_handoff_connected_->store(false, std::memory_order_relaxed);
  if (windows_service_worker_) windows_service_worker_->Reset();
#endif
#if defined(__linux__) && !defined(__OHOS__)
  HeadlessConsole::Instance().BindServers({});
  HeadlessConsole::Instance().BindSettings(nullptr, {}, {});
#endif
  if (!ui_) {
    SDL_Quit();
    return;
  }
  ui_->file_dialog_lifetime.reset();
#if _WIN32
  CancelReceiveFolderDialog();
#endif
#if defined(__APPLE__)
  CancelNativeFileDialog();
#endif
  SaveGalleryWindowState();
#if defined(__APPLE__)
  SetGalleryWindowFullscreen(false);
#endif
  ui_->wall->hide();
  if (ui_->transfer_window) (*ui_->transfer_window)->hide();
  ui_->transfer_window.reset();
  ui_->transfer_notifications.clear();
  if (ui_->clipboard_notification) (*ui_->clipboard_notification)->hide();
  ui_->clipboard_notification.reset();
  ui_->timer.stop();
  ui_->video_timer.stop();
#if _WIN32 && CROSSDESK_PORTABLE
  JoinPortableWindowsServiceInstallThread();
#endif
  privacy_.Disable();
  clipboard_.Shutdown();
  ReleaseControl();
  keyboard_.ReleaseAllRemotePressedKeys("application_exit");
  devices_.DestroyDevices();
  privacy_.Shutdown();
  HandleScreenLock();
  devices_.DestroyFactories();
  CloseAllRemoteSessions();
  WaitForSessionCleanup();
  devices_.DestroyAudioOutput();
  for (auto& [_, view] : ui_->streams) view.SaveSize(*config_center_);
  ui_->streams.clear();
#if defined(_WIN32) || defined(__APPLE__) || defined(__linux__)
  if (ui_->tray) {
    ui_->tray->RemoveTrayIcon();
    ui_->tray.reset();
  }
#endif
  ui_.reset();
  if (update_checker_) {
    update_checker_->Stop();
  }
#if CROSSDESK_HAS_UPDATER
  updater_.reset();
#endif
  SDL_Quit();
}

}  // namespace crossdesk
