package cn.crossdesk.mobile.update;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;
import cn.crossdesk.mobile.L10n;

/**
 * In-app APK downloader and verifier for overwrite upgrades.
 * Stores only one temporary APK in app private cache (cache/updates/update.apk)
 * and cleans up stale files automatically so no stray installers accumulate.
 */
public final class AppUpdateInstaller {
    public enum Status { IDLE, DOWNLOADING, VERIFYING, READY, FAILED }

    private static final long MAX_APK_BYTES = 512L * 1024 * 1024;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable changed;
    // Serializes generation changes, connection ownership and staged-file
    // replacement between the main thread and download workers.
    private final Object stateLock = new Object();

    public Status status = Status.IDLE;
    public int progress = 0;
    public String downloadedVersion = "";
    public String error = "";

    private volatile long generation = 0;
    private volatile boolean cancelled = false;
    private volatile HttpsURLConnection activeConnection = null;
    private File activePartial = null;
    private Context appContext = null;
    private boolean pendingInstallAfterPermission = false;

    public AppUpdateInstaller(Runnable changed) {
        this.changed = changed;
    }

    public static void cleanup(Context context) {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    public boolean isBusy() {
        return status == Status.DOWNLOADING || status == Status.VERIFYING;
    }

    public boolean isReadyFor(String version) {
        return status == Status.READY && version != null && !version.isEmpty()
                && version.equals(downloadedVersion);
    }

    public void resetIfVersionChanged(String version) {
        if (status == Status.READY && (version == null || !version.equals(downloadedVersion))) {
            status = Status.IDLE;
            progress = 0;
            downloadedVersion = "";
            error = "";
            changed.run();
        }
    }

    public void cancel() {
        HttpsURLConnection connection;
        File partial;
        boolean wasBusy = isBusy();
        synchronized (stateLock) {
            cancelled = true;
            ++generation;
            pendingInstallAfterPermission = false;
            connection = activeConnection;
            activeConnection = null;
            partial = activePartial;
            activePartial = null;
        }
        if (partial != null) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
        }
        if (wasBusy && appContext != null) {
            //noinspection ResultOfMethodCallIgnored
            UpdateFileProvider.stagedApk(appContext).delete();
        }
        if (connection != null) {
            Thread closer = new Thread(connection::disconnect, "CrossDesk update disconnect");
            closer.setDaemon(true);
            closer.start();
        }
        if (wasBusy) {
            status = Status.IDLE;
            progress = 0;
            error = "";
            changed.run();
        }
    }

    public void startDownload(Context context, AppUpdateChecker.ReleasePackage pkg, Runnable onReady) {
        if (pkg == null || !pkg.isValid() || isBusy()) return;
        if (pkg.size <= 0 || pkg.size > MAX_APK_BYTES) {
            status = Status.FAILED;
            error = L10n.tr("安装包大小异常，已中止下载");
            changed.run();
            return;
        }
        final Context appContext = context.getApplicationContext();
        final long token;
        final File partial;
        synchronized (stateLock) {
            token = ++generation;
            cancelled = false;
            cleanup(appContext);
            this.appContext = appContext;
            partial = new File(new File(appContext.getCacheDir(), "updates"),
                    "update-" + token + ".apk.part");
            activePartial = partial;
        }
        pendingInstallAfterPermission = false;
        status = Status.DOWNLOADING;
        progress = 0;
        downloadedVersion = "";
        error = "";
        changed.run();

        Thread worker = new Thread(() -> downloadWorker(appContext, pkg, token, partial, onReady),
                "CrossDesk APK download");
        worker.setDaemon(true);
        worker.start();
    }

