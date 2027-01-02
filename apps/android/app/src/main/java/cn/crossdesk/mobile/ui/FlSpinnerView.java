package cn.crossdesk.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * FlClash CommonCircleLoading / ActivityIndicator: 1000ms continuous rotating comet ring
 * with 12% track and 72% sweep-gradient tail.
 */
public final class FlSpinnerView extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private int color;
    private float angle;
    private ValueAnimator animator;
    private SweepGradient shader;

    public FlSpinnerView(Context context, int color) {
        super(context);
        this.color = color;
        trackPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        applyColor();
    }

    private void applyColor() {
        trackPaint.setColor(Color.argb(31, Color.red(color), Color.green(color), Color.blue(color)));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shader = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        int side = Math.min(w, h);
        if (side <= 0) return;
        float stroke = Math.max(side / 11f, 2f * getResources().getDisplayMetrics().density);
        trackPaint.setStrokeWidth(stroke);
        arcPaint.setStrokeWidth(stroke);

        float cx = w * 0.5f, cy = h * 0.5f;
        float r = (side - stroke) * 0.5f;
        arcBounds.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawCircle(cx, cy, r, trackPaint);

        if (shader == null) {
            int c0 = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color));
            int c30 = Color.argb(76, Color.red(color), Color.green(color), Color.blue(color));
            shader = new SweepGradient(cx, cy, new int[]{c0, c30, color}, new float[]{0f, 0.35f, 0.75f});
            arcPaint.setShader(shader);
        }
        canvas.save();
        canvas.rotate(angle, cx, cy);
        canvas.drawArc(arcBounds, 0f, 260f, false, arcPaint);
        canvas.restore();
    }

    private void syncAnimation() {
        boolean shouldRun = isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE
                && ValueAnimator.areAnimatorsEnabled();
        if (shouldRun && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 360f);
            animator.setDuration(1000);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                angle = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else if (!shouldRun && animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAnimation();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncAnimation();
    }
}
