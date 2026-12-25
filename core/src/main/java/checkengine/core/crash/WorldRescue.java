package checkengine.core.crash;

import checkengine.core.PropertiesFile;
import checkengine.core.scan.Finding;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * World rescue: a broken mob or machine crashes the world every time it loads ("Ticking entity"). The loaders have a
 * setting that removes whatever errors instead of crashing (removeErroringEntities / removeErroringBlockEntities), but
 * hardly anyone knows it, and leaving it on is risky. This backs the world up, turns the setting on for one session,
 * and turns it back off the next time the game starts.
 */
public final class WorldRescue {
    static final String STATE = "world-rescue.properties";
    private static final Pattern KEY = Pattern.compile("(?m)^(\\s*removeErroring(?:Block)?Entities\\s*=\\s*)(true|false)");

    /** In the record: what each setting said before ("was.removeErroringEntities"). */
    private static final String WAS = "was.";

    private WorldRescue() {}

    /** Whether this crash is one a world rescue can fix: something in the world crashes every time it updates. */
    public static boolean fits(Finding main) {
        return main != null && "ticking-crash".equals(main.code());
    }

    /** The fix without its Rescue world sentence, for when there's no world to rescue (so no button). */
    public static String fixWithoutRescue(String fix) {
        int cut = fix == null ? -1 : fix.indexOf(" To get the world back:");
        return cut < 0 ? fix : fix.substring(0, cut);
    }

