/*
 * @Author: DI JUNKUN
 * @Date: 2026-12-03
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef CROSSDESK_PRIVACY_CCD_ISOLATION_H_
#define CROSSDESK_PRIVACY_CCD_ISOLATION_H_

#include <Windows.h>

#include <algorithm>
#include <vector>

#include "../virtual_display/usbmmidd_virtual_display.h"

namespace crossdesk::privacy_ccd {

inline constexpr UINT32 kApplyPaths =
    SDC_APPLY | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_VIRTUAL_MODE_AWARE;

inline void NoopBeforeApply() {}

inline bool SameTarget(const DISPLAYCONFIG_PATH_TARGET_INFO& a,
                       const DISPLAYCONFIG_PATH_TARGET_INFO& b) {
  return a.id == b.id && a.adapterId.LowPart == b.adapterId.LowPart &&
         a.adapterId.HighPart == b.adapterId.HighPart;
}

inline bool SameRegion(const RECTL& a, const RECTL& b) {
  return a.left == b.left && a.top == b.top && a.right == b.right &&
         a.bottom == b.bottom;
}

struct Layout {
  std::vector<DISPLAYCONFIG_PATH_INFO> paths;
  std::vector<DISPLAYCONFIG_MODE_INFO> modes;

  const DISPLAYCONFIG_MODE_INFO* Mode(UINT32 index,
                                      DISPLAYCONFIG_MODE_INFO_TYPE type) const {
    return index < modes.size() && modes[index].infoType == type ? &modes[index]
                                                                 : nullptr;
  }

  const DISPLAYCONFIG_MODE_INFO* SourceMode(
      const DISPLAYCONFIG_PATH_INFO& path) const {
    const UINT32 index = path.flags & DISPLAYCONFIG_PATH_SUPPORT_VIRTUAL_MODE
                             ? path.sourceInfo.sourceModeInfoIdx
                             : path.sourceInfo.modeInfoIdx;
    return Mode(index, DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE);
  }

  const DISPLAYCONFIG_MODE_INFO* TargetMode(
      const DISPLAYCONFIG_PATH_INFO& path) const {
    const UINT32 index = path.flags & DISPLAYCONFIG_PATH_SUPPORT_VIRTUAL_MODE
                             ? path.targetInfo.targetModeInfoIdx
                             : path.targetInfo.modeInfoIdx;
    return Mode(index, DISPLAYCONFIG_MODE_INFO_TYPE_TARGET);
  }

  const DISPLAYCONFIG_DESKTOP_IMAGE_INFO* DesktopImage(
      const DISPLAYCONFIG_PATH_INFO& path) const {
    if (!(path.flags & DISPLAYCONFIG_PATH_SUPPORT_VIRTUAL_MODE)) return nullptr;
    const auto* mode = Mode(path.targetInfo.desktopModeInfoIdx,
                            DISPLAYCONFIG_MODE_INFO_TYPE_DESKTOP_IMAGE);
    return mode ? &mode->desktopImageInfo : nullptr;
  }

  bool Read(UINT32 flags = QDC_ONLY_ACTIVE_PATHS) {
    // Compatibility paths can present a cloned IDD as an output of the physical GPU.
    return ReadWindowsDisplayConfig(flags | QDC_VIRTUAL_MODE_AWARE, paths,
                                    modes) &&
           !paths.empty();
  }

  const DISPLAYCONFIG_PATH_INFO* ConnectedPathTo(
      const DISPLAYCONFIG_PATH_TARGET_INFO& target) const {
    const auto it =
        std::find_if(paths.begin(), paths.end(), [&](const auto& path) {
          return path.targetInfo.targetAvailable &&
                 SameTarget(path.targetInfo, target);
        });
    return it == paths.end() ? nullptr : &*it;
  }

  const DISPLAYCONFIG_PATH_INFO* UsbmmiddPath(
      const Layout* previous = nullptr) const {
    const auto it =
        std::find_if(paths.begin(), paths.end(), [&](const auto& path) {
          return path.targetInfo.targetAvailable &&
                 (!previous || !previous->ConnectedPathTo(path.targetInfo)) &&
                 IsUsbmmiddDisplayTarget(path.targetInfo);
        });
    return it == paths.end() ? nullptr : &*it;
  }

  // CCD may reorder paths and mode tables. Compare the desktop and output
  // geometry for each connector, independently of those temporary indices.
  bool Matches(const Layout& actual) const {
    if (paths.size() != actual.paths.size()) return false;
    for (const auto& path : paths) {
      const auto* found = actual.ConnectedPathTo(path.targetInfo);
      if (!found || path.targetInfo.rotation != found->targetInfo.rotation ||
          path.targetInfo.scaling != found->targetInfo.scaling) {
        return false;
      }

      const auto* source = SourceMode(path);
      const auto* current = actual.SourceMode(*found);
      if (!source || !current ||
          source->sourceMode.width != current->sourceMode.width ||
          source->sourceMode.height != current->sourceMode.height ||
          source->sourceMode.position.x != current->sourceMode.position.x ||
          source->sourceMode.position.y != current->sourceMode.position.y) {
        return false;
      }

      const auto* target = TargetMode(path);
      const auto* output = actual.TargetMode(*found);
      if (!target || !output) return false;
      const auto& size = target->targetMode.targetVideoSignalInfo.activeSize;
      const auto& applied = output->targetMode.targetVideoSignalInfo.activeSize;
      if (size.cx != applied.cx || size.cy != applied.cy) return false;

      const auto* image = DesktopImage(path);
      const auto* displayed = actual.DesktopImage(*found);
      if (!image && !displayed) continue;
      if (!image || !displayed ||
          image->PathSourceSize.x != displayed->PathSourceSize.x ||
          image->PathSourceSize.y != displayed->PathSourceSize.y ||
          !SameRegion(image->DesktopImageRegion,
                      displayed->DesktopImageRegion) ||
          !SameRegion(image->DesktopImageClip, displayed->DesktopImageClip)) {
        return false;
      }
    }
    return true;
  }

  template <typename BeforeApply = void (*)()>
  bool Apply(BeforeApply&& before_apply = NoopBeforeApply) {
    before_apply();
    if (SetDisplayConfig(static_cast<UINT32>(paths.size()), paths.data(),
                         static_cast<UINT32>(modes.size()), modes.data(),
                         kApplyPaths | SDC_ALLOW_CHANGES) != ERROR_SUCCESS) {
      return false;
    }
    Layout actual;
    return actual.Read() && Matches(actual);
  }
};

template <typename BeforeApply = void (*)()>
LONG ApplySinglePath(DISPLAYCONFIG_PATH_INFO path,
                     DISPLAYCONFIG_MODE_INFO* source, UINT32 options,
                     BeforeApply&& before_apply = NoopBeforeApply) {
  before_apply();
  path.flags |= DISPLAYCONFIG_PATH_ACTIVE;
  if (path.flags & DISPLAYCONFIG_PATH_SUPPORT_VIRTUAL_MODE) {
    // With no supplied source Windows needs a valid group even for one path.
    path.sourceInfo.cloneGroupId =
        source ? DISPLAYCONFIG_PATH_CLONE_GROUP_INVALID : 0;
    path.sourceInfo.sourceModeInfoIdx =
        source ? 0 : DISPLAYCONFIG_PATH_SOURCE_MODE_IDX_INVALID;
    path.targetInfo.desktopModeInfoIdx =
        DISPLAYCONFIG_PATH_DESKTOP_IMAGE_IDX_INVALID;
    path.targetInfo.targetModeInfoIdx =
        DISPLAYCONFIG_PATH_TARGET_MODE_IDX_INVALID;
  } else {
    path.sourceInfo.modeInfoIdx =
        source ? 0 : DISPLAYCONFIG_PATH_MODE_IDX_INVALID;
    path.targetInfo.modeInfoIdx = DISPLAYCONFIG_PATH_MODE_IDX_INVALID;
  }
  return SetDisplayConfig(1, &path, source ? 1 : 0, source,
                          kApplyPaths | options);
}

// CCD can validate and apply a source mode even before a connected output
// has a GDI device on the desktop. Try each possible source for this target.
template <typename BeforeApply = void (*)()>
bool IsolateAtExactMode(const Layout& layout,
                        const DISPLAYCONFIG_PATH_TARGET_INFO& target,
                        VirtualDisplayMode size, const HANDLE* watched,
                        DWORD watched_count,
                        BeforeApply&& before_apply = NoopBeforeApply) {
  for (const auto& path : layout.paths) {
    if (!path.targetInfo.targetAvailable ||
        !SameTarget(path.targetInfo, target)) {
      continue;
    }
    if (watched && watched_count > 0 &&
        WaitForMultipleObjects(watched_count, watched, FALSE, 0) !=
            WAIT_TIMEOUT) {
      return false;
    }
    DISPLAYCONFIG_MODE_INFO mode{};
    mode.infoType = DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE;
    mode.id = path.sourceInfo.id;
    mode.adapterId = path.sourceInfo.adapterId;
    mode.sourceMode.width = size.width;
    mode.sourceMode.height = size.height;
    mode.sourceMode.pixelFormat = DISPLAYCONFIG_PIXELFORMAT_32BPP;
    if (ApplySinglePath(path, &mode, 0, before_apply) == ERROR_SUCCESS) {
      return true;
    }
  }
  return false;
}

}  // namespace crossdesk::privacy_ccd

#endif  // CROSSDESK_PRIVACY_CCD_ISOLATION_H_
