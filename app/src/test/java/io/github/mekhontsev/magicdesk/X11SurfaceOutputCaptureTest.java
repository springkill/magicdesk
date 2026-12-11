package io.github.mekhontsev.magicdesk;

import org.junit.Test;

/** Runs the production X11 capture policy against the production Android capture owner. */
public final class X11SurfaceOutputCaptureTest {
    @Test public void aMonitorHoldsCaptureWheneverItsViewCan() throws Exception {
        RuntimeSourceFixture.verify("io.github.mekhontsev.magicdesk", """
                static final List<String> sent = new ArrayList<>();
                interface HostedSurfaceOutput {
                    default void captureListener(java.util.function.LongConsumer listener) { }
                    default void pointerCapture(long serial, boolean captured) { }
                }
                static class ResourceCleanup {
                    static Throwable combine(Throwable a, Throwable b) { return a; }
                }
                static class X11Session {
                    static class Output {
                        void focus() { sent.add("focus"); }
                        void pointerCapture(boolean captured) { sent.add("capture " + captured); }
                        void relative(float dx, float dy) { sent.add("relative " + dx + "," + dy); }
                    }
                }
                static class Output implements HostedSurfaceOutput {
                    final X11Session.Output output = new X11Session.Output();
                    java.util.function.LongConsumer captureListener;
                    boolean captureWanted;
                    long captureSerial, lastSerial;
                    """ + RuntimeSourceFixture.methods("X11SurfaceOutput", "focus", "captureListener",
                        "wantCapture", "requestCapture", "pointerCapture", "relative") + """
                }
                static class Host implements HostedPointerCapture.Host {
                    boolean captured; int requests;
                    public void request() { requests++; }
                    public void release() { captured = false; }
                    public boolean captured() { return captured; }
                }
                static """ + " " + RuntimeSourceFixture.nestedClass("HostedPointerCapture", "HostedPointerCapture") + """
                public static void verify() {
                    Host host = new Host();
                    HostedPointerCapture capture = new HostedPointerCapture(host);
                    Output output = new Output();
                    capture.bind(output);
                    check(host.requests == 0, "a single-display viewer requested capture");

                    // The extended desktop starts while another display has focus.
                    output.wantCapture(true);
                    check(host.requests == 0 && output.captureSerial == 0, "an unfocused view held a capture request");
                    output.relative(1, .1f, .1f);
                    check(!sent.contains("relative 0.1,0.1"), "motion moved the pointer without capture");

                    // Focus makes the view eligible; the monitor asks again and Android grants it.
                    capture.eligible(true);
                    output.focus();
                    check(host.requests == 1, "a focused monitor did not ask for capture");
                    host.captured = true; capture.changed(true);
                    check(sent.contains("capture true"), "granted capture did not reach the X server");
                    long serial = capture.serial();
                    output.relative(serial, .25f, -.5f);
                    check(sent.contains("relative 0.25,-0.5"), "captured motion did not move the X pointer");

                    // Focus moves to another display: Android ends capture; focus returns and it resumes.
                    host.captured = false; capture.changed(false);
                    check(sent.get(sent.size() - 1).equals("capture false"), "lost capture left the X cursor drawn");
                    output.focus();
                    check(host.requests == 2, "regained focus did not resume capture");
                    host.captured = true; capture.changed(true);

                    // The extended desktop ends: capture is released and the host pointer returns.
                    output.wantCapture(false);
                    check(sent.get(sent.size() - 1).equals("capture false"), "a single display kept a captured pointer");
                    output.focus();
                    check(host.requests == 2, "a single-display viewer asked for capture again");
                }
                """);
    }
}
