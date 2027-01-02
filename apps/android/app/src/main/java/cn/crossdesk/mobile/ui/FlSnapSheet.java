package cn.crossdesk.mobile.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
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
import cn.crossdesk.mobile.R;

/**
 * FlClash SnapSheet bottom sheet:
 * - 38dp floating superellipse card with 8dp outer margin on compact screens (<=520dp centered on wide)
 * - Dark mode automatically uses elevatedColorScheme (one level up) so sheet separates cleanly
 * - 32% modal scrim, top drag handle, velocity-aware swipe-to-dismiss & spring snap-back
 */
public final class FlSnapSheet {
    private static final PathInterpolator SPRING_IN = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final PathInterpolator EXIT_OUT = new PathInterpolator(0.4f, 0f, 1f, 1f);

    private FlSnapSheet() {}

    public static Dialog show(MobileUi baseUi, View content, boolean cancelable, boolean showHandle, boolean secure, Runnable onCancel) {
        return show(baseUi, content, cancelable, showHandle, secure, onCancel, null);
    }

    public static Dialog show(MobileUi baseUi, View content, boolean cancelable, boolean showHandle, boolean secure, Runnable onCancel, EditText initialFocus) {
        MobileUi sheetUi = baseUi.elevated();
        boolean wide = baseUi.context.getResources().getConfiguration().screenWidthDp >= 600;
        int cornerDp = wide ? 28 : 38;
        int cornerPx = baseUi.dp(cornerDp);
        final boolean[] dismissing = {false};

        final FrameLayout root = new FrameLayout(baseUi.context);
        root.setBackgroundColor(baseUi.modalScrim);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        final FrameLayout shadowWrap = new FrameLayout(baseUi.context);
        Dialog dialog = new Dialog(baseUi.context, R.style.FlOverlayDialog) {
            @SuppressWarnings("deprecation")
            @Override
            public void onBackPressed() {
                if (cancelable) FlSnapSheet.dismiss(this, root, shadowWrap, wide, dismissing, true);
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);
        if (onCancel != null) {
            dialog.setOnCancelListener(ignored -> onCancel.run());
        }
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                cornerPx, SuperellipseDrawable.Shadow.Level.E2, baseUi.dark, baseUi.density));

        LinearLayout sheet = sheetUi.column();
        sheet.setBackground(sheetUi.glassSurface(sheetUi.page, cornerDp, 0, false));
        SuperellipseDrawable.clipView(sheet, cornerPx);
        sheet.setClickable(true);

        if (showHandle && !wide) {
            FrameLayout handleBar = new FrameLayout(baseUi.context);
            View handle = new View(baseUi.context);
            handle.setBackground(new SuperellipseDrawable(sheetUi.dividerStrong, baseUi.dp(3)));
            handleBar.addView(handle, new FrameLayout.LayoutParams(baseUi.dp(38), baseUi.dp(5), Gravity.CENTER));
            sheet.addView(handleBar, new LinearLayout.LayoutParams(-1, baseUi.dp(22)));
            if (cancelable) {
                attachDragToDismiss(handleBar, shadowWrap, root, dialog, dismissing);
            }
        }

        ScrollView scroll = new ScrollView(baseUi.context);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        if (cancelable && !wide) {
            attachScrollTopDismiss(scroll, shadowWrap, root, dialog, dismissing, baseUi.density);
        }
        shadowWrap.addView(sheet, new FrameLayout.LayoutParams(-1, -2));

