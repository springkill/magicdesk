package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.mekhontsev.magicdesk.wayland.WaylandSession;

import java.util.List;
import java.util.Map;

import org.junit.Test;

public final class WaylandDesktopOutputsTest {
    private static WaylandSession.Window window(long id, boolean mapped, int width, int height, int output) {
        return new WaylandSession.Window(id, 0, "", "", mapped, width, height, null, 0, false, 0, false, null, output);
    }

    private static DisplayArrangement.Screen screen(int x, int y, int width, int height) {
        return new DisplayArrangement.Screen("display", x, y, width, height);
    }

    private static WaylandSession.DesktopOutput output(int id, int x, int y, int priority) {
        return new WaylandSession.DesktopOutput(id, x, y, priority);
    }

    @Test public void aDesktopStartsWithOneUnplacedOutputThatItsLaunchPlaces() {
        var outputs = new WaylandDesktopOutputs();
        assertEquals(Map.of(WaylandDesktopOutputs.FIRST, WaylandDesktopOutputs.UNPLACED), outputs.outputs());
        assertEquals(List.of(output(1, 0, 0, 0)), outputs.layout(List.of(), Map.of()));
        // Before the compositor ties a toplevel to an output, viewers show the first mapped one.
        assertEquals(-1, outputs.windowFor(List.of(window(5, true, 800, 600, 0)), 0));
        // The output's toplevel shows wherever the desktop opens while it is unplaced.
        assertEquals(0, outputs.windowFor(List.of(window(5, false, 800, 600, 1)), 0));
        assertEquals(5, outputs.windowFor(List.of(window(5, true, 800, 600, 1)), 0));
        outputs.place(WaylandDesktopOutputs.FIRST, 0);
        assertEquals(List.of(0), outputs.displays());
        assertEquals(5, outputs.windowFor(List.of(window(5, true, 800, 600, 1)), 0));
        assertEquals(0, outputs.windowFor(List.of(window(5, true, 800, 600, 1)), 9));
    }

    @Test public void extendingAddsOneOutputPerDisplayUpToTheLimit() {
        var outputs = new WaylandDesktopOutputs();
        assertTrue(outputs.extend(List.of(48, 0), 4));
        // The unplaced first output goes to the first display that needs one.
        assertEquals(Map.of(1, 48, 2, 0), outputs.outputs());
        assertEquals(List.of(1, 2), List.copyOf(outputs.outputs().keySet()));
        // Displays that already show an output keep it.
        assertTrue(outputs.extend(List.of(0, 48, 7), 4));
        assertEquals(Map.of(1, 48, 2, 0, 3, 7), outputs.outputs());
        assertFalse(outputs.extend(List.of(8, 9), 4));
        assertEquals(4, outputs.size());
        assertNull(outputs.outputOn(9));
    }

    @Test public void disconnectedDisplaysLoseTheirOutputExceptTheLast() {
        var outputs = new WaylandDesktopOutputs();
        outputs.place(WaylandDesktopOutputs.FIRST, 0);
        outputs.extend(List.of(0, 48), 4);
        assertFalse(outputs.remove(5));
        assertTrue(outputs.remove(48));
        assertEquals(Map.of(1, 0), outputs.outputs());
        // A display connected later gets a new output ID, never the removed one.
        outputs.extend(List.of(0, 49), 4);
        assertEquals(Map.of(1, 0, 3, 49), outputs.outputs());
        assertTrue(outputs.remove(0));
        assertTrue(outputs.remove(49));
        assertEquals(Map.of(3, WaylandDesktopOutputs.UNPLACED), outputs.outputs());
        assertEquals(List.of(), outputs.displays());
    }

    @Test public void outputsFollowTheDisplayArrangementAtTheirToplevelSize() {
        var outputs = new WaylandDesktopOutputs();
        outputs.place(WaylandDesktopOutputs.FIRST, 0);
        outputs.extend(List.of(48, 0), 4);
        // The external display left of the tablet; each output as large as its toplevel.
        var catalog = List.of(window(5, true, 1696, 1200, 1), window(6, true, 2560, 1440, 2),
                window(7, true, 300, 200, 0));
        var arranged = Map.of(48, screen(0, 0, 3840, 2160), 0, screen(3840, 0, 3392, 2400));
        // The output on the first requested display is primary.
        assertEquals(List.of(output(2, 0, 0, 0), output(1, 2560, 0, 1)), outputs.layout(catalog, arranged));
        // A new arrangement moves the outputs: the tablet now left of the external display.
        arranged = Map.of(48, screen(3392, 0, 3840, 2160), 0, screen(0, 0, 3392, 2400));
        assertEquals(List.of(output(2, 1696, 0, 0), output(1, 0, 0, 1)), outputs.layout(catalog, arranged));
        // A resized toplevel moves its neighbor so they still touch.
        catalog = List.of(window(5, true, 1500, 1100, 1), window(6, true, 2560, 1440, 2));
        assertEquals(List.of(output(2, 1500, 0, 0), output(1, 0, 0, 1)), outputs.layout(catalog, arranged));
    }

