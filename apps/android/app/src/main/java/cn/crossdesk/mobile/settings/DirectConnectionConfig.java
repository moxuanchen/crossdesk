package cn.crossdesk.mobile.settings;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.InputFilter;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.ui.FlDialog;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlToastHost;
import cn.crossdesk.mobile.ui.MobileUi;

/** Custom IP-direct-only mode, default direct port, and endpoint parsing helpers. */
public final class DirectConnectionConfig {
    public static final String IP_DIRECT_ONLY = "ipDirectOnly";
    public static final String DIRECT_PORT = "directPort";
    public static final int DEFAULT_DIRECT_PORT = 52888;

    private DirectConnectionConfig() {}

    public static boolean isIpDirectOnly(SharedPreferences preferences) {
        return preferences != null && preferences.getBoolean(IP_DIRECT_ONLY, true);
    }

    public static int directPort(SharedPreferences preferences) {
        int value = preferences == null
                ? DEFAULT_DIRECT_PORT
                : preferences.getInt(DIRECT_PORT, DEFAULT_DIRECT_PORT);
        return value >= 1 && value <= 65535 ? value : DEFAULT_DIRECT_PORT;
    }

    public static boolean isValidPort(String portPart) {
        if (portPart == null || !portPart.matches("[0-9]{1,5}")) return false;
        int value = Integer.parseInt(portPart);
        return value >= 1 && value <= 65535;
    }

    public static String[] splitDirectEndpoint(String value) {
        if (value == null) return new String[]{"", ""};
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return new String[]{"", ""};
        if (trimmed.startsWith("[")) {
            int close = trimmed.indexOf(']');
            if (close > 1) {
                String hostPart = trimmed.substring(1, close);
                if (close + 1 == trimmed.length()) {
                    return new String[]{hostPart, ""};
                }
                if (close + 1 < trimmed.length() && trimmed.charAt(close + 1) == ':') {
                    String portPart = trimmed.substring(close + 2);
                    // Preserve malformed port suffix so callers reject it rather than silently dropping it.
                    return new String[]{hostPart, portPart};
                }
                return new String[]{trimmed, ""};
            }
            return new String[]{trimmed, ""};
        }
        int colon = trimmed.indexOf(':');
        if (colon > 0 && trimmed.indexOf(':', colon + 1) < 0) {
            // Preserve the port suffix even when malformed so callers reject it explicitly.
            return new String[]{trimmed.substring(0, colon), trimmed.substring(colon + 1)};
        }
        return new String[]{trimmed, ""};
    }

    public static void showPortDialog(MainActivity activity, MobileUi ui, SharedPreferences preferences,
                               IntConsumer onSaved) {
        MobileUi dialogUi = ui.elevated();
        LinearLayout body = activity.column();
        EditText input = activity.field(dialogUi, String.valueOf(DEFAULT_DIRECT_PORT), InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        input.setFontFeatureSettings("tnum");
        int currentPort = directPort(preferences);
        input.setText(String.valueOf(currentPort));
        input.setSelectAllOnFocus(true);
        body.addView(input, ui.size(-1, 46));
        ui.gap(body, 8);
        TextView hint = activity.text(L10n.tr("未填写端口时使用此值（1–65535）。"), 12, false);
        hint.setTextColor(ui.secondary);
        hint.setLineSpacing(activity.dp(3), 1f);
        body.addView(hint);
        if (currentPort != DEFAULT_DIRECT_PORT) {
            ui.gap(body, 8);
            TextView reset = ui.action(L10n.tr("恢复默认"), ui.blue, () -> {
                input.setText(String.valueOf(DEFAULT_DIRECT_PORT));
                input.setSelection(input.length());
            });
            reset.setTextSize(13);
            reset.setMinHeight(activity.dp(36));
            FlPressEffect.attachInk(reset, Color.TRANSPARENT, activity.dp(12), false, ui.dark);
            body.addView(reset, ui.size(-1, 36));
        }
        final Dialog[] holder = {null};
        Runnable submitDirectPort = () -> {
            String raw = input.getText().toString().trim();
            int value;
            try { value = raw.isEmpty() ? DEFAULT_DIRECT_PORT : Integer.parseInt(raw); }
            catch (NumberFormatException error) { value = -1; }
            if (value < 1 || value > 65535) {
                input.setError(L10n.tr("请输入 1–65535 范围内的端口"));
                input.requestFocus();
                return;
            }
            preferences.edit().putInt(DIRECT_PORT, value).apply();
            if (holder[0] != null) holder[0].dismiss();
            activity.showToast(L10n.tr("默认直连端口") + " · " + value, FlToastHost.Tone.SUCCESS);
            onSaved.accept(value);
        };
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                submitDirectPort.run();
                return true;
            }
            return false;
        });
        holder[0] = new FlDialog(ui)
                .title(L10n.tr("默认直连端口"))
                .view(body)
                .focusInput(input)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("保存"), FlDialog.ButtonTone.PRIMARY, false, submitDirectPort).show();
    }
}
