#include "application/gui_application_internal.h"

namespace crossdesk {

namespace {
int ServerIndex(const std::vector<SignalServer>& servers, const std::string& key) {
  for (size_t i = 0; i < servers.size(); ++i)
    if (servers[i].Key() == key) return static_cast<int>(i);
  return -1;
}

std::vector<SignalServer> ServerOptions(const ConfigCenter& config) {
  auto servers = config.SavedServers();
  servers.insert(servers.begin(), SignalServer{});
  const auto active = config.ActiveServer();
  if (ServerIndex(servers, active.Key()) < 0) servers.push_back(active);
  return servers;
}

auto ServerLabels(const std::vector<SignalServer>& servers, int language) {
  auto model = std::make_shared<slint::VectorModel<slint::SharedString>>();
  for (const auto& server : servers) {
    std::string label = server.Public() ? localization::server_public[language] : server.Key();
    if (!server.name.empty()) label = server.name + " · " + label;
    model->push_back(UiText(label));
  }
  return model;
}
}  // namespace

void GuiApplication::ResetServerDraft() {
  server_draft_dirty_ = false;
  draft_server_key_ = config_center_->ActiveServer().Key();
  server_drafts_ = ServerOptions(*config_center_);
  RefreshServerDraft(-1);
}

void GuiApplication::RefreshServerDraft(int index) {
  auto& window = ui_->main;
  const auto& draft = server_drafts_;
  const int active = ServerIndex(draft, draft_server_key_);
  window->set_server_options(ServerLabels(draft, localization_language_index_));
  window->set_server_active_index(active);
  SelectDraftServer(index < 0 ? active : index);
}

void GuiApplication::SelectDraftServer(int index) {
  if (index < 0 || index >= static_cast<int>(server_drafts_.size())) return;
  auto& window = ui_->main;
  window->set_server_index(index);
  window->set_self_hosted_enabled(index > 0);
  EditDraftServer(index);
}

void GuiApplication::EditDraftServer(int index) {
  auto& window = ui_->main;
  const auto& draft = server_drafts_;
  if (index < -1 || index >= static_cast<int>(draft.size())) return;
  const auto server = index < 0 ? SignalServer{} : draft[index];
  window->set_server_edit_index(index);
  window->set_server_nickname(UiText(server.name));
  window->set_server_host(UiText(server.host));
  window->set_server_port(server.port ? UiText(std::to_string(server.port)) : slint::SharedString{});
  window->set_self_host_settings_error("");
}

bool GuiApplication::ValidateSelfHostedSettingsFromUi() {
  auto& window = ui_->main;
  auto& draft = server_drafts_;
  const int index = window->get_server_edit_index();
  auto parsed = SignalServer::Parse(std::string(window->get_server_host()),
      ParsePort(window->get_server_port()).value_or(0), std::string(window->get_server_nickname()));
  if (!parsed || index < -1 || index == 0 || index >= static_cast<int>(draft.size())) {
    window->set_self_host_settings_error(UiText(
        localization::self_hosted_address_invalid[localization_language_index_]));
    return false;
  }
  const int duplicate = ServerIndex(draft, parsed->Key());
  if (duplicate >= 0 && duplicate != index) {
    EditDraftServer(duplicate);
    return false;
  }
  // Editing the active address keeps the previous shortcut until a successful
  // switch. Adding a bookmark never changes the outer selection.
  if (index < 0 || (index == window->get_server_active_index() && duplicate < 0))
    draft.push_back(*parsed);
  else draft[index] = *parsed;
  server_draft_dirty_ = true;
  RefreshServerDraft(window->get_server_index());
  return true;
}

void GuiApplication::SyncServerControls() {
  const auto language = localization_language_index_;
  const auto& change = server_switch_;
  std::string notice;
  switch (change.state) {
    case SwitchState::Idle: break;
    case SwitchState::Connecting: notice = localization::server_connecting[language]; break;
    case SwitchState::Confirm: notice = localization::server_legacy[language]; break;
    case SwitchState::Rejected:
      notice = localization::identity_rejected[language];
      if (!change.target.Public()) notice += "\n" + std::string(localization::confirm_register_device[language]);
      break;
    case SwitchState::Tls: notice = localization::server_tls[language]; break;
    case SwitchState::Busy: notice = localization::server_busy[language]; break;
    case SwitchState::Recovery: notice = localization::server_recovery[language]; break;
    case SwitchState::Storage: notice = localization::self_hosted_save_failed[language]; break;
    case SwitchState::Failed: notice = localization::server_switch_failed[language]; break;
  }
  if (!notice.empty()) {
    notice += "\n";
    if (!change.target.name.empty()) notice += change.target.name + " · ";
    notice += change.target.Public() ? localization::server_public[language] : change.target.Key();
    if (!change.expected_id.empty()) notice += "\nID " + change.expected_id;
  }
  ui_->main->set_server_switching(server_switching_);
  ui_->main->set_server_notice(UiText(notice));
  ui_->main->set_server_confirm(change.state == SwitchState::Confirm);
  ui_->main->set_server_rejected(change.state == SwitchState::Rejected && !change.target.Public());
}

bool GuiApplication::SaveSettingsFromUi() {
  auto& window = ui_->main;
  const auto& draft = server_drafts_;
  const int index = window->get_server_index();
  if (index < 0 || index >= static_cast<int>(draft.size())) return false;
  const auto target = draft[index];
  const bool switching = target.Key() != config_center_->ActiveServer().Key();
  if (server_switching_ || draft_server_key_ != config_center_->ActiveServer().Key() ||
      (switching && (ServerBusy() || (!managed_host_frontend_ && settings_.HasPendingPasswordChange())))) {
    window->set_settings_save_error(UiText(localization::server_busy[localization_language_index_]));
    return false;
  }
#if _WIN32
  if (window->get_receive_folder_pending() || host_proxy_save_request_) return false;
  const auto previous_host_config = config_center_->ExportSharedHostConfig();
#endif
  const auto previous_route = GetSignalingRoute(*config_center_);
  const bool saved = PersistSettingsFromUi();
#ifdef _WIN32
  if (!saved && previous_route.second != config_center_->GetProxySettings())
    config_center_->RestoreProxyFromHostConfig(previous_host_config);
  if (saved && managed_host_frontend_ && previous_route.second != config_center_->GetProxySettings() &&
      !pending_local_config_.is_null()) {
    previous_host_proxy_ = previous_host_config;
    host_proxy_save_request_ = pending_local_config_.at("request").get<uint64_t>();
    host_proxy_draft_version_ = window->get_proxy_draft_version();
    ui_->main->set_host_proxy_save_pending(true);
    return false;
  }
#endif
  const bool route_changed = previous_route != GetSignalingRoute(*config_center_);
  // Individual settings are committed separately. Even if a later setter
  // fails, the saved endpoint and preview preference already apply.
  if (saved || route_changed || ui_->main->get_ip_direct_enabled() != config_center_->IsIpDirectEnabled())
    ApplySettingsFromConfig(route_changed);
  else settings_.ApplyPreviewPreference();
  if (saved) {
    ResetSettingsUi();
    if (switching) SwitchServer(target);
  }
  return saved;
}

#ifdef _WIN32
void GuiApplication::FinishHostProxySave(uint64_t request, bool accepted) {
  // TickLocalHost has matched the reply to the latest outgoing snapshot.
  // That snapshot may also include preferences saved while the host was reconnecting.
  if (!host_proxy_save_request_ || request < host_proxy_save_request_) return;
  host_proxy_save_request_ = 0;
  ui_->main->set_host_proxy_save_pending(false);
  auto& window = ui_->main;
  if (accepted) {
    const auto target = server_drafts_.at(window->get_server_index());
    ApplySettingsFromConfig(true);
    if (target.Key() != config_center_->ActiveServer().Key()) SwitchServer(target);
    if (window->get_proxy_draft_version() == host_proxy_draft_version_) {
      ResetSettingsUi();
      window->set_settings_open(false);
      window->set_self_host_settings_open(false);
    }
  } else {
    if (!config_center_->RestoreProxyFromHostConfig(previous_host_proxy_))
      LOG_ERROR("Could not restore the previous host proxy configuration");
    window->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
  }
  previous_host_proxy_.clear();
}
#endif

void GuiApplication::StopIdConnections() {
  // Never close or recreate the LAN manager, its sessions, or the local host
  // IPC proxy. The Windows SYSTEM process closes its own network peer.
  if (!managed_host_frontend_) CloseConnectionPeer();
  else announcements_.Reset();
#ifdef _WIN32
  local_reconnect_deadline_ = 0;
  local_reconnect_on_attach_ = false;
#endif
  pending_reconnects_.clear();
  reconnect_errors_.clear();
  need_to_rejoin_ = false;
  {
    std::lock_guard lock(pending_presence_probe_mutex_);
    pending_presence_probe_ = pending_presence_result_ready_ = pending_presence_online_ = false;
    pending_presence_remote_id_.clear();
    pending_presence_password_.clear();
    pending_presence_remember_password_ = false;
  }
  {
    std::lock_guard lock(password_change_mutex_);
    // The ID password journal remains on disk for recovery when ID is restored.
    password_change_pending_ = password_change_result_ready_ = false;
    credential_recovery_in_progress_ = credential_recovery_attempt_pending_ = false;
    credential_recovery_action_ = CredentialRecoveryAction::Idle;
    pending_password_change_request_id_.clear();
    pending_local_password_.clear();
  }
  if (connection_dialog_target_.rfind("lan/", 0) != 0) {
    connection_dialog_target_.clear();
    show_connection_status_window_ = false;
  }
  RetryFailedIdPeerCloses();
  // The unattended host owns incoming controllers only.
  if (!ui_) return;
  std::vector<std::string> viewers;
  {
    std::shared_lock lock(remote_sessions_mutex_);
    for (const auto& [id, session] : remote_sessions_)
      if (!session->lan_session_) viewers.push_back(id);
  }
  for (const auto& id : viewers) DisconnectSession(id);
}

bool GuiApplication::CanChangeIpOnlyPolicy() const {
#if defined(__OHOS__)
  return false;
#elif defined(_WIN32)
  if (managed_host_frontend_)
    return local_host_ && local_host_->Connected() && host_ip_policy_.Ready() &&
           local_host_status_.values.contains("ip_direct_enabled");
  if (shared_identity_ && shared_identity_->OwnsRegistration()) return true;
  // A separate persistent installation cannot be controlled from a portable
  // or alternate frontend. Do not claim that a per-user switch stopped it.
  bool enabled = false;
  return QueryUnattendedEnabled(enabled) && !enabled &&
      !SharedHostIdentity::Configured() && !IsSharedIdentityServiceConfigured();
#elif defined(__linux__)
  return !HeadlessConsole::Instance().active() && !std::getenv("CROSSDESK_HEADLESS_ACTIVE");
#else
  return true;
#endif
}

bool GuiApplication::SaveNetworkAccess(bool enable_ip, bool only) {
  const bool previous_only = config_center_->IsIpDirectOnly();
  if (only == previous_only && enable_ip == config_center_->IsIpDirectEnabled()) return true;
  if (only != previous_only && !CanChangeIpOnlyPolicy()) return false;
#ifdef _WIN32
  if (managed_host_frontend_) {
    if (!CanChangeIpOnlyPolicy() || (enable_ip && !PrepareUnattendedLan())) return false;
    const auto request = host_ip_policy_.Begin(only, enable_ip);
    if (!request) return false;
    if (!SendLocalHostCommand({{"op", "ip_policy"}, {"request", *request},
                               {"only", only}, {"enable_ip", enable_ip}})) {
      host_ip_policy_.Reject(*request);
      return false;
    }
    reconcile_host_lan_policy_ = true;
    host_ip_policy_deadline_ = GetTickCount64() + 15000;
    return true;
  }
#endif
  if (config_center_->SetNetworkAccess(enable_ip, only) != 0) return false;
  if (only && !previous_only) StopIdConnections();
  return true;
}

void GuiApplication::SyncIpOnlyPolicyUi() {
  const bool id_blocked = !IdConnectionsAllowed();
  bool confirmed_only = IdConnectionsStopped();
  bool cleanup_failed = IdPeerCleanupFailed();
  bool host_unconfirmed = false;
#ifdef _WIN32
  if (managed_host_frontend_) {
    const bool attached = local_host_ && local_host_->Connected();
    confirmed_only &= attached && host_ip_policy_.ConfirmedOnly();
    host_unconfirmed = id_blocked && (!attached || !host_ip_policy_.HasReport());
    cleanup_failed |= attached && local_host_status_.values.value("ip_cleanup_failed", false);
  } else if (id_blocked) {
    // The existence of an independently configured host is not evidence it
    // applied this profile's policy (e.g. when launching a portable copy).
    const auto now = GetTickCount64();
    if (now >= next_ip_only_conflict_check_) {
      ip_only_conflict_ = !CanChangeIpOnlyPolicy();
      next_ip_only_conflict_check_ = now + 2000;
    }
    host_unconfirmed = ip_only_conflict_;
    confirmed_only &= !host_unconfirmed;
  }
#endif
  auto& main = ui_->main;
  if (main->get_id_connections_blocked() != id_blocked) {
    main->set_id_connections_blocked(id_blocked);
    main->invoke_set_connection_mode(id_blocked || config_center_->GetConnectionMode() ==
                                                    ConfigCenter::CONNECTION_MODE::DIRECT_IP);
  }
  const int saved = config_center_->IsIpDirectOnly() ? 1 : config_center_->IsIpDirectEnabled() ? 2 : 0;
  if (saved != main->get_network_mode_saved()) {
    // A reply can arrive after settings were reopened. Never turn a stale
    // draft into an implicit restore-ID action.
    main->set_network_mode_saved(saved);
    main->set_network_mode_index(saved);
  }
#ifdef _WIN32
  if (managed_host_frontend_) {
    const bool ready = CanChangeIpOnlyPolicy();
    main->set_can_change_ip_only(ready);
    main->set_network_mode_editable(ready);
  }
#endif
  main->set_ip_only_status(id_blocked && (cleanup_failed || !confirmed_only)
      ? UiText((cleanup_failed ? localization::ip_only_apply_failed : host_unconfirmed
      ? localization::ip_only_host_unconfirmed : localization::ip_only_applying)
          [localization_language_index_]) : slint::SharedString{});
}

bool GuiApplication::PersistSettingsFromUi() {
#ifdef _WIN32
  // A later setter can fail after earlier values were persisted. Reconcile
  // with the host on the next status even when no config request was sent.
  if (managed_host_frontend_)
    local_host_status_.config_dirty = local_host_status_.identity_dirty = true;
#endif
  auto& main = ui_->main;
  main->set_settings_save_error("");
  const bool ip_only = main->get_ip_only_draft();
  const bool saved_ip_only = config_center_->IsIpDirectOnly();
  const bool change_ip_only = ip_only != saved_ip_only;
  if (change_ip_only && !CanChangeIpOnlyPolicy()) {
    main->set_settings_save_error(UiText(localization::ip_only_unavailable[localization_language_index_]));
    return false;
  }
  if (main->get_trusted_devices_only() && !trusted_devices_) {
    main->set_settings_save_error(UiText(localization::Literal(
        "无法读取设备身份或可信列表，请修复后再启用。", localization_language_index_)));
    return false;
  }
  const auto previous_proxy = config_center_->GetProxySettings();
  ProxySettings proxy;
  proxy.mode = static_cast<ProxyMode>(main->get_proxy_mode_index());
  const std::string address(main->get_signaling_proxy());
  auto url = proxy.mode == ProxyMode::System ? FixedSystemProxy() :
      proxy.mode == ProxyMode::SignalingOnly ? ConfigCenter::NormalizeSignalingProxy(address) :
      ConfigCenter::NormalizeNetworkProxy(proxy.mode == ProxyMode::Off ? "" : address);
  if (!url || (proxy.mode != ProxyMode::Off && url->empty())) {
    main->set_settings_save_error(UiText((proxy.mode == ProxyMode::System ? localization::proxy_system_missing :
        localization::network_proxy_invalid)[localization_language_index_]));
    return false;
  }
  proxy.url = *url;
  std::optional<std::string> new_password;
  if (proxy.mode == ProxyMode::Manual) {
    proxy.username = std::string(main->get_proxy_username());
    const auto entered = std::string(main->get_proxy_password());
    if (proxy.url == previous_proxy.url && proxy.username == previous_proxy.username)
      proxy.credential = previous_proxy.credential;
    if (!entered.empty() || (!proxy.username.empty() && proxy.credential.empty())) new_password = entered;
  }
  const bool proxy_changed = new_password.has_value() || proxy != previous_proxy;
  if (proxy_changed) {
#ifdef _WIN32
    if (managed_host_frontend_ && (!local_host_ || !local_host_->Connected() || !pending_local_config_.is_null())) {
      main->set_settings_save_error(UiText(localization::proxy_host_pending[localization_language_index_]));
      return false;
    }
#endif
    std::lock_guard lock(password_change_mutex_);
    if (HasActiveSession() || password_change_pending_ || credential_recovery_in_progress_) {
      main->set_settings_save_error(UiText(localization::console_settings_busy[localization_language_index_]));
      return false;
    }
  }
  const auto& servers = server_drafts_;
  if (change_ip_only && (proxy_changed || servers.at(main->get_server_index()).Key() !=
                                         config_center_->ActiveServer().Key())) {
    main->set_settings_save_error(UiText(localization::ip_only_save_separately[localization_language_index_]));
    return false;
  }
  if (server_draft_dirty_) {
    if (!config_center_->SaveServers({servers.begin() + 1, servers.end()})) {
      main->set_settings_save_error(UiText(localization::self_hosted_save_failed[localization_language_index_]));
      return false;
    }
  }
  if (proxy_changed && config_center_->SetProxySettings(proxy, new_password) != 0) {
    main->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  const auto keep_awake = static_cast<KeepAwakeMode>(main->get_keep_awake_index());
  if (config_center_->SetKeepAwakeMode(keep_awake) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetLockOnDisconnect(main->get_lock_on_disconnect_enabled()) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("无法保存断开后锁屏设置，请重试。", localization_language_index_)));
    return false;
  }
#endif
  if (config_center_->SetPrivacyLocalUnlock(main->get_privacy_local_unlock_allowed()) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("无法保存隐私屏解锁设置，请重试。", localization_language_index_)));
    return false;
  }
