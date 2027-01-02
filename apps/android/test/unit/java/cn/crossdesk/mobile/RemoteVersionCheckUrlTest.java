package cn.crossdesk.mobile;

import org.junit.Test;
import cn.crossdesk.mobile.update.RemoteVersionCheck;
import static org.junit.Assert.*;

/** Security/exception tests for RemoteVersionCheck HTTPS enforcement. */
public class RemoteVersionCheckUrlTest {
    @Test(expected = SecurityException.class)
    public void rejectsPlainHttpUrl() throws Exception {
        RemoteVersionCheck.openFollowingHttpsRedirects("http://example.com/version.json", 1000, 1000);
    }

    @Test(expected = SecurityException.class)
    public void rejectsFileSchemeUrl() throws Exception {
        RemoteVersionCheck.openFollowingHttpsRedirects("file:///etc/passwd", 1000, 1000);
    }

    @Test
    public void releaseUrlPointsToCustomRepoLatestManifest() {
        assertTrue(RemoteVersionCheck.RELEASE_URL.startsWith("https://github.com/moxuanchen/crossdesk/"));
        assertTrue(RemoteVersionCheck.RELEASE_URL.endsWith("/releases/latest/download/version.json"));
    }
}
