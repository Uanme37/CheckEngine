package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.scan.AliveStamp;
import checkengine.core.scan.LaunchRecord;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31 round: "Stopped suddenly: 18 Dec 16:09" was read as the stop time, but 16:09 was when that game started; it was
 * closed at about 16:19. The row and the window's sentence now say about when it stopped, from that launch's last
 * still-alive time (written about once a minute), with the start in brackets; without such a time only "(started ...)".
 */
class StopTimeTest {
    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long at(String when) {
        return LocalDateTime.parse(when).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /** A launch that began at {@code start}, was joining a server, and left this still-alive stamp; then a new one. */
    private StoppedSuddenly.Stop joinStop(String start, Long aliveFrom, String alive, String next) throws Exception {
        Files.createDirectories(ce());
        LaunchRecord.begin(ce(), at(start));
        LaunchRecord.now(ce(), LaunchRecord.JOINING);
        if (alive != null) {
            Files.writeString(ce().resolve(AliveStamp.FILE), (aliveFrom != null ? aliveFrom : at(start)) + "\n" + at(alive) + "\n",
                    StandardCharsets.UTF_8);
        }
        LaunchRecord.begin(ce(), at(next));
        StoppedSuddenly.Stop stop = StoppedSuddenly.lastLaunch(game, ce());
        assertNotNull(stop);
        return stop;
    }

    @Test
    void withAStillAliveTimeItSaysAboutWhenItStoppedAndWhenItStarted() throws Exception {
        StoppedSuddenly.Stop stop = joinStop("2026-12-18T16:09:14", null, "2026-12-18T16:19:05", "2026-12-18T16:23:00");
        assertEquals("Stopped suddenly around 18 Dec 16:19 (started 16:09), while joining a server. If you closed it yourself, ignore this.",
                LaunchIntercept.suddenRow(stop));
        assertEquals("The last game stopped suddenly around 18 Dec 16:19 (started 16:09) while joining a server and left no crash report.",
                LaunchIntercept.suddenText(stop));
        // the history row keeps it for later screens
        assertEquals(stop.alive(), StoppedSuddenly.history(ce()).get(0).alive());
        assertEquals(LaunchIntercept.suddenRow(stop), LaunchIntercept.suddenRow(StoppedSuddenly.history(ce()).get(0)));
    }

    @Test
    void withoutOneTheStartIsSaidAsTheStart() throws Exception {
        StoppedSuddenly.Stop stop = joinStop("2026-12-18T16:09:14", null, null, "2026-12-18T16:23:00");
        assertNull(stop.stoppedAround());
        assertEquals("Stopped suddenly (started 18 Dec 16:09), while joining a server. If you closed it yourself, ignore this.",
                LaunchIntercept.suddenRow(stop));
        assertEquals("The last game stopped suddenly (started 18 Dec 16:09) while joining a server and left no crash report.",
                LaunchIntercept.suddenText(stop));
    }

    @Test
    void aStampFromAnOlderLaunchIsNotThisOnesStopTime() throws Exception {
        StoppedSuddenly.Stop stop = joinStop("2026-12-18T16:09:14", at("2026-12-18T15:00:00"), "2026-12-18T15:30:00", "2026-12-18T16:23:00");
        assertNull(stop.stoppedAround());
        assertEquals("Stopped suddenly (started 18 Dec 16:09), while joining a server. If you closed it yourself, ignore this.",
                LaunchIntercept.suddenRow(stop));
    }

    @Test
    void overMidnightTheStartKeepsItsDay() throws Exception {
        StoppedSuddenly.Stop stop = joinStop("2026-12-17T23:58:00", null, "2026-12-18T00:03:30", "2026-12-18T00:10:00");
        assertEquals("Stopped suddenly around 18 Dec 00:03 (started 17 Dec 23:58), while joining a server. If you closed it yourself, ignore this.",
                LaunchIntercept.suddenRow(stop));
    }

    @Test
    void anOldHistoryLineWithoutTheTimeStillReads() throws Exception {
        Files.createDirectories(ce());
        Files.writeString(ce().resolve(StoppedSuddenly.HISTORY), at("2026-12-10T20:41:00") + "|world|0\n", StandardCharsets.UTF_8);
        assertEquals("Stopped suddenly (started 10 Dec 20:41), in a world", LaunchIntercept.suddenRow(StoppedSuddenly.history(ce()).get(0)));
    }
}
