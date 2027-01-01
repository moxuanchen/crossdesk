package cn.crossdesk.mobile.settings;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.files.FileUi;
import cn.crossdesk.mobile.input.PointerSensitivity;
import cn.crossdesk.mobile.input.PointerSensitivityControl;
import cn.crossdesk.mobile.input.VirtualMousePreference;
import cn.crossdesk.mobile.session.RemoteVideoSettings;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSnapSheet;
import cn.crossdesk.mobile.ui.FlSwitch;
import cn.crossdesk.mobile.ui.MobileUi;
import cn.crossdesk.mobile.ui.SegmentedControl;

/** Global and per-device session settings pages and profile selector sheet. */
public final class SessionSettingsUi {
    private SessionSettingsUi() {}

    public static void showProfileSelector(MainActivity activity, LinearLayout content, JSONObject device) {
        JSONArray recent = activity.history().list(activity.serverKey());
        if (recent.length() == 0) return;
        MobileUi ui = activity.ui();
        LinearLayout section = activity.section(content, L10n.tr("会话设置"));
        String global = L10n.tr("全局默认设置");
        String label = device == null ? global : RecentConnections.displayName(device);
        activity.link(section, label, "", () -> {
            List<String> labels = new ArrayList<>();
            List<JSONObject> devices = new ArrayList<>();
            labels.add(global);
            devices.add(null);
            for (int index = 0; index < recent.length(); index++) {
                JSONObject item = recent.optJSONObject(index);
                if (item == null || item.optString("id").isEmpty()) continue;
                String id = item.optString("id"), name = RecentConnections.displayName(item);
                labels.add(name.equals(id) ? id : name + " · " + id);
                devices.add(item);
            }
            MobileUi sheetUi = ui.elevated();
            LinearLayout body = sheetUi.column();
            body.setPadding(activity.dp(18), activity.dp(6), activity.dp(18), activity.dp(18));
            TextView heading = sheetUi.text(L10n.tr("会话设置"), 16, true);
            heading.setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(10));
            body.addView(heading);
            LinearLayout list = sheetUi.column();
            sheetUi.card(list, 20);
            final Dialog[] holder = {null};
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                boolean active = (device == null && idx == 0)
                        || (device != null && devices.get(idx) != null
                        && device.optString("id").equals(devices.get(idx).optString("id")));
                if (i > 0) sheetUi.divider(list);
                LinearLayout row = sheetUi.row();
                row.setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12));
                row.setMinimumHeight(activity.dp(48));
                FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
                TextView title = sheetUi.text(labels.get(idx), 14, active);
                title.setTextColor(active ? sheetUi.blue : sheetUi.ink);
                title.setSingleLine();
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                if (active) row.addView(sheetUi.icon("check", sheetUi.blue), ui.size(16, 16));
                row.setClickable(true);
                row.setFocusable(true);
                row.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    if (device == null && idx == 0) return;
                    if (idx == 0) activity.navigateBack();
                    else deviceSettings(activity, devices.get(idx));
                });
                list.addView(row);
            }
            body.addView(list);
            holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
        });
    }

    public static void deviceSettings(MainActivity activity, JSONObject device) {
        MobileUi ui = activity.ui();
        SharedPreferences preferences = activity.preferences();
        LinearLayout content = activity.formPage("device-settings", L10n.tr("会话设置"), activity::globalSessionSettings);
        showProfileSelector(activity, content, device);
        String deviceId = device.optString("id");
        activity.setSettingsDeviceId(deviceId);
        SharedPreferences profile = activity.history().deviceProfile(activity.serverKey(), deviceId);
        LinearLayout customCard = activity.section(content, "");
        LinearLayout customRow = activity.row();
        customRow.setPadding(activity.dp(16), activity.dp(12), activity.dp(14), activity.dp(12));
        customRow.setMinimumHeight(activity.dp(56));
        FlPressEffect.attachInk(customRow, Color.TRANSPARENT, 0, false, ui.dark);
        customRow.addView(activity.text(L10n.tr("使用设备专属设置"), 16, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch custom = new FlSwitch(ui);
        custom.setContentDescription(L10n.tr("使用设备专属设置"));
        custom.setChecked(profile.getBoolean("enabled", false));
        customRow.addView(custom);
        customRow.setClickable(true);
        customRow.setOnClickListener(v -> custom.performClick());
        customCard.addView(customRow);
        if (custom.isChecked()) sessionSettings(activity, content, profile);
        custom.setOnCheckedChangeListener((button, enabled) -> {
            SharedPreferences.Editor edit = profile.edit().clear();
            if (enabled) {
                edit.putBoolean("enabled", true);
                // New device profiles start with the current global pointer gain.
                edit.putInt(PointerSensitivity.KEY, PointerSensitivity.read(preferences));
                for (String key : new String[]{"relativeMouse", VirtualMousePreference.KEY,
                        VirtualMousePreference.FIXED_POINTER_KEY, VirtualMousePreference.INVERT_WHEEL_KEY,
                        "gameMode", "nativeTouch", MainActivity.FIXED_PICTURE}) {
                    if (preferences.contains(key)) edit.putBoolean(key, preferences.getBoolean(key, false));
                }
                for (String key : new String[]{"videoPreference", RemoteVideoSettings.DEFAULT_QUALITY,
                        RemoteVideoSettings.DEFAULT_FRAME_RATE}) {
                    if (preferences.contains(key)) edit.putInt(key, preferences.getInt(key, 0));
                }
            }
            edit.apply();
            deviceSettings(activity, device);
        });
    }

    public static void sessionSettings(MainActivity activity, LinearLayout content, SharedPreferences defaults) {
        MobileUi ui = activity.ui();
        VirtualMousePreference virtualMousePreference = new VirtualMousePreference(defaults);
        LinearLayout mouse = activity.section(content, L10n.tr("鼠标控制"), MobileUi.SETTINGS_CARD_RADIUS);
        mouse.setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(10));
        // Fixed relative touchpad mode labeled "鼠标指针" (no toggle button); finger and stylus share the same cursor sliding behavior.
        LinearLayout modeRow = activity.row();
        modeRow.addView(activity.text(L10n.tr("控制模式"), 13, true), new LinearLayout.LayoutParams(0, -2, 1));
        modeRow.addView(ui.chip(L10n.tr("鼠标指针"), ui.primaryFill, FileUi.tint(ui.primaryFill), ui.primaryFill));
        mouse.addView(modeRow, ui.size(-1, -2));
        TextView gestureHint = activity.text(
                L10n.tr("单指或手写笔轻点左击，滑动移动光标，长按后拖动。双指轻点右击，滑动滚动，捏合缩放。放大后三指平移画面。"),
                12, false);
        gestureHint.setTextColor(ui.secondary);
        gestureHint.setLineSpacing(activity.dp(3), 1f);
        gestureHint.setPadding(activity.dp(2), activity.dp(8), activity.dp(2), 0);
        mouse.addView(gestureHint);
        // Use the same picker and stored percentage as the live session menu.
        ui.gap(mouse, 12);
        mouse.addView(new PointerSensitivityControl(ui, defaults, percent -> {}), ui.size(-1, -2));
        ui.gap(mouse, 12);
        mouse.addView(activity.text(L10n.tr("虚拟鼠标"), 13, true));
        ui.gap(mouse, 6);
        mouse.addView(activity.segments(new String[]{L10n.tr("显示"), L10n.tr("隐藏")},
                virtualMousePreference.visible() ? 0 : 1, true,
                index -> virtualMousePreference.setVisible(index == 0)));
        ui.gap(mouse, 6);
        addModeSwitch(activity, mouse, L10n.tr("翻转滚轮方向"), defaults, VirtualMousePreference.INVERT_WHEEL_KEY, false);
        LinearLayout panning = activity.section(content, L10n.tr("光标贴边时画面行为"),
                MobileUi.SETTINGS_CARD_RADIUS, L10n.tr("放大后可用三指拖动画面。"));
        panning.setPadding(activity.dp(12), activity.dp(10), activity.dp(12), activity.dp(10));
        SegmentedControl edgeMode = activity.segments(new String[]{L10n.tr("自动平移"), L10n.tr("保持原位")},
                defaults.getBoolean(MainActivity.FIXED_PICTURE, false) ? 1 : 0, true,
                index -> defaults.edit().putBoolean(MainActivity.FIXED_PICTURE, index == 1).apply());
        edgeMode.enableSliding();
        panning.addView(edgeMode);
        LinearLayout picture = activity.section(content, L10n.tr("画面偏好"), MobileUi.SETTINGS_CARD_RADIUS);
        picture.setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12));
        int preference = Math.max(0, Math.min(2, defaults.getInt("videoPreference", 1)));
        picture.addView(activity.text(L10n.tr("偏好模式"), 13, true));
        ui.gap(picture, 6);
        picture.addView(activity.segments(RemoteVideoSettings.preferences(), preference, true,
                index -> defaults.edit().putInt("videoPreference", index).apply()));
        ui.gap(picture, 12);
        picture.addView(activity.text(L10n.tr("画面质量"), 13, true));
        ui.gap(picture, 6);
        RemoteVideoSettings videoDefaults = activity.loadVideoDefaults(defaults);
        String[] qualities = {L10n.tr("低"), L10n.tr("中"), L10n.tr("高")};
        int recommended = videoDefaults.recommendedQuality;
        qualities[recommended] = L10n.format("{0}（推荐）", qualities[recommended]);
        SegmentedControl qualityPicker = activity.segments(qualities, videoDefaults.selection.quality, true,
                index -> defaults.edit().putInt(RemoteVideoSettings.DEFAULT_QUALITY, index).apply());
        TextView recommendedChoice = (TextView) qualityPicker.getChildAt(recommended);
        recommendedChoice.setSingleLine(false);
        recommendedChoice.setMaxLines(2);
        picture.addView(qualityPicker);
        ui.gap(picture, 12);
        picture.addView(activity.text(L10n.tr("画面采集帧率"), 13, true));
        ui.gap(picture, 6);
        List<Integer> rates = Arrays.asList(30, 60, 120, 144);
        picture.addView(activity.segments(new String[]{"30 fps", "60 fps", "120 fps", "144 fps"},
                rates.indexOf(videoDefaults.selection.frameRate), true,
                index -> defaults.edit().putInt(RemoteVideoSettings.DEFAULT_FRAME_RATE, rates.get(index)).apply()));
        ui.gap(content, 14);
    }

    private static void addModeSwitch(MainActivity activity, LinearLayout section, String label,
                                      SharedPreferences defaults, String key, boolean defaultValue) {
        MobileUi ui = activity.ui();
        LinearLayout item = activity.row();
        item.setPadding(activity.dp(4), activity.dp(9), activity.dp(4), activity.dp(9));
        item.setMinimumHeight(activity.dp(46));
        FlPressEffect.attachInk(item, Color.TRANSPARENT, activity.dp(12), false, ui.dark);
        item.addView(activity.text(label, 14, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch toggle = new FlSwitch(ui);
        toggle.setContentDescription(label);
        toggle.setChecked(defaults.getBoolean(key, defaultValue));
        toggle.setOnCheckedChangeListener((button, checked) -> defaults.edit().putBoolean(key, checked).apply());
        item.addView(toggle);
        item.setClickable(true);
        item.setOnClickListener(v -> toggle.performClick());
        section.addView(item, ui.size(-1, -2));
    }
}
