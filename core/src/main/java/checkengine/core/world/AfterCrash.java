package checkengine.core.world;

import checkengine.core.scan.Changes;
import checkengine.core.scan.GoodLaunch;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The backup and worlds screens wait behind Crash Help (Continue > backup > worlds > title, 2026-12-01). What they
 * show is worked out again when the player leaves Crash Help, never taken as it was at the start: Go back, Put it
 * back, Rescue world or Switch them back on may have changed the modpack in between, and a screen that is no longer
 * true must not show.
 */
public final class AfterCrash {
    private AfterCrash() {}

    /**
     * A Check Engine action changed the modpack on disk since this game started: nothing the start found about the
     * mods holds any more, so neither screen shows. The next start checks again with the mods really on disk.
     */
    public static boolean stale(Path checkEngineFolder, long gameStarted) {
        return GoodLaunch.changedSince(checkEngineFolder, gameStarted);
    }

    /**
     * The worlds to warn about now: none when {@link #stale}; else the start's list without the removed mods whose
     * jar is back in the mods folder (a world left with no removed mod drops out).
     */
    public static List<SafeRemove.WorldHit> worlds(Path gameDir, Path checkEngineFolder, long gameStarted,
                                                   Changes changes, List<SafeRemove.WorldHit> atStart) {
        if (atStart == null || atStart.isEmpty() || stale(checkEngineFolder, gameStarted)) return List.of();
        Set<String> back = new HashSet<>();
        if (changes != null) {
            Path mods = gameDir.resolve("mods");
            for (Changes.Change c : changes.changes()) {
                if (c.type() == Changes.Type.REMOVED && c.file() != null && Files.isRegularFile(mods.resolve(c.file()))) {
                    back.add(c.name());
                }
            }
        }
        List<SafeRemove.WorldHit> out = new ArrayList<>();
        for (SafeRemove.WorldHit h : atStart) {
            Map<String, WorldUsage.Usage> left = new LinkedHashMap<>(h.byMod());
            left.keySet().removeAll(back);
            if (!left.isEmpty()) out.add(left.size() == h.byMod().size() ? h : new SafeRemove.WorldHit(h.name(), h.folder(), left));
        }
        return out;
    }

    /**
     * The changes for the backup screen now: null when {@link #stale}; else the start's changes without the
     * downgrades whose older jar is no longer in the mods folder.
     */
    public static Changes downgrades(Path gameDir, Path checkEngineFolder, long gameStarted, Changes changes) {
        if (changes == null || stale(checkEngineFolder, gameStarted)) return null;
        Path mods = gameDir.resolve("mods");
        List<Changes.Change> keep = new ArrayList<>();
        for (Changes.Change c : changes.changes()) {
            if (c.downgrade() && c.file() != null && !Files.isRegularFile(mods.resolve(c.file()))) continue;
            keep.add(c);
        }
        return keep.size() == changes.changes().size() ? changes : new Changes(changes.since(), keep);
    }
}
