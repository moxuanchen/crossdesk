#include "update_checker.h"

#include <atomic>
#include <iostream>
#include <stdexcept>
#include <thread>

namespace {
using namespace std::chrono_literals;
using crossdesk::UpdateChecker;
using crossdesk::VersionInfo;
using Status = UpdateChecker::Status;
using TimePoint = UpdateChecker::TimePoint;

bool Expect(const char* name, bool condition) {
  if (!condition) {
    std::cerr << "Failed: " << name << '\n';
  }
  return condition;
}

bool Complete(UpdateChecker& checker, TimePoint now) {
  const auto deadline = std::chrono::steady_clock::now() + 5s;
  while (std::chrono::steady_clock::now() < deadline) {
    if (checker.Poll(now)) {
      return true;
    }
    std::this_thread::sleep_for(1ms);
  }
  return Expect("worker finishes without blocking UI polling", false);
}

bool TestManualRequests() {
  std::promise<void> release;
  const auto gate = release.get_future().share();
  std::promise<void> started;
  auto started_future = started.get_future();
  std::atomic<int> calls{0};
  UpdateChecker checker("1.0.0", [&]() -> crossdesk::UpdateCheckResult {
    if (++calls == 1) {
      started.set_value();
      gate.wait();
    }
    return VersionInfo{"1.0.0"};
  });
  const TimePoint now{};
  bool ok = Expect("initial state has no result", !checker.latest());
  ok &= Expect("poll without request does nothing", !checker.Poll(now));
  ok &= Expect("manual request starts asynchronously", checker.RequestCheck(now));
  ok &= Expect("request is checking", checker.status() == Status::Checking);
  ok &= Expect("worker starts", started_future.wait_for(5s) == std::future_status::ready);
  ok &= Expect("second manual request shares the running check",
               !checker.RequestCheck(now));
  ok &= Expect("poll before completion does not consume", !checker.Poll(now));
  release.set_value();
  ok &= Complete(checker, now);
  ok &= Expect("successful current version result",
               checker.status() == Status::UpToDate && !checker.update_available());
  ok &= Expect("poll after completion does nothing", !checker.Poll(now + 6h));
  ok &= Expect("manual request after completion starts another check",
               checker.RequestCheck(now + 6h));
  ok &= Complete(checker, now + 6h);
  ok &= Expect("each manual request runs once", calls == 2);
  checker.Stop();
  ok &= Expect("stopped checker cannot restart",
               !checker.RequestCheck(now + 7h) && calls == 2);
  return ok;
}

bool TestRetryAndCachedResult() {
  int calls = 0;
  UpdateChecker checker(
      "1.3.5-1-20260529", [&]() -> crossdesk::UpdateCheckResult {
        ++calls;
        if (calls <= 4) {
          return crossdesk::UpdateCheckError::Failed;
        }
        if (calls == 5) {
          return VersionInfo{"1.3.5", "Patch release", "Fixes", "2026-05-29",
                             2};
        }
        if (calls == 6) {
          throw std::runtime_error("simulated network failure");
        }
        return VersionInfo{"1.3.5", "", "", "", 1};
      });
  TimePoint now{};
  bool ok = Expect("first manual request starts", checker.RequestCheck(now));
  ok &= Complete(checker, now);
  ok &= Expect("failed check is not up to date",
               checker.status() == Status::Failed && !checker.latest());
  ok &= Expect("failure is not retried without a request", !checker.Poll(now));
  for (int attempt = 2; attempt <= 4; ++attempt) {
    ok &= Expect("manual retry starts", checker.RequestCheck(now));
    ok &= Complete(checker, now);
    ok &= Expect("manual retry failure keeps failed state",
                 checker.status() == Status::Failed && calls == attempt);
  }
  ok &= Expect("manual retry after failures starts", checker.RequestCheck(now));
  ok &= Complete(checker, now);
  ok &= Expect("metadata patch detects update after retries",
               checker.status() == Status::Available &&
                   checker.update_available() && calls == 5);
  ok &= Expect("manual check after success starts", checker.RequestCheck(now));
  ok &= Complete(checker, now);
  ok &= Expect("exception is a failure and preserves previous update details",
               checker.status() == Status::Failed &&
                   checker.update_available() && checker.latest() &&
                   checker.latest()->release_name == "Patch release" &&
                   checker.latest()->release_notes == "Fixes" &&
                   checker.latest()->patch == 2);
  ok &= Expect("final manual request starts", checker.RequestCheck(now));
  ok &= Complete(checker, now);
  ok &= Expect("new successful result replaces stale metadata",
               checker.status() == Status::UpToDate &&
                   !checker.update_available() &&
                   checker.latest()->release_notes.empty() &&
                   checker.latest()->patch == 1 && calls == 7);
  return ok;
}

bool TestStopDuringFetch() {
  std::atomic<bool> finished{false};
  UpdateChecker checker("1.0.0", [&]() -> crossdesk::UpdateCheckResult {
    std::this_thread::sleep_for(10ms);
    finished = true;
    return VersionInfo{"2.0.0"};
  });
  checker.RequestCheck();
  checker.Stop();
  return Expect("shutdown joins the worker and discards pending UI results",
                finished && !checker.Poll() && !checker.latest() &&
                    !checker.RequestCheck());
}

}  // namespace

int main() {
  bool ok = TestManualRequests();
  ok &= TestRetryAndCachedResult();
  ok &= TestStopDuringFetch();
  return ok ? 0 : 1;
}
