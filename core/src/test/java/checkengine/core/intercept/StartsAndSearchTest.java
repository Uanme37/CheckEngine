package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import checkengine.core.scan.StartLog;
import checkengine.core.scan.StartLog.End;
import checkengine.core.strip.StripMine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The row of starts and a search (0.31.4): a start that crashed is on record too when the next thing is a round of
 * Find the Bad Mod started from Check Pack.bat, and the rounds themselves never are: they crash on purpose.
 */
class StartsAndSearchTest {
    @TempDir
    Path game;
    private Path mods, ce;
    private final long t0 = System.currentTimeMillis() - 3_600_000;

    @BeforeEach
    void folders() throws Exception {
        mods = Files.createDirectories(game.resolve("mods"));
        ce = Files.createDirectories(game.resolve("checkengine"));
        for (String id : List.of("a", "b", "c", "d", "e", "f", "g", "h")) TestJars.neoMod(id, "1", null).writeTo(mods, id + "-1.jar");
    }

    @AfterEach
    void loudAgain() {
        System.clearProperty(checkengine.core.crash.StoppedSuddenly.QUIET);
        System.clearProperty("checkengine.launch.started");
    }

    /** The start at minute {@code m}, up to the check before loading. */
    private void start(int m) {
        System.setProperty("checkengine.launch.started", Long.toString(t0 + m * 60_000L)); // a program of its own each time
        LaunchRecord.begin(ce);
        LaunchIntercept.repeatCrash(game, ce, PackSnapshot.of(List.of(), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of())));
    }

    private void crash(int m) throws Exception {
        long at = t0 + m * 60_000L + 30_000;
        Path f = Files.createDirectories(game.resolve("crash-reports")).resolve("crash-" + m + "-client.txt");
        Files.writeString(f, "---- Minecraft Crash Report ----\nDescription: Ticking entity\n\njava.lang.IllegalStateException: demo\n");
        Files.setLastModifiedTime(f, FileTime.fromMillis(at));
        Files.writeString(ce.resolve("session-end.txt"), Long.toString(at + 1_000));
    }

    private List<End> ends() {
        return StartLog.load(ce).stream().map(StartLog.Entry::end).toList();
    }

    @Test
    void theCrashBeforeASearchIsOnRecordAndTheRoundsAreNot() throws Exception {
        start(0);
        LaunchRecord.reached(ce, LaunchRecord.TITLE);
        crash(0);
        StripMine.start(mods, ce, "demo", true, true);
        start(5); // round 1
        assertEquals(List.of(End.CRASHED), ends());
        crash(5);
        start(10); // another round
        crash(10);
        assertEquals(List.of(End.CRASHED), ends(), "a round is no start of the player's");
        StripMine.stop(mods, ce);
        StripMine.clear(ce);
        start(15);
        assertEquals(List.of(End.CRASHED), ends(), "nor the last round, once the search is over");
        LaunchRecord.reached(ce, LaunchRecord.TITLE);
        Files.writeString(ce.resolve("session-end.txt"), Long.toString(t0 + 16 * 60_000L));
        start(20);
        assertEquals(List.of(End.CRASHED, End.WORKED), ends(), "a normal start counts again");
    }
}
