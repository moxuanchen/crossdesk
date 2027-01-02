package cn.crossdesk.mobile.ui;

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
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.R;
import cn.crossdesk.mobile.settings.PrivacyPolicyDocument;

/**
 * Explicit agreement is required; refusal dismisses only the current visit.
 * [custom] FlClash SnapSheet aesthetics: 38dp floating superellipse, elevated dark scheme,
 * 32% modal scrim, and full-pill primary/neutral actions.
 */
public final class PrivacyConsentDialog extends Dialog {
    private static final PathInterpolator SPRING_IN = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final Activity activity;
    private final MobileUi ui;
    private final FrameLayout shadowWrap;

    public PrivacyConsentDialog(Activity activity, MobileUi ui, Runnable accepted) {
        this(activity, ui, new PrivacyPolicyDocument(activity), accepted);
    }

    public PrivacyConsentDialog(Activity activity, MobileUi ui, PrivacyPolicyDocument policy, Runnable accepted) {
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

        CheckBox hasReadPolicy = new CheckBox(activity);
        hasReadPolicy.setText(L10n.tr("我已阅读并同意《隐私政策》"));
        hasReadPolicy.setTextColor(sheetUi.ink);
        hasReadPolicy.setTextSize(14);
        hasReadPolicy.setMinHeight(sheetUi.dp(46));
        hasReadPolicy.setButtonTintList(null);
        android.graphics.drawable.StateListDrawable checkStates = new android.graphics.drawable.StateListDrawable();
        checkStates.addState(new int[]{android.R.attr.state_checked},
                new CircleCheckDrawable(sheetUi.dp(22), sheetUi.primaryFill, true, sheetUi.density));
        checkStates.addState(new int[]{},
                new CircleCheckDrawable(sheetUi.dp(22), sheetUi.mutedIcon, false, sheetUi.density));
        hasReadPolicy.setButtonDrawable(checkStates);
        hasReadPolicy.setPaddingRelative(sheetUi.dp(10), 0, 0, 0);
        hasReadPolicy.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, sheetUi.dp(12), false, sheetUi.dark));
        actions.addView(hasReadPolicy, sheetUi.size(-1, -2));
        sheetUi.gap(actions, 10);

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
        sheetUi.gap(actions, 8);
        TextView decline = sheetUi.tonalButton(L10n.tr("暂不同意"), sheetUi.secondary, this::dismiss);
        actions.addView(decline, sheetUi.size(-1, 48));

        shadowWrap.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout container = new FrameLayout(activity);
        final int basePad = ui.dp(8);
        container.setPadding(basePad, basePad, basePad, basePad);
        container.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = basePad, top = basePad, right = basePad, bottom = basePad;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                left += bars.left;
                top += bars.top;
                right += bars.right;
                bottom += bars.bottom;
            } else {
                left += insets.getSystemWindowInsetLeft();
                top += insets.getSystemWindowInsetTop();
                right += insets.getSystemWindowInsetRight();
                bottom += insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });
        container.addView(shadowWrap, new FrameLayout.LayoutParams(-1, -1));
        setContentView(container);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0);
            window.setDimAmount(0.32f);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    @Override
    public void show() {
        super.show();
        updateSize();
        if (ValueAnimator.areAnimatorsEnabled()) {
            shadowWrap.animate().cancel();
            shadowWrap.setAlpha(0f);
            shadowWrap.setTranslationY(ui.dp(48));
            shadowWrap.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(SPRING_IN).start();
        }
    }

    public void updateSize() {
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

    private static final class CircleCheckDrawable extends android.graphics.drawable.Drawable {
        private final int size;
        private final int color;
        private final boolean checked;
        private final float density;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path checkPath = new android.graphics.Path();

        public CircleCheckDrawable(int size, int color, boolean checked, float density) {
            this.size = size;
            this.color = color;
            this.checked = checked;
            this.density = density;
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) * 0.5f;
            if (checked) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawCircle(cx, cy, r, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(2f * density);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                checkPath.reset();
                checkPath.moveTo(cx - r * 0.42f, cy + r * 0.02f);
                checkPath.lineTo(cx - r * 0.12f, cy + r * 0.34f);
                checkPath.lineTo(cx + r * 0.44f, cy - r * 0.28f);
                canvas.drawPath(checkPath, paint);
            } else {
                float stroke = Math.max(1f, 1.5f * density);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(color);
                canvas.drawCircle(cx, cy, r - stroke * 0.5f, paint);
            }
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
