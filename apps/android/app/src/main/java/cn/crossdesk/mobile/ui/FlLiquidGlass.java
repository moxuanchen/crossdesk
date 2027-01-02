package cn.crossdesk.mobile.ui;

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

/**
 * [custom] Zero-dependency Liquid Glass surface & live backdrop refraction engine:
 * - API 31+: Live RenderNode backdrop blur (20dp) + vibrancy saturation boost (1.48x-1.56x)
 *   cached behind a dirty flag so animations over static pages never re-record the hierarchy.
 * - All APIs (26-36): Translucent multi-stop glass fill, convex top specular sheen,
 *   diagonal Fresnel bevel rim stroke, and optical inner glass lens for NavigationDock.
 */
public final class FlLiquidGlass {
    private FlLiquidGlass() {}

    public static boolean supportsLiveBackdrop() {
        return Build.VERSION.SDK_INT >= 31;
    }

    /**
     * Captures and blurs a live region of a sibling backdrop View (e.g., PageHost)
     * into a small hardware RenderNode on API 31+.
     */
    public static final class BackdropCapturer {
        private final Object impl;
        private final int blurPadPx;

        public BackdropCapturer(boolean dark, float density, float blurRadiusDp) {
            float blurRadiusPx = Math.max(4f, blurRadiusDp * density);
            this.blurPadPx = Math.round((blurRadiusDp * 0.85f) * density);
            this.impl = Build.VERSION.SDK_INT >= 31 ? new Api31Impl(blurRadiusPx, dark) : null;
        }

        public void invalidate() {
            if (Build.VERSION.SDK_INT >= 31 && impl != null) {
                ((Api31Impl) impl).invalidate();
            }
        }

        public boolean drawBackdrop(Canvas canvas, View target, View backdropSource, Path clipPath) {
            return drawBackdrop(canvas, target, backdropSource, clipPath, 0);
        }

        public boolean drawBackdrop(Canvas canvas, View target, View backdropSource, Path clipPath, int backgroundFillColor) {
            if (impl == null || backdropSource == null || !canvas.isHardwareAccelerated()) return false;
            if (target.getWidth() <= 0 || target.getHeight() <= 0) return false;
            if (backdropSource.getWidth() <= 0 || backdropSource.getHeight() <= 0) return false;
            return Build.VERSION.SDK_INT >= 31
                    && ((Api31Impl) impl).draw(canvas, target, backdropSource, clipPath, blurPadPx, backgroundFillColor);
        }

        @TargetApi(31)
        private static final class Api31Impl {
            private static final float CAPTURE_SCALE = 0.25f;
            private static boolean capturing;
            private final RenderNode node;
            private final int[] targetLoc = new int[2];
            private final int[] sourceLoc = new int[2];
            private boolean dirty = true;
            private boolean hasCapture;
            private int lastDx = Integer.MIN_VALUE;
            private int lastDy = Integer.MIN_VALUE;
            private int lastRw = -1;
            private int lastRh = -1;
            private int lastBg = 0;

            public Api31Impl(float blurRadiusPx, boolean dark) {
                node = new RenderNode("FlLiquidGlassBackdrop");
                ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(dark ? 1.48f : 1.56f);
                // Scale blur radius proportionally with the 0.25x downsampled capture (~16x cheaper GPU pass).
                float scaledBlur = Math.max(1f, blurRadiusPx * CAPTURE_SCALE);
                RenderEffect blur = RenderEffect.createBlurEffect(scaledBlur, scaledBlur, Shader.TileMode.CLAMP);
                RenderEffect vibrancy = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm));
                node.setRenderEffect(RenderEffect.createChainEffect(vibrancy, blur));
            }

            void invalidate() {
                dirty = true;
            }

