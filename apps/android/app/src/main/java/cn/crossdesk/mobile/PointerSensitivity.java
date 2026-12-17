package cn.crossdesk.mobile;

import android.content.SharedPreferences;

/** [custom] Shared pointer gain for global defaults and per-device profiles. */
final class PointerSensitivity {
    static final String KEY = "pointerSensitivityPercent";
    static final int MINIMUM = 25, MAXIMUM = 300, STEP = 5, DEFAULT = 100;

    static int normalize(int percent) {
        if (percent < MINIMUM || percent > MAXIMUM) return DEFAULT;
        return MINIMUM + Math.round((percent - MINIMUM) / (float) STEP) * STEP;
    }

    static int read(SharedPreferences preferences) {
        try {
            return normalize(preferences.getInt(KEY, DEFAULT));
        } catch (ClassCastException error) {
            return DEFAULT;
        }
    }

    static void save(SharedPreferences preferences, int percent) {
        preferences.edit().putInt(KEY, normalize(percent)).apply();
    }

    private PointerSensitivity() {}
}
