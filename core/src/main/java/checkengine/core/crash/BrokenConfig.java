package checkengine.core.crash;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Broken config rescue (0.30): a crash says which settings file couldn't be read ("Failed loading config file
 * demo-server.toml of type SERVER for modid demo"). That one file gets ".broken" after its name, and the mod makes a
 * new one with its default settings. Nothing is deleted and no other file is touched. A server config lives in each
 * world's own serverconfig folder, so the world has to be known too: never a guess between two good files.
 */
public final class BrokenConfig {
    private static final Pattern FAILED = Pattern.compile(
            "Failed (?:loading|to load) config file (\\S+?\\.toml) of type (\\w+) for modid ([a-z0-9_.-]+)");
    static final String SUFFIX = ".broken";

    /**
     * @param gameDir the game folder
     * @param name    the file's name, as the crash gives it ("demo-server.toml")
     * @param mod     the ID of the mod it belongs to
     * @param files   the file itself; more than one only when several worlds hold an empty copy of it
     */
    public record Found(Path gameDir, String name, String mod, List<Path> files) {
        /** "saves/My World/serverconfig/demo-server.toml", from the game folder. */
        public String path() {
            return gameDir.relativize(files.get(0)).toString().replace('\\', '/');
        }
    }

    private BrokenConfig() {}

