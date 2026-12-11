package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Test;

public final class LinuxDesktopDisplayLaunchTest {
    private static GraphicalProtocol protocol(final String desktop) {
        return desktop.endsWith("wayland") ? GraphicalProtocol.WAYLAND : GraphicalProtocol.X11;
    }

    @Test
    public void oneDisplayOffersWaylandDesktopsFirst() {
        final List<String> found = List.of("xfce-x11", "plasma-x11", "plasma-wayland", "weston-wayland");

        assertEquals(List.of("plasma-wayland", "weston-wayland", "xfce-x11", "plasma-x11"),
                LinuxDesktopDisplayLaunch.forLayout(found, LinuxDesktopDisplayLaunchTest::protocol, false));
    }

    @Test
    public void aDesktopAcrossDisplaysOffersOnlyX11() {
        final List<String> found = List.of("plasma-wayland", "xfce-x11", "plasma-x11");

        assertEquals(List.of("xfce-x11", "plasma-x11"),
                LinuxDesktopDisplayLaunch.forLayout(found, LinuxDesktopDisplayLaunchTest::protocol, true));
        assertEquals(List.of(), LinuxDesktopDisplayLaunch.forLayout(
                List.of("plasma-wayland"), LinuxDesktopDisplayLaunchTest::protocol, true));
    }
}
