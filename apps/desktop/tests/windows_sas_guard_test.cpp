#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>

#ifdef _WIN32
#include "interactive_desktop.h"
#endif
#include "desktop_transition_policy.h"
#include "interactive_state.h"

namespace {

std::filesystem::path FindRepoRoot() {
  std::filesystem::path current = std::filesystem::current_path();
  while (!current.empty()) {
    if (std::filesystem::exists(current / "xmake.lua") &&
        std::filesystem::exists(current /
                                "apps/desktop/src/platform/windows/service/service_host.cpp")) {
      return current;
    }
    const auto parent = current.parent_path();
    if (parent == current) break;
    current = parent;
  }
  return {};
}

std::string ReadFile(const std::filesystem::path &path) {
  std::ifstream file(path, std::ios::binary);
  if (!file) {
    return {};
  }

  std::ostringstream stream;
  stream << file.rdbuf();
  return stream.str();
}

bool ExpectContains(const char *name, const std::string &value,
                    const std::string &expected) {
  if (value.find(expected) != std::string::npos) {
    return true;
  }

  std::cerr << name << " missing expected text: " << expected << "\n";
  return false;
}

bool ExpectNotContains(const char *name, const std::string &value,
                       const std::string &unexpected) {
  if (value.find(unexpected) == std::string::npos) {
    return true;
  }

  std::cerr << name << " contains unexpected text: " << unexpected << "\n";
  return false;
}

bool ExpectTrue(const char *name, bool value) {
  if (value) {
    return true;
  }

  std::cerr << name << " expected true\n";
  return false;
}

}  // namespace

int main() {
  const std::filesystem::path repo_root = FindRepoRoot();
  if (repo_root.empty()) {
    std::cerr << "failed to locate repository root\n";
    return 1;
  }

  const std::string windows_service_runtime =
      ReadFile(repo_root / "apps/desktop/src/platform/windows/gui/runtime/windows_service_runtime.cpp");
  const std::string runtime_state_h =
      ReadFile(repo_root / "apps/desktop/src/gui/runtime/runtime_state.h");
  const std::string service_host =
      ReadFile(repo_root / "apps/desktop/src/platform/windows/service/service_host.cpp");
  const std::string service_host_h =
      ReadFile(repo_root / "apps/desktop/src/platform/windows/service/service_host.h");
  const std::string session_helper =
      ReadFile(repo_root / "apps/desktop/src/platform/windows/service/session_helper_main.cpp");
  const std::string native_session =
      ReadFile(repo_root / "apps/android/app/src/main/java/cn/crossdesk/mobile/session/NativeSession.java");
  const std::string remote_privacy_screen =
      ReadFile(repo_root / "apps/android/app/src/main/java/cn/crossdesk/mobile/session/RemotePrivacyScreen.java");
  const std::string android_stage =
      ReadFile(repo_root / "apps/android/app/src/main/java/cn/crossdesk/mobile/session/WindowsInteractiveStage.java");

  bool ok = true;
  ok &= ExpectTrue(
      "secure desktop input routing",
      crossdesk::IsSecureDesktopInteractionRequired("secure-desktop"));
  ok &= ExpectTrue("fresh helper state accepts threshold",
                   crossdesk::IsFreshSessionHelperState(3000));
  ok &= ExpectTrue("stale helper state is rejected",
                   !crossdesk::IsFreshSessionHelperState(3001));
  ok &= ExpectContains("service_host.cpp", service_host,
                       "const bool has_state_age = json.contains(\"state_age_ms\")");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "if (!has_state_age || !IsCurrentDesktopSample(");
  ok &= ExpectNotContains("windows_service_runtime.cpp",
                          windows_service_runtime, "sas_requires_lock_screen");
  ok &= ExpectContains("runtime_state.h", runtime_state_h,
                       "optimistic_windows_secure_desktop_until_tick_");
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "kWindowsServiceSasSecureDesktopGraceMs");
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "status->sas_secure_desktop_grace_active");
  ok &=
      ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                     "json.value(\"sas_secure_desktop_grace_active\", false)");
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "status.sas_secure_desktop_grace_active");
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "local_interactive_stage_ = \"secure-desktop\"");
  ok &= ExpectContains("service_host.h", service_host_h,
                       "sas_secure_desktop_until_tick_");
  ok &= ExpectContains("service_host.h", service_host_h,
                       "sas_secure_desktop_seen_");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "kSasSecureDesktopGraceMs");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "IsSasSecureDesktopGraceActiveLocked()");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "UpdateSasSecureDesktopGraceLocked("
                       "session_helper_report_interactive_stage_)");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "sas_secure_desktop_seen_ = true");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "sas_secure_desktop_until_tick_ = 0");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "sas_secure_desktop_until_tick_ =");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "now + kSasSecureDesktopGraceMs");
  ok &= ExpectContains("service_host.cpp", service_host,
                       "\\\"sas_secure_desktop_grace_active\\\"");
  ok &=
      ExpectContains("service_host.cpp", service_host,
                     "raw_interactive_stage = ResolveInteractiveStageLocked()");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "kSessionHelperStatePollMs = 1000");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "EVENT_SYSTEM_DESKTOPSWITCH");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "SetWinEventHook(");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "MsgWaitForMultipleObjects");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "WaitForSessionHelperStateChange(stop_event, "
                       "desktop_switch_event)");
  ok &= ExpectContains("session_helper_main.cpp", session_helper,
                       "crossdesk::IsSecureInputDesktop(");
  // Every controller refreshes the interactive stage on its own schedule. A
  // shared broadcast flag starves a controller that connects later and lets
  // the lock state go stale on an idle desktop.
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "kWindowsServiceStatusBroadcastIntervalMs = 1000");
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "windows_service_status_delivered_");
  ok &= ExpectNotContains("windows_service_runtime.cpp", windows_service_runtime,
                          "static std::string last_broadcast_msg");
  // A transient status failure must not blank the published stage: the
  // controller reads an empty stage as "no lock".
  ok &= ExpectContains("windows_service_runtime.cpp", windows_service_runtime,
                       "broadcast_status.interactive_stage = local_interactive_stage_");
  // The controller freshness window has to outlive the host refresh.
  ok &= ExpectContains("NativeSession.java", native_session,
                       "interactiveStageAt < 3000");
  // One shared stage reading for the lock state and the privacy screen.
  ok &= ExpectContains("WindowsInteractiveStage.java", android_stage,
                       "SECURE_DESKTOP.equals(stage)");
  ok &= ExpectContains("NativeSession.java", native_session,
                       "WindowsInteractiveStage.isLocked(interactiveStage)");
  ok &= ExpectContains("RemotePrivacyScreen.java", remote_privacy_screen,
                       "WindowsInteractiveStage.isDesktopVisible(stage)");
  ok &= ExpectNotContains("NativeSession.java", native_session, "\"secure-desktop\"");
  ok &= ExpectNotContains("RemotePrivacyScreen.java", remote_privacy_screen,
                          "\"lock-screen\"");
#ifdef _WIN32
  ok &= ExpectTrue("only access denial implies an inaccessible secure desktop",
                   crossdesk::IsSecureInputDesktop(false, "", ERROR_ACCESS_DENIED) &&
                   !crossdesk::IsSecureInputDesktop(false, "", ERROR_INVALID_HANDLE));
  ok &= ExpectTrue("distinguish Winlogon from the default input desktop",
                   crossdesk::IsSecureInputDesktop(true, "Winlogon", ERROR_SUCCESS) &&
                   !crossdesk::IsSecureInputDesktop(true, "Default", ERROR_SUCCESS));
#endif
  return ok ? 0 : 1;
}
