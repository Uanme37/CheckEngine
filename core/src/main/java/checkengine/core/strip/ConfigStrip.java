package checkengine.core.strip;

import checkengine.core.scan.Changes;
import checkengine.core.scan.ConfigCheckpoint;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Misfire over config files: when no mod changed since the pack last worked but several configs did, each round
 * puts half of the changed configs back as they were then. The player's own versions wait in
 * checkengine/config-strip/ and always come back.
 */
public final class ConfigStrip {
    /** Where the player's own versions wait while a round has the old ones in place. */
    static final String KEEP = "config-strip";

    private ConfigStrip() {}

    /**
     * The changed config files a search would go through, or empty when a mod search fits better: a mod changed
     * since the pack last worked, or fewer than 2 configs did ("Undo config changes" covers one).
     */
    public static List<String> suspects(Path gameDir, Path checkEngineFolder, Changes modChanges) {
        if (modChanges != null && modChanges.changes().stream().anyMatch(c -> c.type() != Changes.Type.CONFIG
                && !c.id().equals("checkengine"))) {
            return List.of();
        }
        List<String> out = ConfigCheckpoint.changes(gameDir, checkEngineFolder).stream()
                .filter(c -> c.kind() != ConfigCheckpoint.Kind.REMOVED && ConfigCheckpoint.canGoBack(checkEngineFolder, c)).map(ConfigCheckpoint.Change::path).sorted()
                .toList();
        return out.size() < 2 ? List.of() : out;
    }

