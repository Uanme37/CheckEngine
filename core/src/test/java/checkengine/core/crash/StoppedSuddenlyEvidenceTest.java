package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.AliveStamp;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.WorldSteps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.28 "The game stopped suddenly" against whole real game logs. Real logs hold a player's name and folders, so they
 * are kept on the dev PC only and never committed: the folder is the one the CHECKENGINE_EVIDENCE environment
 * variable names. Skipped, never passed, where it is not set or not there (CI).
 *
 * <p>What is real and what is built by hand: the logs are real and whole, and each is found by its launch's start
 * time among all the logs of its folder. None of these launches has a launch record (they ran before 0.28, most
 * before 0.27), so the record is built here as 0.28 would have written it: the start time from the log's first line,
 * and where the game was from what the log itself shows. Whether an exit note was written cannot be read from a log;
 * it is set here from what is known about each launch, and each test says so.
 */
class StoppedSuddenlyEvidenceTest {
    private static final String EVIDENCE_ENV = "CHECKENGINE_EVIDENCE";
    private static final Pattern FIRST_TIME = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2})\\]");

    @TempDir
    Path game;

    @BeforeEach
    void aGame() {
        WorldSteps.resetForTests();
        System.clearProperty(StoppedSuddenly.QUIET);
    }

    private static Path evidence(String folder) {
        String set = System.getenv(EVIDENCE_ENV);
        Assumptions.assumeTrue(set != null && !set.isBlank(), EVIDENCE_ENV + " is not set: real logs not checked");
        Path dir = Path.of(set).resolve(folder);
        Assumptions.assumeTrue(Files.isDirectory(dir), "no folder " + folder + " in the evidence folder: not checked");
        return dir;
    }

    private Path ce() {
        return game.resolve("checkengine");
    }

    /** Copies every packed log of {@code folder} into the game's logs folder, as the game leaves them. */
    private void logs(Path folder) throws IOException {
        Path logs = Files.createDirectories(game.resolve("logs"));
        try (Stream<Path> files = Files.list(folder)) {
            for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".log.gz")).toList()) {
                Files.copy(f, logs.resolve(f.getFileName().toString()));
            }
        }
    }

    private static long at(LocalDate day, String time) {
        return LocalDateTime.of(day, LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /** Writes the launch of {@code logName} down as begun 6 s after its first line, and returns that time. */
    private long begun(String logName, LocalDate day) throws IOException {
        Path log = game.resolve("logs").resolve(logName);
        assertTrue(Files.isRegularFile(log), "the evidence folder has no " + logName);
        String text = GameLog.read(log);
        Matcher m = FIRST_TIME.matcher(text);
        assertTrue(m.find(), "the log's first line has no time");
        long started = at(day, m.group(1)) + 6_000;
        Files.createDirectories(ce());
        LaunchRecord.begin(ce(), started);
        Path found = NoReportStop.logOf(game, started);
        assertNotNull(found, "the log is found by its start time");
        assertEquals(text, GameLog.read(found), "the log found by its start time is that launch's log");
        return started;
    }

    /** When the log's last line was written (none of these logs crosses midnight). */
    private static long lastLine(String log, LocalDate day) {
        Matcher m = Pattern.compile("(?m)^\\[(?:\\d{2}\\w{3}\\d{4} )?(\\d{2}:\\d{2}:\\d{2})").matcher(log);
        String last = null;
        while (m.find()) last = m.group(1);
        assertNotNull(last, "the log has no times");
        return at(day, last);
    }

    /** The launch after it, which asks. */
    private StoppedSuddenly.Stop asked(long started) {
        LaunchRecord.begin(ce(), started + 6 * 3_600_000L);
        return StoppedSuddenly.lastLaunch(game, ce());
    }

    /**
     * 2026-12-08 19:44: the player quit, the log says "Stopping server", "Saving players", "Saving worlds" at
     * 19:43:21, then nothing for 49 s but one side-thread line, and none of the closing lines. By hand: the record
     * (title, a world joined, the closing save begun, as 0.28 writes on "Stopping server") and no exit note.
     */
    @Test
    void theGameThatFrozeOnSavingWorlds() throws IOException {
        LocalDate day = LocalDate.of(2026, 12, 8);
        logs(evidence("logs-2026-12-10-stops").resolve("logs"));
        long started = begun("2026-12-08-2.log.gz", day);
        String log = GameLog.read(game.resolve("logs").resolve("2026-12-08-2.log.gz"));
        assertTrue(log.contains("Stopping server") && log.contains("Saving worlds"), "the log shows the closing save began");
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        WorldSteps.joined(ce());
        WorldSteps.left(ce());
        WorldSteps.closingSave(ce());

        StoppedSuddenly.Stop stop = asked(started);

        assertNotNull(stop, "no crash report, no exit note: it is said");
        assertEquals(LaunchRecord.SAVING, stop.where());
        assertFalse(stop.frozeFirst(), "no stamp (0.28 was not there): only 'stopped suddenly while it was saving the world'");
    }

    /** The same launch, had 0.28's stamp been there and kept going (by hand): a closing save is never called a freeze. */
    @Test
    void theSameGameWithAStampThatKeptGoing() throws IOException {
        LocalDate day = LocalDate.of(2026, 12, 8);
        logs(evidence("logs-2026-12-10-stops").resolve("logs"));
        long started = begun("2026-12-08-2.log.gz", day);
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        WorldSteps.joined(ce());
        WorldSteps.closingSave(ce());
        Files.writeString(ce().resolve(AliveStamp.FILE), started + "\n" + at(day, "19:47:10") + "\n" + at(day, "19:43:10") + "\n3\n");

        StoppedSuddenly.Stop stop = asked(started);

        assertEquals(LaunchRecord.SAVING, stop.where());
        assertFalse(stop.frozeFirst(), "the main thread is busy on purpose while a world closes");
    }

    /**
     * 2026-12-10 20:41: 12 s into loading, no error line, no closing lines; the next start worked. By hand: the
     * record (still loading) and no exit note.
     */
    @Test
    void theStartThatStoppedTwelveSecondsIn() throws IOException {
        logs(evidence("logs-2026-12-10-stops").resolve("logs"));
        long started = begun("2026-12-10-3.log.gz", LocalDate.of(2026, 12, 10));

        assertNull(NoReportStop.read(GameLog.read(game.resolve("logs").resolve("2026-12-10-3.log.gz"))), "no fatal line: 0.27 has no answer");
        StoppedSuddenly.Stop stop = asked(started);

        assertNotNull(stop);
        assertTrue(stop.whileLoading(), "for the window before loading");
        assertFalse(stop.frozeFirst());
        assertTrue(checkengine.core.intercept.LaunchIntercept.suddenText(stop).contains("20:41"), checkengine.core.intercept.LaunchIntercept.suddenText(stop));
    }

    /**
     * 2026-12-09 17:58: the log stops 3 s in, while mods were being found, with no error. 0.27 says nothing for it
     * and still does; 0.28 says it stopped suddenly while loading. By hand: the record and no exit note.
     */
    @Test
    void theStartWhoseLogJustStops() throws IOException {
        logs(evidence("logs-2026-12-09"));
        long started = begun("2026-12-09-3.log.gz", LocalDate.of(2026, 12, 9));

        StoppedSuddenly.Stop stop = asked(started);

        assertNull(NoReportStop.lastLaunch(game, ce()), "0.27's answer stays as it was: nothing");
        assertNotNull(stop);
        assertTrue(stop.whileLoading());
    }

    /**
     * 2026-12-10 20:38 and 22:06: the player closed the game ("Stopping!" and the closing lines are in both logs).
     * A normal close writes the exit note (dev games, 2026-12-13); it is written here by hand at the log's last line.
     * The note is what keeps these quiet: a log alone cannot tell a close from a stop.
     */
    @Test
    void theTwoNormalClosesStayQuiet() throws IOException {
        LocalDate day = LocalDate.of(2026, 12, 10);
        logs(evidence("logs-2026-12-10-stops").resolve("logs"));
        for (String name : new String[] {"2026-12-10-2.log.gz", "2026-12-10-5.log.gz"}) {
            Files.deleteIfExists(ce().resolve(LaunchRecord.FILE));
            Files.deleteIfExists(ce().resolve(GoodLaunch.SESSION_END));
            long started = begun(name, day);
            String log = GameLog.read(game.resolve("logs").resolve(name));
            assertTrue(log.contains("Stopping!"), name + ": the game's own closing line");
            LaunchRecord.reached(ce(), LaunchRecord.TITLE);
            Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(lastLine(log, day)));

            assertNull(asked(started), name + " was closed by the player");
        }
    }

    /**
     * Beyond the Crank, 2026-12-02: crashes until 11:30, then the 11:34 start reached the title screen and was
     * stopped from outside. The next start showed a red "Crashed since it last worked". Real: the crash reports with
     * their dates, the last start that worked (11:06), and the time the 11:34 start reached the title. By hand: the
     * "unfinished" file, which the next start writes for a start like that (it was not saved with the evidence).
     */
    @Test
    void theStartKilledAtTheTitleNoLongerReadsAsACrash() throws IOException {
        Path saved = evidence("beyond-the-crank-2026-12-12-before-0.27-round");
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        try (Stream<Path> files = Files.list(saved.resolve("crash-reports"))) {
            for (Path f : files.toList()) Files.copy(f, reports.resolve(f.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
        }
        Files.createDirectories(ce());
        Files.copy(saved.resolve("checkengine").resolve(PackSnapshot.FILE), ce().resolve(PackSnapshot.FILE), StandardCopyOption.COPY_ATTRIBUTES);
        long title = LocalDateTime.parse(Files.readString(saved.resolve("checkengine").resolve("title-reached.txt")).strip())
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long newestCrash = Files.getLastModifiedTime(CrashDoctor.newestCrashFile(game)).toMillis();
        assertTrue(CrashDoctor.lastGoodStart(ce()) < newestCrash && newestCrash < title, "worked, then crashed, then the start that was killed");

        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "as it was: red");

        new PackSnapshot("2026-12-02T11:34", "1.21.1", "21.1.252", new java.util.TreeMap<>()).save(ce(), GoodLaunch.UNFINISHED, title);
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()), "a start that reached the title with no crash report after it: not red");
    }
}
