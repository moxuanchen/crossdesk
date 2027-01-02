package cn.crossdesk.mobile.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import cn.crossdesk.mobile.R;

/**
 * FlClash iOS-27 style AlertDialog:
 * 348dp max width, 34dp superellipse floating surface + e2 shadow, alertScrim (20% light / 48% dark),
 * 404ms 1.2->1.0 scale+fade entrance, fade-only exit, and 48dp full-pill action buttons.
 */
public final class FlDialog {
    public enum ButtonTone { NEUTRAL, PRIMARY, DESTRUCTIVE }

    private static final PathInterpolator ENTER_SPRING = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final PathInterpolator EXIT_FADE = new PathInterpolator(0.4f, 0f, 1f, 1f);

    private static final class ActionSpec {
        public final String label;
        public final ButtonTone tone;
        public final Runnable callback;
        public final boolean autoDismiss;

        public ActionSpec(String label, ButtonTone tone, boolean autoDismiss, Runnable callback) {
            this.label = label;
            this.tone = tone;
            this.autoDismiss = autoDismiss;
            this.callback = callback;
        }
    }

    private final MobileUi ui;
    private String title;
    private String message;
    private View customView;
    private boolean cancelable = true;
    private boolean secure;
    private EditText initialFocus;
    private Runnable onCancel;
    private final List<ActionSpec> actions = new ArrayList<>();

    public FlDialog(MobileUi ui) {
        this.ui = ui;
    }

    public FlDialog title(String value) { this.title = value; return this; }
    public FlDialog message(String value) { this.message = value; return this; }
    public FlDialog view(View value) { this.customView = value; return this; }
    public FlDialog cancelable(boolean value) { this.cancelable = value; return this; }
    public FlDialog secure(boolean value) { this.secure = value; return this; }
    public FlDialog focusInput(EditText input) { this.initialFocus = input; return this; }
    public FlDialog onCancel(Runnable value) { this.onCancel = value; return this; }

    public FlDialog action(String label, ButtonTone tone, Runnable callback) {
        actions.add(new ActionSpec(label, tone, true, callback));
        return this;
    }

    public FlDialog action(String label, ButtonTone tone, boolean autoDismiss, Runnable callback) {
        actions.add(new ActionSpec(label, tone, autoDismiss, callback));
        return this;
    }

