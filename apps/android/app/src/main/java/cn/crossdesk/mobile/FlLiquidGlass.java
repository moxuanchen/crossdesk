package cn.crossdesk.mobile;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * [custom] Zero-dependency Liquid Glass surface & live backdrop refraction engine:
 * - API 31+: Live RenderNode backdrop blur (20dp) + vibrancy saturation boost (1.45x-1.55x)
 *   for in-window floating surfaces, and native FLAG_BLUR_BEHIND for modal dialog/sheet windows.
 * - All APIs (26-36): Translucent multi-stop glass fill, convex top specular sheen,
 *   diagonal Fresnel bevel rim stroke, and optical inner glass lens for NavigationDock.
 */
final class FlLiquidGlass {
    private FlLiquidGlass() {}

    static boolean supportsLiveBackdrop() {
        return Build.VERSION.SDK_INT >= 31;
    }

    static boolean applyWindowBlur(Window window, MobileUi ui) {
        if (window == null || ui == null || !ui.liquidGlass || Build.VERSION.SDK_INT < 31) return false;
        return WindowBlurApi31.apply(window, ui);
    }

    @TargetApi(31)
    private static final class WindowBlurApi31 {
        static boolean apply(Window window, MobileUi ui) {
            WindowManager wm = ui.context.getSystemService(WindowManager.class);
            if (wm == null || !wm.isCrossWindowBlurEnabled()) return false;
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams attrs = window.getAttributes();
            if (attrs != null) {
                attrs.setBlurBehindRadius(ui.dp(18));
                window.setAttributes(attrs);
                return true;
            }
            return false;
        }
    }

    /**
     * Captures and blurs a live region of a sibling backdrop View (e.g., PageHost)
     * into a small hardware RenderNode on API 31+.
     */
    static final class BackdropCapturer {
        private final Object impl;
        private final int blurPadPx;
        private final float blurRadiusPx;
        private final boolean dark;
        private boolean lastBackdropDrawn;

        BackdropCapturer(boolean dark, float density, float blurRadiusDp) {
            this.dark = dark;
            this.blurRadiusPx = Math.max(4f, blurRadiusDp * density);
            this.blurPadPx = Math.round((blurRadiusDp * 0.85f) * density);
            this.impl = Build.VERSION.SDK_INT >= 31 ? new Api31Impl(blurRadiusPx, dark) : null;
        }

        boolean drawBackdrop(Canvas canvas, View target, View backdropSource, Path clipPath) {
            return drawBackdrop(canvas, target, backdropSource, clipPath, 0);
        }

        boolean drawBackdrop(Canvas canvas, View target, View backdropSource, Path clipPath, int backgroundFillColor) {
            lastBackdropDrawn = false;
            if (impl == null || backdropSource == null || !canvas.isHardwareAccelerated()) return false;
            if (target.getWidth() <= 0 || target.getHeight() <= 0) return false;
            if (backdropSource.getWidth() <= 0 || backdropSource.getHeight() <= 0) return false;
            if (Build.VERSION.SDK_INT >= 31) {
                lastBackdropDrawn = ((Api31Impl) impl).draw(canvas, target, backdropSource, clipPath, blurPadPx, backgroundFillColor);
            }
            return lastBackdropDrawn;
        }

        boolean drewLiveBackdrop() {
            return lastBackdropDrawn;
        }

        @TargetApi(31)
        private static final class Api31Impl {
            private static boolean capturing;
            private final RenderNode node;
            private final int[] targetLoc = new int[2];
            private final int[] sourceLoc = new int[2];