    private void downloadWorker(Context context, AppUpdateChecker.ReleasePackage pkg,
                                long token, File partial, Runnable onReady) {
        File staged = UpdateFileProvider.stagedApk(context);
        HttpsURLConnection connection = null;
        try {
            if (!partial.getParentFile().exists() && !partial.getParentFile().mkdirs()) {
                throw new IllegalStateException("Cannot create update cache directory");
            }
            connection = RemoteVersionCheck.openFollowingHttpsRedirects(pkg.url, 15000, 30000);
            synchronized (stateLock) {
                if (cancelled || token != generation) return;
                activeConnection = connection;
            }

            int code = connection.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            long contentLength = connection.getContentLengthLong();
            if (contentLength > 0 && contentLength != pkg.size) {
                throw new IllegalStateException("Unexpected APK size");
            }

            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long received = 0;
            int lastReportedPercent = -1;
            long lastReportTime = 0;
            byte[] buffer = new byte[16384];
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(partial)) {
                int count;
                while (!cancelled && token == generation && (count = in.read(buffer)) != -1) {
                    received += count;
                    if (received > pkg.size) {
                        throw new IllegalStateException("Download exceeded expected size");
                    }
                    out.write(buffer, 0, count);
                    sha256.update(buffer, 0, count);
                    int percent = (int) Math.min(99L, (received * 100L) / pkg.size);
                    long now = System.currentTimeMillis();
                    if (percent != lastReportedPercent && (now - lastReportTime >= 150 || percent == 99)) {
                        lastReportedPercent = percent;
                        lastReportTime = now;
                        final int snapPercent = percent;
                        main.post(() -> {
                            if (token != generation || cancelled) return;
                            progress = snapPercent;
                            changed.run();
                        });
                    }
                }
            }
            if (cancelled || token != generation) {
                //noinspection ResultOfMethodCallIgnored
                partial.delete();
                return;
            }
            main.post(() -> {
                if (token != generation || cancelled) return;
                status = Status.VERIFYING;
                progress = 99;
                changed.run();
            });
            if (received != pkg.size) {
                throw new IllegalStateException("Incomplete APK download");
            }
            String actualHash = toLowerHex(sha256.digest());
            if (!actualHash.equals(pkg.sha256)) {
                throw new IllegalStateException("SHA-256 checksum mismatch");
            }
            synchronized (stateLock) {
                if (cancelled || token != generation) {
                    //noinspection ResultOfMethodCallIgnored
                    partial.delete();
                    return;
                }
                if (staged.exists() && !staged.delete()) {
                    throw new IllegalStateException("Cannot replace old staged APK");
                }
                if (!partial.renameTo(staged)) {
                    throw new IllegalStateException("Cannot stage verified APK");
                }
            }
            main.post(() -> {
                if (token != generation || cancelled) return;
                synchronized (stateLock) {
                    activeConnection = null;
                    activePartial = null;
                }
                status = Status.READY;
                progress = 100;
                downloadedVersion = pkg.version;
                error = "";
                changed.run();
                if (onReady != null) onReady.run();
            });
        } catch (Exception failure) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
            synchronized (stateLock) {
                if (token == generation && !cancelled) {
                    //noinspection ResultOfMethodCallIgnored
                    staged.delete();
                }
            }
            if (cancelled || token != generation) return;
            final String detail = failure.getMessage();
            main.post(() -> {
                if (token != generation || cancelled) return;
                synchronized (stateLock) {
                    activeConnection = null;
                    activePartial = null;
                }
                status = Status.FAILED;
                progress = 0;
                downloadedVersion = "";
                error = L10n.tr("下载或校验失败") + (detail != null && !detail.isEmpty() ? "：" + detail : "");
                changed.run();
            });
        } finally {
            synchronized (stateLock) {
                if (activeConnection == connection) activeConnection = null;
                if (activePartial == partial) activePartial = null;
            }
            if (connection != null) connection.disconnect();
        }
    }

    public void install(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        File staged = UpdateFileProvider.stagedApk(activity);
        if (!staged.isFile()) {
            status = Status.FAILED;
            downloadedVersion = "";
            error = L10n.tr("未找到已下载的安装包，请重新下载");
            changed.run();
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallAfterPermission = true;
            Toast.makeText(activity, L10n.tr("请先开启「允许来自此来源的应用」，返回后将自动继续覆盖安装"),
                    Toast.LENGTH_LONG).show();
            try {
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(settings);
            } catch (ActivityNotFoundException ignored) {
                pendingInstallAfterPermission = false;
                status = Status.FAILED;
                error = L10n.tr("无法打开系统安装权限设置，请在系统设置中手动授予安装未知应用权限");
                changed.run();
            }
            return;
        }
        pendingInstallAfterPermission = false;
        Uri uri = UpdateFileProvider.contentUri(activity);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, UpdateFileProvider.MIME_APK);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException failure) {
            status = Status.FAILED;
            error = L10n.tr("无法调起系统安装器");
            changed.run();
        }
    }

    public void onResume(Activity activity) {
        if (pendingInstallAfterPermission && status == Status.READY
                && activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallAfterPermission = false;
            install(activity);
        }
    }

    private static String toLowerHex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            out[2 * i] = digits[value >>> 4];
            out[2 * i + 1] = digits[value & 0x0F];
        }
        return new String(out);
    }
}
