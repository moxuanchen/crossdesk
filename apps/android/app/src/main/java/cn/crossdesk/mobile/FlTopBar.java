package cn.crossdesk.mobile;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * [custom] Immersive frosted-glass top bar overlaid above scrollable page content:
 * - Transparent at scrollY == 0; fades in live RenderNode backdrop blur (API 31+) or frosted scrim,
 *   top specular sheen, and bottom hairline as content scrolls beneath it.
 * - Keeps the page title and top controls strictly above scrolled cards while allowing content
 *   to glide behind the header and status-bar region.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class FlTopBar extends FrameLayout {
    private final MobileUi ui;
    private final int barHeightPx;
    private final FlLiquidGlass.BackdropCapturer backdropCapturer;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hairlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private View backdropSource;
    private View scrollInnerContent;
    private View expandedHeading;
    private View compactHeading;
    private int contentTopGapPx;
    private int topInset;
    private int lastScrollY;
    private float scrollFraction;

    FlTopBar(MobileUi ui, View contentRow, int barHeightDp, int maxWidthDp) {
        super(ui.context);
        this.ui = ui;
        this.barHeightPx = ui.dp(barHeightDp);
        this.backdropCapturer = ui.liquidGlass ? new FlLiquidGlass.BackdropCapturer(ui.dark, ui.density, 18f) : null;

        setWillNotDraw(false);
        setClickable(true);
        setSoundEffectsEnabled(false);

        FrameLayout slot = new FrameLayout(ui.context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                if (maxWidthDp > 0 && MeasureSpec.getSize(widthSpec) > ui.dp(maxWidthDp)) {
                    widthSpec = MeasureSpec.makeMeasureSpec(ui.dp(maxWidthDp), MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        slot.addView(contentRow, new LayoutParams(-1, barHeightPx));
        addView(slot, new LayoutParams(-1, barHeightPx, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    }

    void attachScroll(View backdropSource, View scrollView, View scrollInnerContent, int topGapPx) {
        this.backdropSource = backdropSource;
        this.scrollInnerContent = scrollInnerContent;
        this.contentTopGapPx = topGapPx;
        applyContentTopPadding();
        scrollView.setOnScrollChangeListener((v, sx, sy, oldX, oldY) -> setScrollOffset(sy));
        setScrollOffset(scrollView.getScrollY());
    }

    void collapseHeading(View expanded, View compact) {
        expandedHeading = expanded;
        compactHeading = compact;
        expanded.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> setScrollOffset(lastScrollY));
        setScrollOffset(0);
    }

    void setTopInset(int inset) {
        int next = Math.max(0, inset);
        boolean changed = next != topInset;
        topInset = next;
        if (changed) {
            setPadding(0, topInset, 0, 0);
        }
        applyContentTopPadding();
        if (changed) {
            invalidate();
        }
    }

    void setScrollOffset(int scrollY) {
        int clamped = Math.max(0, scrollY);
        float ramp = Math.max(1f, 12f * ui.density);
        int start = expandedHeading == null ? 0 : Math.max(0, expandedHeading.getHeight() - barHeightPx);
        float next = Math.max(0f, Math.min(1f, (clamped - start) / ramp));
        if (compactHeading != null) {
            compactHeading.setAlpha(next);
            expandedHeading.setAlpha(1f - next);
            if (isClickable() != (next > 0f)) setClickable(next > 0f);
            int compactAccess = next >= 1f ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
            int expandedAccess = next >= 1f ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : IMPORTANT_FOR_ACCESSIBILITY_AUTO;
            if (compactHeading.getImportantForAccessibility() != compactAccess) {
                compactHeading.setImportantForAccessibility(compactAccess);
                expandedHeading.setImportantForAccessibility(expandedAccess);
            }
        }
        if (clamped != lastScrollY || Math.abs(next - scrollFraction) > 0.001f) {
            lastScrollY = clamped;
            scrollFraction = next;
            invalidate();
        }
    }

    private void applyContentTopPadding() {
        if (scrollInnerContent == null) return;
        int targetTop = topInset + (expandedHeading == null ? barHeightPx : 0) + contentTopGapPx;
        if (scrollInnerContent.getPaddingTop() != targetTop) {
            scrollInnerContent.setPadding(
                    scrollInnerContent.getPaddingLeft(),
                    targetTop,
                    scrollInnerContent.getPaddingRight(),
                    scrollInnerContent.getPaddingBottom());
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (scrollFraction > 0.001f && getWidth() > 0 && getHeight() > 0) {
            int w = getWidth();
            int h = getHeight();
            float f = scrollFraction;
            boolean live = ui.liquidGlass
                    && backdropCapturer != null
                    && backdropSource != null
                    && backdropCapturer.drawBackdrop(canvas, this, backdropSource, null, ui.background);

            int topColor;
            int botColor;
            if (ui.liquidGlass && live) {
                topColor = scaleAlpha(ui.dark ? 0xC216181D : 0xCCFAFBFD, f);
                botColor = scaleAlpha(ui.dark ? 0xA8121316 : 0xB2EFEFF2, f);
            } else if (ui.liquidGlass) {
                topColor = scaleAlpha(ui.dark ? 0xEE181A20 : 0xF2F7F8FB, f);
                botColor = scaleAlpha(ui.dark ? 0xE0121316 : 0xE4EFEFF2, f);
            } else {
                int flat = scaleAlpha(ui.dark ? 0xF5121316 : 0xF5EFEFF2, f);
                topColor = flat;
                botColor = flat;
            }
            fillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{topColor, botColor}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, w, h, fillPaint);

            if (ui.liquidGlass) {
                float sheenBottom = Math.min(h * 0.55f, topInset + 28f * ui.density);
                int sheenTop = scaleAlpha(ui.dark ? 0x14FFFFFF : 0x2CFFFFFF, f);
                sheenPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, sheenBottom,
                        new int[]{sheenTop, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                canvas.drawRect(0f, 0f, w, sheenBottom, sheenPaint);
            }

            float hairlinePx = Math.max(1f, 0.5f * ui.density);
            hairlinePaint.setColor(scaleAlpha(ui.dark ? 0x22FFFFFF : 0x16000000, f));
            canvas.drawRect(0f, h - hairlinePx, w, h, hairlinePaint);
        }
        super.dispatchDraw(canvas);
    }

    private static int scaleAlpha(int color, float factor) {
        int a = Math.max(0, Math.min(255, Math.round(Color.alpha(color) * factor)));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