            public boolean draw(Canvas canvas, View target, View source, Path clipPath, int pad, int backgroundFillColor) {
                if (capturing) return false;
                capturing = true;
                try {
                    target.getLocationInWindow(targetLoc);
                    source.getLocationInWindow(sourceLoc);
                    int dx = targetLoc[0] - sourceLoc[0];
                    int dy = targetLoc[1] - sourceLoc[1];
                    int fullW = target.getWidth() + pad * 2;
                    int fullH = target.getHeight() + pad * 2;
                    if (fullW <= 0 || fullH <= 0 || fullW > 4096 || fullH > 4096) return false;
                    int rw = Math.max(1, Math.round(fullW * CAPTURE_SCALE));
                    int rh = Math.max(1, Math.round(fullH * CAPTURE_SCALE));
                    boolean geometryChanged = dx != lastDx || dy != lastDy || rw != lastRw || rh != lastRh
                            || backgroundFillColor != lastBg;
                    if (dirty || !hasCapture || geometryChanged || !node.hasDisplayList()) {
                        node.setPosition(0, 0, rw, rh);
                        RecordingCanvas rc = node.beginRecording(rw, rh);
                        try {
                            rc.scale(CAPTURE_SCALE, CAPTURE_SCALE);
                            if (backgroundFillColor != 0) rc.drawColor(backgroundFillColor);
                            rc.translate(pad - dx, pad - dy);
                            source.draw(rc);
                        } finally {
                            node.endRecording();
                        }
                        dirty = false;
                        hasCapture = true;
                        lastDx = dx;
                        lastDy = dy;
                        lastRw = rw;
                        lastRh = rh;
                        lastBg = backgroundFillColor;
                    }
                    int save = canvas.save();
                    if (clipPath != null) {
                        canvas.clipPath(clipPath);
                    } else {
                        canvas.clipRect(0, 0, target.getWidth(), target.getHeight());
                    }
                    canvas.translate(-pad, -pad);
                    canvas.scale(1f / CAPTURE_SCALE, 1f / CAPTURE_SCALE);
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

    private static final float[] BODY_STOPS = {0f, 0.52f, 1f};
    private static final float[] SHEEN_STOPS = {0f, 0.45f, 1f};
    private static final float[] RIM_STOPS = {0f, 0.28f, 0.62f, 1f};
    private static final float[] LENS_FILL_STOPS = {0f, 0.55f, 1f};
    private static final int[] DARK_SHEEN_COLORS = {0x2CFFFFFF, 0x0AFFFFFF, 0x00FFFFFF};
    private static final int[] LIGHT_SHEEN_COLORS = {0x68FFFFFF, 0x1AFFFFFF, 0x00FFFFFF};
    private static final int[] DARK_RIM_COLORS = {0x7AFFFFFF, 0x26FFFFFF, 0x0EFFFFFF, 0x4EFFFFFF};
    private static final int[] LIGHT_RIM_COLORS = {0xFAFFFFFF, 0x78FFFFFF, 0x1C000000, 0xCEFFFFFF};
    private static final int[] DARK_BODY_LIVE = {0xB42E323D, 0x941E2129, 0xA8282C36};
    private static final int[] DARK_BODY_SOLID = {0xF22D313B, 0xEA22252E, 0xF02A2E38};
    private static final int[] LIGHT_BODY_LIVE = {0xC8FFFFFF, 0x92F2F5FC, 0xB8FFFFFF};
    private static final int[] LIGHT_BODY_SOLID = {0xF6FFFFFF, 0xEEF3F5FA, 0xF4FAFBFD};
    private static final int[] DARK_LENS_RIM = {0x66FFFFFF, 0x18FFFFFF, 0x3AFFFFFF};
    private static final int[] LIGHT_LENS_RIM = {0xF4FFFFFF, 0x44FFFFFF, 0xAAFFFFFF};
    private static final RectF SCRATCH_RIM = new RectF();
    private static final RectF SCRATCH_LENS_RIM = new RectF();
    private static final int[] SCRATCH_TINT_BODY = new int[3];
    private static final int[] SCRATCH_LENS_FILL = new int[3];

    /**
     * Paints the multi-layer optical Liquid Glass overlay:
     * 1) Translucent multi-stop glass body
     * 2) Convex top dome specular highlight band
     * 3) Diagonal Fresnel specular rim stroke
     * 4) Subtle crisp contrast outer hairline
     */
    public static void paintGlassSurface(Canvas canvas, RectF rect, Path shapePath, Path rimPath,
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
            SCRATCH_TINT_BODY[0] = Color.argb(topAlpha, r, g, b);
            SCRATCH_TINT_BODY[1] = Color.argb(midAlpha, r, g, b);
            SCRATCH_TINT_BODY[2] = Color.argb(botAlpha, r, g, b);
            bodyColors = SCRATCH_TINT_BODY;
        } else if (dark) {
            bodyColors = liveBackdrop ? DARK_BODY_LIVE : DARK_BODY_SOLID;
        } else {
            bodyColors = liveBackdrop ? LIGHT_BODY_LIVE : LIGHT_BODY_SOLID;
        }
        fillPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                bodyColors, BODY_STOPS, Shader.TileMode.CLAMP));
        canvas.drawPath(shapePath, fillPaint);