    /** The world the player played last (the one that crashed), or null. */
    public static Path newestWorld(Path gameDir) {
        Path saves = gameDir.resolve("saves");
        if (!Files.isDirectory(saves)) return null;
        try (Stream<Path> s = Files.list(saves)) {
            return s.filter(p -> Files.isRegularFile(p.resolve("level.dat")))
                    .max(Comparator.comparingLong(p -> p.resolve("level.dat").toFile().lastModified())).orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** NeoForge keeps the setting in config/, Forge 1.20.1 inside each world. */
    static Path configFile(Path gameDir, Path world) {
        Path neo = gameDir.resolve("config").resolve("neoforge-server.toml");
        if (Files.isRegularFile(neo)) return neo;
        return world.resolve("serverconfig").resolve("forge-server.toml");
    }

    /**
     * Backs the world up (a copy next to it in saves/, so it shows in the world list) and turns the setting on.
     * Returns the backup folder.
     */
    public static Path start(Path gameDir, Path checkEngineFolder, Path world) throws IOException {
        checkengine.core.scan.GoodLaunch.changedOnDisk(checkEngineFolder);
        // an earlier rescue that was never finished: its values go back first, so "before" is really the player's own
        if (active(checkEngineFolder) && finish(checkEngineFolder) == null) {
            throw new IOException("the last rescue's setting can't be put back");
        }
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm"));
        Path backup = backup(world, world.getFileName() + " - backup before rescue " + stamp);
        Path config = configFile(gameDir, world);
        String before = Files.isRegularFile(config) ? Files.readString(config, StandardCharsets.UTF_8) : null;
        Properties p = new Properties();
        p.setProperty("config", config.toString());
        p.setProperty("world", world.toString());
        p.setProperty("backup", backup.toString());
        p.setProperty("started", LocalDateTime.now().withNano(0).toString());
        Matcher own = KEY.matcher(before == null ? "" : before);
        boolean there = false;
        while (own.find()) {
            there = true;
            p.setProperty(WAS + key(own), own.group(2));
        }
        // The record first (0.31.2): without one the setting would never go off again, so then it never goes on
        Files.createDirectories(checkEngineFolder);
        Path state = checkEngineFolder.resolve(STATE), tmp = checkEngineFolder.resolve(STATE + ".tmp");
        try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine world rescue: removeErroring settings are on for one session");
        }
        Files.move(tmp, state, StandardCopyOption.REPLACE_EXISTING);
        // Forge writes the rest of its settings with their defaults when the world loads.
        write(config, there ? KEY.matcher(before).replaceAll("$1true") : (before == null ? "" : before + "\n")
                + "[server]\n\tremoveErroringBlockEntities = true\n\tremoveErroringEntities = true\n");
        return backup;
    }

    /**
     * Call when the game starts: if a rescue ran last session, turns the setting back off. Returns a line for the log
     * (and the player), or null when there was nothing to finish.
     */
    public static String finish(Path checkEngineFolder) {
        Path state = checkEngineFolder.resolve(STATE);
        if (!Files.isRegularFile(state)) return null;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(state, StandardCharsets.UTF_8)) {
            p.load(in);
            Path config = Path.of(p.getProperty("config"));
            if (Files.isRegularFile(config)) {
                String text = Files.readString(config, StandardCharsets.UTF_8);
                // the player's own value; false when there was none
                write(config, KEY.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1)
                        + p.getProperty(WAS + m.group(1).replaceAll("[\\s=]", ""), "false"))));
            }
            // Kept as a record of what was done, never deleted.
            Files.move(state, checkEngineFolder.resolve("world-rescue-done.properties"),
                    StandardCopyOption.REPLACE_EXISTING);
            return "World rescue finished: the remove-erroring setting is off again. The backup is in "
                    + p.getProperty("backup") + ".";
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Whether a rescue is waiting for its world to be opened. */
    public static boolean active(Path checkEngineFolder) {
        return Files.isRegularFile(checkEngineFolder.resolve(STATE));
    }

    /** The name of the setting a {@link #KEY} match is about. */
    private static String key(Matcher m) {
        return m.group(1).replaceAll("[\\s=]", "");
    }

    /** Written next to it first, then moved in: a cut-short write never leaves half a settings file. */
    private static void write(Path config, String text) throws IOException {
        Files.createDirectories(config.getParent());
        if (Files.exists(config)) config = config.toRealPath(); // a link stays a link
        Path tmp = config.resolveSibling(config.getFileName() + ".checkengine-tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, config, StandardCopyOption.REPLACE_EXISTING);
    }

    /** At the end of a backup's name until all of the world is in it. */
    static final String UNFINISHED = " (not finished)";

    /**
     * Copies a world next to itself, as {@code name}. Returns the copy only when every file is in it; before that its
     * name ends in "(not finished)" and it has no level.dat, so the world list doesn't show it (0.31.2). A copy that
     * failed stays under that name: nothing is deleted.
     */
    public static Path backup(Path world, String name) throws IOException {
        Path real = world.toRealPath(); // a world folder can be a link to another place
        if (!Files.isRegularFile(real.resolve(LEVEL))) throw new IOException("there is no world in that folder (no level.dat)");
        Map<Path, Long> files = new LinkedHashMap<>();
        List<Path> folders = new ArrayList<>();
        long bytes = 0;
        try (Stream<Path> s = Files.walk(real, FileVisitOption.FOLLOW_LINKS)) {
            for (Path f : (Iterable<Path>) s::iterator) {
                if (Files.isDirectory(f)) {
                    folders.add(real.relativize(f));
                } else if (!f.getFileName().toString().equals("session.lock")) {
                    long size = Files.size(f);
                    files.put(real.relativize(f), size);
                    bytes += size;
                }
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        Path saves = world.toAbsolutePath().getParent();
        long free = Files.getFileStore(saves).getUsableSpace();
        if (free > 0 && free < bytes + SPARE) {
            throw new IOException("not enough free space on the drive: the copy needs " + bytes / 1_000_000 + " MB");
        }
        Path done = free(saves, name, ""), part = free(saves, name, UNFINISHED);
        for (Path f : folders) Files.createDirectories(part.resolve(f.toString()));
        for (Path f : files.keySet()) if (!f.toString().equals(LEVEL)) copy(real, part, f, files.get(f));
        copy(real, part, Path.of(LEVEL), files.get(Path.of(LEVEL)));
        Files.move(part, done);
        return done;
    }

    private static final String LEVEL = "level.dat";
    /** Room left over on the drive after a backup. */
    private static final long SPARE = 100_000_000;

    private static void copy(Path from, Path to, Path file, long size) throws IOException {
        Path copy = to.resolve(file.toString());
        Files.copy(from.resolve(file), copy, StandardCopyOption.COPY_ATTRIBUTES);
        if (Files.size(copy) != size) throw new IOException("the world changed while it was copied: " + file);
    }

    /** A name in {@code saves} that is still free: "name", "name 2", ... with {@code end} behind it. */
    private static Path free(Path saves, String name, String end) {
        Path p = saves.resolve(name + end);
        for (int i = 2; Files.exists(p); i++) p = saves.resolve(name + " " + i + end);
        return p;
    }

    /** "Ticking entity: Zombie at 120.5, 64.0, -33.2": what the crash says is broken, for the confirm screen. */
    public static String what(Finding main) {
        Matcher m = Pattern.compile("Something in the world crashes every time it updates: (.+?)\\.(?: |$)")
                .matcher(main.detail() == null ? "" : main.detail());
        return m.find() ? m.group(1) : "the broken mob or machine from this crash";
    }
}
