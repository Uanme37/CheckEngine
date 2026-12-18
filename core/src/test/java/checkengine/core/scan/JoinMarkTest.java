package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: a server join that never got in is written down as "joining", by a helper thread a few seconds later,
 * never on the game's thread while "Connecting" opens (0.31: the Forge join hang).
 */
class JoinMarkTest {
    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    @AfterEach
    void reset() {
        WorldSteps.reset();
    }

    private String now() {
        return LaunchRecord.current(ce()).now();
    }

    private void waitFor(String where, long ms) throws InterruptedException {
        long until = System.currentTimeMillis() + ms;
        while (!where.equals(now()) && System.currentTimeMillis() < until) Thread.sleep(20);
    }

    @Test
    void connectingTouchesNoFileAndTheMarkComesLater() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        Path file = ce().resolve(LaunchRecord.FILE);
        byte[] before = Files.readAllBytes(file);
        long stamp = Files.getLastModifiedTime(file).toMillis();
        WorldSteps.watchJoins(ce(), 400);
        WorldSteps.joiningServer();
        assertArrayEquals(before, Files.readAllBytes(file), "nothing written while Connecting opens");
        assertEquals(stamp, Files.getLastModifiedTime(file).toMillis());
        waitFor(LaunchRecord.JOINING, 5_000);
        assertEquals(LaunchRecord.JOINING, now(), "still not in after the delay: written down as joining");
        assertEquals(LaunchRecord.TITLE, LaunchRecord.current(ce()).step(), "how far startup got is not touched");
    }

    @Test
    void aJoinThatGetsInSoonerWritesNoMark() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        WorldSteps.watchJoins(ce(), 300);
        WorldSteps.joiningServer();
        WorldSteps.joined(ce());
        Thread.sleep(900);
        assertEquals(LaunchRecord.WORLD, now());
    }

    @Test
    void aDirectJoinThatNeverGotInHadStillLoaded() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000); // title skipped: step stays loading
        WorldSteps.watchJoins(ce(), 100);
        WorldSteps.joiningServer();
        waitFor(LaunchRecord.JOINING, 5_000);
        LaunchRecord.Launch launch = LaunchRecord.current(ce());
        assertEquals(LaunchRecord.JOINING, launch.now());
        assertTrue(launch.gotIn(), "loading was over: not a start that failed to load");
    }

    @Test
    void backAtTheTitleScreenAfterAFailedJoin() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        WorldSteps.watchJoins(ce(), 100);
        WorldSteps.joiningServer();
        waitFor(LaunchRecord.JOINING, 5_000);
        WorldSteps.backAtTitle(ce());
        assertEquals(LaunchRecord.TITLE, now());
    }

    @Test
    void aWorldOnceReachedIsKeptForTheNextStart() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.now(ce(), LaunchRecord.WORLD);
        LaunchRecord.now(ce(), LaunchRecord.TITLE);
        LaunchRecord.begin(ce(), System.currentTimeMillis());
        assertTrue(LaunchRecord.previousWasInWorld(ce()));
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.begin(ce(), System.currentTimeMillis() + 1000);
        assertTrue(!LaunchRecord.previousWasInWorld(ce()), "the one before never got into a world");
    }
}
