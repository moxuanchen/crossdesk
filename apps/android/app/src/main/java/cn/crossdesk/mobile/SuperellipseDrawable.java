package cn.crossdesk.mobile;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * G2-continuous superellipse (squircle) Drawable and cached elevation shadow matching FlClash's
 * AppShape / RoundedSuperellipseBorder geometry, with zero external dependencies.
 */
final class SuperellipseDrawable extends Drawable {
    private static final float SMOOTH_FACTOR = 1.28f;
    private static final float HANDLE_RATIO = 0.55228475f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF work = new RectF();
    private float tl, tr, br, bl;
    private float strokeWidth;

    SuperellipseDrawable(int fillColor, float radiusPx) {
        this(fillColor, radiusPx, radiusPx, radiusPx, radiusPx);
    }

    SuperellipseDrawable(int fillColor, float tl, float tr, float br, float bl) {
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(fillColor);
        strokePaint.setStyle(Paint.Style.STROKE);
        this.tl = tl;
        this.tr = tr;
        this.br = br;
        this.bl = bl;
    }

    void setFillColor(int color) {
        if (fillPaint.getColor() != color) {
            fillPaint.setColor(color);
            invalidateSelf();
        }
    }

    void setStroke(float widthPx, int color) {
        strokeWidth = Math.max(0f, widthPx);
        strokePaint.setStrokeWidth(strokeWidth);
        strokePaint.setColor(color);
        rebuildPath();
        invalidateSelf();
    }

    void setRadii(float tl, float tr, float br, float bl) {
        this.tl = tl;
        this.tr = tr;
        this.br = br;
        this.bl = bl;
        rebuildPath();
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuildPath();
    }

    private void rebuildPath() {
        Rect b = getBounds();
        if (b.isEmpty()) {
            path.reset();
            return;
        }
        float inset = strokeWidth * 0.5f;
        work.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        buildSuperellipsePath(path, work, tl, tr, br, bl);
    }

