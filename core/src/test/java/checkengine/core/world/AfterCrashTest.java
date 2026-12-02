package checkengine.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.Changes;
import checkengine.core.scan.GoodLaunch;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The backup and worlds screens behind Crash Help: worked out again when the player leaves it. */
class AfterCrashTest {
    @TempDir
    Path game;

    private static final WorldUsage.Usage SOME = new WorldUsage.Usage(120, 4, 0, List.of());

    private Path ce() throws Exception {
        return Files.createDirectories(game.resolve("checkengine"));
    }

    private static Changes changes() {
        return new Changes("2026-12-01", List.of(
                new Changes.Change(Changes.Type.REMOVED, "demomachines", "Demo Machines", "2.0", null, "demomachines-2.0.jar"),
                new Changes.Change(Changes.Type.REMOVED, "corntest", "Corn Test", "1.1", null, "corntest-1.1.jar"),
                new Changes.Change(Changes.Type.UPDATED, "oldlib", "Old Lib", "3.0", "2.5", "oldlib-2.5.jar")));
    }

    private List<SafeRemove.WorldHit> hits() {
        Map<String, WorldUsage.Usage> both = new LinkedHashMap<>();
        both.put("Demo Machines", SOME);
        both.put("Corn Test", SOME);
        return List.of(new SafeRemove.WorldHit("Steve99 world", game.resolve("saves/a"), both),
                new SafeRemove.WorldHit("Test world", game.resolve("saves/b"), Map.of("Corn Test", SOME)));
    }

    private void jar(String name) throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("mods").resolve(name), "jar");
    }

    @Test
    void continueShowsTheBackupAndWorldsScreensFoundAtTheStart() throws Exception {
        Path ce = ce();
        jar("oldlib-2.5.jar");
        long started = System.currentTimeMillis() - 60_000;
        Changes c = changes();
        List<SafeRemove.WorldHit> start = hits();
        assertEquals(start, AfterCrash.worlds(game, ce, started, c, start));
        assertSame(c, AfterCrash.downgrades(game, ce, started, c));
        assertTrue(AfterCrash.downgrades(game, ce, started, c).changes().stream().anyMatch(Changes.Change::downgrade));
    }

    @Test
    void afterGoBackNeitherScreenShows() throws Exception {
        Path ce = ce();
        jar("oldlib-2.5.jar");
        long started = System.currentTimeMillis() - 60_000;
        GoodLaunch.changedOnDisk(ce); // what Go back (and Put it back, Rescue world...) writes first
        assertEquals(List.of(), AfterCrash.worlds(game, ce, started, changes(), hits()));
        assertNull(AfterCrash.downgrades(game, ce, started, changes()));
    }

    @Test
    void aChangeFromAnEarlierGameDoesNotHideThem() throws Exception {
        Path ce = ce();
        jar("oldlib-2.5.jar");
        long started = System.currentTimeMillis();
        Files.writeString(ce.resolve(GoodLaunch.CHANGED), Long.toString(started - 3_600_000));
        assertEquals(hits(), AfterCrash.worlds(game, ce, started, changes(), hits()));
        Changes c = changes();
        assertSame(c, AfterCrash.downgrades(game, ce, started, c));
    }

    @Test
    void aRemovedModBackInTheModsFolderNoLongerCounts() throws Exception {
        Path ce = ce();
        jar("corntest-1.1.jar");
        long started = System.currentTimeMillis() - 60_000;
        List<SafeRemove.WorldHit> now = AfterCrash.worlds(game, ce, started, changes(), hits());
        assertEquals(1, now.size()); // "Test world" only had Corn Test
        assertEquals("Steve99 world", now.get(0).name());
        assertEquals(List.of("Demo Machines"), List.copyOf(now.get(0).byMod().keySet()));
    }

    @Test
    void aDowngradeWhoseJarIsGoneNoLongerCounts() throws Exception {
        Path ce = ce();
        long started = System.currentTimeMillis() - 60_000;
        Changes now = AfterCrash.downgrades(game, ce, started, changes());
        assertTrue(now.changes().stream().noneMatch(Changes.Change::downgrade));
        assertEquals(2, now.changes().size());
    }
}
