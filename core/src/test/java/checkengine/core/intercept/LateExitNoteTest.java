package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import checkengine.core.crash.StoppedSuddenly;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The player starts the game again while the old one is still closing: the old game's exit note is written after the
 * new start is already on record. The old game was closed by the player, so nothing may say it stopped suddenly.
 * Every time here is counted back from now, so the time of day doesn't matter.
 */
class LateExitNoteTest {
    private static final String STARTED = "checkengine.launch.started";

    @TempDir
    Path game;
    private final long now = System.currentTimeMillis();
    private final long oldStart = now - 60_000, newStart = now - 10_000, oldEnd = now - 5_000;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static PackSnapshot modpack() {
        return new PackSnapshot("2026-12-11T14:00", "1.20.1", "47.4.0",
                Map.of("demolib", new PackSnapshot.Entry("Demo Lib", "1.0", "demolib-1.0.jar")));
    }

    /** The old game began a minute ago and got to {@code step}; the new one is on record since ten seconds. */
    @BeforeEach
    void aModpack() throws IOException {
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(ce());
        System.clearProperty(StoppedSuddenly.QUIET);
        modpack().save(ce(), LaunchIntercept.LAST_LAUNCH_FILE, oldStart);
        LaunchRecord.begin(ce(), oldStart);
    }

    @AfterEach
    void forget() {
        System.clearProperty(STARTED);
    }

    private void newStart() {
        System.setProperty(STARTED, Long.toString(newStart));
        LaunchRecord.begin(ce());
    }

    private void lateNote() throws IOException {
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(oldEnd));
    }

    @Test
    void closedWhileLoadingAndTheNoteComesAfterTheNextStart() throws IOException {
        newStart();
        lateNote();
        assertNull(LaunchIntercept.repeatCrash(game, ce(), modpack()), "the player closed it, the note was only late");
    }

    @Test
    void closedInAWorldAndTheNoteComesAfterTheNextStart() throws IOException {
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.now(ce(), LaunchRecord.SAVING);
        newStart();
        lateNote();
        assertNull(StoppedSuddenly.lastLaunch(game, ce()), "the player closed it, the note was only late");
    }

    /** The same setup without any note is a sudden stop, so the two above are quiet only because of the note. */
    @Test
    void withNoNoteAtAllItIsSaid() {
        newStart();
        assertNotNull(LaunchIntercept.repeatCrash(game, ce(), modpack()));
    }
}