    public Dialog show() {
        final boolean[] dismissing = {false};
        final FrameLayout scrim = new FrameLayout(ui.context);
        final FrameLayout shadowWrap = new FrameLayout(ui.context);
        Dialog dialog = new Dialog(ui.context, R.style.FlOverlayDialog) {
            @SuppressWarnings("deprecation")
            @Override
            public void onBackPressed() {
                if (cancelable) dismissAnimated(this, scrim, shadowWrap, null, dismissing, true);
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);
        if (onCancel != null) {
            dialog.setOnCancelListener(ignored -> onCancel.run());
        }

        scrim.setBackgroundColor(ui.alertScrim);
        if (cancelable) {
            scrim.setOnClickListener(v -> dismissAnimated(dialog, scrim, shadowWrap, null, dismissing, true));
        }

        int cornerPx = ui.dp(34);
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                cornerPx, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        LinearLayout card = ui.column();
        card.setBackground(ui.glassSurface(ui.floating, 34, 0, false));
        SuperellipseDrawable.clipView(card, cornerPx);
        card.setClickable(true);
        attachDialogElastic(card, shadowWrap);

        boolean hasCustom = customView != null;
        ScrollView bodyScroll = new ScrollView(ui.context);
        bodyScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = ui.column();
        int hPad = ui.dp(hasCustom ? 20 : 30);
        body.setPadding(hPad, ui.dp(22), hPad, ui.dp(actions.isEmpty() ? 22 : 20));

        if (title != null && !title.isEmpty()) {
            TextView titleView = ui.text(title, 17, true);
            titleView.setLineSpacing(ui.dp(3), 1f);
            body.addView(titleView);
        }
        if (message != null && !message.isEmpty()) {
            TextView msgView = ui.text(message, 15, false);
            msgView.setTextColor(ui.dark ? ui.secondary : Color.argb(217, Color.red(ui.secondary), Color.green(ui.secondary), Color.blue(ui.secondary)));
            msgView.setLineSpacing(ui.dp(4), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = title != null && !title.isEmpty() ? ui.dp(7) : 0;
            body.addView(msgView, lp);
        }
        if (customView != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = (title != null || message != null) ? ui.dp(16) : 0;
            body.addView(customView, lp);
        }
        bodyScroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        card.addView(bodyScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        if (!actions.isEmpty()) {
            int dialogW = dialogWidth(ui.context.getResources().getDisplayMetrics().widthPixels);
            boolean sideBySide = actions.size() == 2 && buttonsFitSideBySide(actions.get(0).label, actions.get(1).label, dialogW);
            LinearLayout footer = new LinearLayout(ui.context);
            footer.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            footer.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(16));
            int gap = ui.dp(8);
            for (int i = 0; i < actions.size(); i++) {
                ActionSpec spec = actions.get(i);
                TextView btn = buildActionButton(spec, dialog, scrim, shadowWrap, dismissing);
                LinearLayout.LayoutParams lp = sideBySide
                        ? new LinearLayout.LayoutParams(0, ui.dp(48), 1f)
                        : new LinearLayout.LayoutParams(-1, ui.dp(48));
                if (i > 0) {
                    if (sideBySide) lp.leftMargin = gap;
                    else lp.topMargin = gap;
                }
                footer.addView(btn, lp);
            }
            card.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        }

        shadowWrap.addView(card, new FrameLayout.LayoutParams(-1, -2));
        int screenWidth = ui.context.getResources().getDisplayMetrics().widthPixels;
        int targetWidth = dialogWidth(screenWidth);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(targetWidth, -2, Gravity.CENTER);
        scrim.addView(shadowWrap, cardLp);
        // [custom] Apply systemBars + displayCutout + IME insets and keep tablet/split-screen width responsive.
        scrim.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets pad = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(pad.left, pad.top, pad.right, pad.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        scrim.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int avail = r - l - v.getPaddingLeft() - v.getPaddingRight();
            if (avail <= 0) return;
            int nextWidth = dialogWidth(avail);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) shadowWrap.getLayoutParams();
            if (lp.width != nextWidth) {
                lp.width = nextWidth;
                shadowWrap.setLayoutParams(lp);
            }
        });

        dialog.setContentView(scrim, new FrameLayout.LayoutParams(-1, -1));
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0f);
            window.setWindowAnimations(0);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            int softInput = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            if (initialFocus != null) softInput |= WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE;
            window.setSoftInputMode(softInput);
            if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        boolean animate = ValueAnimator.areAnimatorsEnabled();
        if (animate) {
            scrim.setAlpha(0f);
            shadowWrap.setScaleX(1.18f);
            shadowWrap.setScaleY(1.18f);
            shadowWrap.setAlpha(0f);
        }
        Runnable showIme = () -> {
            if (initialFocus == null || !dialog.isShowing() || !initialFocus.isAttachedToWindow()) return;
            initialFocus.requestFocus();
            initialFocus.setSelection(initialFocus.length());
            InputMethodManager imm = ui.context.getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(initialFocus, 0);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ic = initialFocus.getWindowInsetsController();
                if (ic != null) ic.show(WindowInsets.Type.ime());
            }
        };
        dialog.setOnShowListener(ignored -> {
            if (animate) {
                scrim.animate().alpha(1f).setDuration(240).setInterpolator(ENTER_SPRING).start();
                shadowWrap.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(404).setInterpolator(ENTER_SPRING).start();
            }
            if (initialFocus != null) {
                initialFocus.post(showIme);
                initialFocus.postDelayed(showIme, 120);
            }
        });
        dialog.show();
        return dialog;
    }

    private int dialogWidth(int availableWidth) {
        boolean tablet = ui.context.getResources().getConfiguration().screenWidthDp >= 600;
        int max = ui.dp(tablet ? 440 : 348);
        int margin = ui.dp(tablet ? 64 : 40);
        return Math.max(1, Math.min(max, availableWidth - margin));
    }

    private boolean buttonsFitSideBySide(String first, String second, int dialogWidthPx) {
        android.graphics.Paint p = new android.graphics.Paint();
        p.setTextSize(17f * ui.context.getResources().getDisplayMetrics().scaledDensity);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float slotWidth = (dialogWidthPx - ui.dp(40)) * 0.5f - ui.dp(24);
        return p.measureText(first) <= slotWidth && p.measureText(second) <= slotWidth;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void attachDialogElastic(View card, View target) {
        card.setOnTouchListener((v, event) -> {
            if (!ValueAnimator.areAnimatorsEnabled()) return false;
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                float w = Math.max(1f, target.getWidth());
                float scale = (w + ui.dp(4)) / w;
                target.animate().cancel();
                target.animate().scaleX(scale).scaleY(scale).setDuration(140).setInterpolator(ENTER_SPRING).start();
            } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                target.animate().cancel();
                target.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(ENTER_SPRING).start();
            }
            return false;
        });
    }

    private TextView buildActionButton(ActionSpec spec, Dialog dialog, View scrim, View shadowWrap, boolean[] dismissing) {
        int bg;
        int fg;
        if (spec.tone == ButtonTone.PRIMARY) {
            bg = ui.primaryFill;
            fg = Color.WHITE;
        } else if (spec.tone == ButtonTone.DESTRUCTIVE) {
            bg = ui.dark ? ui.inset : ui.block;
            fg = ui.destructive;
        } else {
            bg = ui.dark ? ui.inset : ui.block;
            fg = ui.ink;
        }
        TextView btn = ui.text(spec.label, 17, spec.tone == ButtonTone.PRIMARY);
        btn.setTextColor(fg);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setBackground(FlPressEffect.inkDrawable(bg, ui.dp(24), spec.tone == ButtonTone.PRIMARY, ui.dark));
        FlPressEffect.attachTint(btn, ui.dark);
        btn.setOnClickListener(v -> {
            if (spec.autoDismiss) {
                dismissAnimated(dialog, scrim, shadowWrap, spec.callback, dismissing, false);
            } else if (spec.callback != null) {
                spec.callback.run();
            }
        });
        return btn;
    }

    private static void dismissAnimated(Dialog dialog, View scrim, View shadowWrap, Runnable after, boolean[] dismissing, boolean cancelled) {
        if (dismissing[0]) return;
        dismissing[0] = true;
        scrim.animate().setListener(null).cancel();
        shadowWrap.animate().setListener(null).cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            if (cancelled) dialog.cancel(); else dialog.dismiss();
            if (after != null) after.run();
            return;
        }
        // FlClash rule: AlertDialog exits by fading only (holds scale 1.0).
        boolean[] finished = {false};
        scrim.animate().alpha(0f).setDuration(180).setInterpolator(EXIT_FADE)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (finished[0]) return;
                        finished[0] = true;
                        scrim.animate().setListener(null);
                        if (dialog.isShowing()) {
                            if (cancelled) dialog.cancel(); else dialog.dismiss();
                        }
                        if (after != null) after.run();
                    }
                }).start();
    }
}
