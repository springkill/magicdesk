package io.github.mekhontsev.magicdesk;

import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fullscreen display defaults that extended Linux desktops rely on.
 *
 * <p>Legacy {@code CaptionWindowDecorViewModel} decorates a fullscreen STANDARD task when its
 * display's default is freeform, so a whole-desktop viewer on such a display shows a caption
 * strip. A display is prepared before its viewer opens, because a live default change does
 * not reliably remove an existing caption. Owners claim displays: a launch claims them until
 * its extended desktop exists, which then claims them for its lifetime. A display is released
 * only when no owner claims it, so replacing one extended desktop with another of the same
 * displays keeps the default. The built-in display is never changed.
 */
final class ExtendedDisplayDefaults {
    private static final String TAG = "MagicDeskExtendedDisplays";

    interface Api {
        void prepare(int displayId) throws IOException;
        void release(int displayId) throws IOException;
    }

    /** Task command queue. The one owner of secondary display defaults for every extended desktop. */
    private static final ExtendedDisplayDefaults SHARED = new ExtendedDisplayDefaults(new Api() {
        @Override
        public void prepare(final int displayId) throws IOException {
            SecondaryDisplayWindowing.prepareFullscreen(displayId);
        }

        @Override
        public void release(final int displayId) throws IOException {
            SecondaryDisplayWindowing.release(displayId);
        }
    });

    /** Task command queue. Without shell access a viewer keeps the display's own default. */
    static void claimShared(final Object owner, final Collection<Integer> displays) {
        try {
            SHARED.claim(owner, displays);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "a secondary display keeps its default windowing mode", error);
        }
    }

    /** Task command queue. */
    static void dropShared(final Object owner) {
        try {
            SHARED.drop(owner);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "could not restore a secondary display's default windowing mode", error);
        }
    }

    private final Api mApi;
    private final Map<Object, Set<Integer>> mClaims = new LinkedHashMap<>();
    private final Set<Integer> mPrepared = new HashSet<>();

    ExtendedDisplayDefaults(final Api api) {
        mApi = api;
    }

    /**
     * Claims {@code displays} for {@code owner}, preparing each secondary display that is not
     * prepared yet. Every display is attempted; the first failure is rethrown afterwards and
     * leaves that display with its own default.
     */
    synchronized void claim(final Object owner, final Collection<Integer> displays) throws IOException {
        final Set<Integer> claimed = mClaims.computeIfAbsent(owner, ignored -> new HashSet<>());
        IOException failure = null;
        for (final int displayId : displays) {
            if (displayId <= 0) continue;
            claimed.add(displayId);
            if (mPrepared.contains(displayId)) continue;
            try {
                mApi.prepare(displayId);
                mPrepared.add(displayId);
            } catch (IOException error) {
                if (failure == null) failure = error;
            }
        }
        if (failure != null) throw failure;
    }

    /** Drops {@code owner}'s claim and releases the prepared displays nobody claims any more. */
    synchronized void drop(final Object owner) throws IOException {
        if (mClaims.remove(owner) == null) return;
        final List<Integer> unclaimed = new ArrayList<>();
        for (final int displayId : mPrepared) {
            if (mClaims.values().stream().noneMatch(claimed -> claimed.contains(displayId))) {
                unclaimed.add(displayId);
            }
        }
        IOException failure = null;
        for (final int displayId : unclaimed) {
            mPrepared.remove(displayId);
            try {
                mApi.release(displayId);
            } catch (IOException error) {
                if (failure == null) failure = error;
            }
        }
        if (failure != null) throw failure;
    }
}
