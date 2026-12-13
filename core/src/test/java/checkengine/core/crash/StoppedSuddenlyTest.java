package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.AliveStamp;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.28 "The game stopped suddenly": the launch before this one left no crash report, no Java crash file and no exit
 * note, and its log has no fatal line. Every other ending says nothing here.
 */
class StoppedSuddenlyTest {
    @TempDir
    Path game;

    private static final String QUIET_LOG = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:17:40] [Render thread/INFO]: Demo Lib is ready
            [14:20:05] [Server thread/INFO]: Steve99 joined the game
            """;

    private static final String FATAL_LOG = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:16:32] [pool-4-thread-1/FATAL]: Mixin apply failed demolib.mixins.json:common.ItemStackMixin -> net.minecraft.world.item.ItemStack: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: no target
            """;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long today(String time) {
        return LocalDateTime.of(LocalDate.now(), LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @BeforeEach
    void aGame() throws IOException {
        Files.createDirectories(ce());
        Files.createDirectories(game.resolve("logs"));
        System.clearProperty(StoppedSuddenly.QUIET);
    }

    /** The launch before this one began 14:16:20 and left this log; where it was is written down as the game did. */
    private void lastLaunch(String log, String step, String now) throws IOException {
        Files.writeString(game.resolve("logs").resolve("latest.log"), log);
        LaunchRecord.begin(ce(), today("14:16:20"));
        if (!LaunchRecord.LOADING.equals(step)) LaunchRecord.reached(ce(), step);
        if (!now.equals(step)) LaunchRecord.now(ce(), now);
    }

    private StoppedSuddenly.Stop asked() {
        LaunchRecord.begin(ce(), today("15:00:00")); // this launch
        return StoppedSuddenly.lastLaunch(game, ce());
    }

    @Test
    void noExitNoteInAWorldIsAStopInAWorld() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);

        StoppedSuddenly.Stop stop = asked();

        assertNotNull(stop);
        assertEquals(LaunchRecord.WORLD, stop.where());
        assertEquals(today("14:16:20"), stop.started());
        assertFalse(stop.frozeFirst(), "no stamp: nothing is said about how it ended");
        assertFalse(stop.whileLoading());
    }

    @Test
    void whereItWasIsWhereItStopped() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.SAVING);
        assertEquals(LaunchRecord.SAVING, asked().where());
    }

    @Test
    void atTheTitleScreen() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.TITLE);
        assertEquals(LaunchRecord.TITLE, asked().where());
    }

    @Test
    void whileLoadingWithNoFatalLine() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.LOADING, LaunchRecord.LOADING);
        StoppedSuddenly.Stop stop = asked();
        assertNotNull(stop);
        assertTrue(stop.whileLoading());
    }

    @Test
    void aNormalCloseSaysNothing() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(today("14:40:00"))); // the exit note

        assertNull(asked());
    }

    @Test
    void closedWithTheXButtonWhileLoadingSaysNothing() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.LOADING, LaunchRecord.LOADING);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(today("14:16:50")));

        assertNull(asked(), "the X button writes the exit note in every place (dev games 2026-12-13)");
    }

    @Test
    void anExitNoteFromAnEarlierGameDoesNotCount() throws IOException {
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(today("13:00:00"))); // the game before
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);

        assertNotNull(asked());
    }

    @Test
    void aCrashReportFromThatLaunchIsCrashHelpsAnswer() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path report = Files.writeString(reports.resolve("crash-2026-12-11_14.30.00-client.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(report, FileTime.fromMillis(today("14:30:00")));

        assertNull(asked(), "with or without an exit note: a crash writes the note too");
    }

    @Test
    void aJavaCrashFileFromThatLaunchIsCrashHelpsAnswer() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        Path file = Files.writeString(game.resolve("hs_err_pid4242.log"), "#\n# A fatal error has been detected by the Java Runtime Environment:\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(today("14:30:00")));

        assertNull(asked());
    }

    @Test
    void anOlderCrashReportDoesNotHideTheStop() throws IOException {
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path report = Files.writeString(reports.resolve("crash-2026-12-10_09.00.00-client.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(report, FileTime.fromMillis(today("14:16:20") - 86_400_000));
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);

        assertNotNull(asked());
    }

    @Test
    void aFatalLineWhileLoadingStaysTheOlderAnswer() throws IOException {
        lastLaunch(FATAL_LOG, LaunchRecord.LOADING, LaunchRecord.LOADING);
        LaunchRecord.begin(ce(), today("15:00:00"));

        assertNotNull(NoReportStop.lastLaunch(game, ce()), "0.27's answer, exactly as it was");
        assertNull(StoppedSuddenly.lastLaunch(game, ce()), "never two answers for one stop");
    }

    @Test
    void theFirstLaunchEverSaysNothing() {
        LaunchRecord.begin(ce(), today("15:00:00"));
        assertNull(StoppedSuddenly.lastLaunch(game, ce()));
    }

    @Test
    void whileFindTheBadModRunsNothingIsSaid() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.LOADING, LaunchRecord.LOADING);
        System.setProperty(StoppedSuddenly.QUIET, "true");
        try {
            assertNull(asked(), "the search ends its launches on purpose");
        } finally {
            System.clearProperty(StoppedSuddenly.QUIET);
        }
    }

    // ---- "it froze first": only when the main thread stopped answering while the still-alive thread kept going ----

    /** The last stamp of that launch: when it was written, when the main thread last answered, checks missed since. */
    private void stamp(String at, String answered, int missed) throws IOException {
        Files.writeString(ce().resolve(AliveStamp.FILE), today("14:16:20") + "\n" + today(at) + "\n"
                + (answered == null ? 0 : today(answered)) + "\n" + missed + "\n");
    }

    @Test
    void theMainThreadStoppedAnsweringFirst() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        stamp("14:25:20", "14:20:20", 4);

        StoppedSuddenly.Stop stop = asked();

        assertTrue(stop.frozeFirst());
        assertEquals(5, stop.frozenMinutes());
    }

    @Test
    void oneMissedCheckIsNoFreeze() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        stamp("14:22:20", "14:20:20", 1);

        StoppedSuddenly.Stop stop = asked();

        assertNotNull(stop);
        assertFalse(stop.frozeFirst(), "a short hang is no freeze");
    }

    @Test
    void aQuietLogWithAGameThatAnswersIsNoFreeze() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD); // last line 14:20:05
        stamp("14:58:20", "14:58:20", 0);

        assertFalse(asked().frozeFirst(), "38 quiet minutes in the log, and the game ran fine");
    }

    @Test
    void neverWhileTheWorldIsClosing() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.SAVING);
        stamp("14:40:20", "14:20:20", 19);

        assertFalse(asked().frozeFirst(), "busy on purpose");
    }

    @Test
    void neverWhileLoading() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.LOADING, LaunchRecord.LOADING);
        stamp("14:40:20", "14:20:20", 19);

        assertFalse(asked().frozeFirst());
    }

    @Test
    void aMainThreadThatNeverAnsweredThereIsNotKnown() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        stamp("14:40:20", null, 0); // a join that never finished

        assertFalse(asked().frozeFirst());
    }

    @Test
    void aStampFromAnotherLaunchIsNotThisOnes() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        Files.writeString(ce().resolve(AliveStamp.FILE), today("09:00:00") + "\n" + today("14:30:00") + "\n" + today("14:10:00") + "\n19\n");

        assertFalse(asked().frozeFirst());
    }

    @Test
    void noLogIsNeeded() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        Files.delete(game.resolve("logs").resolve("latest.log"));
        stamp("14:25:20", "14:20:20", 4);

        assertTrue(asked().frozeFirst(), "the log plays no part in it any more");
    }

    // ---- the history row ----

    @Test
    void aStopGoesOnTheHistoryOnceAndStays() throws IOException {
        lastLaunch(QUIET_LOG, LaunchRecord.TITLE, LaunchRecord.WORLD);
        asked();
        StoppedSuddenly.lastLaunch(game, ce()); // asked again by another screen
        assertEquals(1, StoppedSuddenly.history(ce()).size());

        // the next launch closes fine: no answer, the row stays
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(today("15:30:00")));
        LaunchRecord.begin(ce(), today("16:00:00"));
        assertNull(StoppedSuddenly.lastLaunch(game, ce()));
        assertEquals(1, StoppedSuddenly.history(ce()).size());
        assertEquals(LaunchRecord.WORLD, StoppedSuddenly.history(ce()).get(0).where());
    }

    @Test
    void theHistoryKeepsTheLastFew() throws IOException {
        Files.writeString(game.resolve("logs").resolve("latest.log"), QUIET_LOG);
        long t = today("10:00:00");
        LaunchRecord.begin(ce(), t);
        for (int i = 1; i <= StoppedSuddenly.KEEP + 2; i++) {
            LaunchRecord.begin(ce(), t + i * 60_000L);
            assertNotNull(StoppedSuddenly.lastLaunch(game, ce()));
        }
        assertEquals(StoppedSuddenly.KEEP, StoppedSuddenly.history(ce()).size());
        assertEquals(t + (StoppedSuddenly.KEEP + 1) * 60_000L, StoppedSuddenly.history(ce()).get(StoppedSuddenly.KEEP - 1).started());
    }
}
