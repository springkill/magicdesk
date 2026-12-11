package io.github.mekhontsev.magicdesk;

import org.junit.Test;

/** Runs the production landing catcher with host window doubles. */
public final class PointerEdgeCatcherTest {
    @Test public void aLandingHidesTheCursorOverTheWholeArrivalDisplay() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", """
                static class Log { static void w(String tag, String message, Throwable error) { } }
                static class PointerIcon {
                    static final int TYPE_NULL = 0;
                    static final PointerIcon HIDDEN = new PointerIcon();
                    static PointerIcon getSystemIcon(Object context, int type) {
                        check(type == TYPE_NULL, "the landing cursor was not hidden");
                        return HIDDEN;
                    }
                }
                static class View {
                    PointerIcon icon;
                    void setPointerIcon(PointerIcon icon) { this.icon = icon; }
                    Object getContext() { return null; }
                    boolean isAttachedToWindow() { return true; }
                }
                static class WindowManager {
                    int updates;
                    void updateViewLayout(View view, LayoutParams params) { updates++; }
                    static class LayoutParams { int width, height, x, y; }
                }
                record Strip(int displayId, View view, WindowManager.LayoutParams params,
                        DisplayArrangement.Edge edge, int displayWidth, int displayHeight) { }
                final Map<Integer, List<Strip>> mStrips = new HashMap<>();
                final Map<Integer, WindowManager> mWindowManagers = new HashMap<>();
                Strip mCatcher;
                static final String TAG = "test";
                """ + RuntimeSourceFixture.methods("PointerEdgeCrossing", "setCatcher", "layout", "update") + """
                public static void verify() throws Exception {
                    Fixture f = new Fixture();
                    WindowManager windows = new WindowManager();
                    f.mWindowManagers.put(40, windows);
                    var left = new Strip(40, new View(), new WindowManager.LayoutParams(),
                            DisplayArrangement.Edge.LEFT, 3840, 2160);
                    var top = new Strip(40, new View(), new WindowManager.LayoutParams(),
                            DisplayArrangement.Edge.TOP, 3840, 2160);
                    layout(left, 1);
                    layout(top, 1);
                    f.mStrips.put(40, List.of(top, left));

                    f.setCatcher(40, DisplayArrangement.Edge.LEFT);
                    check(f.mCatcher == left && left.params().width == 3840 && left.params().height == 2160
                            && left.params().x == 0 && left.params().y == 0,
                            "Android's centred cursor lay outside the landing catcher");
                    check(left.view().icon == PointerIcon.HIDDEN, "the cursor showed during the landing");
                    check(top.view().icon == null && top.params().height == 1, "another edge became a catcher");

                    f.setCatcher(-1, null);
                    check(f.mCatcher == null && left.params().width == 1 && left.params().height == 2160,
                            "the catcher kept covering the display");
                    check(left.view().icon == null, "the cursor stayed hidden after the landing");
                    check(windows.updates == 2, "the catcher layout was not applied");
                }
                """, "DisplayArrangement");
    }
}
