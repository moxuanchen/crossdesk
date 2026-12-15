package cn.crossdesk.mobile;

import java.nio.charset.StandardCharsets;
import java.util.function.BiFunction;
import org.json.JSONObject;

/** Main-thread local-app update checker supporting manual GitHub Releases verification. */
final class AppUpdateChecker {
    enum Status { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, FAILED }

    static final String ALLOWED_DOWNLOAD_ORIGIN =
            "https://github.com/moxuanchen/crossdesk/releases/download/";
    private static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;

    static final class ReleasePackage {
        final String version;
        final String url;
        final String filename;
        final String sha256;
        final long size;

        ReleasePackage(String version, String url, String filename, String sha256, long size) {
            this.version = version;
            this.url = url;
            this.filename = filename;
            this.sha256 = sha256;
            this.size = size;
        }

        boolean isValid() {
            return version != null && !version.isEmpty()
                    && isAllowedDownloadUrl(url, filename)
                    && filename != null && filename.endsWith(".apk")
                    && sha256 != null && sha256.matches("[0-9a-f]{64}")
                    && size > 0 && size <= MAX_PACKAGE_BYTES;
        }
    }

    private final String currentVersion;
    private final RemoteVersionCheck.Fetcher fetcher;
    private final BiFunction<String, byte[], String> compare;
    private final Runnable changed;
    private RemoteVersionCheck.Cancellation request;
    private boolean enabled;
    private long generation;
    Status status = Status.IDLE;
    String availableVersion = "";
    ReleasePackage availablePackage = null;

    AppUpdateChecker(String currentVersion, Runnable changed) {
        this(currentVersion, RemoteVersionCheck.ReleaseRequest::start,
                NativeSession::nCheckMobileUpdate, changed);
    }

    AppUpdateChecker(String currentVersion, RemoteVersionCheck.Fetcher fetcher,
                     BiFunction<String, byte[], String> compare, Runnable changed) {
        this.currentVersion = currentVersion; this.fetcher = fetcher;
        this.compare = compare;
        this.changed = changed;
    }

    boolean updateAvailable() { return !availableVersion.isEmpty(); }

    void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (enabled) { checkNow(); return; }
        cancelPending();
        changed.run();
    }

    void cancelPending() {
        ++generation;
        if (request != null) request.cancel();
        request = null;
        if (status == Status.CHECKING) {
            status = updateAvailable() ? Status.AVAILABLE : Status.IDLE;
        }
    }

    // [custom] Trigger a strictly manual check without enabling automatic background checks.
    void checkManual() {
        enabled = true;
        checkNow();
    }

    void checkNow() {
        if (!enabled || status == Status.CHECKING) return;
        status = Status.CHECKING;
        changed.run();
        long token = ++generation;
        request = fetcher.fetch(data -> {
            if (!enabled || token != generation) return;
            request = null;
            String result = data == null ? null : compare.apply(currentVersion, data);
            if (result == null) {
                status = Status.FAILED;
            } else if (result.isEmpty()) {
                availableVersion = "";
                availablePackage = null;
                status = Status.UP_TO_DATE;
            } else {
                String text = new String(data, StandardCharsets.UTF_8).trim();
                if (text.startsWith("{")) {
                    ReleasePackage parsed = parseVerifiedPackage(text, result);
                    if (parsed == null) {
                        availableVersion = "";
                        availablePackage = null;
                        status = Status.FAILED;
                    } else {
                        availableVersion = result;
                        availablePackage = parsed;
                        status = Status.AVAILABLE;
                    }
                } else {
                    // Mocked non-JSON test payload path.
                    availableVersion = result;
                    availablePackage = null;
                    status = Status.AVAILABLE;
                }
            }
            changed.run();
        });
    }

    static boolean isAllowedDownloadUrl(String url, String filename) {
        if (url == null || filename == null || filename.isEmpty()) return false;
        String suffix = "/" + filename;
        if (url.length() <= ALLOWED_DOWNLOAD_ORIGIN.length() + suffix.length()) return false;
        if (!url.startsWith(ALLOWED_DOWNLOAD_ORIGIN) || !url.endsWith(suffix)) return false;
        String tag = url.substring(ALLOWED_DOWNLOAD_ORIGIN.length(), url.length() - suffix.length());
        return !tag.isEmpty() && !tag.equals(".") && !tag.equals("..") && tag.matches("[0-9A-Za-z._-]+");
    }

    private static ReleasePackage parseVerifiedPackage(String manifestText, String expectedVersion) {
        try {
            JSONObject manifest = new JSONObject(manifestText);
            JSONObject downloads = manifest.optJSONObject("downloads");
            if (downloads == null) return null;
            JSONObject entry = downloads.optJSONObject("android-arm64");
            if (entry == null) return null;

            String publicKey = BuildConfig.UPDATE_PUBLIC_KEY;
            JSONObject source = entry;
            if (publicKey != null && publicKey.matches("[0-9a-f]{64}")) {
                JSONObject envelope = entry.optJSONObject("update");
                if (envelope == null) return null;
                String payload = envelope.optString("payload", "");
                String signature = envelope.optString("signature", "");
                if (payload.isEmpty() || !signature.matches("[0-9a-f]{128}")) return null;
                byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
                if (!NativeSession.nVerifyEd25519(payloadBytes, signature, publicKey)) {
                    return null;
                }
                source = new JSONObject(payload);
                if (source.optInt("schema", 0) != 1
                        || !"android-arm64".equals(source.optString("platform", ""))) {
                    return null;
                }
            }

            String url = source.optString("url", "");
            String filename = source.optString("filename", "");
            String sha256 = source.optString("sha256", "");
            long size = source.optLong("size", 0L);
            ReleasePackage pkg = new ReleasePackage(expectedVersion, url, filename, sha256, size);
            return pkg.isValid() ? pkg : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
