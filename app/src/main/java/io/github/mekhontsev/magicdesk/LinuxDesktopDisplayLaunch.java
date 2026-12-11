package io.github.mekhontsev.magicdesk;

import android.content.Context;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Opens a Linux whole-desktop entry full-screen on one display.
 *
 * <p>It is the {@code launch_desktop_entry} path with a fixed guest source, display
 * placement and full-screen presentation: Linux graphics are a shared service, so the
 * launch neither acquires HOME nor requires a Desktop on the display.
 */
final class LinuxDesktopDisplayLaunch {
    private LinuxDesktopDisplayLaunch() {
    }

    /** Guest entries that present a whole Linux desktop. Reads the guest catalog; not on the UI thread. */
    static List<DesktopApplicationRepository.Entry> choices(final Context context) throws IOException {
        final List<DesktopApplicationRepository.Entry> desktops = new ArrayList<>();
        for (final DesktopApplicationRepository.Entry entry : ApplicationCatalog.loadGuest(context)) {
            if (isWholeDesktop(entry.shortcut)) desktops.add(entry);
        }
        return desktops;
    }

    /**
     * The desktops a display layout can open, in the order offered. One desktop across several
     * displays needs X11; on one display Wayland desktops come first and are the default.
     */
    static <T> List<T> forLayout(final List<T> desktops, final Function<T, GraphicalProtocol> protocol,
            final boolean spans) {
        return desktops.stream()
                .filter(desktop -> !spans || protocol.apply(desktop) == GraphicalProtocol.X11)
                .sorted(Comparator.comparingInt(desktop -> protocol.apply(desktop) == GraphicalProtocol.WAYLAND ? 0 : 1))
                .toList();
    }

    static boolean isWholeDesktop(final DesktopApplicationShortcut shortcut) {
        return shortcut != null && shortcut.graphics != null && shortcut.graphics.desktop();
    }

    /**
     * Starts {@code entryPath} on {@code displayId}. Reads the guest catalog, so the caller is
     * off the UI thread. {@code complete} runs once with null or the failure: on the caller's
     * thread when the entry cannot be resolved, otherwise on the main thread.
     */
    static void start(final Context context, final String entryPath, final int displayId,
            final Consumer<Throwable> complete) {
        final DesktopLaunchRequest request;
        final ToolLaunchTarget target = ToolLaunchTarget.display(displayId);
        final String uniqueId;
        try {
            if (entryPath == null || entryPath.isEmpty()) {
                throw new IllegalStateException("no Linux desktop is selected");
            }
            final DesktopEntry entry = DesktopEntrySource.GUEST.read(context, entryPath);
            if (!(entry instanceof DesktopApplicationShortcut application) || !isWholeDesktop(application)) {
                throw new IllegalStateException("not a Linux desktop entry: " + entryPath);
            }
            request = ApplicationEntryLauncher.present(
                    DesktopLaunchRequest.from(application, DesktopLaunchArguments.empty(), entryPath), target,
                    DesktopLaunchPresentation.forMode(DesktopLaunchMode.FULLSCREEN));
            uniqueId = DesktopDisplayCatalog.require(displayId, null).uniqueId;
        } catch (IOException | RuntimeException error) {
            complete.accept(error);
            return;
        }
        ApplicationEntryLauncher.launch(context, request, target, uniqueId, () -> true, complete);
    }
}
