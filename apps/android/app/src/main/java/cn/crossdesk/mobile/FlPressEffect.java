package cn.crossdesk.mobile;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * FlClash PressSurface interaction helpers:
 * - ink(): 10% content-color ripple bounded to superellipse, never scaling.
 * - tint(): iOS 27 button press fade (75% in light, soft highlight in dark), 250ms easeInOut release.
 * - elastic(): subtle spring swell for floating dock / pill icon actions.
 */
final class FlPressEffect {
    private static final PathInterpolator EASE_IN_OUT = new PathInterpolator(0.42f, 0f, 0.58f, 1f);
    private static final PathInterpolator SPRING_OUT = new PathInterpolator(0.34f, 1.45f, 0.64f, 1f);

    private FlPressEffect() {}

    static Drawable inkDrawable(int baseColor, float radiusPx, boolean onPrimary, boolean dark) {
        return inkDrawable(baseColor, radiusPx, radiusPx, radiusPx, radiusPx, onPrimary, dark);
    }

    static Drawable inkDrawable(int baseColor, float tl, float tr, float br, float bl, boolean onPrimary, boolean dark) {
        SuperellipseDrawable content = new SuperellipseDrawable(baseColor, tl, tr, br, bl);
        SuperellipseDrawable mask = new SuperellipseDrawable(Color.WHITE, tl, tr, br, bl);
        int rippleColor = onPrimary ? 0x26FFFFFF : (dark ? 0x1FF6F7FA : 0x1A1A1B1E);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    static void attachInk(View view, int baseColor, float radiusPx, boolean onPrimary, boolean dark) {
        view.setBackground(inkDrawable(baseColor, radiusPx, onPrimary, dark));
    }

    static void attachInk(View view, int baseColor, float tl, float tr, float br, float bl, boolean onPrimary, boolean dark) {
        view.setBackground(inkDrawable(baseColor, tl, tr, br, bl, onPrimary, dark));
    }

    static void attachTint(View view, boolean dark) {
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.setAlpha(dark ? 0.84f : 0.75f);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                // [custom] Post restore after performClick() so clicks that disable the button
                // (setting alpha=0.45f) are never overwritten back to 1.0f by the release animation.
                v.post(() -> {
                    if (!v.isEnabled()) return;
                    if (ValueAnimator.areAnimatorsEnabled()) {
                        v.animate().alpha(1f).setDuration(250).setInterpolator(EASE_IN_OUT).start();
                    } else {
                        v.setAlpha(1f);
                    }
                });
            }
            return false;
        });
    }

    static void attachElastic(View view) {
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled() || !ValueAnimator.areAnimatorsEnabled()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(140).setInterpolator(EASE_IN_OUT).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(SPRING_OUT).start();
            }
            return false;
        });
    }
}
