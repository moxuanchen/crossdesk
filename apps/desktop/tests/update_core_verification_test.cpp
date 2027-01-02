#include "updater/update_core.h"
#include "test_check.h"

#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>

#include <nlohmann/json.hpp>
#include <openssl/evp.h>

using crossdesk::updater::IsAllowedDownloadUrl;
using crossdesk::updater::Sha256;
using crossdesk::updater::VerifyEnvelope;

namespace {

std::string ToLowerHex(const unsigned char* data, std::size_t length) {
  constexpr char digits[] = "0123456789abcdef";
  std::string result;
  result.reserve(length * 2);
  for (std::size_t i = 0; i < length; ++i) {
    result.push_back(digits[data[i] >> 4]);
    result.push_back(digits[data[i] & 0x0F]);
  }
  return result;
}

struct EphemeralEd25519Key {
  std::unique_ptr<EVP_PKEY, decltype(&EVP_PKEY_free)> pkey{nullptr, EVP_PKEY_free};
  std::string pub_hex;
};

EphemeralEd25519Key GenerateEd25519Key() {
  EVP_PKEY_CTX* pctx_raw = EVP_PKEY_CTX_new_id(EVP_PKEY_ED25519, nullptr);
  CROSSDESK_TEST_CHECK(pctx_raw != nullptr);
  std::unique_ptr<EVP_PKEY_CTX, decltype(&EVP_PKEY_CTX_free)> pctx(pctx_raw, EVP_PKEY_CTX_free);
  CROSSDESK_TEST_CHECK(EVP_PKEY_keygen_init(pctx.get()) == 1);

  EVP_PKEY* pkey_raw = nullptr;
  CROSSDESK_TEST_CHECK(EVP_PKEY_keygen(pctx.get(), &pkey_raw) == 1);
  CROSSDESK_TEST_CHECK(pkey_raw != nullptr);

  EphemeralEd25519Key key;
  key.pkey.reset(pkey_raw);

  unsigned char pub_bytes[32]{};
  std::size_t pub_len = sizeof(pub_bytes);
  CROSSDESK_TEST_CHECK(EVP_PKEY_get_raw_public_key(key.pkey.get(), pub_bytes, &pub_len) == 1);
  CROSSDESK_TEST_CHECK(pub_len == 32);
  key.pub_hex = ToLowerHex(pub_bytes, pub_len);
  return key;
}

std::string SignPayload(EVP_PKEY* pkey, const std::string& payload) {
  std::unique_ptr<EVP_MD_CTX, decltype(&EVP_MD_CTX_free)> ctx(EVP_MD_CTX_new(), EVP_MD_CTX_free);
  CROSSDESK_TEST_CHECK(ctx != nullptr);
  CROSSDESK_TEST_CHECK(EVP_DigestSignInit(ctx.get(), nullptr, nullptr, nullptr, pkey) == 1);

  unsigned char sig[64]{};
  std::size_t sig_len = sizeof(sig);
  CROSSDESK_TEST_CHECK(EVP_DigestSign(
      ctx.get(), sig, &sig_len,
      reinterpret_cast<const unsigned char*>(payload.data()), payload.size()) == 1);
  CROSSDESK_TEST_CHECK(sig_len == 64);
  return ToLowerHex(sig, sig_len);
}

std::string MakeEnvelope(const std::string& payload, const std::string& signature_hex) {
  return nlohmann::json{{"payload", payload}, {"signature", signature_hex}}.dump();
}

void ExpectVerifyFails(const std::string& envelope, const std::string& pub_hex,
                       const std::string& platform, const std::string& current_version) {
  bool threw = false;
  try {
    (void)VerifyEnvelope(envelope, pub_hex, platform, current_version);
  } catch (const std::exception&) {
    threw = true;
  }
  CROSSDESK_TEST_CHECK(threw);
}

}  // namespace

int main() {
  // Download URL allow-list checks.
  CROSSDESK_TEST_CHECK(IsAllowedDownloadUrl(
      "https://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  CROSSDESK_TEST_CHECK(!IsAllowedDownloadUrl(
      "http://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  CROSSDESK_TEST_CHECK(!IsAllowedDownloadUrl(
      "https://evil.example/moxuanchen/crossdesk/releases/download/windows-v1.7.11-1/crossdesk-win-x64-v1.7.11-1.exe",
      "crossdesk-win-x64-v1.7.11-1.exe"));
  CROSSDESK_TEST_CHECK(!IsAllowedDownloadUrl(
      "https://github.com/moxuanchen/crossdesk/releases/download/../a.exe",
      "a.exe"));

  // Deterministic SHA-256 vector for empty string.
  CROSSDESK_TEST_CHECK(
      Sha256("") == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");

  // Malformed JSON and invalid signature must be rejected.
  ExpectVerifyFails("not-json", std::string(64, 'a'), "windows-x64", "1.7.11");
  ExpectVerifyFails(MakeEnvelope("{}", std::string(128, '0')),
                    std::string(64, 'a'), "windows-x64", "1.7.11");

  // Ephemeral Ed25519 signing round-trip and negative security cases.
  const auto key = GenerateEd25519Key();
  const auto other_key = GenerateEd25519Key();
  const std::string expected_platform = "windows-x64";
  const std::string expected_version = "1.7.11-13";
  const std::string expected_filename = "crossdesk-win-x64-v1.7.11-13.exe";
  const std::string expected_url =
      "https://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-13/" +
      expected_filename;
  const std::string expected_sha256 = Sha256("crossdesk-test-package-bytes");
  const std::uint64_t expected_size = 1024;

  const std::string valid_payload = nlohmann::json{
      {"schema", 1},
      {"platform", expected_platform},
      {"version", expected_version},
      {"filename", expected_filename},
      {"url", expected_url},
      {"sha256", expected_sha256},
      {"size", expected_size},
  }.dump();
  const std::string valid_sig = SignPayload(key.pkey.get(), valid_payload);
  const std::string valid_env = MakeEnvelope(valid_payload, valid_sig);

  // Positive case.
  const auto artifact = VerifyEnvelope(valid_env, key.pub_hex, expected_platform, "1.7.11-12");
  CROSSDESK_TEST_CHECK(artifact.platform == expected_platform);
  CROSSDESK_TEST_CHECK(artifact.version == expected_version);
  CROSSDESK_TEST_CHECK(artifact.filename == expected_filename);
  CROSSDESK_TEST_CHECK(artifact.url == expected_url);
  CROSSDESK_TEST_CHECK(artifact.sha256 == expected_sha256);
  CROSSDESK_TEST_CHECK(artifact.size == expected_size);

  // 1-byte tampered payload must be rejected.
  std::string tampered_payload = valid_payload;
  const auto size_pos = tampered_payload.find("1024");
  CROSSDESK_TEST_CHECK(size_pos != std::string::npos);
  tampered_payload[size_pos + 3] = '5';
  ExpectVerifyFails(MakeEnvelope(tampered_payload, valid_sig),
                    key.pub_hex, expected_platform, "1.7.11-12");

  // Same or older current_version must be rejected.
  ExpectVerifyFails(valid_env, key.pub_hex, expected_platform, "1.7.11-13");
  ExpectVerifyFails(valid_env, key.pub_hex, expected_platform, "1.7.11-14");

  // Mismatched platform must be rejected.
  ExpectVerifyFails(valid_env, key.pub_hex, "windows-x86", "1.7.11-12");

  // Wrong public key must be rejected.
  ExpectVerifyFails(valid_env, other_key.pub_hex, expected_platform, "1.7.11-12");

  std::cout << "update_core_verification_test passed\n";
  return 0;
}
