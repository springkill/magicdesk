package io.github.mekhontsev.magicdesk;

import android.view.InputDevice;
import android.view.WindowManager;

/**
 * A connected physical keyboard makes the soft keyboard an explicit request.
 *
 * <p>Android normally hides the IME through the display configuration, but routed input
 * associates the keyboard with one display: every other display then reports no keys, and a
 * hosted editor that gains focus there would show the IME automatically. The device inventory,
 * not the per-display configuration, therefore decides whether focus may show the IME.
 */
final class PhysicalKeyboardSoftInput {
    private PhysicalKeyboardSoftInput() { }

    static boolean isExternalAlphabetic(InputDevice device) {
        return device != null && !device.isVirtual() && device.isExternal()
                && (device.getSources() & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                && device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
    }

    static boolean connected() {
        for (int id : InputDevice.getDeviceIds()) {
            if (isExternalAlphabetic(InputDevice.getDevice(id))) return true;
        }
        return false;
    }

    /** Replaces only the focus state; the window keeps its resize or pan adjustment. */
    static int softInputMode(int current, boolean keyboard) {
        int state = keyboard ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED;
        return (current & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE) | state;
    }
}
