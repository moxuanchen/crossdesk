package cn.crossdesk.mobile.update;

import java.nio.charset.StandardCharsets;
import java.util.function.BiFunction;
import org.json.JSONObject;
import cn.crossdesk.mobile.BuildConfig;
import cn.crossdesk.mobile.session.NativeSession;

/** Main-thread local-app update checker supporting manual GitHub Releases verification. */
public final class AppUpdateChecker {
    public enum Status { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, FAILED }

    public static final String ALLOWED_DOWNLOAD_ORIGIN =
            "https://github.com/moxuanchen/crossdesk/releases/download/";
    private static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;

    public static final class ReleasePackage {
        public final String version;
        public final String url;
        public final String filename;
        public final String sha256;
        public final long size;

        public ReleasePackage(String version, String url, String filename, String sha256, long size) {
            this.version = version;
            this.url = url;
            this.filename = filename;
            this.sha256 = sha256;
            this.size = size;
        }

        public boolean isValid() {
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
    public Status status = Status.IDLE;
    public String availableVersion = "";
    public ReleasePackage availablePackage = null;

    public AppUpdateChecker(String currentVersion, Runnable changed) {
        this(currentVersion, RemoteVersionCheck.ReleaseRequest::start,
                NativeSession::nCheckMobileUpdate, changed);
    }

    public AppUpdateChecker(String currentVersion, RemoteVersionCheck.Fetcher fetcher,
                     BiFunction<String, byte[], String> compare, Runnable changed) {
        this.currentVersion = currentVersion; this.fetcher = fetcher;
        this.compare = compare;
        this.changed = changed;
    }

    public boolean updateAvailable() { return !availableVersion.isEmpty(); }

    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (enabled) { checkNow(); return; }
        cancelPending();
        changed.run();
    }

    public void cancelPending() {
        ++generation;
        if (request != null) request.cancel();
        request = null;
        if (status == Status.CHECKING) {
            status = updateAvailable() ? Status.AVAILABLE : Status.IDLE;
        }
    }

    // [custom] Trigger a strictly manual check without enabling automatic background checks.
    public void checkManual() {
        enabled = true;
        checkNow();
    }

    public void checkNow() {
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

    public static boolean isAllowedDownloadUrl(String url, String filename) {
        if (url == null || filename == null || filename.isEmpty()) return false;
        String suffix = "/" + filename;
        if (url.length() <= ALLOWED_DOWNLOAD_ORIGIN.length() + suffix.length()) return false;
        if (!url.startsWith(ALLOWED_DOWNLOAD_ORIGIN) || !url.endsWith(suffix)) return false;
        String tag = url.substring(ALLOWED_DOWNLOAD_ORIGIN.length(), url.length() - suffix.length());
        return !tag.isEmpty() && !tag.equals(".") && !tag.equals("..") && tag.matches("[0-9A-Za-z._-]+");
    }

    // Build dates are not part of the release identity. Normalize both the
    // native label (1.7.11-12) and the manifest version (1.7.11-12-20260101)
    // to the same base+patch form before comparing them.
    public static String releaseLabel(String version) {
        if (version == null) return "";
        String value = version.trim();
        if (value.startsWith("v") || value.startsWith("V")) value = value.substring(1);
        int end = 0;
        while (end < value.length()) {
            char c = value.charAt(end);
            if ((c >= '0' && c <= '9') || c == '.') end++;
            else break;
        }
        String base = value.substring(0, end);
        if (!base.matches("[0-9]+(?:\\.[0-9]+)*") || base.endsWith(".")) return "";
        String suffix = value.substring(end);
        if (!suffix.isEmpty() && suffix.charAt(0) != '-' && suffix.charAt(0) != '+') return "";
        int patch = 0;
        for (String token : suffix.split("[-+]")) {
            if (token.isEmpty()) continue;
            if (!token.matches("[0-9A-Za-z]+")) return "";
            if (token.matches("[0-9]{8}")) continue;
            if (token.matches("[0-9]{1,4}")) {
                patch = Integer.parseInt(token);
                break;
            }
        }
        return patch > 0 ? base + "-" + patch : base;
    }

    private static ReleasePackage parseVerifiedPackage(String manifestText, String expectedVersion) {
        try {
            String expectedLabel = releaseLabel(expectedVersion);
            if (expectedLabel.isEmpty()) return null;
            JSONObject manifest = new JSONObject(manifestText);
            JSONObject downloads = manifest.optJSONObject("downloads");
            if (downloads == null) return null;
            JSONObject entry = downloads.optJSONObject("android-arm64");
            if (entry == null) return null;
            if (!expectedLabel.equals(releaseLabel(entry.optString("version", "")))) return null;

            // Updates are fail-closed: a missing or malformed key must never
            // fall back to an unsigned manifest.
            String publicKey = BuildConfig.UPDATE_PUBLIC_KEY;
            if (publicKey == null || !publicKey.matches("[0-9a-f]{64}")) return null;
            JSONObject envelope = entry.optJSONObject("update");
            if (envelope == null) return null;
            String payload = envelope.optString("payload", "");
            String signature = envelope.optString("signature", "");
            if (payload.isEmpty() || !signature.matches("[0-9a-f]{128}")) return null;
            byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
            if (!NativeSession.nVerifyEd25519(payloadBytes, signature, publicKey)) {
                return null;
            }
            JSONObject source = new JSONObject(payload);
            if (source.optInt("schema", 0) != 1
                    || !"android-arm64".equals(source.optString("platform", ""))
                    || !expectedLabel.equals(releaseLabel(source.optString("version", "")))) {
                return null;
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
