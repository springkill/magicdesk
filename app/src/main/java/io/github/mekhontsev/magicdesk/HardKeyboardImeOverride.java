package io.github.mekhontsev.magicdesk;

import java.io.IOException;

/**
 * Temporary ownership of Android's {@code show_ime_with_hard_keyboard} setting.
 *
 * <p>The user's value is journaled before the first write and restored from the journal, so a
 * process killed while the override is active (an APK update, a crash) cannot leave the
 * override behind as the user's value. Every operation runs on one caller-owned serial thread.
 */
final class HardKeyboardImeOverride {
    static final String NAME = "show_ime_with_hard_keyboard";

    interface Settings {
        /** The current value, or null when the setting is absent or unreadable. */
        String get() throws IOException;
        void put(String value) throws IOException;
        void delete() throws IOException;
    }

    interface Journal {
        /** The journaled user value: null without a journal, empty when the setting was absent. */
        String read() throws IOException;
        void write(String previous) throws IOException;
        void clear() throws IOException;
    }

    private final Settings mSettings;
    private final Journal mJournal;

    HardKeyboardImeOverride(final Settings settings, final Journal journal) {
        mSettings = settings;
        mJournal = journal;
    }

    /** Shows the software keyboard with a hardware keyboard connected, keeping the first owner's value. */
    void enable() throws IOException {
        if (mJournal.read() == null) {
            final String current = mSettings.get();
            mJournal.write("0".equals(current) || "1".equals(current) ? current : "");
        }
        mSettings.put("1");
    }

    /** Restores the journaled user value; without a journal there is nothing to restore. */
    boolean restore() throws IOException {
        final String previous = mJournal.read();
        if (previous == null) return false;
        if (previous.isEmpty()) mSettings.delete();
        else mSettings.put(previous);
        mJournal.clear();
        return true;
    }
}
