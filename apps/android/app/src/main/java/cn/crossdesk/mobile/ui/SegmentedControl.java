package cn.crossdesk.mobile.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/**
 * [custom] FlClash SegmentedControl:
 * 42dp full-pill superellipse track (block level, 4dp inset), solid primary sliding superellipse
 * thumb (250ms easeOutCubic), white active text vs onSurfaceVariant inactive text.
 */
@android.annotation.SuppressLint("ViewConstructor")
public final class SegmentedControl extends LinearLayout {
    private static final PathInterpolator GLIDE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path thumbPath = new Path();
    private final RectF lastThumbBounds = new RectF();
    private final RectF drawBounds = new RectF();
    private final RectF highlight = new RectF(), destination = new RectF();
    private final RectF scratchBounds = new RectF();
    private final IntConsumer changed;
    private int selected;
    private ValueAnimator animator;
    private int slideThreshold, selectionBeforeSlide, pressedIndex = -1;
    private float downX, downY;
    private boolean sliding;
    private float thumbLift;
    private ValueAnimator liftAnimator;

    public SegmentedControl(MobileUi ui, String[] titles, int selection, boolean enabled, IntConsumer changed) {
        super(ui.context);
        this.changed = changed;
        selected = Math.max(-1, Math.min(titles.length - 1, selection));
        int inset = ui.dp(MobileUi.SEGMENT_INSET);
        int height = ui.dp(MobileUi.SEGMENT_HEIGHT) - inset * 2;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(inset, inset, inset, inset);
        setBackground(ui.background(ui.control, MobileUi.SEGMENT_HEIGHT / 2));
        paint.setColor(ui.primaryFill);
        ColorStateList colors = new ColorStateList(
                new int[][]{{android.R.attr.state_selected}, {}},
                new int[]{Color.WHITE, ui.secondary});
        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            TextView choice = ui.action(titles[i], ui.secondary, () -> select(index));
            choice.setTextColor(colors);
            choice.setTextSize(13);
            choice.setSingleLine();
            choice.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            choice.setMinHeight(height);
            choice.setSelected(i == selected);
            choice.setEnabled(enabled);
            choice.setAlpha(enabled ? 1f : 0.45f);
            choice.setOnTouchListener((v, ev) -> {
                if (!v.isEnabled()) return false;
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    setPressedSegment(index);
                    if (index == selected) animateThumbLift(1f);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    setPressedSegment(-1);
                    animateThumbLift(0f);
                }
                return false;
            });
            addView(choice, new LayoutParams(0, height, 1));
        }
    }

    private void setPressedSegment(int index) {
        if (pressedIndex == index) return;
        if (pressedIndex >= 0 && pressedIndex < getChildCount()) {
            View old = getChildAt(pressedIndex);
            old.setAlpha(old.isEnabled() ? 1f : 0.45f);
        }
        pressedIndex = index;
        if (pressedIndex >= 0 && pressedIndex != selected && pressedIndex < getChildCount()) {
            getChildAt(pressedIndex).setAlpha(0.68f);
        }
    }

    private void animateThumbLift(float target) {
        if (liftAnimator != null) { liftAnimator.cancel(); liftAnimator = null; }
        if (!ValueAnimator.areAnimatorsEnabled()) { thumbLift = target; invalidate(); return; }
        liftAnimator = ValueAnimator.ofFloat(thumbLift, target);
        liftAnimator.setDuration(target > 0f ? 140 : 220);
        liftAnimator.setInterpolator(GLIDE);
        liftAnimator.addUpdateListener(a -> {
            thumbLift = (float) a.getAnimatedValue();
            invalidate();
        });
        liftAnimator.start();
    }

    private RectF selectedBounds() {
        if (selected < 0 || selected >= getChildCount()) {
            scratchBounds.setEmpty();
            return scratchBounds;
        }
        View choice = getChildAt(selected);
        scratchBounds.set(choice.getLeft(), choice.getTop(), choice.getRight(), choice.getBottom());
        return scratchBounds;
    }

    public void enableSliding() {
        slideThreshold = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (slideThreshold > 0) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downX = event.getX();
                    downY = event.getY();
                    sliding = false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = Math.abs(event.getX() - downX);
                    if (dx > slideThreshold && dx > Math.abs(event.getY() - downY)) {
                        sliding = true;
                        selectionBeforeSlide = selected;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                }
            }
        }
        return super.onInterceptTouchEvent(event);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!sliding) return super.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            setSelection(selectionBeforeSlide);
            sliding = false;
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float x = Math.max(getPaddingLeft(), Math.min(getWidth() - getPaddingRight() - 1, event.getX()));
            for (int i = 0; i < getChildCount(); ++i) {
                View item = getChildAt(i);
                if (item.isEnabled() && x >= item.getLeft() && x < item.getRight()) {
                    setSelection(i);
                    break;
                }
            }
            if (action == MotionEvent.ACTION_UP) {
                sliding = false;
                if (selected != selectionBeforeSlide) changed.accept(selected);
            }
        }
        return true;
    }

    private void select(int index) {
        if (index == selected) return;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        setSelection(index);
        changed.accept(index);
    }

    public void setSelection(int index) {
        if (index == selected) return;
        selected = index;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).setSelected(i == selected);
        cancelAnimation();
        destination.set(selectedBounds());
        if (destination.isEmpty() || !isAttachedToWindow() || !isLaidOut() || highlight.isEmpty() || !ValueAnimator.areAnimatorsEnabled()) {
            highlight.set(destination);
            invalidate();
        } else {
            RectF start = new RectF(highlight), end = new RectF(destination);
            ValueAnimator next = ValueAnimator.ofFloat(0f, 1f);
            animator = next;
            next.setDuration(250);
            next.setInterpolator(GLIDE);
            next.addUpdateListener(value -> {
                if (animator != value) return;
                float fraction = (float) value.getAnimatedValue();
                highlight.set(
                        start.left + (end.left - start.left) * fraction,
                        start.top + (end.top - start.top) * fraction,
                        start.right + (end.right - start.right) * fraction,
                        start.bottom + (end.bottom - start.bottom) * fraction);
                invalidate();
            });
            next.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator value) {
                    if (animator == value) {
                        animator = null;
                        highlight.set(destination);
                        invalidate();
                    }
                }
            });
            next.start();
        }
    }

    public void setOptionsEnabled(boolean enabled) {
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).setEnabled(enabled);
            getChildAt(i).setAlpha(enabled ? 1f : 0.45f);
        }
        if (!enabled) {
            cancelAnimation();
            highlight.set(destination);
            invalidate();
        }
    }

    private void cancelAnimation() {
        ValueAnimator old = animator;
        animator = null;
        if (old != null) old.cancel();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        RectF bounds = selectedBounds();
        if (!destination.equals(bounds)) {
            cancelAnimation();
            destination.set(bounds);
            highlight.set(bounds);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (!highlight.isEmpty()) {
            float grow = thumbLift * 2f * getResources().getDisplayMetrics().density;
            if (grow > 0.1f) {
                drawBounds.set(highlight.left - grow, highlight.top - grow * 0.4f, highlight.right + grow, highlight.bottom + grow * 0.4f);
            } else {
                drawBounds.set(highlight);
            }
            if (!drawBounds.equals(lastThumbBounds)) {
                lastThumbBounds.set(drawBounds);
                float r = drawBounds.height() * 0.5f;
                SuperellipseDrawable.buildSuperellipsePath(thumbPath, drawBounds, r, r, r, r);
            }
            canvas.drawPath(thumbPath, paint);
        }
        super.dispatchDraw(canvas);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimation();
        if (liftAnimator != null) { liftAnimator.cancel(); liftAnimator = null; }
        thumbLift = 0f;
        setPressedSegment(-1);
        highlight.set(destination);
        super.onDetachedFromWindow();
    }
}
