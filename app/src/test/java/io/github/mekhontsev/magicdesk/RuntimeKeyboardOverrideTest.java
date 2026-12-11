package io.github.mekhontsev.magicdesk;

import org.junit.Test;

/** Runs the production software-keyboard policy with a host settings double. */
public final class RuntimeKeyboardOverrideTest {
    @Test public void onlyAnExplicitRequestShowsTheSoftwareKeyboardBesideAHardwareKeyboard() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", """
                static final String TAG = "test";
                static class Log {
                    static void i(String tag, String message) { }
                    static void w(String tag, String message, Throwable error) { }
                }
                static class Display { static final int DEFAULT_DISPLAY = 0, INVALID_DISPLAY = -1; }
                static class CompatibilityDiagnostics {
                    static void record(String code, String title, String detail, Throwable error) { }
                }
                static class ShellAccess {
                    static boolean ready = true;
                    static boolean isReady() { return ready; }
                    static String usefulMessage(Throwable error) { return String.valueOf(error.getMessage()); }
                }
                static class TaskRepository {
                    record ActionResult(boolean success, String message) { }
                    interface ActionCallback { void onComplete(ActionResult result); }
                }
                static void notifySelection(TaskRepository.ActionCallback callback, boolean success, String message) {
                    callback.onComplete(new TaskRepository.ActionResult(success, message));
                }
                static class Handler { void post(Runnable action) { action.run(); } }
                static class Session {
                    final List<Integer> keyboards = new ArrayList<>();
                    void showKeyboard(int displayId, TaskRepository.ActionCallback completion) {
                        check("1".equals(device.value), "the keyboard was requested before the setting allowed it");
                        keyboards.add(displayId);
                    }
                }
                static class Device implements HardKeyboardImeOverride.Settings {
                    String value = "0";
                    public String get() { return value; }
                    public void put(String next) { value = next; }
                    public void delete() { value = null; }
                }
                static class Disk implements HardKeyboardImeOverride.Journal {
                    String content;
                    public String read() { return content; }
                    public void write(String previous) { content = previous; }
                    public void clear() { content = null; }
                }
                static final Device device = new Device();
                final Disk disk = new Disk();
                final HardKeyboardImeOverride mImeOverride = new HardKeyboardImeOverride(device, disk);
                final ExecutorService mImeWorker = Executors.newSingleThreadExecutor();
                final Handler mHandler = new Handler();
                final Session mInputSession = new Session();
                boolean mDestroyed, mKeyboardRequested;
                Boolean mImeOverrideActive;
                volatile int mInputDisplayId = -1;
                void drain() throws Exception { mImeWorker.submit(() -> { }).get(2, TimeUnit.SECONDS); }
                """ + RuntimeSourceFixture.methods("RuntimeDisplayInputCoordinator",
                        "updateShowImeOverride", "controlsExternalDisplay", "showKeyboard", "closeImeOverride") + """
                public static void verify() throws Exception {
                    Fixture f = new Fixture();
                    for (int target : new int[] {40, 0, 40}) {
                        f.mInputDisplayId = target;
                        f.updateShowImeOverride();
                        f.drain();
                        check("0".equals(device.value), "routing to display " + target
                                + " showed the software keyboard beside the hardware keyboard");
                    }
                    f.showKeyboard(40, ignored -> { });
                    f.drain();
                    check("1".equals(device.value) && f.mInputSession.keyboards.equals(List.of(40)),
                            "an explicit request did not show the software keyboard");
                    f.mInputDisplayId = 0;
                    f.updateShowImeOverride();
                    f.drain();
                    check("0".equals(device.value), "the built-in display kept the override");
                    f.mInputDisplayId = 40;
                    f.updateShowImeOverride();
                    f.drain();
                    check("1".equals(device.value), "the request ended when the pointer crossed back");
                    f.mInputDisplayId = -1;
                    f.updateShowImeOverride();
                    f.mInputDisplayId = 40;
                    f.updateShowImeOverride();
                    f.drain();
                    check("0".equals(device.value) && f.disk.content == null,
                            "the request outlived the released input");
                    f.closeImeOverride();
                    check(f.mImeWorker.awaitTermination(2, TimeUnit.SECONDS), "worker leaked");
                }
                """, "HardKeyboardImeOverride");
    }

    @Test public void aRuntimeRecoversTheValueAKilledRuntimeLeftBehind() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", """
                static final String TAG = "test";
                static class Log {
                    static void i(String tag, String message) { }
                    static void w(String tag, String message, Throwable error) { }
                }
                static class Display { static final int DEFAULT_DISPLAY = 0, INVALID_DISPLAY = -1; }
                static class CompatibilityDiagnostics {
                    static void record(String code, String title, String detail, Throwable error) { }
                }
                static class ShellAccess {
                    static boolean ready = false;
                    static boolean isReady() { return ready; }
                    static String usefulMessage(Throwable error) { return String.valueOf(error.getMessage()); }
                }
                static class Handler { void post(Runnable action) { action.run(); } }
                static class Device implements HardKeyboardImeOverride.Settings {
                    String value = "1";
                    public String get() { return value; }
                    public void put(String next) { value = next; }
                    public void delete() { value = null; }
                }
                static class Disk implements HardKeyboardImeOverride.Journal {
                    String content = "0";
                    public String read() { return content; }
                    public void write(String previous) { content = previous; }
                    public void clear() { content = null; }
                }
                static final Device device = new Device();
                final Disk disk = new Disk();
                final HardKeyboardImeOverride mImeOverride = new HardKeyboardImeOverride(device, disk);
                final ExecutorService mImeWorker = Executors.newSingleThreadExecutor();
                final Handler mHandler = new Handler();
                boolean mDestroyed, mKeyboardRequested;
                Boolean mImeOverrideActive;
                volatile int mInputDisplayId = 40;
                """ + RuntimeSourceFixture.methods("RuntimeDisplayInputCoordinator",
                        "updateShowImeOverride", "controlsExternalDisplay") + """
                public static void verify() throws Exception {
                    Fixture f = new Fixture();
                    f.updateShowImeOverride();
                    f.mImeWorker.submit(() -> { }).get(2, TimeUnit.SECONDS);
                    check("1".equals(device.value) && f.disk.content != null,
                            "recovery wrote without the privileged shell");
                    ShellAccess.ready = true;
                    f.updateShowImeOverride();
                    f.mImeWorker.submit(() -> { }).get(2, TimeUnit.SECONDS);
                    check("0".equals(device.value) && f.disk.content == null,
                            "the killed runtime's override stayed as the user's value");
                    f.mImeWorker.shutdown();
                }
                """, "HardKeyboardImeOverride");
    }
}
