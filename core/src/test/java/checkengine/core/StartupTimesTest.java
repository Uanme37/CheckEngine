package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import checkengine.core.scan.StartupTimes;
import checkengine.core.scan.StartupTimes.ModTime;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StartupTimesTest {
    @TempDir
    Path dir;

    private static StartupTimes.Data sample() {
        return new StartupTimes.Data(130_000, 20_000, 70_000, 40_000, List.of(
                new ModTime("jei", "Just Enough Items", 400),
                new ModTime("kubejs", "KubeJS", 8_400),
                new ModTime("tiny", "Tiny Mod", 12)), "2026-10-07T12:30");
    }

    @org.junit.jupiter.api.AfterEach
    void forgetTheWindow() {
        System.clearProperty(StartupTimes.WINDOW_OPEN_PROPERTY);
    }

    /**
     * Java started at 0, the window before loading stood open for 3 minutes, mods began loading at 3 min 13 s: the
     * report used to say "Starting Java and finding mods 3 min 13 s". The wait is the player's, so it is 13 s, and the
     * total (which the usual start time is worked out from) leaves it out too.
     */
    @Test
    void theTimeTheWindowBeforeLoadingWasOpenIsNotStartupTime() {
        StartupTimes.Data d = StartupTimes.measured(0, 193_000, 263_000, 303_000, 180_000, "2026-11-30T10:00");
        assertEquals(13_000, d.findingMs());
        assertEquals(70_000, d.modsMs());
        assertEquals(40_000, d.finishingMs());
        assertEquals(123_000, d.totalMs());
        assertEquals(d.totalMs(), d.findingMs() + d.modsMs() + d.finishingMs(), "the three parts still add up to the total");
        String report = StartupTimes.format(d, false);
        assertTrue(report.contains("Title screen after 2 min 03 s"), report);
        assertTrue(report.matches("(?s).*Starting Java and finding mods\\s+13[.,]0 s.*"), report);
        assertFalse(report.contains("3 min"), report);
    }

    @Test
    void aLaunchWithoutTheWindowIsMeasuredAsBefore() {
        StartupTimes.Data d = StartupTimes.measured(1_000, 21_000, 91_000, 131_000, 0, null);
        assertEquals(new StartupTimes.Data(130_000, 20_000, 70_000, 40_000, List.of(), null), d);
    }

    /** A wrong number can never turn a phase negative: at most the whole first phase is taken off. */
    @Test
    void theWindowNeverTakesMoreThanTheFirstPhase() {
        StartupTimes.Data d = StartupTimes.measured(0, 5_000, 15_000, 20_000, 60_000, null);
        assertEquals(0, d.findingMs());
        assertEquals(15_000, d.totalMs());
        assertEquals(20_000, StartupTimes.measured(0, 5_000, 15_000, 20_000, -7, null).totalMs());
    }

    /** Two windows in one launch (memory, then won't start) are both left out. */
    @Test
    void windowTimeAddsUpOverOneLaunch() {
        assertEquals(0, StartupTimes.windowOpenMs());
        StartupTimes.windowWasOpen(4_000);
        StartupTimes.windowWasOpen(2_500);
        StartupTimes.windowWasOpen(-3);
        assertEquals(6_500, StartupTimes.windowOpenMs());
        System.setProperty(StartupTimes.WINDOW_OPEN_PROPERTY, "not a number");
        assertEquals(0, StartupTimes.windowOpenMs());
    }

    @Test
    void timesReadLikeAPerson() {
        assertEquals("850 ms", StartupTimes.time(850));
        assertEquals("4.2 s", StartupTimes.time(4_200));
        assertEquals("2 min 05 s", StartupTimes.time(125_000));
    }

    @Test
    void reportGivesTheSplitButNoSlowestModsList() {
        String text = StartupTimes.format(sample(), false);
        assertTrue(text.contains("Title screen after 2 min 10 s"), text);
        // building a mod can't be timed per mod, so a "slowest mods" list would point at the wrong ones
        assertFalse(text.contains("KubeJS"), text);
        assertFalse(text.contains("Slowest"), text);
    }

    @Test
    void savesAndLoadsForTheChecker() throws IOException {
        assertNull(StartupTimes.load(dir));
        StartupTimes.save(dir, sample(), true);
        StartupTimes.Data back = StartupTimes.load(dir);
        assertEquals(130_000, back.totalMs());
        assertEquals("kubejs", back.mods().get(0).id());
        assertTrue(StartupTimes.wasServer(dir));
    }
}
