package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.PackSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LaunchInterceptTest {
    @TempDir
    Path folder;

    private void write(String file, long minutesAgo) throws Exception {
        Path p = folder.resolve(file);
        Files.writeString(p, "x");
        Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis() - minutesAgo * 60_000));
    }

    @Test
    void launchThatReachedTheTitleScreenThenCrashedIsNotAStartupProblem() throws Exception {
        // Test Pack: started 19:04, title screen 19:06, crashed later while playing.
        write(LaunchIntercept.LAST_LAUNCH_FILE, 10);
        write(PackSnapshot.FILE, 8);
        assertTrue(LaunchIntercept.reachedTitleScreen(folder));
    }

    @Test
    void launchThatCrashedDuringLoadingNeverSavedAGoodLaunch() throws Exception {
        write(PackSnapshot.FILE, 60); // an older launch that worked
        write(LaunchIntercept.LAST_LAUNCH_FILE, 10);
        assertFalse(LaunchIntercept.reachedTitleScreen(folder));
    }

    private static final String MISSING_LIB = """
            ---- Minecraft Crash Report ----
            Time: 2026-10-08 12:30:00
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed

            -- Mod loading issue for: demomachines --
            Details:
            	Mod file: /C:/x/mods/demomachines-2.0.jar
            	Failure message: Mod demomachines requires demolib 1.1.3 or above
            		Currently, demolib is not installed

            -- System Details --
            """;

    private static PackSnapshot mods(boolean withLib) {
        java.util.Map<String, PackSnapshot.Entry> m = new java.util.TreeMap<>();
        m.put("demomachines", new PackSnapshot.Entry("Demo Machines", "2.0", "demomachines-2.0.jar"));
        if (withLib) m.put("demolib", new PackSnapshot.Entry("Demo Lib", "1.2", "demolib-1.2.jar"));
        return new PackSnapshot("t", "1.21.1", "21.1.251", m);
    }

    /** A game folder whose crash-help session began 30 minutes ago; returns the checkengine folder. */
    private Path game() throws Exception {
        Path ce = folder.resolve("checkengine");
        Files.createDirectories(ce);
        Files.createDirectories(folder.resolve("crash-reports"));
        Files.createDirectories(folder.resolve("mods"));
        Files.writeString(ce.resolve("crash-doctor.properties"), "session_started=" + (System.currentTimeMillis() - 30 * 60_000) + "\n");
        return ce;
    }

    private void crashed(long minutesAgo) throws Exception {
        Path report = folder.resolve("crash-reports").resolve("crash-2026-10-08_12.30.00-fml.txt");
        Files.writeString(report, MISSING_LIB);
        Files.setLastModifiedTime(report, FileTime.fromMillis(System.currentTimeMillis() - minutesAgo * 60_000));
    }

    private void launched(Path ce, PackSnapshot mods, long minutesAgo) throws Exception {
        mods.save(ce, LaunchIntercept.LAST_LAUNCH_FILE);
        Files.setLastModifiedTime(ce.resolve(LaunchIntercept.LAST_LAUNCH_FILE),
                FileTime.fromMillis(System.currentTimeMillis() - minutesAgo * 60_000));
    }

    /** Started 12 minutes ago, crashed 10 minutes ago, same mods now: it will fail again. */
    @Test
    void theSameModsAfterACrashedLaunchGetTheRepeatWarning() throws Exception {
        Path ce = game();
        launched(ce, mods(false), 12);
        crashed(10);
        LaunchIntercept.Message m = LaunchIntercept.repeatCrash(folder, ce, mods(false));
        assertTrue(m != null && m.level() == LaunchIntercept.Level.MAY_FAIL, "the repeat warning shows");
    }

    /**
     * Seen in a modpack test: a launch crashed on a missing library; the player put the library back, started the
     * game, pressed Quit in the memory window, and started again. The window said "the last launch crashed, and no
     * mods changed since then": the last launch had not crashed, and the mods had changed since the crash.
     */
    @Test
    void aCrashFromBeforeTheLastLaunchIsNotARepeat() throws Exception {
        Path ce = game();
        launched(ce, mods(false), 12);
        crashed(10);
        // the fix, then a launch that was closed before the title screen without crashing
        assertTrue(LaunchIntercept.repeatCrash(folder, ce, mods(true)) == null, "the mods changed: no warning");
        Files.setLastModifiedTime(ce.resolve(LaunchIntercept.LAST_LAUNCH_FILE), FileTime.fromMillis(System.currentTimeMillis() - 5 * 60_000));
        assertTrue(LaunchIntercept.repeatCrash(folder, ce, mods(true)) == null,
                "the crash is older than the last launch, which did not crash");
    }

    @Test
    void aCrashReportIsOnlyTheLastLaunchsWhenItIsNewerThanThatLaunch() throws Exception {
        write("crash.txt", 10);
        long now = System.currentTimeMillis();
        assertTrue(LaunchIntercept.crashedInTheLastLaunch(folder.resolve("crash.txt"), now - 12 * 60_000));
        assertFalse(LaunchIntercept.crashedInTheLastLaunch(folder.resolve("crash.txt"), now - 5 * 60_000));
        assertTrue(LaunchIntercept.crashedInTheLastLaunch(folder.resolve("crash.txt"), 0), "no record of the launch: as before");
        assertTrue(LaunchIntercept.crashedInTheLastLaunch(null, now), "a crash without a file: as before");
    }

    /** The path already says it is a config: "changed config/demo.toml", not "changed config config/demo.toml". */
    @Test
    void aChangedConfigLineSaysConfigOnce() {
        checkengine.core.scan.Changes changes = new checkengine.core.scan.Changes("2026-11-27T20:25", java.util.List.of(
                new checkengine.core.scan.Changes.Change(checkengine.core.scan.Changes.Type.CONFIG, null,
                        "config/demo-client.toml", null, "changed", null)));
        assertTrue(LaunchIntercept.changedLines(changes).contains("* changed config/demo-client.toml"),
                String.valueOf(LaunchIntercept.changedLines(changes)));
    }

    /** The "*" list mark is drawn by hand, as tall as the other marks (a font's own is a tiny raised one). */
    @Test
    void theStarIsHandDrawnLikeTheOtherMarks() {
        String[] star = Letters.DRAWN.get((int) '*');
        assertTrue(star != null && star.length == 7, "drawn on the 7 rows of a capital");
        long rows = java.util.Arrays.stream(star).filter(r -> r.contains("#")).count();
        assertTrue(rows >= 5, "ink on " + rows + " rows");
        assertTrue(java.util.Arrays.stream(star).allMatch(r -> r.length() == star[0].length()), "every row the same width");
        assertTrue(Letters.ALWAYS_DRAWN.contains((int) '*'), "always ours, whichever letters the window uses");
        assertFalse(Letters.plain(2).has('*'), "so the window draws ours, not the font's");
        assertEquals(6, Letters.plain(2).width("*"));
    }

    @Test
    void noRecordsMeansNotStarted() {
        assertFalse(LaunchIntercept.reachedTitleScreen(folder));
    }

    @Test
    void crashWhileTheGoodLaunchWasStillSavingStillReachedTheTitleScreen() throws Exception {
        // The title screen writes its marker at once; the last good launch (jars, configs) is saved after
        write(PackSnapshot.FILE, 60);
        write(LaunchIntercept.LAST_LAUNCH_FILE, 10);
        write(checkengine.core.scan.GoodLaunch.TITLE, 8);
        assertTrue(LaunchIntercept.reachedTitleScreen(folder));
    }
}
