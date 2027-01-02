#include "updater/update_core.h"

#include <cassert>
#include <iostream>
#include <stdexcept>
#include <string>

#include <nlohmann/json.hpp>

using crossdesk::updater::IsAllowedDownloadUrl;
using crossdesk::updater::Sha256;
using crossdesk::updater::VerifyEnvelope;

int main() {
  // Download URL allow-list checks.
  assert(IsAllowedDownloadUrl(
      "https://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  assert(!IsAllowedDownloadUrl(
      "http://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  assert(!IsAllowedDownloadUrl(
      "https://evil.example/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  assert(!IsAllowedDownloadUrl(
      "https://github.com/moxuanchen/crossdesk/releases/download/../a.exe",
      "a.exe"));

  // Deterministic SHA-256 vector for empty string.
  assert(Sha256("") == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");

  // Envelope verification must reject malformed JSON, missing signature, and wrong key.
  bool threw = false;
  try {
    (void)VerifyEnvelope("not-json", std::string(64, 'a'), "windows-x64", "1.7.11");
  } catch (const std::exception&) {
    threw = true;
  }
  assert(threw);

  threw = false;
  try {
    const std::string bad_env = nlohmann::json{{"payload", "{}"}, {"signature", std::string(128, '0')}}.dump();
    (void)VerifyEnvelope(bad_env, std::string(64, 'a'), "windows-x64", "1.7.11");
  } catch (const std::exception&) {
    threw = true;
  }
  assert(threw);

  std::cout << "update_core_verification_test passed\n";
  return 0;
}
