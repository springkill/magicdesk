package io.github.mekhontsev.magicdesk;

/**
 * Graphical presentation and keyboard data, independent of command execution identity.
 * {@code outputs} is the number of host windows a whole Wayland desktop opens, one per display
 * it spans; every other launch has one.
 */
record GraphicalLaunchOptions(GraphicalProtocol protocol, boolean desktop, String keyboardDirectory,
        String startupClass, String fileEnvironment, GraphicalConnectionMode connectionMode, int outputs) {
    /** The most displays one desktop spans, as for X11 monitors. */
    static final int OUTPUT_LIMIT = 4;

    GraphicalLaunchOptions(GraphicalProtocol protocol, boolean desktop, String keyboardDirectory,
            String startupClass, String fileEnvironment, GraphicalConnectionMode connectionMode) {
        this(protocol, desktop, keyboardDirectory, startupClass, fileEnvironment, connectionMode, 1);
    }
    GraphicalLaunchOptions(GraphicalProtocol protocol, boolean desktop, String keyboardDirectory,
            String startupClass, String fileEnvironment) {
        this(protocol, desktop, keyboardDirectory, startupClass, fileEnvironment, GraphicalConnectionMode.AUTO);
    }
    GraphicalLaunchOptions(boolean desktop, String keyboardDirectory, String startupClass, String fileEnvironment) {
        this(GraphicalProtocol.X11, desktop, keyboardDirectory, startupClass, fileEnvironment);
    }
    GraphicalLaunchOptions(boolean desktop, String keyboardDirectory) { this(desktop, keyboardDirectory, "", ""); }
    GraphicalLaunchOptions(boolean desktop, String keyboardDirectory, String startupClass) {
        this(desktop, keyboardDirectory, startupClass, "");
    }
    GraphicalLaunchOptions {
        if (protocol == null) throw new IllegalArgumentException("Missing graphical protocol");
        if (connectionMode == null || (protocol != GraphicalProtocol.WAYLAND && connectionMode == GraphicalConnectionMode.INHERITED))
            throw new IllegalArgumentException("Inherited connection requires Wayland");
        keyboardDirectory = HostedKeyboardSource.normalize(keyboardDirectory);
        startupClass = startupClass == null ? "" : startupClass;
        if (startupClass.indexOf('\0') >= 0)
            throw new IllegalArgumentException("Invalid StartupWMClass");
        fileEnvironment = fileEnvironment == null ? "" : fileEnvironment;
        if (fileEnvironment.indexOf('\0') >= 0 || fileEnvironment.length() > 8192)
            throw new IllegalArgumentException("Invalid Linux file environment");
        if (outputs < 1 || outputs > OUTPUT_LIMIT)
            throw new IllegalArgumentException("A Linux desktop opens one to " + OUTPUT_LIMIT + " outputs");
        if (outputs > 1 && (protocol != GraphicalProtocol.WAYLAND || !desktop))
            throw new IllegalArgumentException("Only a whole Wayland desktop opens several outputs");
    }

    /** The same launch opening {@code count} host windows, one per display. */
    GraphicalLaunchOptions withOutputs(int count) {
        return new GraphicalLaunchOptions(protocol, desktop, keyboardDirectory, startupClass, fileEnvironment,
                connectionMode, count);
    }

}
