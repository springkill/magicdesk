package io.github.mekhontsev.magicdesk;

import org.junit.Test;

public final class StartInitialSectionTest {
    @Test public void desktopStartOpensOnTheThemesFirstSection() throws Exception {
        RuntimeSourceFixture.verify("""
                enum StartMenuScope { DESKTOP, APPLICATIONS }
                static class ShellComposition {
                    enum Section { RECENT, APPS, RUNNING, TOOLS, ANDROID, MAGICDESK, TERMUX, LINUX, SHORTCUTS;
                        boolean source() { return ordinal() >= ANDROID.ordinal(); } }
                }
                static final int MENU_RECENT = 0, MENU_APPS = 1, MENU_TOOLS = 2, MENU_RUNNING = 4, SOURCE_MODE = 10;
                static int start(StartMenuScope scope, ShellComposition.Section... sections) {
                    return initialMode(scope, List.of(sections));
                }
                public static void verify() {
                    check(start(StartMenuScope.DESKTOP, ShellComposition.Section.APPS, ShellComposition.Section.RECENT) == MENU_APPS,
                            "Desktop Start skipped Apps listed first");
                    check(start(StartMenuScope.DESKTOP, ShellComposition.Section.RECENT, ShellComposition.Section.APPS) == MENU_RECENT,
                            "Desktop Start skipped Recent listed first");
                    check(start(StartMenuScope.DESKTOP, ShellComposition.Section.ANDROID, ShellComposition.Section.RECENT)
                            == SOURCE_MODE + ShellComposition.Section.ANDROID.ordinal(), "a first source section was skipped");
                    check(start(StartMenuScope.DESKTOP) == MENU_APPS, "an empty layout did not fall back to applications");
                    check(start(StartMenuScope.APPLICATIONS, ShellComposition.Section.RECENT, ShellComposition.Section.APPS) == MENU_APPS,
                            "the applications scope did not open on applications");
                    check(start(StartMenuScope.APPLICATIONS, ShellComposition.Section.RECENT, ShellComposition.Section.LINUX)
                            == SOURCE_MODE + ShellComposition.Section.LINUX.ordinal(),
                            "the applications scope did not use the first application source");
                }
                """ + RuntimeSourceFixture.methods("StartMenuContent", "initialMode", "sectionMode")
                + RuntimeSourceFixture.methods("StartMenuContent", "firstAppsMode").replaceAll(
                        "(?s)private int firstAppsMode\\(\\) \\{.*?\\n    \\}\\n", "").replace("StartMenuContent::", "Fixture::"));
    }
}
