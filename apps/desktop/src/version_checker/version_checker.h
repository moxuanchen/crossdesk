/*
 * @Author: DI JUNKUN
 * @Date: 2025-11-11
 * Copyright (c) 2025 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _VERSION_CHECKER_H_
#define _VERSION_CHECKER_H_

#include <nlohmann/json_fwd.hpp>
#include <app_version.h>
#include <variant>
#include "network/https_proxy.h"

namespace crossdesk {

// [upstream default] inline constexpr char kUpdateServerHost[] = "version.crossdesk.cn";
inline constexpr char kUpdateServerHost[] = "github.com";
// [custom] Custom GitHub Releases latest version manifest URL.
inline constexpr char kUpdateManifestUrl[] =
    "https://github.com/moxuanchen/crossdesk/releases/latest/download/version.json";
enum class UpdateCheckError { Failed, CertificateVerification };
using UpdateCheckResult = std::variant<UpdateCheckError, VersionInfo>;

std::optional<VersionInfo> ParseVersionInfo(const nlohmann::json& json);
UpdateCheckResult CheckUpdate();
UpdateCheckResult CheckUpdateViaProxy(const HttpProxyRoute& proxy);

}  // namespace crossdesk

#endif
