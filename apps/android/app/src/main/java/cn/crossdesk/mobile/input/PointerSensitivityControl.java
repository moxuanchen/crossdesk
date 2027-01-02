package cn.crossdesk.mobile.input;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.IntConsumer;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.ui.MobileUi;

/** [custom] Same gain picker in settings and the live session menu. */
@android.annotation.SuppressLint("ViewConstructor")
public final class PointerSensitivityControl extends LinearLayout {
    private final SharedPreferences preferences;
    private final SeekBar slider;
    private boolean trackingTouch;

    public PointerSensitivityControl(MobileUi ui, SharedPreferences preferences, IntConsumer changed) {
        super(ui.context);
        this.preferences = preferences;
        setOrientation(VERTICAL);
        LinearLayout heading = ui.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(ui.text(L10n.tr("指针灵敏度"), 13, true), new LayoutParams(0, -2, 1));
        TextView reset = ui.action(L10n.tr("恢复默认"), ui.blue, () -> {});
        reset.setTextSize(12);
        reset.setMinHeight(ui.dp(32));
        reset.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        heading.addView(reset, ui.size(-2, 32));
        TextView value = ui.text("", 13, true);
        value.setTextColor(ui.blue);
        value.setFontFeatureSettings("tnum");
        heading.addView(value);
        addView(heading);

        slider = new SeekBar(ui.context);
        reset.setOnClickListener(v -> {
            slider.setProgress((PointerSensitivity.DEFAULT - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
            PointerSensitivity.save(preferences, PointerSensitivity.DEFAULT);
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        });
        slider.setMax((PointerSensitivity.MAXIMUM - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
        slider.setKeyProgressIncrement(1);
        slider.setSplitTrack(false);
        android.graphics.drawable.Drawable track = ui.background(ui.inset, 4);
        android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(
                ui.background(ui.blue, 4), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable progressLayers = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{track, fill});
        progressLayers.setId(0, android.R.id.background);
        progressLayers.setId(1, android.R.id.progress);
        progressLayers.setLayerHeight(0, ui.dp(6));
        progressLayers.setLayerHeight(1, ui.dp(6));
        progressLayers.setLayerGravity(0, Gravity.CENTER_VERTICAL);
        progressLayers.setLayerGravity(1, Gravity.CENTER_VERTICAL);
        slider.setProgressDrawable(progressLayers);
        android.graphics.drawable.GradientDrawable thumb = new android.graphics.drawable.GradientDrawable();
        thumb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        thumb.setSize(ui.dp(22), ui.dp(22));
        thumb.setColor(android.graphics.Color.WHITE);
        thumb.setStroke(Math.max(1, ui.dp(1)), ui.dark ? 0x33000000 : 0x22000000);
        slider.setThumb(thumb);
        slider.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        slider.setContentDescription(L10n.tr("指针灵敏度"));
        int initial = PointerSensitivity.read(preferences);
        slider.setProgress((initial - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
        addView(slider, ui.size(-1, 48));
        value.setText(String.format(Locale.getDefault(), "%.2f×", initial / 100f));
        reset.setVisibility(initial == PointerSensitivity.DEFAULT ? View.GONE : View.VISIBLE);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = PointerSensitivity.MINIMUM + progress * PointerSensitivity.STEP;
                value.setText(String.format(Locale.getDefault(), "%.2f×", percent / 100f));
                reset.setVisibility(percent == PointerSensitivity.DEFAULT ? View.GONE : View.VISIBLE);
                if (fromUser && percent == PointerSensitivity.DEFAULT) {
                    bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                changed.accept(percent);
                // Keyboard and accessibility changes have no touch-stop callback.
                if (!trackingTouch) PointerSensitivity.save(preferences, percent);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { trackingTouch = true; }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                trackingTouch = false;
                PointerSensitivity.save(preferences, PointerSensitivity.MINIMUM + bar.getProgress() * PointerSensitivity.STEP);
            }
        });

        TextView hint = ui.text(L10n.tr("按滑动距离比例移动光标，放大画面可精细定位。"), 12, false);
        hint.setTextColor(ui.secondary);
        addView(hint);
    }

    @Override protected void onDetachedFromWindow() {
        // A rebuilt menu can detach the picker before Android delivers touch-up.
        if (trackingTouch) {
            trackingTouch = false;
            PointerSensitivity.save(preferences, PointerSensitivity.MINIMUM + slider.getProgress() * PointerSensitivity.STEP);
        }
        super.onDetachedFromWindow();
    }
}
