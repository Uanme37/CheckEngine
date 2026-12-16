package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.StoppedSuddenly;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * A game that closes slowly while the next one already starts: whose exit note is it, is the old game still there,
 * and does its good start still count. Times count back from now.
 */
class SlowCloseTest {
    @TempDir
    Path game;
    private final long now = System.currentTimeMillis();
    private final long a = now - 60_000, aTitle = now - 40_000, b = now - 20_000, aEnd = now - 15_000;

    private Path ce() {
        return game.resolve("checkengine");
    }

    @BeforeEach
    void folder() throws IOException {
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(ce());
        System.clearProperty(StoppedSuddenly.QUIET);
        LaunchRecord.begin(ce(), a);
    }

    @AfterEach
    void forget() {
        System.clearProperty(LaunchRecord.PROPERTY);
    }

    private void start(long at) {
        System.setProperty(LaunchRecord.PROPERTY, Long.toString(at));
        LaunchRecord.begin(ce());
    }

    private static PackSnapshot modpack(String version) {
        return new PackSnapshot("2026-12-11T14:00", "1.20.1", "47.4.0",
                Map.of("demolib", new PackSnapshot.Entry("Demo Lib", version, "demolib.jar")));
    }

    /** What the old game's title screen saved. */
    private void savedByA() throws IOException {
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        Files.createDirectories(GoodLaunch.pending(ce()));
        modpack("1.0").save(GoodLaunch.pending(ce()), PackSnapshot.FILE, aTitle);
    }

    /** As the closing game does it. */
    private void noteOfA() throws IOException {
        GoodLaunch.noteExit(ce(), a, aEnd);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(aEnd));
    }

    @Test
    void aLateNoteIsNeverTakenForTheNewGames() throws IOException {
        start(b);
        noteOfA();
        assertEquals(aEnd, LaunchRecord.previousEnded(ce()), "the old game's");

        start(now); // the new game was killed: no note of its own
        assertEquals(-1, LaunchRecord.previousEnded(ce()));
        StoppedSuddenly.Stop stop = StoppedSuddenly.lastLaunch(game, ce());
        assertNotNull(stop, "the old game's note must not hide that the new one stopped suddenly");
        assertEquals(b, stop.started());
    }

    @Test
    void aClosingGameWritesWhoseNoteItIs() {
        start(b);
        GoodLaunch.sessionEnded(ce());
        assertTrue(GoodLaunch.ownEnd(ce(), b) >= now);
        assertEquals(-1, GoodLaunch.ownEnd(ce(), a));
        assertEquals(GoodLaunch.ownEnd(ce(), b), GoodLaunch.sessionEnd(ce()), "older versions still read their file");
    }

    @Test
    void whileTheOldGameIsStillThereNothingIsSaid() throws IOException {
        try (FileChannel old = RunningGame.take(ce().resolve("running-1.lock"), a)) {
            start(b);
            assertNull(StoppedSuddenly.lastLaunch(game, ce()), "still closing: no note yet");
            StartLog.settle(game, ce());
            assertEquals(StartLog.End.CLOSED, StartLog.load(ce()).get(0).end(), "not a failed start");
        }
        assertNotNull(StoppedSuddenly.lastLaunch(game, ce()), "gone without a note: that is a sudden stop");
    }

    /** The file stays on disk after every game. Only the lock counts, and the system drops that with the game. */
    @Test
    void aFileLeftBehindNeverKeepsItQuiet() throws IOException {
        for (int n = 1; n <= 4; n++) Files.writeString(ce().resolve("running-" + n + ".lock"), Long.toString(a));
        start(b);
        assertFalse(LaunchRecord.previousStillThere(ce()));
        assertNotNull(StoppedSuddenly.lastLaunch(game, ce()));
    }

    @Test
    void itsGoodStartCountsWhenTheNoteComesLate() throws IOException {
        savedByA();
        try (FileChannel old = RunningGame.take(ce().resolve("running-1.lock"), a)) {
            start(b);
            assertEquals(GoodLaunch.Result.NOTHING, GoodLaunch.settle(game, ce()), "left alone while it closes");
            assertFalse(Files.exists(ce().resolve(GoodLaunch.UNFINISHED)));
            noteOfA();
        }
        GoodLaunch.save(game, ce(), modpack("2.0")); // the new game's title screen
        PackSnapshot good = PackSnapshot.load(ce());
        assertNotNull(good, "the old game's start is the last one that worked");
        assertEquals("1.0", good.mods().get("demolib").version());
        assertEquals("2.0", PackSnapshot.load(GoodLaunch.pending(ce())).mods().get("demolib").version());
    }

    @Test
    void killedWhileClosingDoesNotCount() throws IOException {
        savedByA();
        try (FileChannel old = RunningGame.take(ce().resolve("running-1.lock"), a)) {
            start(b);
            GoodLaunch.settle(game, ce());
        }
        GoodLaunch.save(game, ce(), modpack("2.0"));
        assertNull(PackSnapshot.load(ce()), "no note ever came");
        assertTrue(Files.exists(ce().resolve(GoodLaunch.UNFINISHED)));
    }

    /** Held by another program, as in real life, and let go by the system when that is killed. */
    @Test
    @Timeout(60)
    void theLockWorksBetweenTwoGamesAndEndsWithAKill() throws Exception {
        ProcessBuilder start = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
                System.getProperty("java.class.path"), Holder.class.getName(), ce().toString(), Long.toString(a))
                .redirectErrorStream(true);
        start.environment().remove("JAVA_TOOL_OPTIONS"); // Java announces it in a first line of its own
        Process other = start.start();
        try {
            assertEquals("held", other.inputReader().readLine());
            assertTrue(RunningGame.stillThere(ce(), a));
            assertFalse(RunningGame.stillThere(ce(), b), "only the game it belongs to");
            try (FileChannel mine = RunningGame.take(ce().resolve("running-1.lock"), b)) {
                assertNull(mine, "a second game takes the next file");
            }
            assertTrue(RunningGame.stillThere(ce(), a), "asking doesn't break it");
        } finally {
            other.destroyForcibly();
            other.waitFor(); // until it is gone: with a time limit it returns while the system is still closing its files
        }
        assertFalse(RunningGame.stillThere(ce(), a));
    }

    static final class Holder {
        public static void main(String[] args) throws Exception {
            RunningGame.hold(Path.of(args[0]), Long.parseLong(args[1]));
            System.out.println("held");
            Thread.sleep(60_000);
        }
    }
}
