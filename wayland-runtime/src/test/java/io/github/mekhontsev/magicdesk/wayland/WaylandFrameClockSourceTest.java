package io.github.mekhontsev.magicdesk.wayland;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/**
 * The executor is started by app_process, not zygote. Firmware hooks in the Java
 * Choreographer's frame dispatch may call natives registered only in zygote
 * processes, so the display clock must come from the native AChoreographer.
 */
public final class WaylandFrameClockSourceTest {
    private static final Path SERVER =
            Path.of("src/main/java/io/github/mekhontsev/magicdesk/wayland/WaylandServer.java");
    private static final Path JNI = Path.of("src/main/cpp/wayland_jni.c");

    @Test public void executorDoesNotUseTheJavaChoreographer() throws Exception {
        final String server = Files.readString(SERVER);
        assertFalse(server.contains("import android.view.Choreographer"));
        assertFalse(server.contains("Choreographer.getInstance"));
        assertFalse(server.contains("postFrameCallback"));
    }

    @Test public void displayClockTicksArriveFromTheNativeChoreographer() throws Exception {
        final String jni = Files.readString(JNI);
        assertTrue(jni.contains("AChoreographer_postFrameCallback64(choreographer, clock_tick, bridge)"));
        assertTrue(jni.contains("{\"onClockFrame\", \"(J)V\", &bridge->clock_frame}"));
        assertFalse(jni.contains("\"requestFrame\""));
        assertTrue(Files.readString(SERVER).contains("private void onClockFrame(long time)"));
    }
}
