package cn.crossdesk.mobile.input;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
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
        heading.addView(ui.text(L10n.tr("指针灵敏度"), 13, true), new LayoutParams(0, -2, 1));
        TextView value = ui.text("", 13, true);
        value.setTextColor(ui.blue);
        value.setFontFeatureSettings("tnum");
        heading.addView(value);
        addView(heading);

        slider = new SeekBar(ui.context);
        slider.setMax((PointerSensitivity.MAXIMUM - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
        slider.setKeyProgressIncrement(1);
        slider.setSplitTrack(false);
        android.graphics.drawable.Drawable track = ui.background(ui.inset, 4);
        android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(
                ui.background(ui.blue, 4), android.view.Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable progressLayers = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{track, fill});
        progressLayers.setId(0, android.R.id.background);
        progressLayers.setId(1, android.R.id.progress);
        progressLayers.setLayerHeight(0, ui.dp(6));
        progressLayers.setLayerHeight(1, ui.dp(6));
        progressLayers.setLayerGravity(0, android.view.Gravity.CENTER_VERTICAL);
        progressLayers.setLayerGravity(1, android.view.Gravity.CENTER_VERTICAL);
        slider.setProgressDrawable(progressLayers);
        android.graphics.drawable.GradientDrawable thumb = new android.graphics.drawable.GradientDrawable();
        thumb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        thumb.setSize(ui.dp(22), ui.dp(22));
        thumb.setColor(android.graphics.Color.WHITE);
        thumb.setStroke(Math.max(1, ui.dp(1)), ui.dark ? 0x33000000 : 0x22000000);
        slider.setThumb(thumb);
        slider.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        slider.setContentDescription(L10n.tr("指针灵敏度"));
        slider.setProgress((PointerSensitivity.read(preferences) - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
        addView(slider, ui.size(-1, 48));
        value.setText(String.format(Locale.getDefault(), "%.2f×", PointerSensitivity.read(preferences) / 100f));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = PointerSensitivity.MINIMUM + progress * PointerSensitivity.STEP;
                value.setText(String.format(Locale.getDefault(), "%.2f×", percent / 100f));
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
        TextView reset = ui.action(L10n.tr("恢复默认"), ui.blue, () -> {
            slider.setProgress((PointerSensitivity.DEFAULT - PointerSensitivity.MINIMUM) / PointerSensitivity.STEP);
            PointerSensitivity.save(preferences, PointerSensitivity.DEFAULT);
        });
        reset.setTextSize(13);
        reset.setMinHeight(ui.dp(44));
        addView(reset, ui.size(-1, 44));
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
