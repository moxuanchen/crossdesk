package cn.crossdesk.mobile;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Explicit agreement is required; refusal dismisses only the current visit.
 * [custom] FlClash SnapSheet aesthetics: 38dp floating superellipse, elevated dark scheme,
 * 32% modal scrim, and full-pill primary/neutral actions.
 */
final class PrivacyConsentDialog extends Dialog {
    private static final PathInterpolator SPRING_IN = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final Activity activity;
    private final MobileUi ui;
    private final FrameLayout shadowWrap;

    PrivacyConsentDialog(Activity activity, MobileUi ui, Runnable accepted) {
        this(activity, ui, new PrivacyPolicyDocument(activity), accepted);
    }

    PrivacyConsentDialog(Activity activity, MobileUi ui, PrivacyPolicyDocument policy, Runnable accepted) {
        super(activity, R.style.FlOverlayDialog);
        this.activity = activity;
        this.ui = ui;
        MobileUi sheetUi = ui.elevated();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCancelable(false);
        setCanceledOnTouchOutside(false);

        boolean wide = activity.getResources().getConfiguration().screenWidthDp >= 600;
        int cornerDp = wide ? 28 : 38;
        int cornerPx = ui.dp(cornerDp);
        shadowWrap = new FrameLayout(activity);
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                cornerPx, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        LinearLayout sheet = sheetUi.column();
        sheet.setBackground(sheetUi.glassSurface(sheetUi.page, cornerDp, 0, false));
        SuperellipseDrawable.clipView(sheet, cornerPx);

        TextView title = sheetUi.text(L10n.tr("隐私政策"), 17, true);
        title.setGravity(Gravity.CENTER);
        sheet.addView(title, sheetUi.size(-1, 52));
        sheetUi.divider(sheet);
        sheet.addView(policy.view(sheetUi), new LinearLayout.LayoutParams(-1, 0, 1));
        sheetUi.divider(sheet);

        LinearLayout actions = sheetUi.column();
        actions.setPadding(sheetUi.dp(20), sheetUi.dp(12), sheetUi.dp(20), sheetUi.dp(16));
        sheet.addView(actions);

        final boolean[] policyAccepted = {false};
        LinearLayout checkRow = sheetUi.row();
        checkRow.setMinimumHeight(sheetUi.dp(46));
        checkRow.setPadding(sheetUi.dp(4), sheetUi.dp(6), sheetUi.dp(4), sheetUi.dp(6));
        FlPressEffect.attachInk(checkRow, Color.TRANSPARENT, sheetUi.dp(12), false, sheetUi.dark);
        MobileUi.Icon checkBadge = sheetUi.icon("check", Color.TRANSPARENT);
        int checkPad = sheetUi.dp(3);
        checkBadge.setPadding(checkPad, checkPad, checkPad, checkPad);
        SuperellipseDrawable ring = sheetUi.background(Color.TRANSPARENT, 11);
        ring.setStroke(Math.max(1, sheetUi.dp(1.5f)), sheetUi.mutedIcon);
        SuperellipseDrawable filled = sheetUi.background(sheetUi.primaryFill, 11);
        checkBadge.setBackground(ring);
        LinearLayout.LayoutParams checkLp = sheetUi.size(22, 22);
        checkLp.setMarginEnd(sheetUi.dp(12));
        checkRow.addView(checkBadge, checkLp);
        TextView checkLabel = sheetUi.text(L10n.tr("我已阅读并同意《隐私政策》"), 14, false);
        checkRow.addView(checkLabel, new LinearLayout.LayoutParams(0, -2, 1));
        checkRow.setClickable(true);
        checkRow.setFocusable(true);
        checkRow.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(CheckBox.class.getName());
                info.setCheckable(true);
                info.setChecked(policyAccepted[0]);
            }
        });
        actions.addView(checkRow, sheetUi.size(-1, -2));
        sheetUi.gap(actions, 10);

        TextView agree = sheetUi.primary(L10n.tr("同意并继续"), () -> {
            if (!policyAccepted[0] || !policy.available) return;
            dismiss();
            accepted.run();
        });
        agree.setEnabled(false);
        agree.setAlpha(0.45f);
        actions.addView(agree, sheetUi.size(-1, 48));
        checkRow.setOnClickListener(v -> {
            policyAccepted[0] = !policyAccepted[0];
            checkBadge.setColor(policyAccepted[0] ? Color.WHITE : Color.TRANSPARENT);
            checkBadge.setBackground(policyAccepted[0] ? filled : ring);
            boolean enabled = policyAccepted[0] && policy.available;
            agree.setEnabled(enabled);
            agree.setAlpha(enabled ? 1f : 0.45f);
        });
        sheetUi.gap(actions, 8);
        TextView decline = sheetUi.tonalButton(L10n.tr("暂不同意"), sheetUi.secondary, this::dismiss);
        actions.addView(decline, sheetUi.size(-1, 48));

        shadowWrap.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout container = new FrameLayout(activity);
        container.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        container.addView(shadowWrap, new FrameLayout.LayoutParams(-1, -1));
        setContentView(container);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.32f);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    @Override
    public void show() {
        super.show();
        updateSize();
        if (ValueAnimator.areAnimatorsEnabled()) {
            shadowWrap.setAlpha(0f);
            shadowWrap.setTranslationY(ui.dp(48));
            shadowWrap.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(SPRING_IN).start();
        }
    }

    void updateSize() {
        android.content.res.Configuration configuration = activity.getResources().getConfiguration();
        boolean wide = configuration.screenWidthDp >= 600;
        Window window = getWindow();
        if (window != null) {
            window.setLayout(
                    wide ? ui.dp(Math.min(640, configuration.screenWidthDp - 48)) : -1,
                    Math.min(ui.dp(760), Math.round(ui.dp(configuration.screenHeightDp) * 0.9f)));
            window.setGravity(wide ? Gravity.CENTER : Gravity.BOTTOM);
        }
    }
}
