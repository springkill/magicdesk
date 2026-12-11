package io.github.mekhontsev.magicdesk;

import android.view.Surface;
import io.github.mekhontsev.magicdesk.x11.X11Session;

final class X11SurfaceOutput implements HostedShellOutput {
    /** Receives each new Surface's size in pixels. */
    interface SizeListener { void sized(int width, int height); }

    private final X11Session.Output output;
    private final SizeListener sized;
    // UI thread. A monitor of an extended desktop asks for pointer capture: the X server then
    // moves and draws the pointer across every monitor, so it never crosses Android displays.
    private java.util.function.LongConsumer captureListener;
    private boolean captureWanted;
    private long captureSerial, lastSerial;

    X11SurfaceOutput(X11Session.Output output) { this(output, null); }

    X11SurfaceOutput(X11Session.Output output, SizeListener sized) { this.output = output; this.sized = sized; }

    @Override public void setSurface(Surface surface, int width, int height) {
        output.setSurface(surface, width, height);
        if (surface != null && sized != null) sized.sized(width, height);
    }
    @Override public void focus() {
        output.focus();
        // A request ends when the view cannot hold capture; focus makes it eligible again.
        requestCapture();
    }
    @Override public void captureListener(java.util.function.LongConsumer listener) {
        captureListener = listener;
        captureSerial = 0;
        requestCapture();
    }
    /** UI thread. Whether this view should hold pointer capture. */
    void wantCapture(boolean wanted) {
        if (captureWanted == wanted) return;
        captureWanted = wanted;
        if (wanted) requestCapture();
        else if (captureSerial != 0) {
            captureSerial = 0;
            if (captureListener != null) captureListener.accept(0);
        }
    }
    private void requestCapture() {
        if (!captureWanted || captureSerial != 0 || captureListener == null) return;
        captureSerial = ++lastSerial;
        captureListener.accept(captureSerial);
    }
    @Override public void pointerCapture(long serial, boolean captured) {
        if (captured) {
            if (serial == captureSerial) output.pointerCapture(true);
            return;
        }
        if (serial == captureSerial) captureSerial = 0;
        output.pointerCapture(false);
    }
    @Override public void relative(long serial, float dx, float dy) {
        if (serial != 0 && serial == captureSerial) output.relative(dx, dy);
    }
    @Override public void blur() { output.blur(); }
    @Override public java.util.concurrent.CompletableFuture<Void> present(Surface surface, ShellBounds viewport) {
        return output.present(surface, new io.github.mekhontsev.magicdesk.x11.X11ShellSurface.Rect(
                viewport.left(), viewport.top(), viewport.right(), viewport.bottom()));
    }
    @Override public void pointer(float x, float y) { output.pointer(x, y, 0, false); }
    @Override public void button(float x, float y, Button button, boolean down) {
        output.pointer(x, y, X11InputEncoding.button(button), down);
    }
    @Override public void scroll(float x, float y, float horizontal, float vertical) {
        output.scroll(x, y, horizontal, -vertical);
    }
    @Override public void key(int androidKey, int scanCode, boolean down) {
        output.key(androidKey, X11InputEncoding.scanCode(scanCode), down);
    }
    @Override public boolean supportsTouch() { return true; }
    @Override public boolean supportsTablet() { return true; }
    @Override public void touch(int contact, io.github.mekhontsev.magicdesk.hosted.HostedTouchPhase phase,
            float x, float y, float pressure) { output.touch(contact, phase, x, y, pressure); }
    @Override public void tablet(boolean eraser, boolean proximity, float x, float y, float pressure,
            float tiltX, float tiltY, int buttons) { output.tablet(eraser, proximity, x, y, pressure, tiltX, tiltY, buttons); }
    @Override public void cancelContacts() { output.cancelContacts(); }
    @Override public void text(io.github.mekhontsev.magicdesk.hosted.HostedTextState editor, String text) { output.text(text); }
    @Override public void close() { output.close(); }
}
