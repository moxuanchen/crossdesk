package cn.crossdesk.mobile.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * Retains only the current page and, during a transition, the outgoing page.
 * [custom] Aligned with FlClash page transitions:
 * - TAB_FADE: 200ms sequential fade-through for mobile NavigationDock tab switches (no overlapping ghosting).
 * - PUSH/POP: 300ms smooth decelerate + -30% parallax + subtle dim on underlying page.
 * - SESSION_IN/OUT: 200ms fade above SurfaceView.
 */
public final class PageHost extends FrameLayout {
    public enum Motion { NONE, TAB_FADE, PUSH, POP, SESSION_IN, SESSION_OUT }

    private static final float TAB_FADE_SPLIT = 0.35f;
    private static final LinearInterpolator LINEAR_CURVE = new LinearInterpolator();
    private static final PathInterpolator PUSH_CURVE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final PathInterpolator FADE_CURVE = new PathInterpolator(0.42f, 0f, 0.58f, 1f);
    private static final PathInterpolator FADE_OUT_CURVE = new PathInterpolator(0.4f, 0f, 1f, 1f);
    private static final PathInterpolator FADE_IN_CURVE = new PathInterpolator(0f, 0f, 0.2f, 1f);

    private FrameLayout current, outgoing;
    private Motion motion = Motion.NONE;
    private ValueAnimator animator;
    private ViewTreeObserver pendingObserver;
    private ViewTreeObserver.OnPreDrawListener pendingStart;
    private int accessibility, focusability;
    private float distance;
    private long generation;
    private Runnable onFrameChanged;

    public PageHost(MobileUi ui) {
        super(ui.context);
        setBackgroundColor(ui.page);
    }

    public void setOnFrameChanged(Runnable listener) {
        onFrameChanged = listener;
    }

    private void notifyFrameChanged() {
        if (onFrameChanged != null) onFrameChanged.run();
    }

    public void show(FrameLayout page, Motion requested) {
        finish();
        FrameLayout previous = current;
        current = page;
        if (previous == null || requested == Motion.NONE || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
            removeAllViews();
            addView(page, new LayoutParams(-1, -1));
            page.requestApplyInsets();
            notifyFrameChanged();
            return;
        }
        outgoing = previous;
        motion = requested;
        accessibility = page.getImportantForAccessibility();
        focusability = page.getDescendantFocusability();
        previous.clearFocus();
        previous.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        boolean underneath = motion == Motion.POP || motion == Motion.SESSION_IN;
        addView(page, underneath ? 0 : getChildCount(), new LayoutParams(-1, -1));
        if (motion == Motion.PUSH || motion == Motion.POP) {
            previous.setLayerType(LAYER_TYPE_HARDWARE, null);
            page.setLayerType(LAYER_TYPE_HARDWARE, null);
            (motion == Motion.PUSH ? page : previous).setElevation(10 * getResources().getDisplayMetrics().density);
        } else if (motion == Motion.TAB_FADE) {
            previous.setLayerType(LAYER_TYPE_HARDWARE, null);
            page.setLayerType(LAYER_TYPE_HARDWARE, null);
        } else {
            (motion == Motion.SESSION_IN ? previous : page).setLayerType(LAYER_TYPE_HARDWARE, null);
        }
        distance = getWidth() * (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1);
        progress(0);
        page.requestApplyInsets();
        long transition = generation;
        pendingObserver = getViewTreeObserver();
        pendingStart = () -> {
            if (transition != generation || outgoing == null) return true;
            clearPendingStart();
            distance = getWidth() * (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1);
            progress(0);
            ValueAnimator next = ValueAnimator.ofFloat(0f, 1f);
            animator = next;
            if (motion == Motion.TAB_FADE) {
                next.setDuration(200);
                next.setInterpolator(LINEAR_CURVE);
            } else if (motion == Motion.SESSION_IN || motion == Motion.SESSION_OUT) {
                next.setDuration(200);
                next.setInterpolator(FADE_CURVE);
            } else {
                next.setDuration(300);
                next.setInterpolator(PUSH_CURVE);
            }
            next.addUpdateListener(value -> {
                if (animator == value) progress((float) value.getAnimatedValue());
            });
            next.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator value) {
                    if (animator == value) finish();
                }
            });
            next.start();
            return true;
        };
        pendingObserver.addOnPreDrawListener(pendingStart);
    }

    private void progress(float rawValue) {
        float value = Math.max(0f, Math.min(1f, rawValue));
        switch (motion) {
            case TAB_FADE -> {
                if (value < TAB_FADE_SPLIT) {
                    float t = FADE_OUT_CURVE.getInterpolation(value / TAB_FADE_SPLIT);
                    outgoing.setAlpha(1f - t);
                    current.setAlpha(0f);
                } else {
                    float t = FADE_IN_CURVE.getInterpolation((value - TAB_FADE_SPLIT) / (1f - TAB_FADE_SPLIT));
                    outgoing.setAlpha(0f);
                    current.setAlpha(t);
                }
            }
            case PUSH -> {
                current.setTranslationX(distance * (1f - value));
                outgoing.setTranslationX(-distance * 0.3f * value);
                outgoing.setAlpha(1f - 0.14f * value);
            }
            case POP -> {
                current.setTranslationX(-distance * 0.3f * (1f - value));
                current.setAlpha(0.86f + 0.14f * value);
                outgoing.setTranslationX(distance * value);
            }
            case SESSION_IN -> outgoing.setAlpha(1f - value);
            case SESSION_OUT -> current.setAlpha(value);
            default -> {}
        }
    }

    public void finish() {
        generation++;
        clearPendingStart();
        ValueAnimator running = animator;
        animator = null;
        if (running != null) running.cancel();
        if (outgoing == null) return;
        reset(outgoing);
        removeView(outgoing);
        outgoing = null;
        reset(current);
        current.setImportantForAccessibility(accessibility);
        current.setDescendantFocusability(focusability);
        motion = Motion.NONE;
        notifyFrameChanged();
    }

    private void clearPendingStart() {
        if (pendingObserver != null && pendingObserver.isAlive() && pendingStart != null) {
            pendingObserver.removeOnPreDrawListener(pendingStart);
        }
        pendingObserver = null;
        pendingStart = null;
    }

    private static void reset(View page) {
        page.setTranslationX(0f);
        page.setAlpha(1f);
        page.setElevation(0f);
        page.setLayerType(LAYER_TYPE_NONE, null);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return outgoing != null || super.onInterceptTouchEvent(event);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return outgoing != null || super.onTouchEvent(event);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (oldw > 0 && oldh > 0 && (w != oldw || h != oldh)) finish();
    }

    @Override
    protected void onDetachedFromWindow() {
        finish();
        super.onDetachedFromWindow();
    }
}
