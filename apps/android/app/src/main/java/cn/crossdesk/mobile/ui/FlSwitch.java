package cn.crossdesk.mobile.ui;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;

/**
 * FlClash CommonSwitch: 52x32dp full pill track, 24dp thumb with mid-flight horizontal stretch
 * (34x22dp via sin(pi*t)), 300ms easeOutBack glide, and touch-lift shadow.
 */
@android.annotation.SuppressLint("ViewConstructor")
public final class FlSwitch extends View {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(FlSwitch view, boolean checked);
    }

    private static final PathInterpolator GLIDE = new PathInterpolator(0.34f, 1.48f, 0.64f, 1f);
    private static final PathInterpolator LIFT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final MobileUi ui;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();

    private boolean checked;
    private float position; // 0 = off, 1 = on
    private float stretch;  // 0..1 mid-flight stretch
    private float lift;     // 0..1 press lift
    private final int touchSlop;
    private float dragDownX;
    private boolean dragging;
    private ValueAnimator glideAnim;
    private ValueAnimator liftAnim;
    private OnCheckedChangeListener listener;

    public FlSwitch(MobileUi ui) {
        super(ui.context);
        this.ui = ui;
        this.touchSlop = android.view.ViewConfiguration.get(ui.context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value) {
        setChecked(value, false);
    }

    public void setChecked(boolean value, boolean animate) {
        if (checked == value && glideAnim == null) {
            position = value ? 1f : 0f;
            stretch = 0f;
            invalidate();
            return;
        }
        checked = value;
        if (!animate || !isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
            cancelGlide();
            position = checked ? 1f : 0f;
            stretch = 0f;
            invalidate();
            return;
        }
        cancelGlide();
        float start = position;
        float end = checked ? 1f : 0f;
        glideAnim = ValueAnimator.ofFloat(0f, 1f);
        glideAnim.setDuration(300);
        glideAnim.setInterpolator(GLIDE);
        glideAnim.addUpdateListener(anim -> {
            float raw = anim.getAnimatedFraction();
            float eased = (float) anim.getAnimatedValue();
            position = start + (end - start) * eased;
            stretch = (float) Math.sin(Math.PI * raw);
            invalidate();
        });
        glideAnim.start();
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(ui.dp(52), ui.dp(32));
    }

    @Override
    public boolean performClick() {
        if (!isEnabled()) return false;
        setChecked(!checked, true);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
        if (listener != null) listener.onCheckedChanged(this, checked);
        return super.performClick();
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragDownX = event.getX();
            dragging = false;
            animateLift(1f);
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            float dx = event.getX() - dragDownX;
            if (!dragging && Math.abs(dx) > touchSlop) {
                dragging = true;
                cancelGlide();
            }
            if (dragging) {
                float usable = Math.max(1f, getWidth() - getHeight());
                float base = checked ? 1f : 0f;
                position = Math.max(0f, Math.min(1f, base + dx / usable));
                stretch = 0.65f;
                invalidate();
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP) {
            animateLift(0f);
            if (dragging) {
                dragging = false;
                boolean next = position >= 0.5f;
                stretch = 0f;
                if (next != checked) {
                    setChecked(next, true);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
                    if (listener != null) listener.onCheckedChanged(this, checked);
                } else {
                    setChecked(checked, true);
                }
            } else {
                performClick();
            }
            return true;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            animateLift(0f);
            setChecked(checked, true);
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void animateLift(float target) {
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            lift = target;
            invalidate();
            return;
        }
        liftAnim = ValueAnimator.ofFloat(lift, target);
        liftAnim.setDuration(150);
        liftAnim.setInterpolator(LIFT);
        liftAnim.addUpdateListener(a -> {
            lift = (float) a.getAnimatedValue();
            invalidate();
        });
        liftAnim.start();
    }

    private void cancelGlide() {
        if (glideAnim != null) {
            glideAnim.cancel();
            glideAnim = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float inset = ui.dp(3);
        float p = Math.max(0f, Math.min(1f, position));

        trackRect.set(0f, 0f, w, h);
        trackPaint.setColor(blendColor(ui.inset, ui.primaryFill, p));
        trackPaint.setAlpha(isEnabled() ? 255 : 115);
        canvas.drawRoundRect(trackRect, h * 0.5f, h * 0.5f, trackPaint);

        float baseSize = h - inset * 2f; // 22dp
        float thumbW = baseSize + ui.dp(8) * Math.max(stretch, lift * 0.65f);
        float thumbH = baseSize - ui.dp(1.5f) * stretch + ui.dp(1) * lift;
        float travel = w - inset * 2f - thumbW;
        float left = inset + travel * Math.max(-0.08f, Math.min(1.08f, position));
        float top = (h - thumbH) * 0.5f;
        thumbRect.set(left, top, left + thumbW, top + thumbH);

        int offThumb = ui.dark ? 0xFFB0B4BD : 0xFF7D8088;
        int thumbColor = lift > 0.1f ? Color.WHITE : blendColor(offThumb, Color.WHITE, p);
        // Hardware-safe soft drop shadow without LAYER_TYPE_SOFTWARE CPU bitmap uploads.
        float shadowAlpha = (0.10f + 0.12f * lift) * (isEnabled() ? 1f : 0.4f);
        thumbPaint.clearShadowLayer();
        thumbPaint.setColor(Color.argb(Math.round(shadowAlpha * 255), 0, 0, 0));
        float shadowDy = ui.dp(1.2f + 0.8f * lift);
        thumbRect.offset(0f, shadowDy);
        canvas.drawRoundRect(thumbRect, thumbH * 0.5f, thumbH * 0.5f, thumbPaint);
        thumbRect.offset(0f, -shadowDy);

        thumbPaint.setColor(thumbColor);
        thumbPaint.setAlpha(isEnabled() ? 255 : 140);
        canvas.drawRoundRect(thumbRect, thumbH * 0.5f, thumbH * 0.5f, thumbPaint);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelGlide();
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        super.onDetachedFromWindow();
    }

    private static int blendColor(int a, int b, float t) {
        int ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a), aa = Color.alpha(a);
        int br = Color.red(b), bg = Color.green(b), bb = Color.blue(b), ba = Color.alpha(b);
        return Color.argb(
                Math.round(aa + (ba - aa) * t),
                Math.round(ar + (br - ar) * t),
                Math.round(ag + (bg - ag) * t),
                Math.round(ab + (bb - ab) * t));
    }
}
