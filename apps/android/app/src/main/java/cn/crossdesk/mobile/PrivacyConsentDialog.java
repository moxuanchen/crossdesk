package cn.crossdesk.mobile;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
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
        super(activity);
        this.activity = activity;
        this.ui = ui;
        MobileUi sheetUi = ui.elevated();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCancelable(false);
        setCanceledOnTouchOutside(false);

        int cornerPx = ui.dp(34);
        shadowWrap = new FrameLayout(activity);
        shadowWrap.setClipChildren(false);
        shadowWrap.setClipToPadding(false);
        shadowWrap.setBackground(new SuperellipseDrawable.Shadow(
                cornerPx, SuperellipseDrawable.Shadow.Level.E2, ui.dark, ui.density));

        LinearLayout sheet = sheetUi.column();
        sheet.setBackground(new SuperellipseDrawable(sheetUi.page, cornerPx));
        SuperellipseDrawable.clipView(sheet, cornerPx);

        TextView title = sheetUi.text(L10n.tr("隐私政策"), 18, true);
        title.setGravity(Gravity.CENTER);
        sheet.addView(title, sheetUi.size(-1, 58));
        sheetUi.divider(sheet);
        sheet.addView(policy.view(sheetUi), new LinearLayout.LayoutParams(-1, 0, 1));
        sheetUi.divider(sheet);

        LinearLayout actions = sheetUi.column();
        actions.setPadding(sheetUi.dp(20), sheetUi.dp(12), sheetUi.dp(20), sheetUi.dp(16));
        sheet.addView(actions);

        CheckBox hasReadPolicy = new CheckBox(activity);
        hasReadPolicy.setText(L10n.tr("我已阅读并同意《隐私政策》"));
        hasReadPolicy.setTextColor(sheetUi.ink);
        hasReadPolicy.setTextSize(14);
        hasReadPolicy.setMinHeight(sheetUi.dp(44));
        actions.addView(hasReadPolicy, sheetUi.size(-1, -2));
        sheetUi.gap(actions, 12);

        TextView agree = sheetUi.primary(L10n.tr("同意并继续"), () -> {
            if (!hasReadPolicy.isChecked() || !policy.available) return;
            dismiss();
            accepted.run();
        });
        agree.setEnabled(false);
        agree.setAlpha(0.45f);
        actions.addView(agree, sheetUi.size(-1, 48));
        hasReadPolicy.setOnCheckedChangeListener((button, checked) -> {
            boolean enabled = checked && policy.available;
            agree.setEnabled(enabled);
            agree.setAlpha(enabled ? 1f : 0.45f);
        });
        sheetUi.gap(actions, 10);
        TextView decline = sheetUi.tonalButton(L10n.tr("暂不同意"), sheetUi.secondary, this::dismiss);
        actions.addView(decline, sheetUi.size(-1, 46));

        shadowWrap.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout container = new FrameLayout(activity);
        container.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        container.addView(shadowWrap, new FrameLayout.LayoutParams(-1, -1));
        setContentView(container);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.32f);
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
