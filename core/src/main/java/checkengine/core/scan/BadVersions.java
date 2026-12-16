package checkengine.core.scan;

import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * Known bad mod versions (0.30): the modpack's maker lists them in config/checkengine-pack.properties, one per line as
 * {@code bad_version.1=mod ID, version, why}. A player who has that version of that mod gets a warning with the
 * maker's own reason. Check Engine ships no list of its own: a list in the jar goes stale and blames good mods.
 * It is a warning, never a stop: the game loads all the same.
 */
public final class BadVersions {
    public static final String CODE = "bad-version";
    /** The maker's reason is shown to players: one line, not a page. */
    private static final int MAX_WHY = 160;

    /**
     * @param modId   the mod's ID, lower case
     * @param version the version, or its start followed by * ("2.4.*")
     * @param why     the maker's reason, or null
     */
    public record Entry(String modId, String version, String why) {
        boolean matches(String installed) {
            if (installed == null) return false;
            String have = installed.strip().toLowerCase(Locale.ROOT), bad = version.toLowerCase(Locale.ROOT);
            return bad.endsWith("*") ? have.startsWith(bad.substring(0, bad.length() - 1)) : have.equals(bad);
        }
    }

    private BadVersions() {}

    /** The maker's lines, in the order of their keys. A line without a mod ID and a version is skipped. */
    static List<Entry> read(Properties p) {
        List<Entry> out = new ArrayList<>();
        for (String key : new TreeSet<>(p.stringPropertyNames())) {
            if (!key.toLowerCase(Locale.ROOT).startsWith("bad_version")) continue;
            String[] parts = p.getProperty(key, "").split(",", 3);
            if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) continue;
            String why = parts.length < 3 ? null : parts[2].replaceAll("\\p{Cntrl}", " ").strip().replaceAll("[.\\s]+$", "");
            if (why != null && why.length() > MAX_WHY) why = why.substring(0, MAX_WHY).strip() + "...";
            out.add(new Entry(parts[0].strip().toLowerCase(Locale.ROOT), parts[1].strip(), why == null || why.isEmpty() ? null : why));
        }
        return out;
    }

    /** One warning for each installed mod (also one shipped inside another jar) whose version the maker listed. */
    public static List<Finding> check(Path gameDir, List<ModJar> jars) {
        if (gameDir == null) return List.of();
        List<Entry> list = read(PackInfo.settings(gameDir));
        if (list.isEmpty()) return List.of();
        List<Finding> out = new ArrayList<>();
        Set<String> said = new LinkedHashSet<>();
        for (ModJar jar : jars) {
            List<ModInfo> mods = new ArrayList<>(jar.mods());
            mods.addAll(jar.nestedMods());
            for (ModInfo mod : mods) {
                for (Entry e : list) {
                    if (!e.modId().equals(mod.modId()) || !e.matches(mod.version()) || !said.add(mod.modId())) continue;
                    String name = mod.name() + " " + mod.version();
                    out.add(new Finding(Finding.Severity.WARNING, CODE, "Known bad version: " + name,
                            "The modpack's maker lists " + name + " as a version that breaks this modpack.",
                            // the warnings screen shows the title and this line: the maker's reason has to be in it
                            (e.why() == null ? "" : "The modpack's maker says: " + e.why() + ". ")
                                    + "Use another version of " + mod.name() + ", or ask the modpack's maker which one.",
                            List.of(jar.file().getFileName().toString())).about(mod.modId()).naming(mod.modId()));
                }
            }
        }
        return out;
    }
}
