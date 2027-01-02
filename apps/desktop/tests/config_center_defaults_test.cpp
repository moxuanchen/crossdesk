#include "config_center.h"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <functional>
#include <iostream>
#include <string>

#ifdef _WIN32
namespace crossdesk {
bool SupportsServiceAutostart() { return false; }
bool IsServiceAutostartEnabled() { return false; }
bool ServiceAutostartMatches(bool) { return false; }
bool SetServiceAutostart(bool, std::string&, const std::function<bool(std::string&)>&) { return false; }
}  // namespace crossdesk
#endif

using crossdesk::ConfigCenter;
using crossdesk::KeepAwakeMode;
using crossdesk::PrivacyScreenMode;

int main() {
  namespace fs = std::filesystem;
  const fs::path dir = fs::temp_directory_path() / "crossdesk_config_defaults_test";
  std::error_code ec;
  fs::remove_all(dir, ec);
  fs::create_directories(dir, ec);

  // 1. Fresh config must apply all custom edition defaults.
  {
    const fs::path fresh_path = dir / "fresh.ini";
    ConfigCenter cfg(fresh_path);
    assert(cfg.IsIpDirectOnly());
    assert(cfg.IsEnablePrivacyScreen());
    assert(cfg.IsLockOnDisconnect());
    assert(cfg.GetKeepAwakeMode() == KeepAwakeMode::off);
#ifdef _WIN32
    assert(cfg.GetPrivacyScreenMode() == PrivacyScreenMode::display_off);
#endif
  }

  // 2. Corrupted INI file must recover safely without crashing or breaking defaults.
  {
    const fs::path corrupt_path = dir / "corrupt.ini";
    {
      std::ofstream out(corrupt_path, std::ios::binary);
      out << "[[[broken\x00\xff=not-valid\nip_direct_only=maybe\n";
    }
    ConfigCenter cfg(corrupt_path);
    assert(cfg.IsIpDirectOnly());
    assert(cfg.IsLockOnDisconnect());
    assert(cfg.GetKeepAwakeMode() == KeepAwakeMode::off);
  }

  fs::remove_all(dir, ec);
  std::cout << "config_center_defaults_test passed\n";
  return 0;
}
