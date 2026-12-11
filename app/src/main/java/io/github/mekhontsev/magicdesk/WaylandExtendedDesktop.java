package io.github.mekhontsev.magicdesk;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One whole Wayland desktop shown across several displays.
 *
 * <p>The guest's nested compositor opens one host window per display: its outputs, in order
 * ({@link GuestGraphicalConnection#DESKTOP_OUTPUTS}). Each display shows one of them in its own
 * full-screen whole-desktop viewer, an ordinary {@link WaylandActivity}; the first display
 * shows the first output, which the compositor treats as primary. The compositor arranges
 * and scales its outputs itself; each viewer keeps its own Surface, input and lifetime.
 * A compositor's output count is fixed when it starts, so a running desktop with fewer
 * outputs than displays is reported rather than restarted.
 */
final class WaylandExtendedDesktop implements WaylandSessions.Listener {
    private static final String TAG = "MagicDeskWaylandExtended";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Bound for the compositor to map every output window after the desktop starts. */
    private static final long OUTPUTS_TIMEOUT_MS = 60_000;
    /** Main thread. The one placement per session that stays to release its defaults when it stops. */
    private static final Set<WaylandSessions.Session> WATCHED = new HashSet<>();

    private final Context mContext;
    private final WaylandSessions.Session mSession;
    private final String mEntryPath;
    private final List<Integer> mDisplays;
    private Consumer<Throwable> mComplete;
    private int mNext;
    private boolean mOpening;
    private boolean mReleased;
    private boolean mWatcher;
    private final Runnable mTimeout = () -> finish(new IOException("the Linux desktop did not open all of its outputs"));

    private WaylandExtendedDesktop(final Context context, final WaylandSessions.Session session,
            final String entryPath, final List<Integer> displays, final Consumer<Throwable> complete) {
        mContext = context;
        mSession = session;
        mEntryPath = entryPath;
        mDisplays = List.copyOf(displays);
        mComplete = complete;
    }

    /**
     * Shows {@code entryPath}, a whole Wayland desktop, with one output on each of
     * {@code displays}; the first is primary. A running session of the entry gains viewers for
     * the outputs not shown yet; otherwise the entry starts on the first display with one output
     * per display. Reads the guest catalog on the caller's thread, which is the task command
     * queue. {@code done} runs once on the main thread with null or the first failure; displays
     * already shown stay shown. Secondary displays keep a fullscreen default while the session runs.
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
            if (shortcut.graphics.protocol() != GraphicalProtocol.WAYLAND) {
                throw new IllegalStateException("not a Wayland desktop: " + entryPath);
            }
            if (displays.size() < 2 || displays.size() > GraphicalLaunchOptions.OUTPUT_LIMIT
                    || displays.stream().distinct().count() != displays.size()) {
                throw new IllegalArgumentException("an extended desktop spans two to "
                        + GraphicalLaunchOptions.OUTPUT_LIMIT + " distinct displays");
            }
            key = RecentApplications.describe(context, shortcut, entryPath).key();
        } catch (IOException | RuntimeException error) {
            MAIN.post(() -> done.accept(error));
            return;
        }
        // The launch holds the defaults until the session it creates claims them itself.
        final Object launch = new Object();
        ExtendedDisplayDefaults.claimShared(launch, displays);
        final Consumer<Throwable> complete = error -> {
            TaskCommandQueue.execute(() -> ExtendedDisplayDefaults.dropShared(launch));
            done.accept(error);
        };
        final WaylandSessions.Session running = running(key);
        if (running != null) {
            MAIN.post(() -> place(context, running, entryPath, displays, complete));
            return;
        }
        LinuxDesktopDisplayLaunch.start(context, entryPath, displays.get(0), displays.size(), error -> MAIN.post(() -> {
            if (error != null) {
                complete.accept(error);
                return;
            }
            // The launch opened the first display's viewer; the session already exists.
            final WaylandSessions.Session session = running(key);
            if (session == null) complete.accept(new IllegalStateException("the Linux desktop session ended while starting"));
            else place(context, session, entryPath, displays, complete);
        }));
    }

    /** The running whole-desktop session of a recipe, or null. */
    private static WaylandSessions.Session running(final String key) {
        for (final WaylandSessions.Session session : WaylandSessions.list()) {
            if (session.desktop && !session.stopped() && session.recipeWindow(key) >= 0) return session;
        }
        return null;
    }

    /** Main thread. */
    private static void place(final Context context, final WaylandSessions.Session session, final String entryPath,
            final List<Integer> displays, final Consumer<Throwable> complete) {
        if (session.outputs < displays.size()) {
            complete.accept(new IllegalStateException("the running Linux desktop has " + session.outputs
                    + " output(s); close it to show it across " + displays.size() + " displays"));
            return;
        }
        final WaylandExtendedDesktop placement = new WaylandExtendedDesktop(context, session, entryPath, displays, complete);
        // The session holds the defaults for its lifetime; released when it stops.
        TaskCommandQueue.execute(() -> ExtendedDisplayDefaults.claimShared(session, displays));
        placement.mWatcher = WATCHED.add(session);
        session.listen(placement);
        // EVENT_WAIT: the session's window changes map each output; expiry reports the outputs
        // that did not open and leaves the shown ones in place.
        MAIN.postDelayed(placement.mTimeout, OUTPUTS_TIMEOUT_MS);
        placement.changed();
    }

    /** Main thread. Opens the next mapped output on its display, one at a time. */
    @Override
    public void changed() {
        if (mSession.stopped()) {
            finish(new IllegalStateException("the Linux desktop session ended"));
            release();
            return;
        }
        if (mComplete == null || mOpening) return;
        while (mNext < mDisplays.size()) {
            final int index = mNext;
            final int displayId = mDisplays.get(index);
            final long window = mSession.outputWindow(index);
            if (window == 0) return;
            // The launch's own viewer claims the first output once it maps.
            if (mSession.hostTaskId(window) >= 0
                    || index == 0 && mSession.presentation.showsWholeDesktopOn(displayId)) {
                mNext++;
                continue;
            }
            mOpening = true;
            open(index, displayId, window);
            return;
        }
        Log.i(TAG, "the desktop spans displays " + mDisplays);
        finish(null);
    }

    private void open(final int index, final int displayId, final long window) {
        TaskCommandQueue.execute(() -> {
            final DesktopLaunchRequest request;
            final String uniqueId;
            try {
                final DesktopEntry entry = DesktopEntrySource.GUEST.read(mContext, mEntryPath);
                if (!(entry instanceof DesktopApplicationShortcut shortcut)) {
                    throw new IllegalStateException("not a Linux desktop entry: " + mEntryPath);
                }
                request = ApplicationEntryLauncher.present(
                        DesktopLaunchRequest.from(shortcut, DesktopLaunchArguments.empty(), mEntryPath),
                        ToolLaunchTarget.display(displayId), DesktopLaunchPresentation.forMode(DesktopLaunchMode.FULLSCREEN));
                uniqueId = DesktopDisplayCatalog.require(displayId, null).uniqueId;
            } catch (IOException | RuntimeException error) {
                MAIN.post(() -> opened(error));
                return;
            }
            MAIN.post(() -> {
                if (mComplete == null || mSession.stopped()) {
                    opened(null);
                    return;
                }
                Log.i(TAG, "showing output " + index + " on display " + displayId);
                GraphicalApplicationLaunch.reopen(new StandaloneDesktopLaunchContext(mContext, displayId, uniqueId),
                        request, GraphicalSessions.desktopOutput(mSession, window),
                        result -> opened(result.succeeded() ? null : new IllegalStateException(result.error)));
            });
        });
    }

    /** Main thread. */
    private void opened(final Throwable error) {
        mOpening = false;
        if (error != null) {
            finish(error);
            return;
        }
        mNext++;
        changed();
    }

    /** Main thread. Reports once; the session's watcher stays until it stops, to release its defaults. */
    private void finish(final Throwable error) {
        MAIN.removeCallbacks(mTimeout);
        final Consumer<Throwable> complete = mComplete;
        mComplete = null;
        if (!mWatcher) mSession.unlisten(this);
        if (complete != null) complete.accept(error);
    }

    private void release() {
        if (mReleased) return;
        mReleased = true;
        mSession.unlisten(this);
        if (!mWatcher) return;
        WATCHED.remove(mSession);
        TaskCommandQueue.execute(() -> ExtendedDisplayDefaults.dropShared(mSession));
    }
}
