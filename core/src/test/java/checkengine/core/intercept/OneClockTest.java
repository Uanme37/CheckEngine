package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One clock (0.27): launch times are stored inside the files; a file's date only counts for files from before. */
class OneClockTest {
    @TempDir
    Path folder;

    private static PackSnapshot mods() {
        Map<String, PackSnapshot.Entry> m = new TreeMap<>();
        m.put("demomachines", new PackSnapshot.Entry("Demo Machines", "1.0", "demomachines-1.0.jar"));
        return new PackSnapshot("t", "1.21.1", "21.1.251", m);
    }

    @Test
    void theLastLaunchKeepsItsStartTimeInsideTheFile() throws Exception {
        long started = System.currentTimeMillis() - 10 * 60_000;
        mods().save(folder, LaunchIntercept.LAST_LAUNCH_FILE, started);
        Files.setLastModifiedTime(folder.resolve(LaunchIntercept.LAST_LAUNCH_FILE),
                FileTime.fromMillis(System.currentTimeMillis())); // a copy or a restore: the date is now
        assertEquals(started, LaunchIntercept.startedAt(folder));
        // a title screen 2 minutes after that start belongs to this launch, whatever the dates say
        Files.writeString(folder.resolve(GoodLaunch.TITLE), Long.toString(started + 2 * 60_000));
        Files.setLastModifiedTime(folder.resolve(GoodLaunch.TITLE), FileTime.fromMillis(1_000));
        assertTrue(LaunchIntercept.reachedTitleScreen(folder));
        // a title screen from the launch before is not this launch's, even with a new date on the file
        Files.writeString(folder.resolve(GoodLaunch.TITLE), Long.toString(started - 60_000));
        Files.setLastModifiedTime(folder.resolve(GoodLaunch.TITLE), FileTime.fromMillis(System.currentTimeMillis()));
        assertFalse(LaunchIntercept.reachedTitleScreen(folder));
    }

    @Test
    void aLastLaunchFileFromBefore027FallsBackToItsDate() throws Exception {
        mods().save(folder, LaunchIntercept.LAST_LAUNCH_FILE); // the old way: no time inside
        Files.setLastModifiedTime(folder.resolve(LaunchIntercept.LAST_LAUNCH_FILE), FileTime.fromMillis(7_000_000));
        assertEquals(7_000_000, LaunchIntercept.startedAt(folder));
        assertEquals(0, LaunchIntercept.startedAt(folder.resolve("nothing-here")), "no record: 0, as before");
    }

    /** The check before loading writes the launch down: its record, and the start time inside last-launch. */
    @Test
    void theCheckBeforeLoadingWritesTheLaunchDown() throws Exception {
        Path ce = Files.createDirectories(folder.resolve("checkengine"));
        Files.createDirectories(folder.resolve("mods"));
        LaunchIntercept.repeatCrash(folder, ce, mods());
        LaunchRecord.Launch now = LaunchRecord.current(ce);
        assertTrue(now != null && now.started() > 0, "this launch is written down");
        assertEquals(now.started(), PackSnapshot.startedAt(ce.resolve(LaunchIntercept.LAST_LAUNCH_FILE)),
                "the same start time in both files: one clock");
        assertFalse(LaunchIntercept.reachedTitleScreen(ce), "only loading so far");
        GoodLaunch.reachedTitle(ce);
        assertTrue(LaunchIntercept.reachedTitleScreen(ce));
    }

    @Test
    void theWindowLineIsSaidOnce() throws Exception {
        LaunchIntercept.windowLine(); // whatever an earlier test left
        assertEquals(null, LaunchIntercept.windowLine(), "no window, no line");
        LaunchIntercept.noteWindow(9_400);  // the window before loading
        LaunchIntercept.noteWindow(4_300);  // then the memory window: one line for both
        assertEquals("the window before loading stood open for 14 s", LaunchIntercept.windowLine());
        assertEquals(null, LaunchIntercept.windowLine(), "said once");
    }
}