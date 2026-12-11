package io.github.mekhontsev.magicdesk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Monitor rectangles of one desktop spanning several displays.
 *
 * <p>Displays keep their places in the user's {@link DisplayArrangement}; each monitor takes
 * the size its desktop shows there (an X11 viewer's Surface in X pixels, or a Wayland output
 * in its compositor's logical pixels). A monitor may be smaller than its display (system bars,
 * scaling), so a display that touched a neighbor's right or bottom edge is moved to touch that
 * neighbor's monitor again: the desktop has no gap where the displays meet. Displays that do
 * not touch each other in the arrangement (another display sits between them) form one row in
 * arranged order instead.
 */
final class ExtendedDisplayLayout {
    /** At most this many monitors, as the X server reports. */
    static final int MONITOR_LIMIT = 4;
    /**
     * An X root's largest side: the shared renderer's buffer limit ({@code MDG_MAX_DIMENSION}).
     * A larger root disconnects the session's renderer.
     */
    static final int EXTENT_LIMIT = 8192;

    /**
     * One display, identified by the caller ({@code id}): its arranged rectangle and the size of
     * the monitor shown on it.
     */
    record Screen(int id, int x, int y, int width, int height, int surfaceWidth, int surfaceHeight) { }

    record Monitor(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
    }

    private ExtendedDisplayLayout() { }

    /**
     * Monitors by screen ID, in {@code screens} order, normalized to the root origin. Empty
     * when fewer than two displays have a Surface or the result exceeds the X server's limits:
     * the X screen then follows a single viewer again.
     */
    static Map<Integer, Monitor> place(final List<Screen> screens) {
        return place(screens, EXTENT_LIMIT);
    }

    /** As {@link #place(List)}, with {@code extentLimit} as the largest monitor edge coordinate. */
    static Map<Integer, Monitor> place(final List<Screen> screens, final int extentLimit) {
        final List<Screen> shown = new ArrayList<>();
        for (final Screen screen : screens) {
            if (screen.surfaceWidth() > 0 && screen.surfaceHeight() > 0
                    && screen.width() > 0 && screen.height() > 0) shown.add(screen);
        }
        if (shown.size() < 2 || shown.size() > MONITOR_LIMIT) return Map.of();
        final boolean connected = connected(shown);
        final Map<Integer, Integer> xs = connected ? axis(shown, true) : row(shown);
        final Map<Integer, Integer> ys = connected ? axis(shown, false) : top(shown);
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        for (final Screen screen : shown) {
            minX = Math.min(minX, xs.get(screen.id()));
            minY = Math.min(minY, ys.get(screen.id()));
        }
        final Map<Integer, Monitor> monitors = new LinkedHashMap<>();
        for (final Screen screen : shown) {
            final int left = xs.get(screen.id()) - minX;
            final int top = ys.get(screen.id()) - minY;
            final Monitor monitor = new Monitor(left, top, left + screen.surfaceWidth(), top + screen.surfaceHeight());
            if (monitor.right() > extentLimit || monitor.bottom() > extentLimit) return Map.of();
            for (final Monitor other : monitors.values()) {
                if (monitor.left() < other.right() && other.left() < monitor.right()
                        && monitor.top() < other.bottom() && other.top() < monitor.bottom()) return Map.of();
            }
            monitors.put(screen.id(), monitor);
        }
        return monitors;
    }

    /**
     * Origins along one axis. In arranged order, a display whose leading edge touches an
     * earlier neighbor's trailing edge (with overlap on the other axis) starts where that
     * neighbor's monitor ends; any other display keeps its arranged origin.
     */
    private static Map<Integer, Integer> axis(final List<Screen> screens, final boolean horizontal) {
        final List<Screen> ordered = new ArrayList<>(screens);
        ordered.sort(Comparator.comparingInt(screen -> horizontal ? screen.x() : screen.y()));
        final Map<Integer, Integer> origins = new LinkedHashMap<>();
        for (final Screen screen : ordered) {
            final int start = horizontal ? screen.x() : screen.y();
            int origin = start;
            boolean touched = false;
            for (final Screen before : ordered) {
                if (before == screen) break;
                final int end = horizontal ? before.x() + before.width() : before.y() + before.height();
                if (end != start || !overlapsAcross(screen, before, horizontal)) continue;
                final int next = origins.get(before.id())
                        + (horizontal ? before.surfaceWidth() : before.surfaceHeight());
                origin = touched ? Math.max(origin, next) : next;
                touched = true;
            }
            origins.put(screen.id(), origin);
        }
        return origins;
    }

    /** Whether every display reaches every other one through shared edges. */
    private static boolean connected(final List<Screen> screens) {
        final List<Screen> reached = new ArrayList<>(List.of(screens.get(0)));
        for (int i = 0; i < reached.size(); i++) {
            final Screen from = reached.get(i);
            for (final Screen to : screens) {
                if (!reached.contains(to) && touches(from, to)) reached.add(to);
            }
        }
        return reached.size() == screens.size();
    }

    private static boolean touches(final Screen a, final Screen b) {
        final boolean sideBySide = (a.x() + a.width() == b.x() || b.x() + b.width() == a.x())
                && overlapsAcross(a, b, true);
        final boolean stacked = (a.y() + a.height() == b.y() || b.y() + b.height() == a.y())
                && overlapsAcross(a, b, false);
        return sideBySide || stacked;
    }

    private static Map<Integer, Integer> row(final List<Screen> screens) {
        final List<Screen> ordered = new ArrayList<>(screens);
        ordered.sort(Comparator.comparingInt(Screen::x).thenComparingInt(Screen::y));
        final Map<Integer, Integer> origins = new LinkedHashMap<>();
        int next = 0;
        for (final Screen screen : ordered) {
            origins.put(screen.id(), next);
            next += screen.surfaceWidth();
        }
        return origins;
    }

    private static Map<Integer, Integer> top(final List<Screen> screens) {
        final Map<Integer, Integer> origins = new LinkedHashMap<>();
        for (final Screen screen : screens) origins.put(screen.id(), 0);
        return origins;
    }

    private static boolean overlapsAcross(final Screen a, final Screen b, final boolean horizontal) {
        return horizontal
                ? a.y() < b.y() + b.height() && b.y() < a.y() + a.height()
                : a.x() < b.x() + b.width() && b.x() < a.x() + a.width();
    }
}
