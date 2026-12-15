package cn.crossdesk.mobile;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * FlClash StatusManager / BannerHost top floating toast banner:
 * AppCorner.lg (20dp), emphasizedDecelerate drop+scale+fade entrance (420ms),
 * horizontal swipe-to-dismiss, and automatic timeout collapse.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class FlToastHost extends FrameLayout {
    enum Tone { INFO, SUCCESS, WARNING, ERROR }

    private static final PathInterpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final PathInterpolator EMPHASIZED_ACCEL = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private final MobileUi ui;
    private View currentBanner;
    private Runnable autoHide;

    FlToastHost(MobileUi ui) {
        super(ui.context);
        this.ui = ui;
        setClipChildren(false);
        setClipToPadding(false);
    }

    void show(String message, Tone tone) {
        if (message == null || message.isEmpty()) return;
        dismissImmediate();

        int bg;
        int fg;
        String iconName;
        switch (tone) {
            case SUCCESS -> { bg = ui.successSurface; fg = ui.onSuccessContainer; iconName = "check"; }
            case WARNING -> { bg = ui.warningSurface; fg = ui.onWarningContainer; iconName = "info"; }
            case ERROR -> { bg = ui.errorSurface; fg = ui.onErrorContainer; iconName = "close"; }
            default -> { bg = ui.floating; fg = ui.ink; iconName = "info"; }
        }

        int radiusPx = ui.dp(20);
        FrameLayout wrap = new FrameLayout(ui.context);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        wrap.setBackground(new SuperellipseDrawable.Shadow(
                radiusPx, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        LinearLayout card = ui.row();
        card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        card.setMinimumHeight(ui.dp(50));
        card.setBackground(new SuperellipseDrawable(bg, radiusPx));
        SuperellipseDrawable.clipView(card, radiusPx);

        MobileUi.Icon glyph = ui.icon(iconName, fg);
        card.addView(glyph, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));

        TextView text = ui.text(message, 14, false);
        text.setTextColor(fg);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setMaxLines(3);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, -2, 1f);
        textLp.leftMargin = ui.dp(10);
        card.addView(text, textLp);

        wrap.addView(card, new FrameLayout.LayoutParams(-1, -2));
        attachSwipeToDismiss(wrap);

        int maxW = Math.min(ui.dp(460), ui.context.getResources().getDisplayMetrics().widthPixels - ui.dp(32));
        LayoutParams lp = new LayoutParams(maxW, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = ui.dp(10);
        addView(wrap, lp);
        currentBanner = wrap;

        if (ValueAnimator.areAnimatorsEnabled()) {
            wrap.setTranslationY(-ui.dp(18));
            wrap.setScaleX(0.94f);
            wrap.setScaleY(0.94f);
            wrap.setAlpha(0f);
            wrap.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(420).setInterpolator(EMPHASIZED_DECEL).start();
        }

        autoHide = () -> dismissBanner(wrap, 0f);
        postDelayed(autoHide, 2800);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void attachSwipeToDismiss(View banner) {
        int slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        float[] startX = {0f};
        banner.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    startX[0] = event.getRawX();
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = event.getRawX() - startX[0];
                    if (Math.abs(dx) > slop) {
                        v.setTranslationX(dx);
                        float frac = Math.min(1f, Math.abs(dx) / Math.max(1f, v.getWidth() * 0.7f));
                        v.setAlpha(1f - frac * 0.65f);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    float dx = v.getTranslationX();
                    if (Math.abs(dx) > v.getWidth() * 0.32f) {
                        dismissBanner(v, dx >= 0 ? v.getWidth() : -v.getWidth());
                    } else {
                        v.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(EMPHASIZED_DECEL).start();
                    }
                    return true;
                }
                default -> { return false; }
            }
        });
    }

    private void dismissBanner(View banner, float targetX) {
        if (currentBanner != banner) return;
        if (autoHide != null) {
            removeCallbacks(autoHide);
            autoHide = null;
        }
        currentBanner = null;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            removeView(banner);
            return;
        }
        banner.animate()
                .translationX(targetX)
                .translationY(targetX == 0f ? -ui.dp(14) : 0f)
                .alpha(0f)
                .setDuration(targetX == 0f ? 260 : 200)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        removeView(banner);
                    }
                }).start();
    }

    private void dismissImmediate() {
        if (autoHide != null) {
            removeCallbacks(autoHide);
            autoHide = null;
        }
        if (currentBanner != null) {
            currentBanner.animate().cancel();
            removeView(currentBanner);
            currentBanner = null;
        }
    }
}
