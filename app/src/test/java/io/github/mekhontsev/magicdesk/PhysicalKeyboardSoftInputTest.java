package io.github.mekhontsev.magicdesk;

import org.junit.Test;

/** Runs the production soft-keyboard policy with host doubles for devices, windows and the IME. */
public final class PhysicalKeyboardSoftInputTest {
    private static final String DEVICES = """
            static class InputDevice {
                static final int SOURCE_KEYBOARD = 0x101, SOURCE_MOUSE = 0x2002;
                static final int KEYBOARD_TYPE_NON_ALPHABETIC = 1, KEYBOARD_TYPE_ALPHABETIC = 2;
                static final Map<Integer, InputDevice> DEVICES = new LinkedHashMap<>();
                final boolean virtual, external; final int sources, type;
                InputDevice(boolean virtual, boolean external, int sources, int type) {
                    this.virtual = virtual; this.external = external; this.sources = sources; this.type = type;
                }
                boolean isVirtual() { return virtual; }
                boolean isExternal() { return external; }
                int getSources() { return sources; }
                int getKeyboardType() { return type; }
                static int[] getDeviceIds() { return DEVICES.keySet().stream().mapToInt(Integer::intValue).toArray(); }
                static InputDevice getDevice(int id) { return DEVICES.get(id); }
            }
            static class WindowManager {
                static class LayoutParams {
                    static final int SOFT_INPUT_MASK_STATE = 0x0f, SOFT_INPUT_STATE_UNSPECIFIED = 0,
                            SOFT_INPUT_STATE_ALWAYS_HIDDEN = 3, SOFT_INPUT_ADJUST_RESIZE = 0x10;
                    int softInputMode;
                }
            }
            """;

    @Test public void onlyAnExternalPhysicalKeyboardMakesTheSoftKeyboardExplicit() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", DEVICES
                + RuntimeSourceFixture.methods("PhysicalKeyboardSoftInput",
                        "isExternalAlphabetic", "connected", "softInputMode") + """
                public static void verify() {
                    InputDevice.DEVICES.put(1, new InputDevice(false, false, InputDevice.SOURCE_KEYBOARD,
                            InputDevice.KEYBOARD_TYPE_ALPHABETIC));
                    InputDevice.DEVICES.put(2, new InputDevice(true, true, InputDevice.SOURCE_KEYBOARD,
                            InputDevice.KEYBOARD_TYPE_ALPHABETIC));
                    InputDevice.DEVICES.put(3, new InputDevice(false, true, InputDevice.SOURCE_KEYBOARD,
                            InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC));
                    InputDevice.DEVICES.put(4, new InputDevice(false, true, InputDevice.SOURCE_MOUSE,
                            InputDevice.KEYBOARD_TYPE_ALPHABETIC));
                    InputDevice.DEVICES.put(5, null);
                    check(!connected(), "a built-in, virtual, non-alphabetic or pointer device hid the IME");
                    InputDevice.DEVICES.put(6, new InputDevice(false, true,
                            InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_MOUSE, InputDevice.KEYBOARD_TYPE_ALPHABETIC));
                    check(connected(), "a Bluetooth keyboard did not make the IME explicit");

                    int resize = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
                    check(softInputMode(resize, true) == (resize | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN),
                            "focus could still show the IME beside a physical keyboard");
                    check(softInputMode(resize | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN, false) == resize,
                            "removing the keyboard did not restore focus-driven IME");
                }
                """);
    }

    @Test public void aViewerFollowsKeyboardConnectionWithoutLosingItsResize() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", DEVICES + """
                static class PhysicalKeyboardSoftInput {
                    static boolean keyboard;
                    static boolean connected() { return keyboard; }
                    """ + RuntimeSourceFixture.methods("PhysicalKeyboardSoftInput", "softInputMode") + """
                }
                static class Window {
                    final WindowManager.LayoutParams attributes = new WindowManager.LayoutParams();
                    int updates;
                    WindowManager.LayoutParams getAttributes() { return attributes; }
                    void setSoftInputMode(int mode) { attributes.softInputMode = mode; updates++; }
                }
                final Window window = new Window();
                Window getWindow() { return window; }
                """ + RuntimeSourceFixture.methods("HostedViewerActivity", "applySoftInputState") + """
                public static void verify() {
                    Fixture viewer = new Fixture();
                    viewer.window.attributes.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
                    PhysicalKeyboardSoftInput.keyboard = true;
                    viewer.applySoftInputState();
                    check(viewer.window.attributes.softInputMode == (WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN),
                            "focus on another display could show the IME beside a Bluetooth keyboard");
                    viewer.applySoftInputState();
                    check(viewer.window.updates == 1, "an unchanged keyboard rewrote the window attributes");
                    PhysicalKeyboardSoftInput.keyboard = false;
                    viewer.applySoftInputState();
                    check(viewer.window.attributes.softInputMode == WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                            "a touch-only viewer kept the IME hidden");
                }
                """);
    }

    @Test public void aGuestEditorShowsTheImeImplicitlyOnlyWithoutAPhysicalKeyboard() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", """
                static class PhysicalKeyboardSoftInput {
                    static boolean keyboard;
                    static boolean connected() { return keyboard; }
                }
                static class InputMethodManager {
                    static final int SHOW_IMPLICIT = 1;
                    final List<String> calls = new ArrayList<>();
                    void restartInput(Object view) { calls.add("restart"); }
                    boolean showSoftInput(Object view, int flags) { calls.add("show" + flags); return true; }
                    boolean hideSoftInputFromWindow(Object token, int flags) { calls.add("hide"); return true; }
                }
                static class HostedTextInputConnection {
                    boolean observeGuest() { return false; }
                    boolean sameEditor() { return false; }
                    void update(InputMethodManager manager, Object view) { }
                }
                static class Context {
                    final InputMethodManager manager = new InputMethodManager();
                    <T> T getSystemService(Class<T> type) { return type.cast(manager); }
                }
                final Context context = new Context();
                HostedTextInputConnection textConnection;
                boolean editor = true;
                Context getContext() { return context; }
                boolean hasWindowFocus() { return true; }
                boolean onCheckIsTextEditor() { return editor; }
                Object getWindowToken() { return this; }
                """ + RuntimeSourceFixture.methods("HostedSurfaceView", "textInputChanged") + """
                public static void verify() {
                    Fixture view = new Fixture();
                    PhysicalKeyboardSoftInput.keyboard = true;
                    view.textInputChanged();
                    check(view.context.manager.calls.equals(List.of("restart")),
                            "a guest editor showed the IME beside a Bluetooth keyboard: " + view.context.manager.calls);
                    view.context.manager.calls.clear();
                    PhysicalKeyboardSoftInput.keyboard = false;
                    view.textInputChanged();
                    check(view.context.manager.calls.equals(List.of("restart", "show1")),
                            "a touch-only guest editor did not show the IME: " + view.context.manager.calls);
                    view.context.manager.calls.clear();
                    view.editor = false;
                    PhysicalKeyboardSoftInput.keyboard = true;
                    view.textInputChanged();
                    check(view.context.manager.calls.equals(List.of("restart", "hide")),
                            "leaving a guest editor did not hide the IME: " + view.context.manager.calls);
                }
                """);
    }
}
