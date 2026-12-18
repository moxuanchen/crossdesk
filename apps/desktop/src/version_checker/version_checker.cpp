/*
 * @Author: DI JUNKUN
 * @Date: 2025-11-11
 * Copyright (c) 2025 by DI JUNKUN, All Rights Reserved.
 */

#include "version_checker.h"

#include <nlohmann/json.hpp>

#include "rd_log.h"
#include "linux_update_download.h"
#ifndef __OHOS__
#include "updater/update_core.h"
#include "updater/update_platform.h"
#endif

#include <chrono>
#include <cstdlib>
#include <filesystem>
#include <string>
#include <utility>
#include <vector>

namespace crossdesk {

namespace {

UpdateCheckResult ParseManifest(const std::string& body) {
  try {
    const auto manifest = nlohmann::json::parse(body);
    auto info = ParseVersionInfo(manifest);
    if (info) {
#if defined(__OHOS__)
      // A Linux package cannot be installed by Harmony's package manager.
      // Until the manifest has a Harmony artifact, use the release website.
      info->download_url = "https://crossdesk.cn";
#elif defined(__linux__)
      std::string architecture;
#if defined(__x86_64__)
      architecture = "amd64";
#elif defined(__aarch64__)
      architecture = "arm64";
#endif
      std::error_code error;
      const auto executable = std::filesystem::read_symlink("/proc/self/exe", error);
      info->download_url = LinuxUpdateDownloadUrl(
          manifest, *info, architecture,
          error ? std::filesystem::path{} : executable.parent_path());
#endif
#ifndef __OHOS__
      const auto platform = updater::PlatformKey(updater::ExecutablePath(),
#if CROSSDESK_PORTABLE
                                                 true
#else
                                                 false
#endif
      );
#if !defined(__linux__) || !CROSSDESK_PORTABLE
      const auto download_url =
          updater::DownloadUrl(body, platform, info->version);
#endif
#if !defined(__linux__)
      info->download_url = download_url;
#endif
#if !CROSSDESK_PORTABLE
      if (download_url != updater::kReleasesPageUrl)
        info->update_envelope = updater::SignedDownload(body, platform);
#endif
#endif
      LOG_INFO("Fetched version.json: latest_version={}, releaseDate={}, patch={}",
               info->version, info->release_date, info->patch);
      return std::move(*info);
    }
    LOG_WARN("version.json does not contain a valid version");
  } catch (const std::exception& e) {
    LOG_WARN("Failed to parse version.json: {}", e.what());
  }
  return UpdateCheckError::Failed;
}

}  // namespace

UpdateCheckResult CheckUpdateViaProxy(const HttpProxyRoute& proxy) {
  if (!proxy.valid) return UpdateCheckError::Failed;
  if (proxy.url.empty()) return CheckUpdate();
  std::string body;
  const auto result = GetViaProxy(proxy, kUpdateManifestUrl,
      true, 15, [&](const char* bytes, size_t n) {
        if (n > 1024 * 1024 - body.size()) return false;
        body.append(bytes, n);
        return true;
      });
  if (result.ok) return ParseManifest(body);
  LOG_WARN("Proxied version check failed: proxy={} CONNECT={} HTTP={}",
           proxy.url, result.connect_status, result.status);
  // [custom] Auto-detected system proxy falls back to direct HTTPS when unreachable,
  // while never bypassing TLS certificate verification errors.
  if (proxy.fallback_to_direct && !result.certificate_error) {
    LOG_INFO("Falling back to direct connection for version check");
    return CheckUpdate();
  }
  return result.certificate_error ? UpdateCheckError::CertificateVerification : UpdateCheckError::Failed;
}

UpdateCheckResult CheckUpdate() {
  // [custom] Use libcurl directly so GitHub Releases cross-host HTTPS-only redirects
  // (github.com -> objects.githubusercontent.com) work reliably.
  std::string body;
  const auto result = GetHttps(HttpProxyRoute{}, kUpdateManifestUrl,
      true, 15, [&](const char* bytes, size_t n) {
        if (n > 1024 * 1024 - body.size()) return false;
        body.append(bytes, n);
        return true;
      });
  if (result.ok) return ParseManifest(body);
  LOG_WARN("Failed to fetch version.json: HTTP status={}", result.status);
  return result.certificate_error ? UpdateCheckError::CertificateVerification
                                  : UpdateCheckError::Failed;
}

}  // namespace crossdesk
