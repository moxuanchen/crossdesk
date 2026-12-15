package cn.crossdesk.mobile;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/**
 * FlClash Floating Pill NavigationDock:
 * 62dp full-pill floating surface with e2 shadow, neutral lens indicator (floatingOf.next)
 * that glides smoothly with spring overshoot, and primary active glyph/label tint.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class FlNavigationDock extends FrameLayout {
    private static final PathInterpolator LENS_SPRING = new PathInterpolator(0.22f, 1.14f, 0.36f, 1f);
    private static final PathInterpolator LIFT_CURVE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final MobileUi ui;
    private final LinearLayout pill;
    private final Paint lensPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path lensPath = new Path();
    private final RectF lensRect = new RectF();
    private final RectF targetRect = new RectF();
    private final MobileUi.Icon[] icons;
    private final TextView[] labels;
    private final View[] badges;
    private final IntConsumer onSelect;
    private int selected;
    private float lift;
    private ValueAnimator lensAnim;
    private ValueAnimator liftAnim;

    FlNavigationDock(MobileUi ui, String[] iconNames, String[] titles, int initial, IntConsumer onSelect) {
        super(ui.context);
        this.ui = ui;
        this.selected = Math.max(0, Math.min(titles.length - 1, initial));
        this.onSelect = onSelect;
        this.icons = new MobileUi.Icon[titles.length];
        this.labels = new TextView[titles.length];
        this.badges = new View[titles.length];

        setClipChildren(false);
        setClipToPadding(false);

        int heightPx = ui.dp(62);
        int pillRadius = heightPx / 2;
        lensPaint.setColor(ui.dockPlatter);

        FrameLayout shadowWrap = new FrameLayout(ui.context);
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                pillRadius, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        pill = new LinearLayout(ui.context) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                RectF bounds = slotBounds(selected);
                if (!targetRect.equals(bounds)) {
                    cancelLensAnim();
                    targetRect.set(bounds);
                    lensRect.set(bounds);
                    invalidate();
                }
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (!lensRect.isEmpty()) {
                    float grow = ui.dp(2) * lift;
                    RectF drawn = new RectF(
                            lensRect.left - grow,
                            lensRect.top - grow * 0.5f,
                            lensRect.right + grow,
                            lensRect.bottom + grow * 0.5f);
                    SuperellipseDrawable.buildSuperellipsePath(
                            lensPath, drawn, drawn.height() * 0.5f, drawn.height() * 0.5f,
                            drawn.height() * 0.5f, drawn.height() * 0.5f);
                    canvas.drawPath(lensPath, lensPaint);
                }
                super.dispatchDraw(canvas);
            }
        };
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        int inset = ui.dp(4);
        pill.setPadding(inset, inset, inset, inset);
        pill.setBackground(new SuperellipseDrawable(ui.floating, pillRadius));
        SuperellipseDrawable.clipView(pill, pillRadius);

        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            FrameLayout slot = new FrameLayout(ui.context);
            slot.setClickable(true);
            slot.setFocusable(true);
            slot.setContentDescription(titles[i]);

            LinearLayout content = ui.column();
            content.setGravity(Gravity.CENTER);
            FrameLayout iconBox = new FrameLayout(ui.context);
            MobileUi.Icon glyph = ui.icon(iconNames[i], i == selected ? ui.blue : ui.secondary);
            glyph.setFilled(i == selected);
            icons[i] = glyph;
            iconBox.addView(glyph, new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));

            View dot = new View(ui.context);
            dot.setBackground(new SuperellipseDrawable(ui.blue, ui.dp(4)));
            dot.setVisibility(GONE);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(ui.dp(7), ui.dp(7), Gravity.TOP | Gravity.END);
            iconBox.addView(dot, dotLp);
            badges[i] = dot;
            content.addView(iconBox, new LinearLayout.LayoutParams(ui.dp(32), ui.dp(26)));

            TextView label = new TextView(ui.context);
            label.setText(titles[i]);
            label.setTextSize(10.5f);
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setTextColor(i == selected ? ui.blue : ui.secondary);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
            lblLp.topMargin = ui.dp(2);
            content.addView(label, lblLp);
            labels[i] = label;

            slot.addView(content, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            slot.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    animateLift(1f);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    animateLift(0f);
                }
                return false;
            });
            slot.setOnClickListener(v -> {
                if (selected == index) return;
                setSelectedIndex(index, true);
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                onSelect.accept(index);
            });
            pill.addView(slot, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        shadowWrap.addView(pill, new FrameLayout.LayoutParams(-1, heightPx));
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(-1, heightPx, Gravity.CENTER_HORIZONTAL);
        addView(shadowWrap, wrapLp);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxW = ui.dp(320);
        int avail = MeasureSpec.getSize(widthMeasureSpec);
        if (avail > maxW) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    void setSelectedIndex(int index, boolean animate) {
        if (index < 0 || index >= icons.length) return;
        selected = index;
        for (int i = 0; i < icons.length; i++) {
            boolean active = i == selected;
            icons[i].setColor(active ? ui.blue : ui.secondary);
            icons[i].setFilled(active);
            labels[i].setTextColor(active ? ui.blue : ui.secondary);
        }
        RectF dest = slotBounds(selected);
        targetRect.set(dest);
        cancelLensAnim();
        if (!animate || lensRect.isEmpty() || !pill.isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            lensRect.set(dest);
            pill.invalidate();
            return;
        }
        RectF start = new RectF(lensRect);
        lensAnim = ValueAnimator.ofFloat(0f, 1f);
        lensAnim.setDuration(360);
        lensAnim.setInterpolator(LENS_SPRING);
        lensAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            lensRect.set(
                    start.left + (dest.left - start.left) * f,
                    start.top + (dest.top - start.top) * f,
                    start.right + (dest.right - start.right) * f,
                    start.bottom + (dest.bottom - start.bottom) * f);
            pill.invalidate();
        });
        lensAnim.start();
    }

    void setBadgeVisible(int index, boolean visible) {
        if (index >= 0 && index < badges.length) {
            badges[index].setVisibility(visible ? VISIBLE : GONE);
        }
    }

    private RectF slotBounds(int index) {
        if (index < 0 || index >= pill.getChildCount()) return new RectF();
        View child = pill.getChildAt(index);
        return new RectF(child.getLeft(), child.getTop(), child.getRight(), child.getBottom());
    }

    private void animateLift(float target) {
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            lift = target;
            pill.invalidate();
            return;
        }
        liftAnim = ValueAnimator.ofFloat(lift, target);
        liftAnim.setDuration(180);
        liftAnim.setInterpolator(LIFT_CURVE);
        liftAnim.addUpdateListener(a -> {
            lift = (float) a.getAnimatedValue();
            pill.invalidate();
        });
        liftAnim.start();
    }

    private void cancelLensAnim() {
        if (lensAnim != null) {
            lensAnim.cancel();
            lensAnim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelLensAnim();
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        super.onDetachedFromWindow();
    }
}
