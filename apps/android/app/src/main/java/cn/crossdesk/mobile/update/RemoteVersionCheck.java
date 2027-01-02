package cn.crossdesk.mobile.update;

import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import cn.crossdesk.mobile.session.NativeSession;

/** One check per desktop session. State and completion callbacks run on main. */
public final class RemoteVersionCheck {
    public static final String NOTICE = "被控端版本过低，请升级到最新版本。";
    public static final String RELEASE_URL =
            "https://github.com/moxuanchen/crossdesk/releases/latest/download/version.json";
    private static final int MAX_HTTPS_REDIRECTS = 6;

    // [custom] Open an HTTPS URL following only HTTPS redirects (never downgrading to HTTP).
    public static HttpsURLConnection openFollowingHttpsRedirects(
            String urlString, int connectTimeoutMs, int readTimeoutMs) throws Exception {
        URL current = new URL(urlString);
        for (int hop = 0; hop <= MAX_HTTPS_REDIRECTS; hop++) {
            if (!"https".equalsIgnoreCase(current.getProtocol())) {
                throw new SecurityException("Non-HTTPS URL rejected");
            }
            HttpsURLConnection conn = (HttpsURLConnection) current.openConnection();
            boolean handoff = false;
            try {
                conn.setConnectTimeout(connectTimeoutMs);
                conn.setReadTimeout(readTimeoutMs);
                conn.setUseCaches(false);
                conn.setInstanceFollowRedirects(false);
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.isEmpty()) {
                        throw new IllegalStateException("Redirect missing Location header");
                    }
                    URL next = new URL(current, location);
                    if (!"https".equalsIgnoreCase(next.getProtocol())) {
                        throw new SecurityException("Redirect to non-HTTPS URL rejected");
                    }
                    current = next;
                    continue;
                }
                handoff = true;
                return conn;
            } finally {
                if (!handoff) conn.disconnect();
            }
        }
        throw new IllegalStateException("Too many HTTPS redirects");
    }
    public interface Cancellation { void cancel(); }
    public interface Fetcher { Cancellation fetch(Consumer<byte[]> completion); }

    private final Fetcher fetcher;
    private final Runnable notify;
    private boolean connected, receivedHostInfo, attempted;
    private String version = "";
    private long generation;
    private Cancellation request;

    public RemoteVersionCheck(Runnable notify) { this(ReleaseRequest::start, notify); }
    public RemoteVersionCheck(Fetcher fetcher, Runnable notify) {
        this.fetcher = fetcher;
        this.notify = notify;
    }

    public void connected() { connected = true; check(); }

    public void hostInfo(JSONObject info) {
        receivedHostInfo = true;
        Object value = info.opt("app_version");
        version = value instanceof String && NativeSession.nValidAppVersion((String)value)
                ? (String)value : "";
        check();
    }

    private void check() {
        if (!connected || !receivedHostInfo || attempted) return;
        attempted = true;
        // iOS treats missing/invalid peer versions as legacy, without a request.
        if (version.isEmpty()) { notify.run(); return; }
        long currentGeneration = generation;
        String currentVersion = version;
        request = fetcher.fetch(data -> {
            if (generation != currentGeneration || !connected) return;
            request = null;
            if (data != null && NativeSession.nHasAppUpdate(currentVersion, data)) notify.run();
        });
    }

    public void reset() {
        ++generation;
        connected = receivedHostInfo = attempted = false;
        version = "";
        if (request != null) request.cancel();
        request = null;
    }

    public static final class ReleaseRequest implements Cancellation, Runnable {
        private static final int MAX_BYTES = 256 * 1024;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Consumer<byte[]> completion;
        private final Runnable timeout = () -> finish(null);
        private volatile boolean cancelled;
        private HttpsURLConnection connection;

        private ReleaseRequest(Consumer<byte[]> completion) { this.completion = completion; }
        public static Cancellation start(Consumer<byte[]> completion) {
            ReleaseRequest request = new ReleaseRequest(completion);
            request.main.postDelayed(request.timeout, 15000);
            Thread worker = new Thread(request, "CrossDesk version check");
            worker.setDaemon(true);
            worker.start();
            return request;
        }

        @Override public void run() {
            byte[] result = null;
            HttpsURLConnection opened = null;
            try {
                // [custom] Follow HTTPS-only redirects for GitHub Releases latest manifest.
                opened = openFollowingHttpsRedirects(RELEASE_URL, 5000, 10000);
                synchronized (this) {
                    if (cancelled) return;
                    connection = opened;
                }
                if (opened.getResponseCode() == 200 && opened.getContentLengthLong() <= MAX_BYTES) {
                    try (InputStream input = opened.getInputStream();
                         ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[4096];
                        int count;
                        while (!cancelled && (count = input.read(buffer)) != -1) {
                            if (output.size() + count > MAX_BYTES) return;
                            output.write(buffer, 0, count);
                        }
                        if (!cancelled) result = output.toByteArray();
                    }
                }
            } catch (Exception ignored) {
                // A failed check is silent, as on iOS; it never interrupts control.
            } finally {
                if (opened != null) opened.disconnect();
                byte[] response = result;
                main.post(() -> finish(response));
            }
        }

        private void finish(byte[] response) {
            if (cancelled) return;
            cancel();
            completion.accept(response);
        }

        @Override public void cancel() {
            HttpsURLConnection active;
            synchronized (this) { cancelled = true; active = connection; connection = null; }
            main.removeCallbacks(timeout);
            if (active != null) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    Thread closer = new Thread(active::disconnect, "CrossDesk cancel version check");
                    closer.setDaemon(true);
                    closer.start();
                } else {
                    active.disconnect();
                }
            }
        }
    }
}
