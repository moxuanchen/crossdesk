/*
 * @Author: DI JUNKUN
 * @Date: 2026-09-24
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _UPDATE_CHECKER_H_
#define _UPDATE_CHECKER_H_

#include <chrono>
#include <functional>
#include <future>
#include <optional>
#include <string>

#include "version_checker.h"

namespace crossdesk {

// Owned and polled by the UI thread. Only the fetch function runs on a worker;
// it returns a value and never accesses application or UI state. Checks are
// strictly manual: RequestCheck starts a worker and Poll consumes its result.
class UpdateChecker {
 public:
  // The time point is retained for call-site compatibility; checks are not
  // scheduled or retried automatically.
  using Clock = std::chrono::system_clock;
  using TimePoint = Clock::time_point;
  using Fetch = std::function<UpdateCheckResult()>;
  enum class Status { Idle, Checking, UpToDate, Available, Failed, CertificateError };

  explicit UpdateChecker(std::string current_version,
                         Fetch fetch = CheckUpdate);
  ~UpdateChecker();

  // Starts a manual check; returns false when stopped or a check is already
  // running, in which case the running request is shared.
  bool RequestCheck(TimePoint now = Clock::now());
  // Consumes a ready result without blocking. Returns true when a result was
  // consumed; failure leaves the last successful info intact.
  bool Poll(TimePoint now = Clock::now());
  void Stop();

  Status status() const { return status_; }
  bool update_available() const { return update_available_; }
  const std::optional<VersionInfo>& latest() const { return latest_; }

 private:
  void MarkFailed(UpdateCheckError error = UpdateCheckError::Failed);

  std::string current_version_;
  Fetch fetch_;
  std::future<UpdateCheckResult> pending_;
  std::optional<VersionInfo> latest_;
  Status status_ = Status::Idle;
  bool update_available_ = false;
  bool stopped_ = false;
};

}  // namespace crossdesk

#endif
