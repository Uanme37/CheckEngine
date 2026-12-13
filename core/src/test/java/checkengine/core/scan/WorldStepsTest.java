package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Where the game is, in the launch record (0.28): "world" on every join, "title" on leaving, "saving" while the
 * world is saved. The step startup reached (0.27) must not move: other answers read it.
 */
class WorldStepsTest {
    @TempDir
    Path ce;

    @BeforeEach
    void freshGame() {
        WorldSteps.reset();
    }

    private String now() {
        return LaunchRecord.current(ce).now();
    }

    private String step() {
        return LaunchRecord.current(ce).step();
    }

    private void atTheTitle() {
        LaunchRecord.begin(ce, 1_000);
        LaunchRecord.reached(ce, LaunchRecord.TITLE);
    }

    @Test
    void aNewLaunchIsLoading() {
        LaunchRecord.begin(ce, 1_000);
        assertEquals(LaunchRecord.LOADING, now());
        assertEquals(LaunchRecord.LOADING, step());
    }

    @Test
    void everyJoinIsWorldAndLeavingIsTitleAgain() {
        atTheTitle();
        assertEquals(LaunchRecord.TITLE, now());

        WorldSteps.joined(ce);
        assertEquals(LaunchRecord.WORLD, now());
        WorldSteps.left(ce);
        assertEquals(LaunchRecord.TITLE, now());
        WorldSteps.joined(ce); // a second world in the same game
        assertEquals(LaunchRecord.WORLD, now());
    }

    @Test
    void theStepStartupReachedNeverMoves() {
        atTheTitle();
        WorldSteps.joined(ce);
        assertEquals(LaunchRecord.TITLE, step(), "0.27 answers read this: joining a world is not 'never reached the title'");
        assertTrue(LaunchRecord.current(ce).reachedTitle());
        assertTrue(LaunchRecord.current(ce).gotIn());
    }

    @Test
    void everyMoveStartsTheMainThreadCheckOver() {
        atTheTitle();
        Runnable[] moves = {WorldSteps::joining, () -> WorldSteps.joined(ce), () -> WorldSteps.left(ce),
                () -> WorldSteps.closingSave(ce), () -> WorldSteps.serverStopped(ce)};
        for (Runnable move : moves) {
            MainThreadCheck.GAME.turn(Runnable::run, 1_000); // it answers here
            assertTrue(MainThreadCheck.GAME.answered() > 0);
            move.run();
            assertEquals(0, MainThreadCheck.GAME.answered(), "joining and closing keep the game busy on purpose");
        }
    }

    @Test
    void closingTheWorldIsSavingUntilTheServerIsGone() {
        atTheTitle();
        WorldSteps.joined(ce);

        WorldSteps.left(ce); // the client leaves first
        WorldSteps.closingSave(ce);
        assertEquals(LaunchRecord.SAVING, now());
        WorldSteps.left(ce);
        assertEquals(LaunchRecord.SAVING, now());

        WorldSteps.serverStopped(ce);
        assertEquals(LaunchRecord.TITLE, now());
    }

    @Test
    void theNextLaunchSeesWhereTheLastOneWas() {
        atTheTitle();
        WorldSteps.joined(ce);
        WorldSteps.closingSave(ce); // and then the game is gone

        LaunchRecord.begin(ce, 2_000);

        LaunchRecord.Launch before = LaunchRecord.previous(ce);
        assertEquals(1_000, before.started());
        assertEquals(LaunchRecord.TITLE, before.step());
        assertEquals(LaunchRecord.SAVING, before.now());
        assertEquals(LaunchRecord.LOADING, now());
    }

    @Test
    void aRecordWrittenBy027ReadsItsStepAsWhereItWas() throws Exception {
        Files.writeString(ce.resolve(LaunchRecord.FILE), "started=1000\nstep=title\nprevious_started=500\nprevious_step=world\n");

        assertEquals(LaunchRecord.TITLE, LaunchRecord.current(ce).now());
        assertEquals(LaunchRecord.WORLD, LaunchRecord.previous(ce).now());
    }

    @Test
    void nothingIsWrittenWhenNoLaunchIsOnRecord() {
        WorldSteps.joined(ce);
        WorldSteps.closingSave(ce);
        WorldSteps.serverStopped(ce);

        assertNull(LaunchRecord.current(ce));
        assertFalse(Files.exists(ce.resolve(LaunchRecord.FILE)));
    }

    @Test
    void aFolderThatCannotBeWrittenNeverThrowsIntoTheGame() throws Exception {
        Path notAFolder = Files.writeString(ce.resolve("a-file"), "x");

        WorldSteps.joined(notAFolder);
        WorldSteps.closingSave(notAFolder);
        WorldSteps.serverStopped(notAFolder);
        WorldSteps.left(notAFolder);
    }
}