        // 2. Convex top dome specular highlight band
        int save = canvas.save();
        canvas.clipPath(shapePath);
        float sheenBottom = rect.top + Math.min(rect.height() * 0.52f, 36f * density);
        sheenPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, sheenBottom,
                dark ? DARK_SHEEN_COLORS : LIGHT_SHEEN_COLORS, SHEEN_STOPS, Shader.TileMode.CLAMP));
        canvas.drawRect(rect.left, rect.top, rect.right, sheenBottom, sheenPaint);
        canvas.restoreToCount(save);

        // 3. Diagonal Fresnel specular bevel rim
        float rimWidth = Math.max(1.5f, 1.25f * density);
        float inset = rimWidth * 0.5f;
        SCRATCH_RIM.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset);
        float rimRadius = Math.max(0f, radiusPx - inset);
        SuperellipseDrawable.buildSuperellipsePath(rimPath, SCRATCH_RIM, rimRadius, rimRadius, rimRadius, rimRadius);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(rimWidth);
        rimPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                dark ? DARK_RIM_COLORS : LIGHT_RIM_COLORS, RIM_STOPS, Shader.TileMode.CLAMP));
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
    public static void drawGlassLens(Canvas canvas, RectF rect, Path path, boolean dark,
                              float lift, float density, Paint fillPaint, Paint rimPaint) {
        if (rect.isEmpty()) return;
        float r = rect.height() * 0.5f;
        SuperellipseDrawable.buildSuperellipsePath(path, rect, r, r, r, r);

        if (dark) {
            SCRATCH_LENS_FILL[0] = (blendAlpha(0x3E, 0x56, lift) << 24) | 0xFFFFFF;
            SCRATCH_LENS_FILL[1] = (blendAlpha(0x1C, 0x2C, lift) << 24) | 0xFFFFFF;
            SCRATCH_LENS_FILL[2] = (blendAlpha(0x28, 0x3C, lift) << 24) | 0xFFFFFF;
        } else {
            SCRATCH_LENS_FILL[0] = (blendAlpha(0xC6, 0xE6, lift) << 24) | 0xFFFFFF;
            SCRATCH_LENS_FILL[1] = (blendAlpha(0x88, 0xAA, lift) << 24) | 0xE6ECF8;
            SCRATCH_LENS_FILL[2] = (blendAlpha(0xB4, 0xD2, lift) << 24) | 0xFFFFFF;
        }
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                SCRATCH_LENS_FILL, LENS_FILL_STOPS, Shader.TileMode.CLAMP));
        canvas.drawPath(path, fillPaint);

        float stroke = Math.max(1f, 0.9f * density);
        SCRATCH_LENS_RIM.set(rect.left + stroke * 0.5f, rect.top + stroke * 0.5f,
                rect.right - stroke * 0.5f, rect.bottom - stroke * 0.5f);
        float rr = Math.max(0f, SCRATCH_LENS_RIM.height() * 0.5f);
        SuperellipseDrawable.buildSuperellipsePath(path, SCRATCH_LENS_RIM, rr, rr, rr, rr);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(stroke);
        rimPaint.setShader(new LinearGradient(
                SCRATCH_LENS_RIM.left, SCRATCH_LENS_RIM.top, SCRATCH_LENS_RIM.right, SCRATCH_LENS_RIM.bottom,
                dark ? DARK_LENS_RIM : LIGHT_LENS_RIM, LENS_FILL_STOPS, Shader.TileMode.CLAMP));
        canvas.drawPath(path, rimPaint);
    }

    private static int blendAlpha(int a, int b, float t) {
        return Math.max(0, Math.min(255, Math.round(a + (b - a) * t)));
    }

    /**
     * Standalone optical Liquid Glass Drawable for dialogs, bottom sheets, and session overlays.
     */
    public static final class GlassDrawable extends Drawable {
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
        private float sheenBottom;
        private boolean shadersDirty = true;

        public GlassDrawable(boolean dark, float radiusPx, float density, int accentTint, boolean hasWindowBlur) {
            this.dark = dark;
            this.radiusPx = radiusPx;
            this.density = density;
            this.accentTint = accentTint;
            this.hasWindowBlur = hasWindowBlur;
            rimPaint.setStyle(Paint.Style.STROKE);
            edgePaint.setStyle(Paint.Style.STROKE);
            edgePaint.setShader(null);
        }

        public void setHasWindowBlur(boolean enabled) {
            if (this.hasWindowBlur != enabled) {
                this.hasWindowBlur = enabled;
                shadersDirty = true;
                invalidateSelf();
            }
        }

        private void rebuildCache() {
            if (work.isEmpty()) return;
            int[] bodyColors;
            if (accentTint != 0) {
                int r = Color.red(accentTint), g = Color.green(accentTint), b = Color.blue(accentTint);
                int topAlpha = hasWindowBlur ? (dark ? 0xB8 : 0xCC) : (dark ? 0xE6 : 0xEC);
                int midAlpha = hasWindowBlur ? (dark ? 0x9C : 0xB4) : (dark ? 0xD8 : 0xE0);
                int botAlpha = hasWindowBlur ? (dark ? 0xAE : 0xC4) : (dark ? 0xE0 : 0xE8);
                bodyColors = new int[]{
                        Color.argb(topAlpha, r, g, b),
                        Color.argb(midAlpha, r, g, b),
                        Color.argb(botAlpha, r, g, b)
                };
            } else if (dark) {
                bodyColors = hasWindowBlur ? DARK_BODY_LIVE : DARK_BODY_SOLID;
            } else {
                bodyColors = hasWindowBlur ? LIGHT_BODY_LIVE : LIGHT_BODY_SOLID;
            }
            fillPaint.setShader(new LinearGradient(
                    work.left, work.top, work.left, work.bottom,
                    bodyColors, BODY_STOPS, Shader.TileMode.CLAMP));
            sheenBottom = work.top + Math.min(work.height() * 0.52f, 36f * density);
            sheenPaint.setShader(new LinearGradient(
                    work.left, work.top, work.left, sheenBottom,
                    dark ? DARK_SHEEN_COLORS : LIGHT_SHEEN_COLORS, SHEEN_STOPS, Shader.TileMode.CLAMP));
            float rimWidth = Math.max(1.5f, 1.25f * density);
            float inset = rimWidth * 0.5f;
            SCRATCH_RIM.set(work.left + inset, work.top + inset, work.right - inset, work.bottom - inset);
            float rimRadius = Math.max(0f, radiusPx - inset);
            SuperellipseDrawable.buildSuperellipsePath(rimPath, SCRATCH_RIM, rimRadius, rimRadius, rimRadius, rimRadius);
            rimPaint.setStrokeWidth(rimWidth);
            rimPaint.setShader(new LinearGradient(
                    work.left, work.top, work.right, work.bottom,
                    dark ? DARK_RIM_COLORS : LIGHT_RIM_COLORS, RIM_STOPS, Shader.TileMode.CLAMP));
            edgePaint.setStrokeWidth(Math.max(1f, 0.5f * density));
            edgePaint.setColor(dark ? 0x1CFFFFFF : 0x18000000);
            shadersDirty = false;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            if (bounds.isEmpty()) {
                shapePath.reset();
                rimPath.reset();
                work.setEmpty();
                return;
            }
            work.set(bounds);
            SuperellipseDrawable.buildSuperellipsePath(shapePath, work, radiusPx, radiusPx, radiusPx, radiusPx);
            shadersDirty = true;
        }

        @Override
        public void draw(Canvas canvas) {
            if (shapePath.isEmpty()) return;
            if (shadersDirty) rebuildCache();
            canvas.drawPath(shapePath, fillPaint);
            int save = canvas.save();
            canvas.clipPath(shapePath);
            canvas.drawRect(work.left, work.top, work.right, sheenBottom, sheenPaint);
            canvas.restoreToCount(save);
            canvas.drawPath(rimPath, rimPaint);
            canvas.drawPath(rimPath, edgePaint);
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