    /** As {@link #suspects(Path, Path, Changes)}, reading the mods folder itself (game closed: Check Pack.bat). */
    public static List<String> suspects(Path gameDir, Path checkEngineFolder) {
        checkengine.core.scan.PackSnapshot last =
                checkengine.core.scan.PackSnapshot.load(checkEngineFolder);
        if (last == null) return List.of();
        try {
            var jars = new ArrayList<>(StripMine.readJars(gameDir.resolve("mods"), List.of()).values());
            var now = checkengine.core.scan.PackSnapshot.of(jars,
                    new checkengine.core.scan.ScanOptions(
                            checkengine.core.model.Side.CLIENT, null, null, Set.of()));
            return suspects(gameDir, checkEngineFolder, last.changesTo(now));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Starts a search over these config files (see {@link #suspects}). */
    public static StripMine.State start(Path gameDir, Path checkEngineFolder, List<String> suspects, String crash,
                                        boolean startup, boolean applyNow) throws IOException {
        if (suspects.size() < 2) throw new IOException(checkengine.core.text.Lang.get("find.error.too_few_configs"));
        checkengine.core.scan.GoodLaunch.changedOnDisk(checkEngineFolder);
        // Left from an older search that couldn't finish: the player's too, and not to be mistaken for this search's
        for (String f : kept(checkEngineFolder)) {
            GoBack.moveAside(checkEngineFolder.resolve(KEEP).resolve(f), ConfigCheckpoint.undoFolder(checkEngineFolder).resolve(f));
        }
        List<String> notes = List.of("Searching the " + suspects.size() + " config files changed since the modpack "
                + "last worked (no mod changed)");
        StripMine.State s = new StripMine.State(crash, startup, StripMine.Status.PENDING, 1, suspects,
                new ArrayList<>(suspects.subList(0, suspects.size() / 2)), List.of(), 0, suspects.size(), notes,
                List.of(), 0, List.of(), true);
        StripMine.save(checkEngineFolder, s);
        return applyNow ? apply(gameDir, checkEngineFolder, s) : s;
    }

    /**
     * Puts this round's files back to their old versions and the others back to the player's. What stands in
     * config-strip decides what is already done, not the record: a round cut off halfway (a locked file, a killed
     * game) simply goes on, and a file kept there is never written over (0.31.1).
     */
    static StripMine.State apply(Path gameDir, Path checkEngineFolder, StripMine.State s) throws IOException {
        Set<String> want = new LinkedHashSet<>(s.toDisable());
        List<String> notes = new ArrayList<>(s.notes());
        for (String f : kept(checkEngineFolder)) {
            if (want.contains(f)) continue;
            putBack(gameDir, checkEngineFolder, f, notes);
            s = record(checkEngineFolder, s, notes);
        }
        for (String f : want) {
            Path live = gameDir.resolve(f);
            Path keep = checkEngineFolder.resolve(KEEP).resolve(f);
            if (!Files.isRegularFile(keep)) {
                if (!Files.isRegularFile(live)) continue; // gone meanwhile: nothing to test
                Files.createDirectories(keep.getParent());
                Files.move(live, keep); // never over another one
                s = record(checkEngineFolder, s, notes);
            }
            Path old = ConfigCheckpoint.savedCopy(checkEngineFolder, f);
            if (Files.isRegularFile(old) && !Files.isRegularFile(live)) { // a file new since then: none
                Files.createDirectories(live.getParent());
                Files.copy(old, live);
            }
        }
        List<String> nowOff = kept(checkEngineFolder);
        s = record(checkEngineFolder, s, notes);
        StripMine.State running = s.with(StripMine.Status.RUNNING, s.round(), s.suspects(), s.toDisable(), nowOff,
                System.currentTimeMillis(), s.notes());
        StripMine.save(checkEngineFolder, running);
        return running;
    }

    /** The round's record as it stands right now, so a cut-off round is known for what it is. */
    private static StripMine.State record(Path checkEngineFolder, StripMine.State s, List<String> notes)
            throws IOException {
        StripMine.State now = s.with(s.status(), s.round(), s.suspects(), s.toDisable(), kept(checkEngineFolder),
                s.roundStart(), new ArrayList<>(notes));
        StripMine.save(checkEngineFolder, now);
        return now;
    }

    /** The config files whose player version waits in config-strip, as paths like "config/x.toml". */
    static List<String> kept(Path checkEngineFolder) throws IOException {
        Path folder = checkEngineFolder.resolve(KEEP);
        if (!Files.isDirectory(folder)) return List.of();
        try (var files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).map(f -> folder.relativize(f).toString().replace('\\', '/'))
                    .sorted().toList();
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /**
     * Every player version goes back in place. One that can't (another program holds the file) doesn't stop the
     * others: they are all tried first, then it's an error, and that one stays in config-strip.
     */
    static void putAllBack(Path gameDir, Path checkEngineFolder, List<String> notes) throws IOException {
        IOException failed = null;
        for (String f : kept(checkEngineFolder)) {
            try {
                putBack(gameDir, checkEngineFolder, f, notes);
            } catch (IOException e) {
                if (failed == null) failed = e;
            }
        }
        if (failed != null) throw failed;
    }

    /**
     * The player's own version of {@code f} goes back in place, over the old one a round put there. Only over that
     * one: a file that says something else now was changed during the search, so it goes to config-undo first.
     */
    static void putBack(Path gameDir, Path checkEngineFolder, String f, List<String> notes) throws IOException {
        Path keep = checkEngineFolder.resolve(KEEP).resolve(f);
        if (!Files.isRegularFile(keep)) return;
        Path live = gameDir.resolve(f);
        Files.createDirectories(live.getParent());
        if (Files.isRegularFile(live) && !same(live, ConfigCheckpoint.savedCopy(checkEngineFolder, f)) && !same(live, keep)) {
            String folder = editsKeptIn(notes);
            Path undo = folder != null ? gameDir.resolve(folder) : ConfigCheckpoint.undoFolder(checkEngineFolder);
            GoBack.moveAside(live, undo.resolve(f));
            if (folder == null) notes.add(EDITS + gameDir.relativize(undo).toString().replace('\\', '/'));
        }
        Files.move(keep, live, StandardCopyOption.REPLACE_EXISTING);
    }

    private static boolean same(Path a, Path b) throws IOException {
        return Files.isRegularFile(a) && Files.isRegularFile(b) && Files.mismatch(a, b) < 0;
    }

    /** The line in the search's notes that says where configs changed during the search are. */
    private static final String EDITS = "Config files changed during the search are kept in ";

    /** "checkengine/config-undo-..." when a config file changed during the search (its text is kept there), or null. */
    public static String editsKeptIn(StripMine.State s) {
        return s == null || !s.configs() ? null : editsKeptIn(s.notes());
    }

    private static String editsKeptIn(List<String> notes) {
        for (String n : notes) if (n.startsWith(EDITS)) return n.substring(EDITS.length());
        return null;
    }
}
