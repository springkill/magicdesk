package io.github.mekhontsev.magicdesk;

import android.view.Display;
import android.view.Surface;
import java.util.ArrayList;
import java.util.List;

/**
 * The frame rate a hosted desktop asks of its display. A Surface without a vote is left to
 * Android's content heuristics, which keep a desktop's display below the rate the user chose.
 */
final class HostedFrameRate {
    record Mode(int width, int height, float refreshRate) { }

    private HostedFrameRate() { }

    /** The fastest mode at the current size; the user's refresh setting still caps it. */
    static float peak(Mode current, List<Mode> modes) {
        float peak = current.refreshRate();
        for (Mode mode : modes)
            if (mode.width() == current.width() && mode.height() == current.height())
                peak = Math.max(peak, mode.refreshRate());
        return peak;
    }

    /** A display rate in mHz for a Wayland output, or 0 to follow the server's clock. */
    static int milliHz(float refreshRate) {
        int milliHz = Math.round(refreshRate * 1000);
        return milliHz >= 24000 && milliHz <= 240000 ? milliHz : 0;
    }

    static void request(Surface surface, Display display) {
        if (surface == null || !surface.isValid() || display == null) return;
        var modes = new ArrayList<Mode>();
        for (Display.Mode mode : display.getSupportedModes()) modes.add(mode(mode));
        // A seamless switch only: an external display must not blank for a mode change.
        surface.setFrameRate(peak(mode(display.getMode()), modes),
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
    }

    private static Mode mode(Display.Mode mode) {
        return new Mode(mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
    }
}