#ifdef __APPLE__
  if (config_center_->SetAutoVirtualDisplay(main->get_auto_virtual_display()) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  const bool immersive = main->get_immersive_fullscreen();
  if (immersive != config_center_->IsMacosImmersiveFullscreenEnabled()) {
    if (config_center_->SetMacosImmersiveFullscreen(immersive) != 0) {
      main->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
      return false;
    }
    SetMacStreamImmersiveFullscreen(immersive);
  }
#endif
  if (!SaveClipboardSyncSetting(main->get_clipboard_sync_enabled())) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
#if defined(_WIN32) || defined(__APPLE__)
  const int mode_index = main->get_privacy_mode_index();
  const auto& modes = kPrivacyScreenModes;
  if (mode_index < 0 || mode_index >= static_cast<int>(std::size(modes)) ||
      config_center_->SetPrivacyScreenMode(modes[mode_index]) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
#endif
  if (config_center_->SetDesktopRealtimeRateControl(main->get_desktop_realtime_rate_control()) != 0) {
    main->set_settings_save_error(UiText(localization::Literal(
        "保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetPauseVideoWhenMinimized(main->get_pause_video_when_minimized()) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  try {
    const bool listen_all = main->get_lan_listen_all_draft();
    if (LanAvailable() && main->get_ip_direct_enabled_draft()) {
      lan_->SetListenAll(listen_all);
    } else if (lan_) {
      // Persist the preference without rebinding a disabled/stopping listener.
      if (listen_all != lan_->identity().listen_all())
        lan_->identity().SaveListenerMode(listen_all, {});
    } else if (listen_all != main->get_lan_listen_all()) {
      // Do not open/create an inactive identity when this preference is unchanged.
      lan::Identity identity(LanDirectory());
      identity.Load();
      if (listen_all != identity.listen_all())
        identity.SaveListenerMode(listen_all, {});
    }
  } catch (const std::exception& error) {
    main->set_settings_save_error(
        main->global<ui::LanStrings>().invoke_error_message(UiText(error.what())));
    return false;
  }
  // Map dropdown index back to ConfigCenter::LANGUAGE (including kSystemLanguage).
  language_button_value_ =
      ui_localization::LanguageValueFromOptionIndex(main->get_language_index());
  video_encode_format_button_value_ = std::clamp(
      main->get_codec_index(), 0, static_cast<int>(ConfigCenter::kVideoEncodeFormats.size()) - 1);
  enable_self_hosted_ = config_center_->IsSelfHosted();
#if !defined(__OHOS__)
  enable_autostart_ = main->get_autostart_enabled();
#endif
  enable_daemon_ = main->get_daemon_enabled();

  localization_language_ =
      static_cast<ConfigCenter::LANGUAGE>(language_button_value_);
  localization_language_index_ = localization::detail::ClampLanguageIndex(language_button_value_);
  config_center_->SetLanguage(localization_language_);
  SyncPrivacyScreenSettings();
  if (config_center_->SetVideoEncodeFormat(
          ConfigCenter::kVideoEncodeFormats[video_encode_format_button_value_]) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetForceRelay(main->get_force_relay_enabled()) != 0) {
    main->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  main->set_force_relay_enabled(config_center_->IsForceRelay());
  if (config_center_->SetTrustedDevicesOnly(main->get_trusted_devices_only()) != 0) {
    main->set_settings_save_error(UiText(localization::Literal(
        "无法保存可信设备设置，请重试。", localization_language_index_)));
    return false;
  }
  TickControllerTrust();
  if (!SaveNetworkAccess(main->get_ip_direct_enabled_draft(), ip_only)) {
    main->set_settings_save_error(UiText(localization::ip_only_save_failed[localization_language_index_]));
    return false;
  }
#if !defined(__OHOS__)
#ifdef _WIN32
  std::string autostart_error;
  const bool autostart_saved = SetGuiAutostart(enable_autostart_, autostart_error);
#else
  const bool autostart_saved = config_center_->SetAutostart(enable_autostart_) == 0;
#endif
  if (!autostart_saved) {
    enable_autostart_ = config_center_->IsEnableAutostart();
    main->set_autostart_enabled(enable_autostart_);
#ifdef _WIN32
    const auto& translated = localization::Literal(autostart_error, localization_language_index_);
    main->set_settings_save_error(UiText(translated.empty() ? autostart_error : translated));
#else
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
#endif
    return false;
  }
#endif
  if (config_center_->SetDaemon(enable_daemon_) != 0) {
    enable_daemon_ = config_center_->IsEnableDaemon();
    main->set_daemon_enabled(enable_daemon_);
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetSaveRemotePreviews(main->get_save_remote_previews()) != 0) {
    LOG_ERROR("Failed to save remote preview preference");
  }
  reload_recent_connections_ = true;
#if defined(_WIN32) || defined(__APPLE__) || (defined(__linux__) && !defined(__OHOS__))
  if (main->get_mute_local_audio_available() &&
      config_center_->SetMuteLocalAudio(main->get_mute_local_audio()) != 0) {
    main->set_settings_save_error(UiText(
        localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetPrivacyScreen(main->get_privacy_on_connect_enabled()) !=
      0) {
    main->set_privacy_on_connect_enabled(
        config_center_->IsEnablePrivacyScreen());
  }
#endif

  const std::string path(main->get_file_save_path());
  std::memset(file_transfer_save_path_buf_, 0,
              sizeof(file_transfer_save_path_buf_));
  std::strncpy(file_transfer_save_path_buf_, path.c_str(),
               sizeof(file_transfer_save_path_buf_) - 1);
  config_center_->SetFileTransferSavePath(path);

  if (!PublishSharedIdentity(true)) {
    main->set_settings_save_error(UiText(localization::Literal(
        "保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (config_center_->SetUseRemoteCursor(main->get_use_remote_cursor()) != 0) {
    main->set_settings_save_error(UiText(localization::Literal(
        "保存失败，请重试", localization_language_index_)));
    return false;
  }
  const auto backend = static_cast<SlintBackendPreference>(main->get_slint_backend_index());
  if (config_center_->SetSlintBackend(backend) != 0) {
    main->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  const auto previous_theme = config_center_->GetThemePreference();
  const auto theme = static_cast<ThemePreference>(main->get_theme_index());
  if (config_center_->SetThemePreference(theme) != 0) {
    main->set_settings_save_error(UiText(localization::Literal("保存失败，请重试", localization_language_index_)));
    return false;
  }
  if (theme != previous_theme) ApplyWindowThemes();
#ifdef _WIN32
  const bool all_outputs = main->get_capture_all_audio_outputs();
  if (main->get_capture_all_audio_outputs_available() &&
      all_outputs != config_center_->IsCaptureAllAudioOutputsEnabled()) {
    if (config_center_->SetCaptureAllAudioOutputs(all_outputs) != 0) {
      main->set_settings_save_error(UiText(
          localization::Literal("保存失败，请重试", localization_language_index_)));
      return false;
    }
  }
#endif
#if CROSSDESK_HAS_UPDATER
  if (main->get_auto_download_updates_supported()) {
    const bool download = main->get_auto_download_updates();
    const bool install = main->get_auto_install_updates_supported() && main->get_auto_install_updates();
    if (config_center_->SetUpdatePreferences(download, install) != 0) {
      main->set_settings_save_error(UiText(
          localization::Literal("保存失败，请重试", localization_language_index_)));
      return false;
    }
  }
#endif
  return true;
}

void GuiApplication::ApplySettingsFromConfig(bool reconnect) {
  const bool changed_history = settings_.SelectHistoryServer();
  settings_.ApplyPreviewPreference();
  if (changed_history) {
    if (ui_) ReleaseControl();
    CloseAllRemoteSessions();
    ReloadRecentConnections();
    device_presence_cache_.SetSignalConnected(false);
    gallery_presence_ids_.clear();
    {
      std::lock_guard lock(pending_presence_probe_mutex_);
      pending_presence_probe_ = false;
      pending_presence_result_ready_ = false;
      pending_presence_remote_id_.clear();
      pending_presence_password_.clear();
      pending_presence_remember_password_ = false;
    }
    connection_dialog_target_.clear();
    show_connection_status_window_ = false;
    if (ui_) {
      ui_->recent_preview_images.clear();
      ui_->recent_model_signature.clear();
      ui_->recent_model->set_vector({});
      ui_->main->invoke_reset_history_view();
      SyncMainWindow();
    }
  }
  language_button_value_ = static_cast<int>(config_center_->GetLanguage());
  localization_language_index_ = localization::detail::ClampLanguageIndex(language_button_value_);
  localization_language_ = config_center_->GetLanguage();
  video_encode_format_button_value_ = config_center_->GetVideoEncodeFormatIndex();
  enable_self_hosted_ = config_center_->IsSelfHosted();
  enable_autostart_ = config_center_->IsEnableAutostart();
  enable_daemon_ = config_center_->IsEnableDaemon();
  SyncPrivacyScreenSettings();
  const auto path = config_center_->GetFileTransferSavePath();
  std::snprintf(file_transfer_save_path_buf_, sizeof(file_transfer_save_path_buf_), "%s", path.c_str());
  const auto host = config_center_->GetSignalServerHost();
  std::snprintf(signal_server_ip_self_, sizeof(signal_server_ip_self_), "%s", host.c_str());
  const int port = config_center_->GetSignalServerPort();
  const auto port_text = port > 0 ? std::to_string(port) : std::string{};
  std::snprintf(signal_server_port_self_, sizeof(signal_server_port_self_), "%s", port_text.c_str());
  language_button_value_last_ = language_button_value_;
  video_encode_format_button_value_last_ = video_encode_format_button_value_;
  enable_self_hosted_last_ = enable_self_hosted_;
  enable_autostart_last_ = enable_autostart_;
  enable_daemon_last_ = enable_daemon_;
  file_transfer_save_path_last_ = path;
#if defined(__linux__) && !defined(__OHOS__)
  HeadlessConsole::Instance().SetLanguage(localization_language_index_);
#endif
  if (ui_) {
    ApplyWindowThemes();
    ui_->localized_language = -1;
    ui_->main->set_ip_direct_enabled(config_center_->IsIpDirectEnabled());
    if (!ui_->main->get_settings_open()) ResetSettingsUi();
  }
  ApplyLanSettings();
  if (changed_history) return;
  if (reconnect && !HasActiveSession()) {
    // Tick recreates the peer after asynchronous cleanup, using the committed
    // configuration. Keep the application and its console running throughout.
    CloseAllRemoteSessions();
  } else {
    MiniRtcConnectionParams params{};
    params.video_codec = config_center_->GetPreferredVideoCodec();
    params.hardware_acceleration = true;
    params.turn_mode = static_cast<MiniRtcTurnMode>(config_center_->GetTurnMode());
    params.desktop_encoding_mode = config_center_->GetDesktopEncodingMode();
    if (params.video_codec != preferred_video_codec_ || params.turn_mode != params_.turn_mode ||
        params.desktop_encoding_mode != params_.desktop_encoding_mode) {
      if (!ApplyConnectionParams(params)) {
        LOG_ERROR("Failed to apply connection settings without reconnecting");
      }
    }
  }
}

}  // namespace crossdesk