        int margin = baseUi.dp(wide ? 24 : 8);
        int width = wide
                ? Math.min(baseUi.dp(520), baseUi.context.getResources().getDisplayMetrics().widthPixels - margin * 2)
                : FrameLayout.LayoutParams.MATCH_PARENT;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                width, FrameLayout.LayoutParams.WRAP_CONTENT, wide ? Gravity.CENTER : Gravity.BOTTOM);
        lp.setMargins(margin, margin, margin, margin);
        root.addView(shadowWrap, lp);

        if (cancelable) {
            root.setOnClickListener(v -> dismiss(dialog, root, shadowWrap, wide, dismissing, true));
        }

        root.setOnApplyWindowInsetsListener((v, insets) -> {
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

        dialog.setContentView(root, new FrameLayout.LayoutParams(-1, -1));
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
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
            root.setAlpha(0f);
            shadowWrap.setAlpha(0f);
        }
        Runnable showIme = () -> {
            if (initialFocus == null || !dialog.isShowing() || !initialFocus.isAttachedToWindow()) return;
            initialFocus.requestFocus();
            initialFocus.setSelection(initialFocus.length());
            InputMethodManager imm = baseUi.context.getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(initialFocus, 0);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ic = initialFocus.getWindowInsetsController();
                if (ic != null) ic.show(WindowInsets.Type.ime());
            }
        };
        dialog.setOnShowListener(ignored -> {
            if (animate) {
                Runnable startEnter = () -> {
                    if (dismissing[0] || !dialog.isShowing()) return;
                    root.animate().alpha(1f).setDuration(240).setInterpolator(SPRING_IN).start();
                    if (wide) {
                        shadowWrap.setScaleX(1.12f);
                        shadowWrap.setScaleY(1.12f);
                        shadowWrap.setAlpha(0f);
                        shadowWrap.animate().scaleX(1f).scaleY(1f).alpha(1f)
                                .setDuration(360).setInterpolator(SPRING_IN).start();
                    } else {
                        shadowWrap.setAlpha(1f);
                        shadowWrap.setTranslationY(Math.max(baseUi.dp(240), shadowWrap.getHeight() + baseUi.dp(32)));
                        shadowWrap.animate().translationY(0f)
                                .setDuration(360).setInterpolator(SPRING_IN).start();
                    }
                };
                if (shadowWrap.isLaidOut() && shadowWrap.getHeight() > 0) {
                    startEnter.run();
                } else {
                    // Wait for measured sheet height so tall sheets slide in cleanly from fully off-screen.
                    android.view.ViewTreeObserver vto = shadowWrap.getViewTreeObserver();
                    vto.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            android.view.ViewTreeObserver current = shadowWrap.getViewTreeObserver();
                            if (current.isAlive()) current.removeOnPreDrawListener(this);
                            startEnter.run();
                            return true;
                        }
                    });
                    shadowWrap.invalidate();
                }
            }
            if (initialFocus != null) {
                initialFocus.post(showIme);
                initialFocus.postDelayed(showIme, 120);
            }
        });
        dialog.show();
        return dialog;
    }

    private static float rubberBand(float offset, float density) {
        if (offset >= 0f) return offset;
        float abs = -offset;
        float limit = 100f * density;
        return -((1f - 1f / (0.55f * abs / limit + 1f)) * limit);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private static void attachScrollTopDismiss(ScrollView scroll, View target, View scrim, Dialog dialog, boolean[] dismissing, float density) {
        int slop = ViewConfiguration.get(scroll.getContext()).getScaledTouchSlop();
        float[] startY = {0f};
        boolean[] hasStart = {false};
        boolean[] dragging = {false};
        VelocityTracker[] tracker = {null};
        scroll.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    startY[0] = event.getRawY();
                    hasStart[0] = true;
                    dragging[0] = false;
                    if (tracker[0] != null) tracker[0].recycle();
                    tracker[0] = VelocityTracker.obtain();
                    tracker[0].addMovement(event);
                    return false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!hasStart[0]) {
                        startY[0] = event.getRawY();
                        hasStart[0] = true;
                        dragging[0] = false;
                        if (tracker[0] != null) tracker[0].recycle();
                        tracker[0] = VelocityTracker.obtain();
                        tracker[0].addMovement(event);
                        return false;
                    }
                    if (tracker[0] != null) tracker[0].addMovement(event);
                    float dy = event.getRawY() - startY[0];
                    if (!dragging[0] && scroll.getScrollY() == 0 && dy > slop) {
                        dragging[0] = true;
                        target.animate().cancel();
                        startY[0] = event.getRawY();
                        dy = 0f;
                    }
                    if (!dragging[0]) return false;
                    target.setTranslationY(rubberBand(dy, density));
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    hasStart[0] = false;
                    if (!dragging[0]) {
                        if (tracker[0] != null) { tracker[0].recycle(); tracker[0] = null; }
                        return false;
                    }
                    dragging[0] = false;
                    float velocityY = 0f;
                    if (tracker[0] != null) {
                        tracker[0].computeCurrentVelocity(1000);
                        velocityY = tracker[0].getYVelocity();
                        tracker[0].recycle();
                        tracker[0] = null;
                    }
                    float offset = target.getTranslationY();
                    int threshold = Math.max(slop * 6, target.getHeight() / 3);
                    if (offset > threshold || velocityY > 900f) {
                        dismiss(dialog, scrim, target, false, dismissing, true);
                    } else {
                        target.animate().translationY(0f).setDuration(280).setInterpolator(SPRING_IN).start();
                    }
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private static void attachDragToDismiss(View handle, View target, View scrim, Dialog dialog, boolean[] dismissing) {
        int slop = ViewConfiguration.get(handle.getContext()).getScaledTouchSlop();
        float density = handle.getResources().getDisplayMetrics().density;
        float[] startY = {0f};
        VelocityTracker[] tracker = {null};
        handle.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    target.animate().cancel();
                    startY[0] = event.getRawY();
                    if (tracker[0] != null) tracker[0].recycle();
                    tracker[0] = VelocityTracker.obtain();
                    tracker[0].addMovement(event);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (tracker[0] != null) tracker[0].addMovement(event);
                    float dy = event.getRawY() - startY[0];
                    target.setTranslationY(rubberBand(dy, density));
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float velocityY = 0f;
                    if (tracker[0] != null) {
                        tracker[0].computeCurrentVelocity(1000);
                        velocityY = tracker[0].getYVelocity();
                        tracker[0].recycle();
                        tracker[0] = null;
                    }
                    float offset = target.getTranslationY();
                    int threshold = Math.max(slop * 6, target.getHeight() / 3);
                    if (offset > threshold || velocityY > 900f) {
                        dismiss(dialog, scrim, target, false, dismissing, true);
                    } else {
                        target.animate().translationY(0f).setDuration(280).setInterpolator(SPRING_IN).start();
                    }
                    return true;
                default:
                    return false;
            }
        });
    }

    private static void dismiss(Dialog dialog, View scrim, View target, boolean wide, boolean[] dismissing, boolean cancelled) {
        if (dismissing[0]) return;
        dismissing[0] = true;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            if (cancelled) dialog.cancel(); else dialog.dismiss();
            return;
        }
        scrim.animate().setListener(null).cancel();
        target.animate().setListener(null).cancel();
        boolean[] finished = {false};
        Runnable complete = () -> {
            if (finished[0]) return;
            finished[0] = true;
            scrim.animate().setListener(null);
            target.animate().setListener(null);
            if (dialog.isShowing()) {
                if (cancelled) dialog.cancel(); else dialog.dismiss();
            }
        };
        if (!wide) {
            scrim.animate().alpha(0f).setDuration(200).setInterpolator(EXIT_OUT).start();
            float exitY = Math.max(target.getHeight(), 1) + 120f;
            target.animate().translationY(exitY).setDuration(220).setInterpolator(EXIT_OUT)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            complete.run();
                        }
                    }).start();
        } else {
            scrim.animate().alpha(0f).setDuration(200).setInterpolator(EXIT_OUT)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            complete.run();
                        }
                    }).start();
        }
    }
}
