package cn.crossdesk.mobile.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * [custom] FlClash top bar with collapsing large title and crisp scroll-edge fade.
 * Per FlClash ios-measurements.md ("Top bar scroll edge"), avoids a full-width live blur
 * band on scroll — saving an entire page-tree redraw + GPU blur pass every frame.
 */
@android.annotation.SuppressLint("ViewConstructor")
public final class FlTopBar extends FrameLayout {
    private final MobileUi ui;
    private final int barHeightPx;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hairlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private View scrollInnerContent;
    private View expandedHeading;
    private View compactHeading;
    private int contentTopGapPx;
    private int topInset;
    private int lastScrollY;
    private float scrollFraction;

    public FlTopBar(MobileUi ui, View contentRow, int barHeightDp, int maxWidthDp) {
        super(ui.context);
        this.ui = ui;
        this.barHeightPx = ui.dp(barHeightDp);

        setWillNotDraw(false);
        setClickable(false);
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

    public void attachScroll(View backdropSource, View scrollView, View scrollInnerContent, int topGapPx) {
        this.scrollInnerContent = scrollInnerContent;
        this.contentTopGapPx = topGapPx;
        applyContentTopPadding();
        scrollView.setOnScrollChangeListener((v, sx, sy, oldX, oldY) -> setScrollOffset(sy));
        setScrollOffset(scrollView.getScrollY());
    }

    public void collapseHeading(View expanded, View compact) {
        expandedHeading = expanded;
        compactHeading = compact;
        expanded.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> setScrollOffset(lastScrollY));
        setScrollOffset(0);
    }

    public void setTopInset(int inset) {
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

    public void setScrollOffset(int scrollY) {
        int clamped = Math.max(0, scrollY);
        float ramp = Math.max(1f, 12f * ui.density);
        int start = expandedHeading == null ? 0 : Math.max(0, expandedHeading.getHeight() - barHeightPx);
        float next = Math.max(0f, Math.min(1f, (clamped - start) / ramp));
        if (compactHeading != null) {
            compactHeading.setAlpha(next);
            expandedHeading.setAlpha(1f - next);
            int compactAccess = next >= 1f ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
            int expandedAccess = next >= 1f ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : IMPORTANT_FOR_ACCESSIBILITY_AUTO;
            if (compactHeading.getImportantForAccessibility() != compactAccess) {
                compactHeading.setImportantForAccessibility(compactAccess);
                expandedHeading.setImportantForAccessibility(expandedAccess);
            }
        }
        boolean shouldClick = compactHeading != null && next > 0.05f;
        if (isClickable() != shouldClick) setClickable(shouldClick);
        if (clamped != lastScrollY || Math.abs(next - scrollFraction) > 0.001f) {
            boolean visualChanged = Math.abs(next - scrollFraction) > 0.004f;
            lastScrollY = clamped;
            scrollFraction = next;
            if (visualChanged) invalidate();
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
        if (scrollFraction > 0.004f && getWidth() > 0 && getHeight() > 0) {
            int w = getWidth();
            int h = getHeight();
            float f = scrollFraction;
            int base = ui.dark ? 0xEB121316 : 0xEBEFEFF2;
            fillPaint.setColor(scaleAlpha(base, f));
            canvas.drawRect(0f, 0f, w, h, fillPaint);

            float hairlinePx = Math.max(1f, 0.5f * ui.density);
            hairlinePaint.setColor(scaleAlpha(ui.dividerColor, f));
            canvas.drawRect(0f, h - hairlinePx, w, h, hairlinePaint);
        }
        super.dispatchDraw(canvas);
    }

    private static int scaleAlpha(int color, float factor) {
        int a = Math.max(0, Math.min(255, Math.round(Color.alpha(color) * factor)));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
