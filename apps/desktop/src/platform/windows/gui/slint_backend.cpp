#include "platform/windows/gui/slint_backend.h"

#include <slint.h>
#include <windows.h>
#include <dxgi.h>
#include <winternl.h>

#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <memory>
#include <sstream>
#include <string>
#include <string_view>

namespace crossdesk {
namespace {

struct HandleCloser {
  void operator()(HANDLE handle) const noexcept {
    if (handle != INVALID_HANDLE_VALUE) {
      CloseHandle(handle);
    }
  }
};
using ScopedHandle = std::unique_ptr<void, HandleCloser>;

std::string ErrorCode(DWORD code) {
  std::ostringstream text;
  text << "0x" << std::hex << std::uppercase << code;
  return text.str();
}

std::string ProbeCacheKey(SlintBackendPreference preference) {
  std::ostringstream key;
  key << "v1|" << static_cast<int>(preference);
  using GetVersion = LONG(WINAPI*)(PRTL_OSVERSIONINFOW);
  const auto get_version = reinterpret_cast<GetVersion>(
      GetProcAddress(GetModuleHandleW(L"ntdll.dll"), "RtlGetVersion"));
  RTL_OSVERSIONINFOW version{};
  version.dwOSVersionInfoSize = sizeof(version);
  if (get_version && get_version(&version) == 0) {
    key << "|os=" << version.dwMajorVersion << '.' << version.dwMinorVersion
        << '.' << version.dwBuildNumber;
  }
  IDXGIFactory1* factory = nullptr;
  if (SUCCEEDED(CreateDXGIFactory1(__uuidof(IDXGIFactory1),
                                   reinterpret_cast<void**>(&factory))) &&
      factory) {
    IDXGIAdapter1* adapter = nullptr;
    if (SUCCEEDED(factory->EnumAdapters1(0, &adapter)) && adapter) {
      DXGI_ADAPTER_DESC1 desc{};
      if (SUCCEEDED(adapter->GetDesc1(&desc))) {
        key << "|gpu=" << std::hex << desc.VendorId << ':' << desc.DeviceId
            << ':' << desc.Revision << std::dec;
      }
      LARGE_INTEGER driver{};
      if (SUCCEEDED(adapter->CheckInterfaceSupport(__uuidof(IDXGIDevice),
                                                   &driver))) {
        key << "|drv=" << driver.QuadPart;
      }
      adapter->Release();
    }
    factory->Release();
  }
  wchar_t exe[MAX_PATH]{};
  const DWORD len = GetModuleFileNameW(nullptr, exe, MAX_PATH);
  if (len > 0 && len < MAX_PATH) {
    WIN32_FILE_ATTRIBUTE_DATA info{};
    if (GetFileAttributesExW(exe, GetFileExInfoStandard, &info)) {
      key << "|exe=" << info.nFileSizeHigh << ':' << info.nFileSizeLow << ':'
          << info.ftLastWriteTime.dwHighDateTime << ':'
          << info.ftLastWriteTime.dwLowDateTime;
    }
  }
  return key.str();
}

std::filesystem::path ProbeCachePath() {
  wchar_t base[MAX_PATH]{};
  const DWORD len = GetEnvironmentVariableW(L"LOCALAPPDATA", base, MAX_PATH);
  if (len == 0 || len >= MAX_PATH) return {};
  return std::filesystem::path(base) / L"CrossDesk" / L"slint_probe_cache.txt";
}

bool TryReadProbeCache(const std::string& key, std::string* error_out) {
  const auto path = ProbeCachePath();
  if (path.empty()) return false;
  std::ifstream in(path);
  if (!in.is_open()) return false;
  std::string cached_key;
  std::string cached_status;
  std::string cached_error;
  if (!std::getline(in, cached_key) || !std::getline(in, cached_status))
    return false;
  if (cached_key != key) return false;
  if (cached_status == "ok") {
    error_out->clear();
    return true;
  }
  if (cached_status == "software") {
    std::getline(in, cached_error);
    *error_out = cached_error.empty() ? "Cached software fallback" : cached_error;
    return true;
  }
  return false;
}

void WriteProbeCache(const std::string& key, const std::string& error) {
  const auto path = ProbeCachePath();
  if (path.empty()) return;
  std::error_code ec;
  std::filesystem::create_directories(path.parent_path(), ec);
  std::ofstream out(path, std::ios::trunc);
  if (!out.is_open()) return;
  out << key << '\n' << (error.empty() ? "ok" : "software") << '\n';
  if (!error.empty()) out << error << '\n';
}

std::string ProbeSlintRenderer(DWORD timeout_ms, SlintBackendPreference preference) {
  std::wstring executable(32768, L'\0');
  const DWORD length = GetModuleFileNameW(
      nullptr, executable.data(), static_cast<DWORD>(executable.size()));
  if (length == 0 || length >= executable.size()) {
    return "Unable to locate renderer probe executable";
  }
  executable.resize(length);

  // A job also cleans up the probe if the application is closed while the
  // graphics driver is stuck. Create it suspended so assignment cannot race.
  ScopedHandle job(CreateJobObjectW(nullptr, nullptr));
  JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = {};
  limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
  if (!job ||
      !SetInformationJobObject(job.get(), JobObjectExtendedLimitInformation,
                               &limits, sizeof(limits))) {
    return "Unable to create renderer probe job: " + ErrorCode(GetLastError());
  }

  constexpr std::string_view argument = kSlintRendererProbeArgument;
  std::wstring command = L"\"" + executable + L"\" ";
  command.append(argument.begin(), argument.end());
  STARTUPINFOW startup = {sizeof(startup)};
  PROCESS_INFORMATION process = {};
  if (!CreateProcessW(executable.c_str(), command.data(), nullptr, nullptr,
                      FALSE, CREATE_NO_WINDOW | CREATE_SUSPENDED, nullptr,
                      nullptr, &startup, &process)) {
    return "Unable to start renderer probe: " + ErrorCode(GetLastError());
  }
  ScopedHandle process_handle(process.hProcess);
  ScopedHandle thread_handle(process.hThread);
  if (!AssignProcessToJobObject(job.get(), process.hProcess) ||
      ResumeThread(process.hThread) == static_cast<DWORD>(-1)) {
    const DWORD error = GetLastError();
    TerminateProcess(process.hProcess, 1);
    return "Unable to run renderer probe: " + ErrorCode(error);
  }

  const DWORD wait = WaitForSingleObject(process.hProcess, timeout_ms);
  if (wait != WAIT_OBJECT_0) {
    // Closing the job kills only our probe, including any stuck driver thread.
    return wait == WAIT_TIMEOUT ? "Slint renderer probe timed out"
                                : "Waiting for renderer probe failed: " +
                                      ErrorCode(GetLastError());
  }
  DWORD exit_code = 0;
  if (!GetExitCodeProcess(process.hProcess, &exit_code)) {
    return "Unable to read renderer probe result: " + ErrorCode(GetLastError());
  }
  if (exit_code == kSlintProbeNoFrame) {
    return "Slint renderer probe did not complete a frame after showing the window";
  }
  if (exit_code == kSlintProbeWindows10Radeon) {
    if (preference == SlintBackendPreference::gpu) return {};
    return "Selected software rendering to avoid toolbar flicker on Windows 10 Radeon graphics";
  }
  return exit_code == 0
             ? std::string{}
             : "Slint renderer probe exited with " + ErrorCode(exit_code);
}

}  // namespace

void ConfigureWindowsSlintFontFallback(std::string_view locale) {
  // A launcher can supply its own complete fallback chain.
  if (GetEnvironmentVariableW(L"SLINT_FONT_PATH", nullptr, 0) > 0) return;

  if (locale == "zh-CN") {
    slint::set_extra_font_fallback({"Microsoft YaHei", "DengXian", "Noto Sans CJK SC",
                                    "Source Han Sans SC", "SimHei", "SimSun", "Microsoft JhengHei"});
  } else if (locale == "zh-Hant") {
    slint::set_extra_font_fallback({"Microsoft JhengHei", "Noto Sans CJK TC", "Source Han Sans TC",
                                    "PMingLiU", "MingLiU", "Microsoft YaHei"});
  } else if (locale == "ja") {
    slint::set_extra_font_fallback({"Yu Gothic UI", "Meiryo", "Noto Sans CJK JP", "MS Gothic"});
  } else if (locale == "ko") {
    slint::set_extra_font_fallback({"Malgun Gothic", "Noto Sans CJK KR", "Gulim"});
  } else {
    slint::set_extra_font_fallback({});
  }
}

SlintBackendSelection ConfigureWindowsSlintBackend(SlintBackendPreference preference,
                                                 uint32_t probe_timeout_ms) {
  if (const char* requested = std::getenv("SLINT_BACKEND");
      requested && requested[0] != '\0') {
    return {true, requested, "Using explicitly requested Slint backend"};
  }

  const char* backend = SlintBackendName(preference);
  if (preference != SlintBackendPreference::automatic) {
    if (_putenv_s("SLINT_BACKEND", backend) != 0)
      return {false, {}, "Unable to apply the saved Slint backend"};
    if (preference == SlintBackendPreference::software)
      return {true, backend, "Using saved Slint backend"};
  }

  // Cache successful/fallback probe results keyed by OS, GPU, driver, and EXE
  // metadata so repeat launches skip spawning a child probe process.
  const std::string cache_key = ProbeCacheKey(preference);
  std::string error;
  if (!TryReadProbeCache(cache_key, &error)) {
    // Slint creates its own GL context. A successful SDL/WGL capability check
    // cannot validate it, and a Rust panic cannot be caught by C++ exceptions.
    // Exercise Slint in a separate process without touching GL in this process.
    error = ProbeSlintRenderer(probe_timeout_ms, preference);
    WriteProbeCache(cache_key, error);
  }
  if (error.empty()) {
    return {true, preference == SlintBackendPreference::gpu ? backend : "default",
            "Slint renderer probe rendered successfully"};
  }

  // _putenv_s updates the CRT and the OS environment read by slint_cpp.dll.
  // This is process-local so a later launch can retry hardware rendering.
  if (_putenv_s("SLINT_BACKEND", "winit-software") != 0) {
    return {false, {}, "Unable to select Slint software rendering: " + error};
  }
  return {true, "winit-software", error};
}

}  // namespace crossdesk
