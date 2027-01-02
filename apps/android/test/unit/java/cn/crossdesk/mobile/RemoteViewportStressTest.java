package cn.crossdesk.mobile;

import org.junit.Test;
import java.util.Random;
import cn.crossdesk.mobile.session.RemoteViewport;
import static org.junit.Assert.*;

/** Boundary, aspect-ratio, and high-frequency gesture stress tests for RemoteViewport. */
public class RemoteViewportStressTest {
    @Test
    public void ignoresInvalidContainerAndVideoDimensions() {
        RemoteViewport vp = new RemoteViewport();
        assertFalse(vp.fit(0, 1080, 1920, 1080));
        assertFalse(vp.fit(1920, 0, 1920, 1080));
        assertFalse(vp.fit(1920, 1080, -1, 1080));
        assertFalse(vp.fit(1920, 1080, 1920, 0));
        assertEquals(0, vp.baseWidth());
        assertEquals(0, vp.baseHeight());
        vp.zoomBy(2.5f, 100f, 100f);
        assertEquals(1f, vp.scale(), 0.0001f);
    }

    @Test
    public void ignoresNaNInfinityAndNonPositiveZoomFactors() {
        RemoteViewport vp = new RemoteViewport();
        vp.fit(1080, 2400, 1920, 1080);
        vp.zoomBy(Float.NaN, 540, 1200);
        vp.zoomBy(Float.POSITIVE_INFINITY, 540, 1200);
        vp.zoomBy(-2f, 540, 1200);
        vp.zoomBy(0f, 540, 1200);
        assertEquals(1f, vp.scale(), 0.0001f);
        assertTrue(Float.isFinite(vp.left()) && Float.isFinite(vp.top()));
    }

    @Test
    public void stressFiftyThousandZoomPanRotateCyclesStayFiniteAndClamped() {
        RemoteViewport vp = new RemoteViewport();
        vp.fit(1080, 2400, 2560, 1440);
        Random rng = new Random(0xC0DE9999L);
        for (int i = 0; i < 50_000; i++) {
            int op = rng.nextInt(5);
            if (op == 0) {
                float factor = 0.5f + rng.nextFloat() * 3.0f;
                vp.zoomBy(factor, rng.nextFloat() * 1080f, rng.nextFloat() * 2400f);
            } else if (op == 1) {
                vp.panBy((rng.nextFloat() - 0.5f) * 600f, (rng.nextFloat() - 0.5f) * 600f);
            } else if (op == 2) {
                vp.fit(i % 2 == 0 ? 2400 : 1080, i % 2 == 0 ? 1080 : 2400, 2560, 1440);
            } else if (op == 3) {
                vp.setKeyboardInset(rng.nextBoolean() ? 720 : 0, 48f);
            } else {
                vp.finishGesture();
            }
            assertTrue(vp.scale() >= 1f && vp.scale() <= 10.001f);
            assertTrue(Float.isFinite(vp.offsetX()) && Float.isFinite(vp.offsetY()));
            assertTrue(Float.isFinite(vp.left()) && Float.isFinite(vp.top()));
            assertTrue(vp.normalizedX(vp.left() - 500f) == 0f);
            assertTrue(vp.normalizedX(vp.left() + vp.width() + 500f) == 1f);
        }
        vp.reset();
        assertEquals(1f, vp.scale(), 0.0001f);
        assertEquals(0f, vp.offsetX(), 0.0001f);
    }
}