    @Override
    public void draw(Canvas canvas) {
        if (path.isEmpty()) return;
        if (Color.alpha(fillPaint.getColor()) > 0) {
            canvas.drawPath(path, fillPaint);
        }
        if (strokeWidth > 0f && Color.alpha(strokePaint.getColor()) > 0) {
            canvas.drawPath(path, strokePaint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        strokePaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        fillPaint.setColorFilter(filter);
        strokePaint.setColorFilter(filter);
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
        if (Build.VERSION.SDK_INT >= 33 && !path.isEmpty()) {
            outline.setPath(path);
            return;
        }
        if (Build.VERSION.SDK_INT >= 30 && !path.isEmpty()) {
            try {
                outline.setPath(path);
                return;
            } catch (IllegalArgumentException ignored) {
                // Fall back to round rect on API 30-32 if Skia marks cubic path non-convex.
            }
        }
        float avg = (tl + tr + br + bl) * 0.25f;
        float maxR = Math.min(b.width(), b.height()) * 0.5f;
        outline.setRoundRect(b, Math.min(avg, maxR));
    }

    static void buildSuperellipsePath(Path out, RectF rect, float tl, float tr, float br, float bl) {
        out.reset();
        float w = rect.width();
        float h = rect.height();
        if (w <= 0f || h <= 0f) return;

        float halfMin = Math.min(w, h) * 0.5f;
        float rTL = Math.max(0f, Math.min(tl, halfMin));
        float rTR = Math.max(0f, Math.min(tr, halfMin));
        float rBR = Math.max(0f, Math.min(br, halfMin));
        float rBL = Math.max(0f, Math.min(bl, halfMin));

        // Clamp smooth extension so neighboring corners never cross.
        float eTLx = Math.min(rTL * SMOOTH_FACTOR, w * 0.5f);
        float eTLy = Math.min(rTL * SMOOTH_FACTOR, h * 0.5f);
        float eTRx = Math.min(rTR * SMOOTH_FACTOR, w * 0.5f);
        float eTRy = Math.min(rTR * SMOOTH_FACTOR, h * 0.5f);
        float eBRx = Math.min(rBR * SMOOTH_FACTOR, w * 0.5f);
        float eBRy = Math.min(rBR * SMOOTH_FACTOR, h * 0.5f);
        float eBLx = Math.min(rBL * SMOOTH_FACTOR, w * 0.5f);
        float eBLy = Math.min(rBL * SMOOTH_FACTOR, h * 0.5f);

        float l = rect.left, t = rect.top, r = rect.right, b = rect.bottom;

        out.moveTo(l + eTLx, t);
        out.lineTo(r - eTRx, t);
        if (rTR > 0f) {
            float cx = r - eTRx + eTRx * (1f - HANDLE_RATIO * 0.55f);
            float cy = t + eTRy * (HANDLE_RATIO * 0.55f);
            out.cubicTo(cx, t, r, cy, r, t + eTRy);
        }

        out.lineTo(r, b - eBRy);
        if (rBR > 0f) {
            float cx = r - eBRx * (HANDLE_RATIO * 0.55f);
            float cy = b - eBRy + eBRy * (1f - HANDLE_RATIO * 0.55f);
            out.cubicTo(r, cy, cx, b, r - eBRx, b);
        }

        out.lineTo(l + eBLx, b);
        if (rBL > 0f) {
            float cx = l + eBLx * (HANDLE_RATIO * 0.55f);
            float cy = b - eBLy + eBLy * (1f - HANDLE_RATIO * 0.55f);
            out.cubicTo(cx, b, l, cy, l, b - eBLy);
        }

        out.lineTo(l, t + eTLy);
        if (rTL > 0f) {
            float cx = l + eTLx * (HANDLE_RATIO * 0.55f);
            float cy = t + eTLy * (HANDLE_RATIO * 0.55f);
            out.cubicTo(l, cy, cx, t, l + eTLx, t);
        }
        out.close();
    }

    static void clipView(View view, float radiusPx) {
        clipView(view, radiusPx, radiusPx, radiusPx, radiusPx);
    }

    static void clipView(View view, float tl, float tr, float br, float bl) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            private final Path clipPath = new Path();
            private final RectF rect = new RectF();

            @Override
            public void getOutline(View v, Outline outline) {
                int w = v.getWidth(), h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                if (Build.VERSION.SDK_INT >= 33) {
                    rect.set(0f, 0f, w, h);
                    buildSuperellipsePath(clipPath, rect, tl, tr, br, bl);
                    outline.setPath(clipPath);
                } else if (Build.VERSION.SDK_INT >= 30) {
                    rect.set(0f, 0f, w, h);
                    buildSuperellipsePath(clipPath, rect, tl, tr, br, bl);
                    try {
                        outline.setPath(clipPath);
                    } catch (IllegalArgumentException ignored) {
                        float avg = (tl + tr + br + bl) * 0.25f;
                        outline.setRoundRect(0, 0, w, h, Math.min(avg, Math.min(w, h) * 0.5f));
                    }
                } else {
                    float avg = (tl + tr + br + bl) * 0.25f;
                    outline.setRoundRect(0, 0, w, h, Math.min(avg, Math.min(w, h) * 0.5f));
                }
            }
        });
        view.setClipToOutline(true);
    }

    /**
     * Multi-layer superellipse shadow matching FlClash DashboardShadows.e1 / e2.
     * Rendered once per bounds change to avoid per-frame Gaussian blur raster cost.
     */
    static final class Shadow extends Drawable {
        enum Level { E1, E2 }

        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final float radiusPx;
        private final Level level;
        private final boolean dark;
        private final float density;
        private final int pad;
        private Bitmap bitmap;

        Shadow(float radiusPx, Level level, boolean dark, float density) {
            this.radiusPx = radiusPx;
            this.level = level;
            this.dark = dark;
            this.density = density;
            this.pad = (int) Math.ceil((level == Level.E2 ? 32f : 18f) * density);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            bitmap = null;
            if (bounds.isEmpty() || bounds.width() > 4096 || bounds.height() > 4096) return;
            int bw = bounds.width() + pad * 2;
            int bh = bounds.height() + pad * 2;
            if (bw <= 0 || bh <= 0) return;
            bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bitmap.setDensity(Bitmap.DENSITY_NONE);
            Canvas c = new Canvas(bitmap);
            Path p = new Path();
            RectF rect = new RectF(pad, pad, pad + bounds.width(), pad + bounds.height());
            buildSuperellipsePath(p, rect, radiusPx, radiusPx, radiusPx, radiusPx);

            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0xFF000000);
            if (level == Level.E1) {
                if (dark) {
                    drawLayer(c, p, paint, 1f * density, 2f * density, 0x52000000);
                    drawLayer(c, p, paint, 8f * density, 16f * density, 0x66000000);
                } else {
                    drawLayer(c, p, paint, 1f * density, 2f * density, 0x0C000000);
                    drawLayer(c, p, paint, 6f * density, 16f * density, 0x16000000);
                }
            } else {
                if (dark) {
                    drawLayer(c, p, paint, 2f * density, 4f * density, 0x66000000);
                    drawLayer(c, p, paint, 12f * density, 24f * density, 0x8C000000);
                } else {
                    drawLayer(c, p, paint, 2f * density, 4f * density, 0x12000000);
                    drawLayer(c, p, paint, 10f * density, 24f * density, 0x22000000);
                }
            }
            // [custom] Punch out the interior fill so translucent glass surfaces above never
            // show an opaque black/white core bleeding through or blocking window blur.
            Paint cutout = new Paint(Paint.ANTI_ALIAS_FLAG);
            cutout.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            cutout.setColor(0xFF000000);
            c.drawPath(p, cutout);
        }

        private void drawLayer(Canvas c, Path p, Paint paint, float dy, float blur, int color) {
            paint.setShadowLayer(Math.max(1f, blur), 0f, dy, color);
            c.drawPath(p, paint);
        }

        @Override
        public void draw(Canvas canvas) {
            if (bitmap != null) {
                canvas.drawBitmap(bitmap, getBounds().left - pad, getBounds().top - pad, bitmapPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            bitmapPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            bitmapPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @SuppressWarnings("deprecation")
        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
