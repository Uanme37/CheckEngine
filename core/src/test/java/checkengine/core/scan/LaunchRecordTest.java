package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The launch record (0.27): every launch written down from its first moment, on one clock. */
class LaunchRecordTest {
    @TempDir
    Path folder;

    @Test
    void theFirstLaunchHasNoLaunchBeforeIt() {
        assertNull(LaunchRecord.current(folder), "nothing written down yet");
        LaunchRecord.begin(folder, 1_000);
        assertEquals(1_000, LaunchRecord.current(folder).started());
        assertEquals(LaunchRecord.LOADING, LaunchRecord.current(folder).step());
        assertNull(LaunchRecord.previous(folder), "no launch before the first one");
    }

    @Test
    void theSecondPartOfTheSameGameChangesNothing() {
        LaunchRecord.begin(folder, 1_000);
        LaunchRecord.reached(folder, LaunchRecord.TITLE);
        LaunchRecord.begin(folder, 1_000); // the mod part, after the check before loading
        assertTrue(LaunchRecord.current(folder).reachedTitle(), "the step stays");
        assertNull(LaunchRecord.previous(folder), "the same launch is not its own previous one");
    }

    @Test
    void theNextLaunchKeepsTheOneBeforeItWithTheStepItReached() {
        LaunchRecord.begin(folder, 1_000);
        LaunchRecord.reached(folder, LaunchRecord.TITLE);
        LaunchRecord.begin(folder, 5_000);
        assertEquals(5_000, LaunchRecord.current(folder).started());
        assertFalse(LaunchRecord.current(folder).reachedTitle(), "a new launch starts at loading");
        assertEquals(1_000, LaunchRecord.previous(folder).started());
        assertTrue(LaunchRecord.previous(folder).reachedTitle());
        // a launch that dies while loading is still the previous launch for the one after it
        LaunchRecord.begin(folder, 9_000);
        assertEquals(5_000, LaunchRecord.previous(folder).started());
        assertEquals(LaunchRecord.LOADING, LaunchRecord.previous(folder).step());
    }

    @Test
    void theTimeIsInsideTheFileSoACopiedFolderKeepsIt() throws Exception {
        LaunchRecord.begin(folder, 1_000);
        LaunchRecord.begin(folder, 5_000);
        Files.setLastModifiedTime(folder.resolve(LaunchRecord.FILE), FileTime.fromMillis(99_000_000));
        assertEquals(5_000, LaunchRecord.current(folder).started());
        assertEquals(1_000, LaunchRecord.previous(folder).started());
    }

    @Test
    void aFileThatCannotBeReadCountsAsNoRecord() throws Exception {
        Files.writeString(folder.resolve(LaunchRecord.FILE), "started=soon\nprevious_started=\\u00zz\n");
        assertNull(LaunchRecord.current(folder));
        assertNull(LaunchRecord.previous(folder));
        LaunchRecord.reached(folder, LaunchRecord.TITLE); // must not throw
    }

    @Test
    void reachingTheTitleScreenWritesTheTimeItselfAndTheStep() throws Exception {
        LaunchRecord.begin(folder, System.currentTimeMillis() - 60_000);
        long before = System.currentTimeMillis();
        GoodLaunch.reachedTitle(folder);
        long stored = Long.parseLong(Files.readString(folder.resolve(GoodLaunch.TITLE)).strip());
        assertTrue(stored >= before && stored <= System.currentTimeMillis(), "the time in milliseconds: " + stored);
        assertTrue(LaunchRecord.current(folder).reachedTitle());
        // the file's date no longer decides
        Files.setLastModifiedTime(folder.resolve(GoodLaunch.TITLE), FileTime.fromMillis(1_000));
        assertEquals(stored, GoodLaunch.titleAt(folder));
    }

    @Test
    void aTitleFileFromBefore027FallsBackToItsDate() throws Exception {
        assertEquals(-1, GoodLaunch.titleAt(folder), "no file");
        Files.writeString(folder.resolve(GoodLaunch.TITLE), "2026-12-01T18:30:00");
        Files.setLastModifiedTime(folder.resolve(GoodLaunch.TITLE), FileTime.fromMillis(7_000_000));
        assertEquals(7_000_000, GoodLaunch.titleAt(folder));
    }
}
