package checkengine.core.crash;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Errors in currently selected datapacks prevented the world from loading" (0.30): the game's screen names nobody.
 * Its log does. In this order: a settings file of that world with nothing in it, a mod the world's data asks for that
 * is switched off, one that isn't installed, and an installed mod whose own data didn't load. The world's files are
 * only read; level.dat is never changed.
 */
public final class DatapackFail {
    public enum Kind {
        /** A settings file in the world's serverconfig folder is broken. */
        CONFIG,
        /** The missing mod is in the mods folder, switched off. */
        SWITCHED_OFF,
        /** The missing mod isn't in the modpack. */
        MISSING,
        /** An installed mod's own data has the error. */
        MOD
    }

    /**
     * @param mod       the mod's ID
     * @param jar       the switched-off jar, for SWITCHED_OFF
     * @param dimension what is missing is a dimension: the world remembers it after the mod is gone
     * @param config    the broken settings file, for CONFIG
     */
    public record Result(Kind kind, String mod, Off jar, boolean dimension, BrokenConfig.Found config) {}

    /**
     * Whether the mod Datapack Load Error Fix has a file for this Minecraft. Its own page (read 2026-12-14) lists
     * Forge 1.20.1 and NeoForge 1.21.1 and says it removes the references to a removed mod's dimensions from a
     * world; it has no file for any 26.x, so it is not named there.
     */
    public static boolean dimensionFixMod(String minecraftVersion) {
        return minecraftVersion != null && (minecraftVersion.startsWith("1.20") || minecraftVersion.startsWith("1.21"));
    }

    /** A switched-off jar and the name of the mod in it. */
    public record Off(Path file, String name) {}

    private static final String ID = "([a-z0-9_.-]+):[a-z0-9_/.-]+";
    /** What the data asked for and the game doesn't have. */
    private static final Pattern WANTED = Pattern.compile("(?:Unknown registry (?:key|element) in ResourceKey\\[[^]]*]: "
            + "|Failed to get element (?:ResourceKey\\[[^]]* / )?|No key (?:type )?in (?:MapLike|ResourceKey)\\[[^]]*]: )" + ID);
    private static final Pattern UNBOUND = Pattern.compile("Unbound values in registry ResourceKey\\[([^]]*)]: \\[([^]]*)]");
    private static final Pattern FAILING = Pattern.compile("(?:Errors in element |Couldn't parse element |"
            + "Failed to parse (?:either\\. First: )?|Couldn't (?:load|parse) (?:data file|tag|registry element) )"
            + "(?:ResourceKey\\[[^]]* / )?'?" + ID);
    private static final Set<String> OWN = Set.of("minecraft", "forge", "neoforge", "c", "fabric", "realms");

    private DatapackFail() {}

    /**
     * @param log       the game's log
     * @param installed the IDs of the mods in the game
     * @param off       switched-off jars: mod ID -> its file
     */
    public static Result of(Path gameDir, String log, Set<String> installed, java.util.Map<String, Off> off) {
        String text = lastTry(log);
        BrokenConfig.Found config = BrokenConfig.find(gameDir, text, System.currentTimeMillis());
        if (config != null) return new Result(Kind.CONFIG, config.mod(), null, false, config);

        Set<String> missing = new LinkedHashSet<>();
        Set<String> dimensions = new LinkedHashSet<>();
        Matcher m = WANTED.matcher(text);
        while (m.find()) {
            if (installed.contains(m.group(1)) || OWN.contains(m.group(1))) continue;
            missing.add(m.group(1));
            if (m.group().contains("dimension")) dimensions.add(m.group(1));
        }
        m = UNBOUND.matcher(text);
        while (m.find()) {
            for (String id : m.group(2).split(",")) {
                String ns = id.strip().replaceAll(":.*", "").replaceAll("^.* / ", "");
                if (ns.isEmpty() || installed.contains(ns) || OWN.contains(ns)) continue;
                missing.add(ns);
                if (m.group(1).contains("dimension")) dimensions.add(ns);
            }
        }
        for (String id : missing) if (off.containsKey(id)) return new Result(Kind.SWITCHED_OFF, id, off.get(id), dimensions.contains(id), null);
        if (!missing.isEmpty()) {
            String id = missing.iterator().next();
            return new Result(Kind.MISSING, id, null, dimensions.contains(id), null);
        }
        // one installed mod whose data failed; with several, the log doesn't say which one started it
        Set<String> failing = new LinkedHashSet<>();
        m = FAILING.matcher(text);
        while (m.find()) if (installed.contains(m.group(1)) && !OWN.contains(m.group(1))) failing.add(m.group(1));
        return failing.size() == 1 ? new Result(Kind.MOD, failing.iterator().next(), null, false, null) : null;
    }

    /** The log from the last time a world was opened or its data read: an older try may have had another reason. */
    static String lastTry(String log) {
        int end = Math.max(log.lastIndexOf("Failed to load datapacks"), log.lastIndexOf("Registry loading errors"));
        if (end < 0) end = log.length();
        int from = Math.max(0, end - 400_000);
        int before = Math.max(log.lastIndexOf("Failed to load datapacks", Math.max(0, end - 1)),
                log.lastIndexOf("Saving worlds", Math.max(0, end - 1)));
        // "Registry loading errors" and "Failed to load datapacks" belong to one try: keep a first line that is close by
        if (before > from && end - before > 20_000) from = before;
        return log.substring(from);
    }

    /** The switched-off jars in mods/, by mod ID. {@code forge}: read them as Forge 1.20.1 does. */
    public static java.util.Map<String, Off> switchedOff(Path mods, boolean forge) {
        java.util.Map<String, Off> out = new java.util.HashMap<>();
        try (java.util.stream.Stream<Path> s = Files.list(mods)) {
            for (Path p : s.filter(f -> checkengine.core.strip.StripMine.nameWhenOn(f.getFileName().toString()) != null).toList()) {
                try {
                    for (checkengine.core.model.ModInfo i : checkengine.core.scan.JarReader.read(p, forge).mods()) {
                        out.putIfAbsent(i.modId(), new Off(p, i.displayName() == null || i.displayName().isBlank() ? i.modId() : i.displayName()));
                    }
                } catch (RuntimeException ignored) {
                    // a jar that can't be read is not an answer
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            // none
        }
        return out;
    }

    /** Switches a jar back on: its own name again, never over another file. */
    public static void switchOn(Path jar) throws java.io.IOException {
        Files.move(jar, jar.resolveSibling(checkengine.core.strip.StripMine.nameWhenOn(jar.getFileName().toString())));
    }
}
