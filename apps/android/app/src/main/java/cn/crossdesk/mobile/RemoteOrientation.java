package cn.crossdesk.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.provider.Settings;
import android.view.OrientationEventListener;

/**
 * [custom] Follows the system auto-rotate setting (SCREEN_ORIENTATION_FULL_USER) by default,
 * and supports a manual "Rotate Screen" action during sessions. When system auto-rotate is ON
 * and the user physically turns the device to match the manually chosen orientation, the temporary
 * lock releases back to SCREEN_ORIENTATION_FULL_USER so system auto-rotate seamlessly resumes.
 */
final class RemoteOrientation {
    private static final int TARGET_NONE = 0;
    private static final int TARGET_PORTRAIT = 1;
    private static final int TARGET_LANDSCAPE = 2;

    private int manualTarget = TARGET_NONE;
    private int alignedSamples = 0;
    private OrientationEventListener sensorListener;
    private Activity boundActivity;

    /* [upstream default] Per-profile autoRotate / lockedLandscape toggle removed in favor of manual rotate + system auto-rotate.
    private static final String AUTO_ROTATE = "autoRotate";
    private static final String LOCKED_LANDSCAPE = "lockedLandscape";
    static boolean enabled(SharedPreferences profile, SharedPreferences global) {
        return profile.getBoolean(AUTO_ROTATE, !global.getBoolean("autoLandscape", false));
    }
    */

    static void copyDefaults(SharedPreferences global, SharedPreferences.Editor profile) {
        // [custom] Orientation follows system auto-rotate setting; no per-device autoRotate lock to copy.
    }

    static boolean isLandscape(Activity activity) {
        return activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private static boolean systemAutoRotateEnabled(Context context) {
        try {
            return Settings.System.getInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void setOrientation(Activity activity, int orientation) {
        if (activity.getRequestedOrientation() != orientation) {
            activity.setRequestedOrientation(orientation);
        }
    }

    void rotateManually(Activity activity) {
        if (activity == null) return;
        boolean currentlyLandscape = isLandscape(activity);
        if (currentlyLandscape) {
            if (systemAutoRotateEnabled(activity)) {
                manualTarget = TARGET_PORTRAIT;
                alignedSamples = 0;
                setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
                startSensorWatch(activity);
            } else {
                // With system auto-rotate OFF, FULL_USER naturally returns to portrait.
                reset(activity);
            }
        } else {
            manualTarget = TARGET_LANDSCAPE;
            alignedSamples = 0;
            setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            startSensorWatch(activity);
        }
    }

    void apply(Activity activity, boolean fullScreenPhone) {
        if (activity == null) return;
        if (!fullScreenPhone) {
            reset(activity);
            return;
        }
        if (manualTarget == TARGET_LANDSCAPE) {
            setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            startSensorWatch(activity);
        } else if (manualTarget == TARGET_PORTRAIT) {
            if (systemAutoRotateEnabled(activity)) {
                setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
                startSensorWatch(activity);
            } else {
                reset(activity);
            }
        } else {
            stopSensorWatch();
            setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
        }
    }

    void reset(Activity activity) {
        manualTarget = TARGET_NONE;
        alignedSamples = 0;
        stopSensorWatch();
        if (activity != null) {
            setOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
        }
    }

    void resume(Activity activity) {
        if (manualTarget != TARGET_NONE && activity != null) {
            startSensorWatch(activity);
        }
    }

    void pause() {
        stopSensorWatch();
    }

    private void startSensorWatch(Activity activity) {
        stopSensorWatch();
        if (manualTarget == TARGET_NONE) return;
        boundActivity = activity;
        OrientationEventListener listener = new OrientationEventListener(activity.getApplicationContext()) {
            @Override
            public void onOrientationChanged(int orientation) {
                if (orientation == ORIENTATION_UNKNOWN || manualTarget == TARGET_NONE) return;
                Activity host = boundActivity;
                if (host == null || host.isFinishing() || host.isDestroyed()) {
                    stopSensorWatch();
                    return;
                }
                if (!systemAutoRotateEnabled(host)) {
                    alignedSamples = 0;
                    return;
                }
                boolean nearPortrait = (orientation <= 30 || orientation >= 330)
                        || (orientation >= 150 && orientation <= 210);
                boolean nearLandscape = (orientation >= 60 && orientation <= 120)
                        || (orientation >= 240 && orientation <= 300);
                boolean matchesTarget = (manualTarget == TARGET_PORTRAIT && nearPortrait)
                        || (manualTarget == TARGET_LANDSCAPE && nearLandscape);
                if (matchesTarget) {
                    if (++alignedSamples >= 3) {
                        host.runOnUiThread(() -> {
                            if (manualTarget == TARGET_NONE || host.isFinishing() || host.isDestroyed()) return;
                            manualTarget = TARGET_NONE;
                            alignedSamples = 0;
                            stopSensorWatch();
                            setOrientation(host, ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
                        });
                    }
                } else {
                    alignedSamples = 0;
                }
            }
        };
        if (listener.canDetectOrientation()) {
            sensorListener = listener;
            listener.enable();
        }
    }

    private void stopSensorWatch() {
        if (sensorListener != null) {
            sensorListener.disable();
            sensorListener = null;
        }
        boundActivity = null;
    }
}
