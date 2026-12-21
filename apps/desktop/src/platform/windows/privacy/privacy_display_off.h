/*
 * @Author: DI JUNKUN
 * @Date: 2026-12-03
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _PRIVACY_DISPLAY_OFF_H_
#define _PRIVACY_DISPLAY_OFF_H_

#include <Windows.h>

#include "privacy_backend.h"

namespace crossdesk {

class WindowsPrivacyDisplayOff {
 public:
  ~WindowsPrivacyDisplayOff();
  static bool IsServiceAvailable();
  static bool RequestMonitorPowerOff();
  bool Start(std::string& error);
  PrivacyHealth Poll() const;
  void Stop(bool turn_off_monitor_after_restore = false);
  bool active() const { return using_service_ ? service_active_ : (process_ != nullptr); }
  bool UsingService() const { return using_service_; }

 private:
  HANDLE process_ = nullptr;
  HANDLE stop_ = nullptr;
  HANDLE ready_ = nullptr;
  bool using_service_ = false;
  mutable bool service_active_ = false;
  mutable bool service_isolated_ = false;
  bool stop_sent_ = false;
  bool dpms_sent_ = false;
  mutable ULONGLONG last_poll_tick_ = 0;
  mutable ULONGLONG last_ok_tick_ = 0;
  mutable PrivacyHealth last_service_health_{};
};

enum class PrivacyOutputState { inactive, transitioning, isolated };
PrivacyOutputState GetWindowsPrivacyOutputState();

int RunWindowsPrivacyDisplayGuard(int argc, char** argv);

}  // namespace crossdesk

#endif
