#include "lan_auth_limiter.h"
#include "test_check.h"

#include <atomic>
#include <chrono>
#include <iostream>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

using crossdesk::lan::CredentialWorkLimiter;
using crossdesk::lan::DeviceAuthLimiter;

namespace {

void TestRateLimitAndRecovery() {
  std::mutex clock_mutex;
  auto now = DeviceAuthLimiter::Clock::now();
  DeviceAuthLimiter limiter([&] {
    std::lock_guard lock(clock_mutex);
    return now;
  }, 20, 5);

  for (int i = 0; i < 5; ++i) {
    const auto r = limiter.Verify("192.168.1.10", "host-1", [] { return false; });
    CROSSDESK_TEST_CHECK(!r.authenticated);
    CROSSDESK_TEST_CHECK(r.retry_after == 0);
  }
  const auto blocked = limiter.Verify("192.168.1.10", "host-1", [] { return true; });
  CROSSDESK_TEST_CHECK(!blocked.authenticated);
  CROSSDESK_TEST_CHECK(blocked.retry_after > 0);

  // After window expiry, valid authentication succeeds again.
  {
    std::lock_guard lock(clock_mutex);
    now += DeviceAuthLimiter::kWindow + std::chrono::seconds(1);
  }
  const auto recovered = limiter.Verify("192.168.1.10", "host-1", [] { return true; });
  CROSSDESK_TEST_CHECK(recovered.authenticated);
  CROSSDESK_TEST_CHECK(recovered.retry_after == 0);
}

void TestMemoryBoundWithManyFakeSources() {
  DeviceAuthLimiter limiter(DeviceAuthLimiter::Clock::now, 2, 100000);
  for (int i = 0; i < 10000; ++i) {
    const std::string ip = "10.0." + std::to_string((i >> 8) & 0xFF) + "." + std::to_string(i & 0xFF);
    const auto r = limiter.Verify(ip, "target-a", [] { return false; });
    CROSSDESK_TEST_CHECK(!r.authenticated);
  }
  // Must stay responsive without crashing or exhausting memory.
  const auto ok = limiter.Verify("127.0.0.1", "target-b", [] { return true; });
  CROSSDESK_TEST_CHECK(ok.authenticated);
}

void TestConcurrentStress() {
  DeviceAuthLimiter limiter(DeviceAuthLimiter::Clock::now, 10000, 10000);
  CredentialWorkLimiter work_limiter(DeviceAuthLimiter::Clock::now, 500);
  std::atomic<int> passed{0};
  std::vector<std::thread> threads;
  for (int t = 0; t < 8; ++t) {
    threads.emplace_back([&, t] {
      const std::string src = "192.168.10." + std::to_string(t);
      for (int i = 0; i < 200; ++i) {
        if (work_limiter.Admit(src) == 0) {
          const auto r = limiter.Verify(src, "shared-host", [i] { return (i % 3) == 0; });
          if (r.authenticated) ++passed;
        }
      }
    });
  }
  for (auto& th : threads) th.join();
  CROSSDESK_TEST_CHECK(passed.load() > 0);
}

}  // namespace

int main() {
  TestRateLimitAndRecovery();
  TestMemoryBoundWithManyFakeSources();
  TestConcurrentStress();
  std::cout << "lan_auth_and_password_test passed\n";
  return 0;
}
