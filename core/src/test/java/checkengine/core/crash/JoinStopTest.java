package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.scan.LaunchRecord;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: a game stopped while joining a server ("Connecting", "Timed out") is said as that, never as "stopped
 * while loading" (CE-15), and its log is never read for a mod to blame, even when it holds a line that would name one.
 */
class JoinStopTest {
    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long at(LocalDate day, String time) {
        return LocalDateTime.of(day, LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void log(String name, String text) throws Exception {
        Path logs = Files.createDirectories(game.resolve("logs"));
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(logs.resolve(name)))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void aDirectJoinStoppedWhileJoiningNamesNoModEvenWhenItsLogCould() throws Exception {
        LocalDate day = LocalDate.now();
        log(day + "-1.log.gz", NoReportStopTest.ONE_MOD); // a line that names demolib
        // before 0.31: the same launch, never past "loading" on record, is read from its log and a mod is named
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
        assertNotNull(NoReportStop.lastLaunch(game, ce()), "the old path that could blame a mod");
        // 0.31: the launch had loaded and was joining a server
        Files.delete(ce().resolve(LaunchRecord.FILE));
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        LaunchRecord.now(ce(), LaunchRecord.JOINING);
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
        assertNull(NoReportStop.lastLaunch(game, ce()), "never the log-reading answer that names a mod");
        StoppedSuddenly.Stop stop = StoppedSuddenly.lastLaunch(game, ce());
        assertNotNull(stop);
        assertEquals(LaunchRecord.JOINING, stop.where());
        assertFalse(stop.whileLoading(), "not CE-15: the window before loading stays shut");
        assertFalse(stop.frozeFirst(), "a join is busy on purpose");
        // no still-alive time in this record: the start time, said as the start (0.31 round)
        assertEquals("The last game stopped suddenly (started " + checkengine.core.ui.UiText.date(stop.when())
                + ") while joining a server and left no crash report.", LaunchIntercept.suddenText(stop));
        assertTrue(LaunchIntercept.suddenLines(stop).contains("If you closed it yourself, ignore this."));
        assertEquals("Stopped suddenly (started " + checkengine.core.ui.UiText.date(stop.when())
                + "), while joining a server. If you closed it yourself, ignore this.", LaunchIntercept.suddenRow(stop));
    }

    @Test
    void aMenuJoinStoppedOnConnectingIsNotAtTheTitleScreen() throws Exception {
        LocalDate day = LocalDate.now();
        LaunchRecord.begin(ce(), at(day, "10:00:00"));
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.now(ce(), LaunchRecord.JOINING);
        LaunchRecord.begin(ce(), at(day, "10:05:00"));
        StoppedSuddenly.Stop stop = StoppedSuddenly.lastLaunch(game, ce());
        assertNotNull(stop);
        assertTrue(LaunchIntercept.suddenRow(stop).contains("while joining a server"));
        assertFalse(LaunchIntercept.suddenRow(stop).contains("title screen"));
    }
}