    @Test public void outputsWithoutAnArrangementOrSizeFormARowBesideTheOthers() {
        var outputs = new WaylandDesktopOutputs();
        outputs.place(WaylandDesktopOutputs.FIRST, 0);
        outputs.extend(List.of(0, 48, 7), 4);
        var catalog = List.of(window(5, true, 1696, 1200, 1), window(6, true, 2560, 1440, 2),
                window(8, false, 0, 0, 3));
        var arranged = Map.of(0, screen(0, 0, 3392, 2400), 48, screen(3392, 0, 3840, 2160));
        assertEquals(List.of(output(1, 0, 0, 0), output(2, 1696, 0, 1), output(3, 4256, 0, 2)),
                outputs.layout(catalog, arranged));
        // Without any arrangement, the outputs form one row in creation order.
        assertEquals(List.of(output(1, 0, 0, 0), output(2, 1696, 0, 1), output(3, 4256, 0, 2)),
                outputs.layout(catalog, Map.of()));
    }

    @Test public void aViewerMovesItsOutputOnlyToADisplayWithoutOne() {
        var outputs = new WaylandDesktopOutputs();
        outputs.extend(List.of(0, 48), 4);
        var catalog = List.of(window(5, true, 1696, 1200, 1), window(6, true, 2560, 1440, 2),
                window(9, true, 400, 300, 0));
        assertFalse(outputs.observe(catalog, 5, 48));
        assertFalse(outputs.observe(catalog, 9, 7));
        assertFalse(outputs.observe(catalog, 5, -1));
        assertTrue(outputs.observe(catalog, 6, 7));
        assertEquals(Map.of(1, 0, 2, 7), outputs.outputs());
        assertEquals(6, outputs.windowFor(catalog, 7));
        assertEquals(0, outputs.windowFor(catalog, 48));
    }

    @Test public void eachOutputGetsOneViewerUntilItIsHosted() {
        var outputs = new WaylandDesktopOutputs();
        outputs.place(WaylandDesktopOutputs.FIRST, 49);
        outputs.extend(List.of(49, 0), 4);
        var opening = new java.util.HashMap<Integer, Integer>();
        // The launch viewer is opening on the first display before its toplevel maps.
        opening.put(WaylandDesktopOutputs.FIRST, 49);
        var hosted = new java.util.HashSet<Long>();
        var catalog = List.of(window(1, true, 3840, 2160, 1), window(7, true, 640, 480, 2));
        var next = outputs.nextViewer(catalog, hosted::contains, display -> false, opening);
        assertEquals(new WaylandDesktopOutputs.ViewerRequest(false, 2, 0, 7), next);
        // Until its viewer hosts the toplevel, an output never gets a second viewer.
        for (int change = 0; change < 3; change++) {
            assertEquals(new WaylandDesktopOutputs.ViewerRequest(false, 0, WaylandDesktopOutputs.UNPLACED, 0),
                    outputs.nextViewer(catalog, hosted::contains, display -> false, opening));
        }
        hosted.add(1L);
        hosted.add(7L);
        assertTrue(outputs.nextViewer(catalog, hosted::contains, display -> false, opening).complete());
        assertTrue(opening.isEmpty());
        // A viewer the user closed later opens again on the next extension.
        hosted.remove(7L);
        assertEquals(new WaylandDesktopOutputs.ViewerRequest(false, 2, 0, 7),
                outputs.nextViewer(catalog, hosted::contains, display -> false, opening));
    }

    @Test public void viewersWaitForMappedToplevelsAndOtherViewersOnTheirDisplay() {
        var outputs = new WaylandDesktopOutputs();
        outputs.extend(List.of(49, 0), 4);
        var opening = new java.util.HashMap<Integer, Integer>();
        var catalog = List.of(window(1, false, 0, 0, 1), window(7, true, 640, 480, 2));
        // Another whole-desktop viewer opening on display 0 takes output 2 there.
        var next = outputs.nextViewer(catalog, window -> false, display -> display == 0, opening);
        assertEquals(new WaylandDesktopOutputs.ViewerRequest(false, 0, WaylandDesktopOutputs.UNPLACED, 0), next);
        // A request for a display that lost its output is forgotten.
        opening.put(2, 0);
        outputs.remove(0);
        outputs.nextViewer(catalog, window -> false, display -> false, opening);
        assertTrue(opening.isEmpty());
    }
}
