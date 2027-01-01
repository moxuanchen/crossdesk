package cn.crossdesk.mobile.ui;

import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import cn.crossdesk.mobile.L10n;

public final class ThemeMode {
    public enum Choice {
        SYSTEM("system", "跟随系统主题"), LIGHT("light", "亮色"), DARK("dark", "暗色");

        public final String value, label;
        Choice(String value, String label) { this.value = value; this.label = label; }

        public boolean isDark(Configuration config) {
            return this == DARK || (this == SYSTEM &&
                    (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        }
    }

    private static final String KEY = "themeMode";
    public static final Choice[] CHOICES = Choice.values();

    public static Choice read(SharedPreferences preferences) {
        String value = preferences.getString(KEY, Choice.SYSTEM.value);
        for (Choice choice : CHOICES) if (choice.value.equals(value)) return choice;
        return Choice.SYSTEM;
    }

    public static void save(SharedPreferences preferences, Choice choice) {
        preferences.edit().putString(KEY, choice.value).apply();
    }

    // Android 12+ also uses the persisted per-app override for the starting window.
    public static void applyToSystem(Context context, Choice choice) {
        if (Build.VERSION.SDK_INT < 31) return;
        UiModeManager manager = context.getSystemService(UiModeManager.class);
        if (manager == null) return;
        manager.setApplicationNightMode(switch (choice) {
            case LIGHT -> UiModeManager.MODE_NIGHT_NO;
            case DARK -> UiModeManager.MODE_NIGHT_YES;
            case SYSTEM -> UiModeManager.MODE_NIGHT_AUTO;
        });
    }

    public static String[] labels() {
        String[] labels = new String[CHOICES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = L10n.tr(CHOICES[i].label);
        return labels;
    }

    private ThemeMode() {}
}