            Api31Impl(float blurRadiusPx, boolean dark) {
                node = new RenderNode("FlLiquidGlassBackdrop");
                ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(dark ? 1.48f : 1.56f);
                RenderEffect blur = RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP);
                RenderEffect vibrancy = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm));
                node.setRenderEffect(RenderEffect.createChainEffect(vibrancy, blur));
            }

            boolean draw(Canvas canvas, View target, View source, Path clipPath, int pad, int backgroundFillColor) {
                if (capturing) return false;
                capturing = true;
                try {
                    target.getLocationInWindow(targetLoc);
                    source.getLocationInWindow(sourceLoc);
                    int dx = targetLoc[0] - sourceLoc[0];
                    int dy = targetLoc[1] - sourceLoc[1];
                    int rw = target.getWidth() + pad * 2;
                    int rh = target.getHeight() + pad * 2;
                    if (rw <= 0 || rh <= 0 || rw > 4096 || rh > 4096) return false;
                    node.setPosition(0, 0, rw, rh);
                    RecordingCanvas rc = node.beginRecording(rw, rh);
                    try {
                        if (backgroundFillColor != 0) rc.drawColor(backgroundFillColor);
                        rc.translate(pad - dx, pad - dy);
                        source.draw(rc);
                    } finally {
                        node.endRecording();
                    }
                    int save = canvas.save();
                    if (clipPath != null) {
                        canvas.clipPath(clipPath);
                    } else {
                        canvas.clipRect(0, 0, target.getWidth(), target.getHeight());
                    }
                    canvas.translate(-pad, -pad);
                    canvas.drawRenderNode(node);
                    canvas.restoreToCount(save);
                    return true;
                } catch (RuntimeException ignored) {
                    return false;
                } finally {
                    capturing = false;
                }
            }
        }
    }

    /**
     * Paints the multi-layer optical Liquid Glass overlay:
     * 1) Translucent multi-stop glass body
     * 2) Convex top dome specular highlight band
     * 3) Diagonal Fresnel specular rim stroke
     * 4) Subtle crisp contrast outer hairline
     */
    static void paintGlassSurface(Canvas canvas, RectF rect, Path shapePath, Path rimPath,
                                  float radiusPx, boolean dark, boolean liveBackdrop,
                                  float density, int accentTintColor,
                                  Paint fillPaint, Paint sheenPaint, Paint rimPaint, Paint edgePaint) {
        if (rect.isEmpty() || shapePath.isEmpty()) return;

        // 1. Translucent tinted glass body
        int[] bodyColors;
        if (accentTintColor != 0) {
            int r = Color.red(accentTintColor), g = Color.green(accentTintColor), b = Color.blue(accentTintColor);
            int topAlpha = liveBackdrop ? (dark ? 0xB8 : 0xCC) : (dark ? 0xE6 : 0xEC);
            int midAlpha = liveBackdrop ? (dark ? 0x9C : 0xB4) : (dark ? 0xD8 : 0xE0);
            int botAlpha = liveBackdrop ? (dark ? 0xAE : 0xC4) : (dark ? 0xE0 : 0xE8);
            bodyColors = new int[]{
                    Color.argb(topAlpha, r, g, b),
                    Color.argb(midAlpha, r, g, b),
                    Color.argb(botAlpha, r, g, b)
            };
        } else if (dark) {
            bodyColors = liveBackdrop
                    ? new int[]{0xB42E323D, 0x941E2129, 0xA8282C36}
                    : new int[]{0xF22D313B, 0xEA22252E, 0xF02A2E38};
        } else {
            bodyColors = liveBackdrop
                    ? new int[]{0xC8FFFFFF, 0x92F2F5FC, 0xB8FFFFFF}
                    : new int[]{0xF6FFFFFF, 0xEEF3F5FA, 0xF4FAFBFD};
        }
        fillPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                bodyColors, new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(shapePath, fillPaint);

        // 2. Convex top dome specular highlight band
        int save = canvas.save();
        canvas.clipPath(shapePath);
        float sheenBottom = rect.top + Math.min(rect.height() * 0.52f, 36f * density);
        int[] sheenColors = dark
                ? new int[]{0x2CFFFFFF, 0x0AFFFFFF, 0x00FFFFFF}
                : new int[]{0x68FFFFFF, 0x1AFFFFFF, 0x00FFFFFF};
        sheenPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, sheenBottom,
                sheenColors, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(rect.left, rect.top, rect.right, sheenBottom, sheenPaint);
        canvas.restoreToCount(save);

        // 3. Diagonal Fresnel specular bevel rim
        float rimWidth = Math.max(1.5f, 1.25f * density);
        float inset = rimWidth * 0.5f;
        RectF rimRect = new RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset);
        float rimRadius = Math.max(0f, radiusPx - inset);
        SuperellipseDrawable.buildSuperellipsePath(rimPath, rimRect, rimRadius, rimRadius, rimRadius, rimRadius);
        int[] rimColors = dark
                ? new int[]{0x7AFFFFFF, 0x26FFFFFF, 0x0EFFFFFF, 0x4EFFFFFF}
                : new int[]{0xFAFFFFFF, 0x78FFFFFF, 0x1C000000, 0xCEFFFFFF};
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(rimWidth);
        rimPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                rimColors, new float[]{0f, 0.28f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(rimPath, rimPaint);

        // 4. Outer contrast hairline
        float edgeWidth = Math.max(1f, 0.5f * density);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(edgeWidth);
        edgePaint.setShader(null);
        edgePaint.setColor(dark ? 0x1CFFFFFF : 0x18000000);
        canvas.drawPath(rimPath, edgePaint);
    }

    /**
     * Paints the inner gliding Liquid Lens capsule inside FlNavigationDock.
     */
    static void drawGlassLens(Canvas canvas, RectF rect, Path path, boolean dark,
                              float lift, float density, Paint fillPaint, Paint rimPaint) {
        if (rect.isEmpty()) return;
        float r = rect.height() * 0.5f;
        SuperellipseDrawable.buildSuperellipsePath(path, rect, r, r, r, r);

        int[] fillColors = dark
                ? new int[]{
                        blendAlpha(0x3E, 0x56, lift) << 24 | 0xFFFFFF,
                        blendAlpha(0x1C, 0x2C, lift) << 24 | 0xFFFFFF,
                        blendAlpha(0x28, 0x3C, lift) << 24 | 0xFFFFFF
                }
                : new int[]{
                        blendAlpha(0xC6, 0xE6, lift) << 24 | 0xFFFFFF,
                        blendAlpha(0x88, 0xAA, lift) << 24 | 0xE6ECF8,
                        blendAlpha(0xB4, 0xD2, lift) << 24 | 0xFFFFFF
                };
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                fillColors, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fillPaint);

        float stroke = Math.max(1f, 0.9f * density);
        RectF rim = new RectF(rect.left + stroke * 0.5f, rect.top + stroke * 0.5f,
                rect.right - stroke * 0.5f, rect.bottom - stroke * 0.5f);
        float rr = Math.max(0f, rim.height() * 0.5f);
        SuperellipseDrawable.buildSuperellipsePath(path, rim, rr, rr, rr, rr);
        int[] rimColors = dark
                ? new int[]{0x66FFFFFF, 0x18FFFFFF, 0x3AFFFFFF}
                : new int[]{0xF4FFFFFF, 0x44FFFFFF, 0xAAFFFFFF};
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(stroke);
        rimPaint.setShader(new LinearGradient(
                rim.left, rim.top, rim.right, rim.bottom,
                rimColors, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, rimPaint);
    }

    private static int blendAlpha(int a, int b, float t) {
        return Math.max(0, Math.min(255, Math.round(a + (b - a) * t)));
    }

    /**
     * Standalone optical Liquid Glass Drawable for dialogs, bottom sheets, and session overlays.
     */
    static final class GlassDrawable extends Drawable {
        private final boolean dark;
        private final float radiusPx;
        private final float density;
        private final int accentTint;
        private boolean hasWindowBlur;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shapePath = new Path();
        private final Path rimPath = new Path();
        private final RectF work = new RectF();

        GlassDrawable(boolean dark, float radiusPx, float density, int accentTint, boolean hasWindowBlur) {
            this.dark = dark;
            this.radiusPx = radiusPx;
            this.density = density;
            this.accentTint = accentTint;
            this.hasWindowBlur = hasWindowBlur;
        }

        void setHasWindowBlur(boolean enabled) {
            if (this.hasWindowBlur != enabled) {
                this.hasWindowBlur = enabled;
                invalidateSelf();
            }
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            if (bounds.isEmpty()) {
                shapePath.reset();
                return;
            }
            work.set(bounds);
            SuperellipseDrawable.buildSuperellipsePath(shapePath, work, radiusPx, radiusPx, radiusPx, radiusPx);
        }

        @Override
        public void draw(Canvas canvas) {
            if (shapePath.isEmpty()) return;
            paintGlassSurface(canvas, work, shapePath, rimPath, radiusPx, dark, hasWindowBlur,
                    density, accentTint, fillPaint, sheenPaint, rimPaint, edgePaint);
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            sheenPaint.setAlpha(alpha);
            rimPaint.setAlpha(alpha);
            edgePaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            fillPaint.setColorFilter(filter);
            invalidateSelf();
        }

        @SuppressWarnings("deprecation")
        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (Build.VERSION.SDK_INT >= 33 && !shapePath.isEmpty()) {
                outline.setPath(shapePath);
                return;
            }
            if (Build.VERSION.SDK_INT >= 30 && !shapePath.isEmpty()) {
                try {
                    outline.setPath(shapePath);
                    return;
                } catch (IllegalArgumentException ignored) {
                    // Fall back below.
                }
            }
            outline.setRoundRect(b, Math.min(radiusPx, Math.min(b.width(), b.height()) * 0.5f));
        }
    }
}
