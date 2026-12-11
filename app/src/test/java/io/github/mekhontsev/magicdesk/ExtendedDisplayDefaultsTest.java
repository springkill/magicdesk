package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.Test;

public final class ExtendedDisplayDefaultsTest {
    private final List<String> mCalls = new ArrayList<>();
    private Set<Integer> mFailing = Set.of();
    private final ExtendedDisplayDefaults mDefaults = new ExtendedDisplayDefaults(
            new ExtendedDisplayDefaults.Api() {
                @Override
                public void prepare(final int displayId) throws IOException {
                    mCalls.add("prepare " + displayId);
                    if (mFailing.contains(displayId)) throw new IOException("no shell access");
                }

                @Override
                public void release(final int displayId) {
                    mCalls.add("release " + displayId);
                }
            });

    @Test
    public void onlySecondaryDisplaysArePreparedOnce() throws IOException {
        final Object launch = new Object();
        final Object desktop = new Object();
        mDefaults.claim(launch, List.of(44, 0));
        mDefaults.claim(desktop, List.of(44, 0));

        assertEquals(List.of("prepare 44"), mCalls);
    }

    @Test
    public void aDisplayIsReleasedOnlyAfterItsLastClaim() throws IOException {
        final Object launch = new Object();
        final Object desktop = new Object();
        mDefaults.claim(launch, List.of(44, 0));
        mDefaults.claim(desktop, List.of(44, 0));
        mDefaults.drop(launch);
        assertEquals(List.of("prepare 44"), mCalls);

        mDefaults.drop(desktop);
        assertEquals(List.of("prepare 44", "release 44"), mCalls);
        mDefaults.drop(desktop);
        assertEquals(List.of("prepare 44", "release 44"), mCalls);
    }

    @Test
    public void aReplacementDesktopKeepsTheSharedDisplayAndReleasesTheDeparted() throws IOException {
        final Object previous = new Object();
        final Object next = new Object();
        mDefaults.claim(previous, List.of(43, 0));
        mDefaults.claim(next, List.of(44, 0));
        mDefaults.drop(previous);

        assertEquals(List.of("prepare 43", "prepare 44", "release 43"), mCalls);
    }

    @Test
    public void aFailedPreparationIsRetriedAndNeverReleased() throws IOException {
        mFailing = Set.of(44);
        final Object first = new Object();
        assertThrows(IOException.class, () -> mDefaults.claim(first, List.of(44, 45, 0)));
        mFailing = Set.of();
        final Object second = new Object();
        mDefaults.claim(second, List.of(44, 0));
        mDefaults.drop(first);
        mDefaults.drop(second);

        assertEquals(List.of("prepare 44", "prepare 45", "prepare 44", "release 45", "release 44"), mCalls);
    }
}
