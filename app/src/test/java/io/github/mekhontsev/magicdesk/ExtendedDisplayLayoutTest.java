package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

public final class ExtendedDisplayLayoutTest {
    private static ExtendedDisplayLayout.Screen screen(int id, int x, int y, int width, int height,
            int surfaceWidth, int surfaceHeight) {
        return new ExtendedDisplayLayout.Screen(id, x, y, width, height, surfaceWidth, surfaceHeight);
    }

    private static ExtendedDisplayLayout.Monitor monitor(int left, int top, int right, int bottom) {
        return new ExtendedDisplayLayout.Monitor(left, top, right, bottom);
    }

    @Test public void sideBySideDisplaysKeepTheirArrangement() {
        // A 4K external display left of the tablet, bottoms not aligned.
        Map<Integer, ExtendedDisplayLayout.Monitor> monitors = ExtendedDisplayLayout.place(List.of(
                screen(7, 0, 0, 3840, 2160, 3840, 2160),
                screen(0, 3840, 400, 2800, 1980, 2800, 1980)));
        assertEquals(Map.of(7, monitor(0, 0, 3840, 2160), 0, monitor(3840, 400, 6640, 2380)), monitors);
        assertEquals(List.of(7, 0), List.copyOf(monitors.keySet()));
    }

    @Test public void originNormalizesNegativeArrangements() {
        Map<Integer, ExtendedDisplayLayout.Monitor> monitors = ExtendedDisplayLayout.place(List.of(
                screen(7, -1920, -200, 1920, 1080, 1920, 1080),
                screen(0, 0, 0, 2800, 1980, 2800, 1980)));
        assertEquals(monitor(0, 0, 1920, 1080), monitors.get(7));
        assertEquals(monitor(1920, 200, 4720, 2180), monitors.get(0));
    }

    @Test public void smallerViewersStillTouchWhereTheirDisplaysMeet() {
        // The built-in viewer loses 120 pixels to system bars; the right neighbor follows it.
        Map<Integer, ExtendedDisplayLayout.Monitor> monitors = ExtendedDisplayLayout.place(List.of(
                screen(0, 0, 0, 2800, 1980, 2680, 1980),
                screen(7, 2800, 0, 1920, 1080, 1920, 1080)));
        assertEquals(monitor(0, 0, 2680, 1980), monitors.get(0));
        assertEquals(monitor(2680, 0, 4600, 1080), monitors.get(7));

        // Stacked displays: the lower one starts where the upper viewer ends.
        monitors = ExtendedDisplayLayout.place(List.of(
                screen(7, 0, 0, 1920, 1080, 1920, 1080),
                screen(0, 0, 1080, 2800, 1980, 2800, 1900)));
        assertEquals(monitor(0, 0, 1920, 1080), monitors.get(7));
        assertEquals(monitor(0, 1080, 2800, 2980), monitors.get(0));
    }

    @Test public void displaysWithAnotherBetweenThemFormOneRow() {
        // The built-in display, a 4K display that is not part of the desktop, then the new one.
        Map<Integer, ExtendedDisplayLayout.Monitor> monitors = ExtendedDisplayLayout.place(List.of(
                screen(29, 7232, 0, 1920, 1080, 1920, 1048),
                screen(0, 0, 0, 3392, 2400, 3392, 2400)));
        assertEquals(monitor(0, 0, 3392, 2400), monitors.get(0));
        assertEquals(monitor(3392, 0, 5312, 1048), monitors.get(29));
        assertEquals("monitor order stays the caller's", List.of(29, 0), List.copyOf(monitors.keySet()));
    }

    @Test public void oneShownDisplayIsNotExtended() {
        assertTrue(ExtendedDisplayLayout.place(List.of(screen(7, 0, 0, 1920, 1080, 1920, 1080))).isEmpty());
        // The second viewer has no Surface yet.
        assertTrue(ExtendedDisplayLayout.place(List.of(
                screen(7, 0, 0, 1920, 1080, 1920, 1080),
                screen(0, 1920, 0, 2800, 1980, 0, 0))).isEmpty());
    }

    @Test public void limitsReturnToOneDisplay() {
        assertTrue("wider than the renderer's buffers", ExtendedDisplayLayout.place(List.of(
                screen(7, 0, 0, 5800, 1080, 5800, 1080),
                screen(0, 5800, 0, 2800, 1980, 2800, 1980))).isEmpty());
        assertEquals("a 4K display beside the tablet fits", 2, ExtendedDisplayLayout.place(List.of(
                screen(22, 0, 0, 3840, 2160, 3840, 2160),
                screen(0, 3840, 0, 3392, 2400, 3392, 2400))).size());
        assertTrue("more monitors than the server reports", ExtendedDisplayLayout.place(List.of(
                screen(1, 0, 0, 100, 100, 100, 100), screen(2, 100, 0, 100, 100, 100, 100),
                screen(3, 200, 0, 100, 100, 100, 100), screen(4, 300, 0, 100, 100, 100, 100),
                screen(5, 400, 0, 100, 100, 100, 100))).isEmpty());
        assertEquals("overlapping arrangements form a row", monitor(1920, 0, 3840, 1080),
                ExtendedDisplayLayout.place(List.of(
                        screen(7, 0, 0, 1920, 1080, 1920, 1080),
                        screen(0, 1000, 0, 1920, 1080, 1920, 1080))).get(0));
    }
}
