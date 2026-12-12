package io.github.mekhontsev.magicdesk;

import io.github.mekhontsev.magicdesk.wayland.WaylandSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;

/**
 * The outputs of one whole Wayland desktop and the display each one shows on.
 *
 * <p>Output IDs are nonzero, never reused while the desktop runs, and the first output is
 * {@link #FIRST}. An output is unplaced until a viewer of it opens on a display. The compositor
 * opens one toplevel per announced output and reports which output each toplevel shows; the
 * announced positions place each output where its display is in the Android arrangement, sized
 * by its toplevel, so displays that touch keep touching. Not thread-safe; its owner confines it to
 * one thread.
 */
final class WaylandDesktopOutputs {
    /** The output a desktop starts with. */
    static final int FIRST = 1;
    /** A display ID for an output that shows wherever its next viewer opens. */
    static final int UNPLACED = -1;

    /** Output IDs to their display, in creation order. */
    private final Map<Integer, Integer> mOutputs = new LinkedHashMap<>();
    private int mNext = FIRST + 1;
    private int mPrimaryDisplay = UNPLACED;

    WaylandDesktopOutputs() {
        mOutputs.put(FIRST, UNPLACED);
    }

    /** Output IDs to their display, in creation order. */
    Map<Integer, Integer> outputs() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(mOutputs));
    }

    int size() {
        return mOutputs.size();
    }

    /** The output on {@code displayId}, or null. */
    Integer outputOn(final int displayId) {
        for (final Map.Entry<Integer, Integer> entry : mOutputs.entrySet()) {
            if (entry.getValue() == displayId) return entry.getKey();
        }
        return null;
    }

    /** Displays that show an output. */
    List<Integer> displays() {
        return mOutputs.values().stream().filter(id -> id >= 0).toList();
    }

    /** Ties an unplaced output to {@code displayId}, unless another output shows there. */
    void place(final int output, final int displayId) {
        final Integer current = mOutputs.get(output);
        if (current != null && current == UNPLACED && displayId >= 0 && outputOn(displayId) == null) {
            mOutputs.put(output, displayId);
        }
    }

    /**
     * Gives each display of {@code displays} an output, the first one primary: an unplaced output
     * first, then a new one, up to {@code limit} outputs. Returns false if a display got none.
     */
    boolean extend(final List<Integer> displays, final int limit) {
        if (displays.isEmpty()) throw new IllegalArgumentException("no displays");
        mPrimaryDisplay = displays.get(0);
        boolean all = true;
        for (final int displayId : displays) {
            if (displayId < 0) throw new IllegalArgumentException("invalid display " + displayId);
            if (outputOn(displayId) != null) continue;
            final Integer unplaced = outputOn(UNPLACED);
            if (unplaced != null) mOutputs.put(unplaced, displayId);
            else if (mOutputs.size() < limit) mOutputs.put(mNext++, displayId);
            else all = false;
        }
        return all;
    }

    /**
     * The display disconnected. Its output goes, unless it is the last one, which becomes
     * unplaced. Returns whether anything changed.
     */
    boolean remove(final int displayId) {
        final Integer output = outputOn(displayId);
        if (output == null) return false;
        if (mOutputs.size() > 1) mOutputs.remove(output);
        else mOutputs.put(output, UNPLACED);
        return true;
    }

    /**
     * A viewer of {@code window} shows on {@code displayId}: the window's output moves there,
     * unless another output already shows there. Returns whether anything changed.
     */
    boolean observe(final List<WaylandSession.Window> catalog, final long window, final int displayId) {
        if (displayId < 0) return false;
        for (final Map.Entry<Integer, WaylandSession.Window> entry : windows(catalog).entrySet()) {
            if (entry.getValue().id() != window) continue;
            final int output = entry.getKey();
            final Integer current = mOutputs.get(output);
            final Integer other = outputOn(displayId);
            if (current == null || current == displayId || other != null) return false;
            mOutputs.put(output, displayId);
            return true;
        }
        return false;
    }

    /**
     * The mapped toplevel of {@code catalog} that a new viewer on {@code displayId} shows: the
     * output placed there, else an unplaced one. 0 until it maps or when no output is free; -1
     * when the compositor tied no toplevel to an output.
     */
    long windowFor(final List<WaylandSession.Window> catalog, final int displayId) {
        final Map<Integer, WaylandSession.Window> windows = windows(catalog);
        if (windows.isEmpty()) return -1;
        Integer output = outputOn(displayId);
        if (output == null) output = outputOn(UNPLACED);
        final WaylandSession.Window window = output == null ? null : windows.get(output);
        return window == null || !window.mapped() ? 0 : window.id();
    }

    /**
     * The outputs with their positions, the primary first in priority. {@code arranged} holds
     * each display's place in the Android arrangement; an output without one, or without a sized
     * toplevel yet, goes in a row right of the others.
     */
    List<WaylandSession.DesktopOutput> layout(final List<WaylandSession.Window> catalog,
            final Map<Integer, DisplayArrangement.Screen> arranged) {
        final Map<Integer, WaylandSession.Window> windows = windows(catalog);
        final List<ExtendedDisplayLayout.Screen> screens = new ArrayList<>();
        for (final Map.Entry<Integer, Integer> entry : mOutputs.entrySet()) {
            final DisplayArrangement.Screen screen = arranged.get(entry.getValue());
            final WaylandSession.Window window = windows.get(entry.getKey());
            if (screen == null || window == null || window.width() <= 0 || window.height() <= 0) continue;
            screens.add(new ExtendedDisplayLayout.Screen(entry.getKey(), screen.x(), screen.y(),
                    screen.width(), screen.height(), window.width(), window.height()));
        }
        final Map<Integer, ExtendedDisplayLayout.Monitor> placed =
                ExtendedDisplayLayout.place(screens, Integer.MAX_VALUE / 2);
        int next = placed.values().stream().mapToInt(ExtendedDisplayLayout.Monitor::right).max().orElse(0);
        final List<Integer> order = new ArrayList<>(mOutputs.keySet());
        final Integer primary = outputOn(mPrimaryDisplay);
        if (primary != null) {
            order.remove(primary);
            order.add(0, primary);
        }
        final List<WaylandSession.DesktopOutput> result = new ArrayList<>();
        for (int priority = 0; priority < order.size(); priority++) {
            final int output = order.get(priority);
            final ExtendedDisplayLayout.Monitor monitor = placed.get(output);
            if (monitor != null) {
                result.add(new WaylandSession.DesktopOutput(output, monitor.left(), monitor.top(), priority));
                continue;
            }
            result.add(new WaylandSession.DesktopOutput(output, next, 0, priority));
            final WaylandSession.Window window = windows.get(output);
            next += window == null ? 1 : Math.max(1, window.width());
        }
        return List.copyOf(result);
    }

    /**
     * What the placed outputs' viewers still need: none ({@code complete}), a viewer for
     * {@code output} showing {@code window} on {@code displayId}, or nothing to do yet (output 0).
     */
    record ViewerRequest(boolean complete, int output, int displayId, long window) { }

    /**
     * Chooses the next viewer to open. {@code opening} maps outputs whose viewer is opening to
     * its display; a viewer takes its toplevel only after it starts, so an output stays there
     * until {@code hosted} reports its toplevel, or it moves or goes. The chosen output is added.
     * An output also waits while {@code showsWholeDesktop} reports another viewer opening on
     * its display.
     */
    ViewerRequest nextViewer(final List<WaylandSession.Window> catalog, final LongPredicate hosted,
            final IntPredicate showsWholeDesktop, final Map<Integer, Integer> opening) {
        final Map<Integer, WaylandSession.Window> windows = windows(catalog);
        opening.entrySet().removeIf(viewer -> !viewer.getValue().equals(mOutputs.get(viewer.getKey())));
        boolean complete = true;
        for (final Map.Entry<Integer, Integer> entry : mOutputs.entrySet()) {
            final int output = entry.getKey();
            final int displayId = entry.getValue();
            if (displayId == UNPLACED) continue;
            final WaylandSession.Window window = windows.get(output);
            final boolean mapped = window != null && window.mapped();
            if (mapped && hosted.test(window.id())) {
                opening.remove(output);
                continue;
            }
            complete = false;
            if (!mapped || opening.containsKey(output) || showsWholeDesktop.test(displayId)) continue;
            opening.put(output, displayId);
            return new ViewerRequest(false, output, displayId, window.id());
        }
        return new ViewerRequest(complete, 0, UNPLACED, 0);
    }

    /** Toplevels of {@code catalog} that the compositor tied to an output, by output. */
    static Map<Integer, WaylandSession.Window> windows(final List<WaylandSession.Window> catalog) {
        final Map<Integer, WaylandSession.Window> windows = new LinkedHashMap<>();
        for (final WaylandSession.Window window : catalog) {
            if (window.desktopOutput() != 0 && window.parent() == 0) windows.put(window.desktopOutput(), window);
        }
        return windows;
    }
}
