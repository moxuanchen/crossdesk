package cn.crossdesk.mobile;

import org.junit.Test;
import cn.crossdesk.mobile.session.RemoteNetworkStatistics;
import static org.junit.Assert.*;

/** Regression and stress tests for RemoteNetworkStatistics formatting and window pruning. */
public class NetworkStatisticsRegressionTest {
    @Test
    public void formatsEdgeBitrateLossAndLatencyValues() {
        assertEquals("—", RemoteNetworkStatistics.bitrate(-1));
        assertEquals("0 bps", RemoteNetworkStatistics.bitrate(0));
        assertEquals("5 Kbps", RemoteNetworkStatistics.bitrate(5_000));
        assertEquals("2.5 Mbps", RemoteNetworkStatistics.bitrate(2_500_000));

        assertEquals("—", RemoteNetworkStatistics.loss(Double.NaN));
        assertEquals("—", RemoteNetworkStatistics.loss(-0.1));
        assertEquals("0.0%", RemoteNetworkStatistics.loss(0.0));
        assertEquals("12.5%", RemoteNetworkStatistics.loss(0.125));

        assertEquals("—", RemoteNetworkStatistics.latency(Double.NaN));
        assertEquals("—", RemoteNetworkStatistics.latency(-5));
        assertEquals("<1 ms", RemoteNetworkStatistics.latency(0.4));
        assertEquals("42 ms", RemoteNetworkStatistics.latency(42.2));
    }

    @Test
    public void stressHighFrequencyFrameUpdatesRemainBounded() {
        RemoteNetworkStatistics stats = new RemoteNetworkStatistics();
        double t = 100.0;
        for (long id = 1; id <= 25_000; id++) {
            t += 0.004;
            stats.frame(id, (id % 5 == 0) ? Double.NaN : (id % 120), 1920, 1080, t);
            if (id % 500 == 0) {
                RemoteNetworkStatistics.Snapshot snap = stats.snapshot(t);
                assertTrue(snap.fps >= 0 && snap.fps <= 260);
                assertEquals("1920 × 1080", snap.resolution());
            }
        }
        stats.resetVideo();
        RemoteNetworkStatistics.Snapshot afterReset = stats.snapshot(t + 5.0);
        assertEquals(0, afterReset.fps);
        assertEquals("—", afterReset.resolution());
        assertTrue(Double.isNaN(afterReset.latency));
    }
}
