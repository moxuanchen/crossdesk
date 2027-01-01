package cn.crossdesk.mobile.input;

import android.content.SharedPreferences;

/** [custom] Shared pointer gain for global defaults and per-device profiles. */
public final class PointerSensitivity {
    public static final String KEY = "pointerSensitivityPercent";
    public static final int MINIMUM = 25, MAXIMUM = 300, STEP = 5, DEFAULT = 100;

    public static int normalize(int percent) {
        if (percent < MINIMUM || percent > MAXIMUM) return DEFAULT;
        return MINIMUM + Math.round((percent - MINIMUM) / (float) STEP) * STEP;
    }

    public static int read(SharedPreferences preferences) {
        try {
            return normalize(preferences.getInt(KEY, DEFAULT));
        } catch (ClassCastException error) {
            return DEFAULT;
        }
    }

    public static void save(SharedPreferences preferences, int percent) {
        preferences.edit().putInt(KEY, normalize(percent)).apply();
    }

    private PointerSensitivity() {}
}
