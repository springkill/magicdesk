package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public final class HostedFrameRateTest {
    private static HostedFrameRate.Mode mode(int width, int height, float rate) {
        return new HostedFrameRate.Mode(width, height, rate);
    }

    @Test public void aDesktopAsksForTheFastestModeAtTheDisplaysCurrentSize() {
        var tablet = List.of(mode(2400, 3392, 120), mode(2400, 3392, 30), mode(2400, 3392, 60),
                mode(2400, 3392, 144));
        assertEquals(144, HostedFrameRate.peak(mode(2400, 3392, 60), tablet), 0);
        // A faster mode at another size would change the monitor's resolution.
        var monitor = List.of(mode(3840, 2160, 60), mode(3840, 2160, 30), mode(1920, 1080, 240));
        assertEquals(60, HostedFrameRate.peak(mode(3840, 2160, 60), monitor), 0);
        assertEquals(120, HostedFrameRate.peak(mode(3840, 2160, 60),
                List.of(mode(3840, 2160, 60), mode(3840, 2160, 120.00001f))), 0.001);
    }

    @Test public void anOutputReportsItsDisplaysRateOrFollowsTheServer() {
        assertEquals(120000, HostedFrameRate.milliHz(120.00001f));
        assertEquals(59940, HostedFrameRate.milliHz(59.94f));
        assertEquals(0, HostedFrameRate.milliHz(0));
        assertEquals(0, HostedFrameRate.milliHz(Float.NaN));
        assertEquals(0, HostedFrameRate.milliHz(500));
    }
}
