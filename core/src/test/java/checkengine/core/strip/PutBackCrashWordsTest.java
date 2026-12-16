package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Put it back says "including what made it crash" only when something crashed after the modpack last worked
 * (0.30 round: on a free Go back from the Go back tab nothing had crashed, and it said so anyway).
 */
class PutBackCrashWordsTest {
    @TempDir
    Path ce;

    private static long at(int hour, int minute) {
        return LocalDateTime.of(2026, 12, 15, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void log(String lines) throws Exception {
        Files.writeString(ce.resolve("start-log.txt"), lines);
    }

    @Test
    void aFreeGoBackWithOnlyGoodStartsIsNoCrash() throws Exception {
        log(at(19, 17) + "|WORKED\n" + at(19, 20) + "|WORKED\n");
        assertFalse(GoBack.crashedSince(ce, "2026-12-15T19:17:00"));
    }

    @Test
    void aStartThatFailedOrCrashedAfterItLastWorkedIs() throws Exception {
        log(at(18, 56) + "|WORKED\n" + at(18, 58) + "|FAILED\n");
        assertTrue(GoBack.crashedSince(ce, "2026-12-15T18:56:00"));
        log(at(18, 56) + "|WORKED\n" + at(19, 0) + "|CRASHED\n");
        assertTrue(GoBack.crashedSince(ce, "2026-12-15T18:56:00"));
    }

    @Test
    void aCrashBeforeItLastWorkedOrAnUnknownTimeIsNot() throws Exception {
        log(at(18, 0) + "|CRASHED\n" + at(19, 17) + "|WORKED\n");
        assertFalse(GoBack.crashedSince(ce, "2026-12-15T19:17:00"));
        assertFalse(GoBack.crashedSince(ce, null));
    }

    @Test
    void aRecordFromAnOlderCheckEngineHasNoCrashNoteAndSaysNothingAboutACrash() throws Exception {
        // a record written by 0.26.0's Go back: no "crashed" line, whatever happened before it
        Files.writeString(ce.resolve(GoBack.FILE), "#Check Engine: what Go back did (Put it back undoes it)\n"
                + "in=demotools-1.0.jar|demomachines-2.0.jar\noff=demotools-0.9.jar\non=\ntime=2026-12-01T22\\:25\\:07\n");
        log(at(18, 0) + "|CRASHED\n");
        assertFalse(GoBack.putBackAfterCrash(ce));
    }
}
