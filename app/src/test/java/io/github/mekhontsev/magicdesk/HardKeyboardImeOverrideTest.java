package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class HardKeyboardImeOverrideTest {
    private static final class Device implements HardKeyboardImeOverride.Settings {
        String value;
        int writes;
        @Override public String get() { return value == null ? "null" : value; }
        @Override public void put(final String next) { value = next; writes++; }
        @Override public void delete() { value = null; writes++; }
    }

    /** Survives a process: a new owner reads the same journal. */
    private static final class Disk implements HardKeyboardImeOverride.Journal {
        String content;
        @Override public String read() { return content; }
        @Override public void write(final String previous) { content = previous; }
        @Override public void clear() { content = null; }
    }

    @Test public void aKilledOwnerCannotLeaveTheOverrideAsTheUsersValue() throws Exception {
        final Device device = new Device();
        device.value = "0";
        final Disk disk = new Disk();
        new HardKeyboardImeOverride(device, disk).enable();
        assertEquals("1", device.value);

        // The process dies with the override active; the next runtime enables it again first.
        final HardKeyboardImeOverride next = new HardKeyboardImeOverride(device, disk);
        next.enable();
        assertTrue(next.restore());
        assertEquals("the override replaced the user's value", "0", device.value);
        assertNull(disk.content);
    }

    @Test public void recoveryRestoresAJournalLeftByAKilledOwner() throws Exception {
        final Device device = new Device();
        final Disk disk = new Disk();
        new HardKeyboardImeOverride(device, disk).enable();
        assertEquals("", disk.content);
        assertTrue(new HardKeyboardImeOverride(device, disk).restore());
        assertNull("an absent setting must be deleted again", device.value);
    }

    @Test public void restoringWithoutAnOverrideChangesNothing() throws Exception {
        final Device device = new Device();
        device.value = "1";
        assertFalse(new HardKeyboardImeOverride(device, new Disk()).restore());
        assertEquals(0, device.writes);
        assertEquals("1", device.value);
    }
}
