package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.crash.StoppedSuddenly;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.AliveStamp;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.28, what the window before loading says after a launch that stopped while loading with no crash report, no exit
 * note and no fatal line in its log. Said every time; nothing is blamed and no search is offered. A launch the
 * player closed left its exit note and says nothing.
 */
class StoppedSuddenlyWindowTest {
    @TempDir
    Path game;

    private static final String NO_FATAL_LINE = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:16:25] [main/INFO]: Found mod file demolib-1.0.jar of type MOD with provider demo
            """;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long today(String time) {
        return LocalDateTime.of(LocalDate.now(), LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static PackSnapshot modpack(boolean withNewMod) {
        Map<String, PackSnapshot.Entry> m = new TreeMap<>();
        m.put("demolib", new PackSnapshot.Entry("Demo Lib", "1.0", "demolib-1.0.jar"));
        if (withNewMod) m.put("demodungeons", new PackSnapshot.Entry("Demo Dungeons", "3.1", "demodungeons-3.1.jar"));
        return new PackSnapshot("2026-12-11T14:00", "1.20.1", "47.4.0", m);
    }

    @BeforeEach
    void aModpack() throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("demolib", "1.0", null).writeTo(mods, "demolib-1.0.jar");
        Files.createDirectories(ce());
        System.clearProperty(StoppedSuddenly.QUIET);
    }

    /** The launch before this one: the same mods, began 14:16:20, never got past loading, left this log. */
    private void stoppedWhileLoading(PackSnapshot then) throws IOException {
        Path logs = Files.createDirectories(game.resolve("logs"));
        Files.writeString(logs.resolve("latest.log"), NO_FATAL_LINE);
        then.save(ce(), LaunchIntercept.LAST_LAUNCH_FILE, today("14:16:20"));
        LaunchRecord.begin(ce(), today("14:16:20"));
    }

    @Test
    void itSaysWhereAndWhenAndNeverBlames() throws IOException {
        stoppedWhileLoading(modpack(false));

        Message m = LaunchIntercept.repeatCrash(game, ce(), modpack(false));

        assertNotNull(m);
        assertEquals(Level.STOPPED, m.level());
        String text = m.toText();
        assertTrue(text.startsWith("THE GAME STOPPED WHILE LOADING"), text);
        assertTrue(text.contains("stopped suddenly (started ") && text.contains(") while loading. It left no crash report and its log does not say why."), text);
        assertTrue(text.contains("14:16"), text);
        assertTrue(text.contains("If you closed it yourself, ignore this."), text);
        assertNull(m.answer(), "no stamp: no word on how it ended, so no confidence word either");
        assertNull(m.stripMine(), "one stop with no reason: no search is offered");
        assertFalse(text.contains("Demo Lib"), "no mod is named: " + text);
        for (String never : new String[] {"Sure", "Likely", "Very likely", "remove", "Remove", "froze", "crashed"}) {
            assertFalse(text.contains(never), "'" + never + "' in: " + text);
        }
    }

    @Test
    void whatChangedSinceItLastWorkedIsListedAsAFact() throws IOException {
        modpack(false).save(ce(), PackSnapshot.FILE, today("09:00:00"));
        TestJars.neoMod("demodungeons", "3.1", null).writeTo(game.resolve("mods"), "demodungeons-3.1.jar");
        stoppedWhileLoading(modpack(true));

        Message m = LaunchIntercept.repeatCrash(game, ce(), modpack(true));

        assertNotNull(m);
        // the name is the one the jar in the mods folder gives itself
        assertEquals(java.util.List.of("New: Demodungeons 3.1"), m.changed(), m.toText());
    }

    @Test
    void closedByThePlayerWhileLoadingSaysNothing() throws IOException {
        stoppedWhileLoading(modpack(false));
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(today("14:16:40"))); // the X button

        assertNull(LaunchIntercept.repeatCrash(game, ce(), modpack(false)));
    }

    @Test
    void itIsSaidOncePerStop() throws IOException {
        stoppedWhileLoading(modpack(false));
        assertNotNull(LaunchIntercept.repeatCrash(game, ce(), modpack(false)));

        // that launch was closed in the window (Quit writes the exit note); the one after it asks
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(System.currentTimeMillis() + 1_000));
        LaunchRecord.begin(ce(), System.currentTimeMillis() + 60_000);
        assertNull(StoppedSuddenly.lastLaunch(game, ce()), "the stop is two launches back now");
    }

    @Test
    void neverAFreezeClaimForAStopWhileLoading() throws IOException {
        stoppedWhileLoading(modpack(false));
        Files.writeString(ce().resolve(AliveStamp.FILE), today("14:16:20") + "\n" + today("14:20:20") + "\n" + today("14:17:20") + "\n3\n");

        Message m = LaunchIntercept.repeatCrash(game, ce(), modpack(false));

        assertNotNull(m);
        assertNull(m.answer(), "loading keeps the game busy on purpose");
        assertFalse(m.toText().contains("responding"), m.toText());
    }

    @Test
    void aStopInAWorldIsNotForTheWindow() throws IOException {
        stoppedWhileLoading(modpack(false));
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.now(ce(), LaunchRecord.WORLD);

        assertNull(LaunchIntercept.repeatCrash(game, ce(), modpack(false)), "this game can get in: it is said in game");
    }

    @Test
    void theSentencesForEveryPlace() {
        long at = today("20:41:00");
        assertTrue(LaunchIntercept.suddenText(new StoppedSuddenly.Stop(at, LaunchRecord.TITLE, 0))
                .matches("The last game stopped suddenly \\(started \\d+ \\w+ 20:41\\) at the title screen and left no crash report\\."));
        assertTrue(LaunchIntercept.suddenText(new StoppedSuddenly.Stop(at, LaunchRecord.WORLD, 0))
                .endsWith("20:41) while you were in a world and left no crash report."));
        assertTrue(LaunchIntercept.suddenText(new StoppedSuddenly.Stop(at, LaunchRecord.SAVING, 0))
                .endsWith("20:41) while it was saving the world and left no crash report."));
        assertTrue(LaunchIntercept.suddenRow(new StoppedSuddenly.Stop(at, LaunchRecord.SAVING, 0)).endsWith("20:41), while saving the world"));
        for (String where : new String[] {LaunchRecord.TITLE, LaunchRecord.WORLD, LaunchRecord.SAVING, LaunchRecord.LOADING}) {
            assertEquals(java.util.List.of("If you closed it yourself, ignore this."),
                    LaunchIntercept.suddenLines(new StoppedSuddenly.Stop(at, where, 0)), where);
        }
    }

    @Test
    void theFreezeLineIsOnlyAMaybe() {
        StoppedSuddenly.Stop froze = new StoppedSuddenly.Stop(today("20:41:00"), LaunchRecord.WORLD, 250_000);

        assertEquals(checkengine.core.crash.CrashTranslator.Confidence.MAYBE, LaunchIntercept.suddenAnswer().confidence());
        assertEquals("Maybe: it froze first", LaunchIntercept.suddenAnswer().line());
        assertEquals(java.util.List.of("The game stopped responding about 4 minutes before it ended.", "If you closed it yourself, ignore this."),
                LaunchIntercept.suddenLines(froze));
    }

    @Test
    void theInGameTextSaysNoCrashReportOnce() {
        String all = LaunchIntercept.suddenText(new StoppedSuddenly.Stop(today("20:41:00"), LaunchRecord.WORLD, 0))
                + " " + checkengine.core.text.Lang.get("window.sudden.note");
        assertEquals(2, all.toLowerCase(java.util.Locale.ROOT).split("no crash report", -1).length, all);
    }
}
