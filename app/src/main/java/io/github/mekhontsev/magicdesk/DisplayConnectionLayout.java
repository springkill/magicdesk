package io.github.mekhontsev.magicdesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * What starts on each display when the user connects an external display.
 *
 * <p>The external display and the built-in display each take one role. A Linux
 * role opens {@link #linuxEntry}, a guest desktop entry whose graphics mode is a
 * whole desktop, full-screen on that display. Linux on both displays is one desktop
 * spanning them, not two sessions. The layout only describes the request; admission,
 * ordering and failures belong to the auto-start.
 */
record DisplayConnectionLayout(Role external, Role builtIn, String linuxEntry) {
    enum Role {
        /** Leave the display unchanged. */
        NONE,
        /** The ASL Desktop. */
        DESKTOP,
        /** A full-screen Linux desktop from {@link #linuxEntry}. */
        LINUX
    }

    static final DisplayConnectionLayout OFF = new DisplayConnectionLayout(Role.NONE, Role.NONE, "");

    private static final String EXTERNAL = "external";
    private static final String BUILT_IN = "builtIn";
    private static final String LINUX_ENTRY = "linuxEntry";

    /**
     * The role pairs Settings offers, {@link #OFF} first. The external display always takes a
     * role: the layout answers a connection.
     */
    static final List<DisplayConnectionLayout> CHOICES = List.of(OFF,
            new DisplayConnectionLayout(Role.DESKTOP, Role.NONE, ""),
            new DisplayConnectionLayout(Role.DESKTOP, Role.DESKTOP, ""),
            new DisplayConnectionLayout(Role.LINUX, Role.NONE, ""),
            new DisplayConnectionLayout(Role.LINUX, Role.DESKTOP, ""),
            new DisplayConnectionLayout(Role.DESKTOP, Role.LINUX, ""),
            new DisplayConnectionLayout(Role.LINUX, Role.LINUX, ""));

    /** One display and the role it takes, in start order. */
    record Step(int displayId, Role role) { }

    DisplayConnectionLayout {
        if (external == null || builtIn == null) throw new IllegalArgumentException("display role is required");
        linuxEntry = linuxEntry == null ? "" : linuxEntry;
        if (linuxEntry.indexOf('\0') >= 0) throw new IllegalArgumentException("invalid Linux desktop entry");
    }

    boolean active() {
        return external != Role.NONE || builtIn != Role.NONE;
    }

    boolean usesLinux() {
        return external == Role.LINUX || builtIn == Role.LINUX;
    }

    /**
     * One Linux desktop extended across the external display (its primary monitor) and the
     * built-in display, instead of a separate start on each.
     */
    boolean spansLinux() {
        return external == Role.LINUX && builtIn == Role.LINUX;
    }

    /** Whether both displays take the same roles, whichever Linux entry each names. */
    boolean sameRoles(final DisplayConnectionLayout other) {
        return other != null && external == other.external && builtIn == other.builtIn;
    }

    /** The roles of {@code choice} with this layout's Linux entry, kept for a later Linux choice. */
    DisplayConnectionLayout withRolesOf(final DisplayConnectionLayout choice) {
        return new DisplayConnectionLayout(choice.external, choice.builtIn, linuxEntry);
    }

    DisplayConnectionLayout withLinuxEntry(final String entry) {
        return new DisplayConnectionLayout(external, builtIn, entry);
    }

    /**
     * The arriving display starts first: it is the one the user just attached.
     * The built-in display follows, so a failure there cannot delay the new output.
     */
    List<Step> steps(final int externalDisplayId) {
        if (externalDisplayId <= 0) throw new IllegalArgumentException("external display required");
        final List<Step> steps = new ArrayList<>(2);
        if (external != Role.NONE) steps.add(new Step(externalDisplayId, external));
        if (builtIn != Role.NONE) steps.add(new Step(0, builtIn));
        return List.copyOf(steps);
    }

    JSONObject toJson() throws JSONException {
        final JSONObject json = new JSONObject()
                .put(EXTERNAL, external.name())
                .put(BUILT_IN, builtIn.name());
        if (!linuxEntry.isEmpty()) json.put(LINUX_ENTRY, linuxEntry);
        return json;
    }

    /** Unknown or missing values select {@link Role#NONE}; a stored layout never starts more than it names. */
    static DisplayConnectionLayout fromJson(final JSONObject json) {
        if (json == null) return OFF;
        final String entry = json.optString(LINUX_ENTRY, "");
        return new DisplayConnectionLayout(role(json.optString(EXTERNAL, "")),
                role(json.optString(BUILT_IN, "")), entry.indexOf('\0') >= 0 ? "" : entry);
    }

    private static Role role(final String value) {
        try {
            return Role.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return Role.NONE;
        }
    }
}
