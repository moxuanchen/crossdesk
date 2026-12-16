/*
 * @Author: DI JUNKUN
 * @Date: 2026-12-09
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _HTTPS_PROXY_H_
#define _HTTPS_PROXY_H_

#include <functional>
#include <string>

namespace crossdesk {
struct HttpProxyRoute {
  std::string url, username, password;
  bool valid = true;
  // [custom] True when auto-detected from OS/environment exclusively for update
  // requests, allowing fallback to direct HTTPS if the local proxy is unreachable.
  bool fallback_to_direct = false;
};
struct HttpProxyResult {
  bool ok = false;
  bool certificate_error = false;
  long status = 0;
  long connect_status = 0;
};
HttpProxyResult GetViaProxy(const HttpProxyRoute& proxy, const std::string& url,
    bool redirects, long timeout_seconds, const std::function<bool(const char*, size_t)>& receive,
    const std::function<bool()>& cancelled = {});
// [custom] Direct or proxied HTTPS GET via libcurl (supports cross-host HTTPS-only redirects).
HttpProxyResult GetHttps(const HttpProxyRoute& proxy, const std::string& url,
    bool redirects, long timeout_seconds, const std::function<bool(const char*, size_t)>& receive,
    const std::function<bool()>& cancelled = {});
}  // namespace crossdesk
#endif