    /** The file the crash in {@code crashFile} names, while it is still there as it was then; else null. */
    public static Found find(Path gameDir, Path crashFile) {
        try {
            if (crashFile == null || !Files.isRegularFile(crashFile)) return null;
            return find(gameDir, new String(Files.readAllBytes(crashFile), StandardCharsets.UTF_8),
                    Files.getLastModifiedTime(crashFile).toMillis());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** As above, from the text of a crash report or log written at {@code at} (ms). */
    public static Found find(Path gameDir, String text, long at) {
        Matcher m = FAILED.matcher(text);
        if (!m.find()) return null;
        String name = m.group(1);
        if (name.contains("..") || name.startsWith("/") || name.contains(":")) return null;
        List<Path> there = new ArrayList<>();
        boolean server = m.group(2).equalsIgnoreCase("SERVER");
        if (server) for (Path world : worlds(gameDir)) add(there, world.resolve("serverconfig").resolve(name), at);
        else add(there, gameDir.resolve("config").resolve(name), at);
        if (there.isEmpty()) return null;
        List<Path> blank = there.stream().filter(BrokenConfig::blank).toList();
        // nothing in the file at all: that is the broken one, in whatever world. Else the world that was open then.
        List<Path> files = !blank.isEmpty() ? blank : List.of(there.get(0));
        if (blank.isEmpty() && server) {
            Path newest = worlds(gameDir).get(0).resolve("serverconfig").resolve(name);
            if (!there.contains(newest)) return null; // the world opened last doesn't have it: not known which one it was
            files = List.of(newest);
        }
        return new Found(gameDir, name, m.group(3), files);
    }

    private static void add(List<Path> out, Path file, long at) {
        try {
            // written again since the crash: it was fixed, or the mod already made a new one
            if (Files.isRegularFile(file) && Files.getLastModifiedTime(file).toMillis() <= at + 2_000) out.add(file);
        } catch (IOException ignored) {
            // can't tell: leave it alone
        }
    }

    /** The world folders, the one opened last first (its lock file is written as it opens). */
    static List<Path> worlds(Path gameDir) {
        List<Path> out = new ArrayList<>();
        Path saves = gameDir.resolve("saves");
        if (Files.isDirectory(saves)) {
            try (Stream<Path> s = Files.list(saves)) {
                s.filter(Files::isDirectory).forEach(out::add);
            } catch (IOException ignored) {
                // none from here
            }
        }
        if (Files.isRegularFile(gameDir.resolve("world").resolve("level.dat"))) out.add(gameDir.resolve("world")); // a server's
        out.sort(Comparator.comparingLong(BrokenConfig::opened).reversed());
        return out;
    }

    private static long opened(Path world) {
        for (String f : List.of("session.lock", "level.dat")) {
            try {
                return Files.getLastModifiedTime(world.resolve(f)).toMillis();
            } catch (IOException ignored) {
                // the next one
            }
        }
        return 0;
    }

    /** Nothing in it: 0 bytes, only spaces, or only zeros (a save that was cut off). */
    static boolean blank(Path file) {
        try {
            if (Files.size(file) > 1024 * 1024) return false;
            for (byte b : Files.readAllBytes(file)) if (b != 0 && b != ' ' && b != '\t' && b != '\r' && b != '\n') return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Renames the file (never over another one). Returns the new name of the first: "demo-server.toml.broken". */
    public static String rename(Found found) throws IOException {
        String first = null;
        for (Path f : found.files()) {
            Path to = f.resolveSibling(f.getFileName() + SUFFIX);
            for (int i = 2; Files.exists(to); i++) to = f.resolveSibling(f.getFileName() + SUFFIX + i);
            Files.move(f, to);
            if (first == null) first = to.getFileName().toString();
        }
        return first;
    }

    /**
     * The copy of this file that Check Engine kept at the last start that worked (0.30): only for one file in the
     * config folder, and only when that copy has something in it and differs from the broken file. Else null. A
     * world's own settings file has no kept copy.
     */
    public static Path goodCopy(Found found, Path checkEngineFolder) {
        try {
            if (checkEngineFolder == null || found.files().size() != 1) return null;
            Path file = found.files().get(0);
            if (!file.startsWith(found.gameDir().resolve("config"))) return null;
            Path copy = checkengine.core.scan.ConfigCheckpoint.savedCopy(checkEngineFolder, found.path());
            if (!Files.isRegularFile(copy) || blank(copy) || Files.size(copy) > 1024 * 1024) return null;
            if (Files.isRegularFile(file) && Files.mismatch(copy, file) < 0) return null; // the same text: no help
            return copy;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** When that kept copy was made ("2026-12-10T20:41"), or null when there is none. */
    public static String goodCopyDate(Found found, Path checkEngineFolder) {
        Path copy = goodCopy(found, checkEngineFolder);
        try {
            return copy == null ? null : StoppedSuddenly.minute(Files.getLastModifiedTime(copy).toMillis());
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Puts the kept copy in the broken file's place. The broken file is moved aside first with ".broken" after its
     * name (never over another file, never deleted); the kept copy itself stays where it is. Returns the broken
     * file's new name. Nothing is moved when there is no kept copy.
     */
    public static String putBack(Found found, Path checkEngineFolder) throws IOException {
        Path copy = goodCopy(found, checkEngineFolder);
        if (copy == null) throw new IOException("no kept copy of " + found.name());
        Path file = found.files().get(0);
        String aside = rename(found);
        Files.copy(copy, file);
        // Windows copies the old date along: with it the file would look untouched since the crash and be offered again
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        return aside;
    }

    /**
     * When Dovetail is installed and has a copy of this file with something in it: the date of that copy
     * ("2026-12-10T20:41"), else null. Dovetail keeps the player's config files in dovetail/mine.
     */
    public static String dovetailCopy(Found found) {
        Path config = found.gameDir().resolve("config");
        Path file = found.files().get(0);
        if (!file.startsWith(config)) return null;
        Path copy = found.gameDir().resolve("dovetail").resolve("mine").resolve(config.relativize(file).toString());
        try (Stream<Path> mods = Files.list(found.gameDir().resolve("mods"))) {
            boolean installed = mods.map(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT))
                    .anyMatch(n -> n.startsWith("dovetail") && n.endsWith(".jar"));
            if (!installed || !Files.isRegularFile(copy) || blank(copy)) return null;
            return StoppedSuddenly.minute(Files.getLastModifiedTime(copy).toMillis());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
