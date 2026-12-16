package checkengine.core.scan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Which worlds were saved after the last start that worked had ended. Those were opened with the mods Go back would
 * take away: the loader drops the blocks and items of a mod that isn't there the next time the world is saved, for
 * good. So Go back says it, loudly, with the worlds' names. Nothing is read but each level.dat's date.
 */
public final class WorldsSince {
    /** When the last launch that worked ended, written when it is settled as the last one that worked. */
    static final String GOOD_END = "last-good-end.txt";

    private WorldsSince() {}

    static void goodEnded(Path checkEngineFolder, long end) {
        try {
            Files.writeString(checkEngineFolder.resolve(GOOD_END), Long.toString(end), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            // then the time it started counts: a warning too many, never one too few
        }
    }

    /** The folder names of the worlds saved since then, newest first. Empty when the modpack never worked. */
    public static List<String> lastGood(Path gameDir, Path checkEngineFolder) {
        Path snapshot = checkEngineFolder.resolve(PackSnapshot.FILE);
        if (!Files.isRegularFile(snapshot)) return List.of();
        long since = PackSnapshot.startedAt(snapshot);
        try {
            since = Math.max(since, Long.parseLong(Files.readString(checkEngineFolder.resolve(GOOD_END)).strip()));
        } catch (IOException | RuntimeException e) {
            // written by an older version: from its title screen on
        }
        Path saves = gameDir.resolve("saves");
        if (!Files.isDirectory(saves)) return List.of();
        record World(String name, long saved) {}
        List<World> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(saves)) {
            for (Path w : s.toList()) {
                Path level = w.resolve("level.dat");
                if (!Files.isRegularFile(level)) continue;
                long saved = Files.getLastModifiedTime(level).toMillis();
                // the closing save and the exit note are written within the same moment
                if (saved > since + 2_000) out.add(new World(w.getFileName().toString(), saved));
            }
        } catch (IOException | RuntimeException e) {
            // what could be read counts
        }
        out.sort(Comparator.comparingLong(World::saved).reversed());
        return out.stream().map(World::name).toList();
    }
}
