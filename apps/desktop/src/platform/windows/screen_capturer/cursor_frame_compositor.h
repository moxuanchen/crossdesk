/*
 * @Author: DI JUNKUN
 * @Date: 2026-09-18
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _CURSOR_FRAME_COMPOSITOR_H_
#define _CURSOR_FRAME_COMPOSITOR_H_

#include <windows.h>

#include <algorithm>
#include <cstdint>
#include <cstring>

#include "capture_dib.h"
#include "cursor_draw.h"
#include "libyuv.h"

namespace crossdesk {

// Keep the source texture free of cursors. Each draw starts from the original
// pixels, including when a static desktop is replayed after a cursor toggle.
class CursorFrameCompositor {
 public:
  const uint8_t* Draw(const uint8_t* source, int stride, int width, int height,
                      const CURSORINFO& cursor, int left, int top) {
    if (!source || width <= 0 || height <= 0 || !surface_.EnsureSize(width, height))
      return nullptr;
    const size_t row_bytes = static_cast<size_t>(width) * 4;
    for (int y = 0; y < height; ++y) {
      std::memcpy(surface_.bits() + y * row_bytes,
                  source + static_cast<size_t>(y) * stride, row_bytes);
    }
    const bool drawn =
        DrawCursorInCapture(surface_.dc(), cursor, left, top, width, height);
    GdiFlush();
    return drawn ? surface_.bits() : nullptr;
  }

  // Copies and converts only the clipped cursor bounding rect into an existing
  // NV12 buffer instead of copying the full 1080p/4K BGRA framebuffer.
  bool DrawIntoNv12(const uint8_t* source, int stride, int width, int height,
                    const CURSORINFO& cursor, int left, int top,
                    uint8_t* nv12_y, uint8_t* nv12_uv) {
    if (!source || !nv12_y || !nv12_uv || width <= 0 || height <= 0) return false;
    POINT origin{};
    SIZE extent{};
    if (!CursorIntersectsCapture(cursor, left, top, width, height, &origin,
                                 &extent)) {
      return false;
    }
    const int x0 = (std::max)(0, static_cast<int>(origin.x)) & ~1;
    const int y0 = (std::max)(0, static_cast<int>(origin.y)) & ~1;
    const int x1 = (std::min)(width, static_cast<int>(origin.x) + static_cast<int>(extent.cx) + 1) & ~1;
    const int y1 = (std::min)(height, static_cast<int>(origin.y) + static_cast<int>(extent.cy) + 1) & ~1;
    const int patch_w = x1 - x0;
    const int patch_h = y1 - y0;
    if (patch_w <= 0 || patch_h <= 0 || !patch_.EnsureSize(patch_w, patch_h))
      return false;
    const size_t patch_row_bytes = static_cast<size_t>(patch_w) * 4;
    for (int y = 0; y < patch_h; ++y) {
      std::memcpy(patch_.bits() + static_cast<size_t>(y) * patch_row_bytes,
                  source + static_cast<size_t>(y0 + y) * stride + static_cast<size_t>(x0) * 4,
                  patch_row_bytes);
    }
    const bool drawn = DrawIconEx(patch_.dc(), origin.x - x0, origin.y - y0,
                                  cursor.hCursor, 0, 0, 0, nullptr,
                                  DI_NORMAL) != FALSE;
    GdiFlush();
    if (!drawn) return false;
    return libyuv::ARGBToNV12(
               patch_.bits(), static_cast<int>(patch_row_bytes),
               nv12_y + static_cast<size_t>(y0) * width + x0, width,
               nv12_uv + static_cast<size_t>(y0 / 2) * width + x0, width,
               patch_w, patch_h) == 0;
  }

 private:
  CaptureDib surface_;
  CaptureDib patch_;
};

}  // namespace crossdesk

#endif
