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
     * The desktops a display layout offers, in order. Wayland desktops come first and are the
     * default, on one display and across several: X11 spans displays as monitors of one screen,
     * Wayland as one nested-compositor output per display.
     */
    static <T> List<T> forLayout(final List<T> desktops, final Function<T, GraphicalProtocol> protocol) {
        return desktops.stream()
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
        start(context, entryPath, displayId, 1, complete);
    }

    /**
     * As {@link #start(Context, String, int, Consumer)}, asking a Wayland desktop for {@code outputs}
     * host windows. The viewer on {@code displayId} shows the first; the caller places the others.
     */
    static void start(final Context context, final String entryPath, final int displayId, final int outputs,
            final Consumer<Throwable> complete) {
        DesktopLaunchRequest request;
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
            if (outputs != 1) {
                request = request.withExec(request.exec.withGraphics(request.exec.graphics.withOutputs(outputs)));
            }
            uniqueId = DesktopDisplayCatalog.require(displayId, null).uniqueId;
        } catch (IOException | RuntimeException error) {
            complete.accept(error);
            return;
        }
        ApplicationEntryLauncher.launch(context, request, target, uniqueId, () -> true, complete);
    }
}
