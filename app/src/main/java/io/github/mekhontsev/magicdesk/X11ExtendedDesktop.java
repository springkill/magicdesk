package io.github.mekhontsev.magicdesk;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import io.github.mekhontsev.magicdesk.x11.X11Session;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * One whole-desktop X11 session extended across several displays.
 *
 * <p>Each display shows the session through its own full-screen whole-desktop viewer, an
 * ordinary {@link X11Activity}. This coordinator only assigns each viewer's output its
 * monitor of the X screen ({@link X11ExtendedLayout}); the viewers keep their own Surface,
 * input and lifetime. The first display is the primary monitor and owns the screen's
 * density and refresh rate, so moving focus between displays does not rescale the
 * desktop. With fewer than two shown displays, every viewer sizes the screen as before.
 */
final class X11ExtendedDesktop {
    private static final String TAG = "MagicDeskX11Extended";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService CATALOG = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "MagicDeskX11Extended");
        thread.setDaemon(true);
        return thread;
    });
    /** Task command queue. Secondary displays keep a fullscreen default while a desktop spans them. */
    private static final ExtendedDisplayDefaults DEFAULTS = new ExtendedDisplayDefaults(
            new ExtendedDisplayDefaults.Api() {
                @Override
                public void prepare(final int displayId) throws IOException {
                    SecondaryDisplayWindowing.prepareFullscreen(displayId);
                }

                @Override
                public void release(final int displayId) throws IOException {
                    SecondaryDisplayWindowing.release(displayId);
                }
            });

    /** One viewer's output and Surface size; the owner is notified when density ownership changes. */
    private static final class Viewer {
        int displayId;
        X11Session.Output output;
        int width;
        int height;
        Runnable changed;
        Rect assigned;
    }

    private final List<Integer> mDisplays;
    private final Map<Object, Viewer> mViewers = new LinkedHashMap<>();
    private Map<Integer, DisplayArrangement.Screen> mArranged = Map.of();
    private Map<Integer, X11ExtendedLayout.Monitor> mMonitors = Map.of();
    private long mGeneration;
    private boolean mClosed;

    /** {@code displays} in monitor order; the first is primary. */
    X11ExtendedDesktop(final List<Integer> displays) {
        validate(displays);
        mDisplays = List.copyOf(displays);
        TaskCommandQueue.execute(() -> claimDefaults(this, mDisplays));
    }

    private static void validate(final List<Integer> displays) {
        if (displays.size() < 2 || displays.size() > X11ExtendedLayout.MONITOR_LIMIT
                || displays.stream().distinct().count() != displays.size()) {
            throw new IllegalArgumentException("an extended desktop spans two to four distinct displays");
        }
    }

    List<Integer> displays() { return mDisplays; }

    /**
     * Shows {@code entryPath} on every display of {@code displays}. A running session of the
     * entry keeps its viewers where they are and gains one on each display without one;
     * otherwise the entry starts on the first display. Reads the guest catalog on the
     * caller's thread, so the caller is off the UI thread. {@code done} runs once on the
     * main thread with null or the first failure; displays already shown stay shown. Runs on
     * the task command queue, which prepares each secondary display before its viewer opens.
     */
    static void start(final Context context, final String entryPath, final List<Integer> displays,
            final Consumer<Throwable> done) {
        final String key;
        try {
            final DesktopEntry entry = DesktopEntrySource.GUEST.read(context, entryPath);
            if (!(entry instanceof DesktopApplicationShortcut shortcut)
                    || !LinuxDesktopDisplayLaunch.isWholeDesktop(shortcut)) {
                throw new IllegalStateException("not a Linux desktop entry: " + entryPath);
            }
            if (shortcut.graphics.protocol() != GraphicalProtocol.X11) {
                throw new IllegalStateException("only an X11 desktop can span several displays");
            }
            validate(displays);
            key = RecentApplications.describe(context, shortcut, entryPath).key();
        } catch (IOException | RuntimeException error) {
            MAIN.post(() -> done.accept(error));
            return;
        }
        // The launch holds the defaults until the extended desktop it creates claims them itself.
        final Object launch = new Object();
        claimDefaults(launch, displays);
        final Consumer<Throwable> complete = error -> {
            TaskCommandQueue.execute(() -> dropDefaults(launch));
            done.accept(error);
        };
        if (running(key) != null) {
            // Moving the running viewer to the first display would leave its own display empty.
            MAIN.post(() -> extend(context, key, entryPath, displays, 0, complete));
            return;
        }
        LinuxDesktopDisplayLaunch.start(context, entryPath, displays.get(0), error -> {
            if (error != null) complete.accept(error);
            // The launch opened the first display's viewer; it registers with the session later.
            else extend(context, key, entryPath, displays, 1, complete);
        });
    }

    /** The running whole-desktop session of a recipe, or null. */
    private static X11Sessions.Session running(final String key) {
        final GraphicalSessions.Application application = GraphicalSessions.findRecipe(key);
        if (application == null || application.window() != 0) return null;
        final X11Sessions.Session session = X11Sessions.find(application.session().id());
        return session == null || session.application || session.stopped() ? null : session;
    }

    private static void extend(final Context context, final String key, final String entryPath,
            final List<Integer> displays, final int first, final Consumer<Throwable> complete) {
        final X11Sessions.Session session = running(key);
        if (session == null) {
            complete.accept(new IllegalStateException("the Linux desktop session ended while starting"));
            return;
        }
        session.extend(displays).openViewers(context, session, entryPath, first, complete);
    }

    /** Main thread. Opens a viewer on {@code mDisplays[index]} and later unless one already shows it. */
    private void openViewers(final Context context, final X11Sessions.Session session, final String entryPath,
            final int index, final Consumer<Throwable> complete) {
        if (mClosed || index >= mDisplays.size()) {
            complete.accept(null);
            return;
        }
        final int displayId = mDisplays.get(index);
        final Runnable next = () -> openViewers(context, session, entryPath, index + 1, complete);
        if (session.presentation.showsWholeDesktopOn(displayId)) {
            next.run();
            return;
        }
        TaskCommandQueue.execute(() -> {
            final DesktopLaunchRequest request;
            final String uniqueId;
            try {
                final DesktopEntry entry = DesktopEntrySource.GUEST.read(context, entryPath);
                if (!(entry instanceof DesktopApplicationShortcut shortcut)) {
                    throw new IllegalStateException("not a Linux desktop entry: " + entryPath);
                }
                final ToolLaunchTarget target = ToolLaunchTarget.display(displayId);
                request = ApplicationEntryLauncher.present(
                        DesktopLaunchRequest.from(shortcut, DesktopLaunchArguments.empty(), entryPath), target,
                        DesktopLaunchPresentation.forMode(DesktopLaunchMode.FULLSCREEN));
                uniqueId = DesktopDisplayCatalog.require(displayId, null).uniqueId;
            } catch (IOException | RuntimeException error) {
                MAIN.post(() -> complete.accept(error));
                return;
            }
            MAIN.post(() -> {
                if (mClosed || session.stopped()) {
                    complete.accept(null);
                    return;
                }
                Log.i(TAG, "adding the whole-desktop viewer on display " + displayId);
                // A new viewer task of the same session; the shared reuse path would move the existing one.
                GraphicalApplicationLaunch.reopen(new StandaloneDesktopLaunchContext(context, displayId, uniqueId),
                        request, GraphicalSessions.wholeDesktop(session), result -> {
                            if (!result.succeeded()) {
                                complete.accept(new IllegalStateException(result.error));
                                return;
                            }
                            next.run();
                        });
            });
        });
    }

    /**
     * Main thread. Records or updates one viewer; idempotent. {@code changed} runs when the
     * viewer's density ownership may have changed.
     */
    void attach(final Object owner, final int displayId, final X11Session.Output output,
            final int width, final int height, final Runnable changed) {
        if (mClosed) return;
        Viewer viewer = mViewers.get(owner);
        final boolean added = viewer == null;
        if (added) {
            viewer = new Viewer();
            mViewers.put(owner, viewer);
        }
        final boolean moved = viewer.displayId != displayId || viewer.output != output;
        final boolean resized = viewer.width != width || viewer.height != height;
        viewer.changed = changed;
        if (!added && !moved && !resized) return;
        if (viewer.output != output) viewer.assigned = null;
        viewer.displayId = displayId;
        viewer.output = output;
        viewer.width = width;
        viewer.height = height;
        if (added || moved) refreshArrangement(); else apply();
    }

    /** Main thread. The viewer released its output or closed. */
    void detach(final Object owner) {
        final Viewer viewer = mViewers.remove(owner);
        if (viewer == null) return;
        clear(viewer);
        apply();
    }

    /** Whether {@code owner}'s viewer shows a monitor of the extended screen. */
    boolean spans(final Object owner) {
        final Viewer viewer = mViewers.get(owner);
        return viewer != null && viewer.assigned != null && !viewer.assigned.isEmpty();
    }

    /** Whether a viewer on {@code displayId} owns the X screen's density and refresh rate. */
    boolean ownsDensity(final int displayId) {
        if (mMonitors.isEmpty()) return true;
        for (final int candidate : mDisplays) {
            if (mMonitors.containsKey(candidate)) return candidate == displayId;
        }
        return true;
    }

    /** Main thread. The user saved a new display arrangement. */
    void arrangementChanged() {
        if (!mClosed) refreshArrangement();
    }

    /** Main thread. Returns every viewer to sizing the screen itself. */
    void close() {
        if (mClosed) return;
        mClosed = true;
        TaskCommandQueue.execute(() -> dropDefaults(this));
        mGeneration++;
        for (final Viewer viewer : mViewers.values()) clear(viewer);
        final List<Viewer> viewers = new ArrayList<>(mViewers.values());
        mViewers.clear();
        mMonitors = Map.of();
        for (final Viewer viewer : viewers) if (viewer.changed != null) viewer.changed.run();
    }

    /** Reads the live arrangement off the main thread, then applies it. */
    private void refreshArrangement() {
        final long generation = ++mGeneration;
        CATALOG.execute(() -> {
            Map<Integer, DisplayArrangement.Screen> arranged = new LinkedHashMap<>();
            try {
                final DisplayArrangementSet set = DisplayArrangementSet.of(DesktopDisplayCatalog.read());
                final DisplayArrangement arrangement = set.resolve();
                for (final DisplayArrangementSet.Member member : set.members()) {
                    final DisplayArrangement.Screen screen = arrangement.screen(member.key());
                    if (screen != null) arranged.put(member.displayId(), screen);
                }
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "display arrangement unavailable; the desktop stays on one display", error);
                arranged = Map.of();
            }
            final Map<Integer, DisplayArrangement.Screen> result = arranged;
            MAIN.post(() -> {
                if (mClosed || generation != mGeneration) return;
                mArranged = result;
                apply();
            });
        });
    }

    private void apply() {
        if (mClosed) return;
        final List<X11ExtendedLayout.Screen> screens = new ArrayList<>();
        final Map<Integer, Viewer> byDisplay = new LinkedHashMap<>();
        for (final int displayId : mDisplays) {
            final DisplayArrangement.Screen arranged = mArranged.get(displayId);
            final Viewer viewer = viewerOn(displayId);
            if (arranged == null || viewer == null) continue;
            byDisplay.put(displayId, viewer);
            screens.add(new X11ExtendedLayout.Screen(displayId, arranged.x(), arranged.y(),
                    arranged.width(), arranged.height(), viewer.width, viewer.height));
        }
        final boolean wasExtended = !mMonitors.isEmpty();
        mMonitors = X11ExtendedLayout.place(screens);
        final int primary = primaryMonitor();
        final List<Viewer> spanChanged = new ArrayList<>();
        for (final Viewer viewer : mViewers.values()) {
            final X11ExtendedLayout.Monitor monitor = byDisplay.get(viewer.displayId) == viewer
                    ? mMonitors.get(viewer.displayId) : null;
            final Rect bounds = monitor == null ? new Rect()
                    : new Rect(monitor.left(), monitor.top(), monitor.right(), monitor.bottom());
            if (bounds.equals(viewer.assigned)) continue;
            if (bounds.isEmpty() != (viewer.assigned == null || viewer.assigned.isEmpty())) spanChanged.add(viewer);
            viewer.assigned = bounds;
            try {
                viewer.output.setMonitor(bounds, viewer.displayId == primary);
            } catch (RuntimeException error) {
                Log.w(TAG, "monitor assignment failed on display " + viewer.displayId, error);
            }
        }
        if (wasExtended != !mMonitors.isEmpty()) {
            Log.i(TAG, mMonitors.isEmpty() ? "the desktop returned to one display"
                    : "the desktop spans displays " + mMonitors.keySet());
            spanChanged.clear();
            spanChanged.addAll(mViewers.values());
        }
        // Density ownership and pointer capture follow whether each viewer shows a monitor.
        for (final Viewer viewer : spanChanged) {
            if (viewer.changed != null) viewer.changed.run();
        }
    }

    private int primaryMonitor() {
        for (final int displayId : mDisplays) if (mMonitors.containsKey(displayId)) return displayId;
        return -1;
    }

    /** The most recently attached viewer on a display; another one there shows no monitor. */
    private Viewer viewerOn(final int displayId) {
        Viewer found = null;
        for (final Viewer viewer : mViewers.values()) {
            if (viewer.displayId == displayId && viewer.width > 0 && viewer.height > 0) found = viewer;
        }
        return found;
    }

    /** Task command queue. Without shell access a viewer keeps the display's own default. */
    private static void claimDefaults(final Object owner, final List<Integer> displays) {
        try {
            DEFAULTS.claim(owner, displays);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "a secondary display keeps its default windowing mode", error);
        }
    }

    private static void dropDefaults(final Object owner) {
        try {
            DEFAULTS.drop(owner);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "could not restore a secondary display's default windowing mode", error);
        }
    }

    private static void clear(final Viewer viewer) {
        if (viewer.assigned == null || viewer.assigned.isEmpty()) return;
        viewer.assigned = null;
        try {
            viewer.output.setMonitor(new Rect(), false);
        } catch (RuntimeException ignored) {
            // A released output has no monitor.
        }
    }
}
