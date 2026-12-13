package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.LaunchRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27 item 2 against whole real game logs: launches that stopped while loading with no crash report, and launches
 * that must stay quiet. Real logs hold a player's name and folders, so they are kept on the dev PC only and never
 * committed: the folder is the one the CHECKENGINE_EVIDENCE environment variable names. Skipped, never passed,
 * where it is not set or not there (CI). Every case goes through the whole pick: all of a day's logs side by side,
 * and the right one found by the launch's start time.
 */
class NoReportEvidenceTest {
    private static final String EVIDENCE_ENV = "CHECKENGINE_EVIDENCE";
    private static final Pattern FIRST_TIME = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2})\\]");

    @TempDir
    Path game;

    private static Path evidence(String folder) {
        String set = System.getenv(EVIDENCE_ENV);
        Assumptions.assumeTrue(set != null && !set.isBlank(), EVIDENCE_ENV + " is not set: real logs not checked");
        Path dir = Path.of(set).resolve(folder);
        Assumptions.assumeTrue(Files.isDirectory(dir), "no folder " + folder + " in the evidence folder: not checked");
        return dir;
    }

    /** Copies every log of {@code folder} into a game's logs folder, as the game leaves them. */
    private List<Path> logs(Path folder) throws IOException {
        Path logs = Files.createDirectories(game.resolve("logs"));
        try (Stream<Path> files = Files.list(folder)) {
            for (Path f : files.filter(p -> p.getFileName().toString().matches(".*\\.log(\\.gz)?")).toList()) {
                String name = f.getFileName().toString();
                if (name.endsWith(".gz")) {
                    Files.copy(f, logs.resolve(name));
                } else {
                    // a log kept as plain text: packed, as the game leaves every log but the newest
                    try (java.io.OutputStream out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(logs.resolve(name + ".gz")))) {
                        Files.copy(f, out);
                    }
                }
            }
        }
        try (Stream<Path> files = Files.list(logs)) {
            return files.sorted().toList();
        }
    }

    /** The answer for the launch that wrote {@code logName}: Check Engine's first moment came 6 s after its first line. */
    private NoReportStop.Answer answerFor(String logName, LocalDate day) throws IOException {
        Path log = game.resolve("logs").resolve(logName.endsWith(".gz") ? logName : logName + ".gz");
        assertTrue(Files.isRegularFile(log), "the evidence folder has no " + logName);
        String text = GameLog.read(log);
        Matcher m = FIRST_TIME.matcher(text);
        assertTrue(m.find(), "the log's first line has no time");
        long started = LocalDateTime.of(day, LocalTime.parse(m.group(1))).plusSeconds(6)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        Path ce = game.resolve("checkengine-" + logName);
        LaunchRecord.begin(ce, started);
        LaunchRecord.begin(ce, started + 90_000); // the launch after it, which asks
        Path found = NoReportStop.logOf(game, started);
        assertNotNull(found, "the log is found by its start time");
        // by what it holds: one evidence folder keeps the same log twice, under two names
        assertEquals(text, GameLog.read(found), "the log found by its start time is that launch's log");
        return NoReportStop.lastLaunch(game, ce);
    }

    @Test
    void theLogThatNamesBothModsNamesBoth() throws IOException {
        logs(evidence("logs-2026-12-09"));
        NoReportStop.Answer a = answerFor("2026-12-09-5.log.gz", LocalDate.of(2026, 12, 9));
        assertNotNull(a);
        assertEquals("grease", a.modId());
        assertTrue(a.namesBoth(), "the log has 'already redirected by'");
        assertEquals("attributeslib", a.otherId());
    }

    @Test
    void theLogsThatMustStayQuietStayQuiet() throws IOException {
        logs(evidence("logs-2026-12-09"));
        for (String quiet : List.of("2026-12-09-2.log.gz", "2026-12-09-3.log.gz", "2026-12-09-4.log.gz", "2026-12-09-6.log.gz")) {
            assertNull(answerFor(quiet, LocalDate.of(2026, 12, 9)), quiet + " has no fatal patch line");
        }
    }

    @Test
    void aGameThatLoadedFineStaysQuiet() throws IOException {
        List<Path> all = logs(evidence("logs-2026-12-11-vestiges-1.8.0"));
        assertFalse(all.isEmpty());
        for (Path log : all) {
            assertNull(answerFor(log.getFileName().toString(), LocalDate.of(2026, 12, 11)), log.getFileName() + " loaded fine");
        }
    }

    @Test
    void oneModNamedTwiceBackToBackOnTheSameClass() throws IOException {
        logs(evidence("logs-2026-12-11-dungeon-difficulty"));
        NoReportStop.Answer first = answerFor("latest-14.16-lodestone-no-report.log", LocalDate.of(2026, 12, 11));
        assertNotNull(first);
        assertEquals("lodestone", first.modId());
        assertFalse(first.namesBoth(), "'removed by another injector': the mod that broke only");
        NoReportStop.Answer second = answerFor("latest-14.17-tridot-no-report.log", LocalDate.of(2026, 12, 11));
        assertNotNull(second);
        assertEquals("tridot", second.modId());
        assertFalse(second.namesBoth());
    }

    @Test
    void theFatalLineIsPickedOverEarlierErrorLinesOfTheSameMod() throws IOException {
        logs(evidence("logs-2026-12-11-unionlib-13.3"));
        NoReportStop.Answer a = answerFor("latest-14.10-unionlib-13.3-no-report.log", LocalDate.of(2026, 12, 11));
        assertNotNull(a);
        assertEquals("unionlib", a.modId());
        assertFalse(a.namesBoth());
        assertTrue(a.line().contains("Critical injection failure"), a.line());
    }
}
