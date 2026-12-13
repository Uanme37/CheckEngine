package checkengine.core.scan;

import checkengine.core.scan.Finding.Severity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Checks a pack export (CurseForge .zip, Modrinth .mrpack) before it's uploaded: the pack maker's own files that
 * shouldn't ship to every player (server list, game settings, worlds, screenshots, logs, map data...), mod jars bundled
 * inside, and the pack maker's Windows user name in configs. Every pack maker ships one of these by accident once.
 */
public final class ExportCheck {
    public static final String CODE = "export";
    private static final Pattern USER_PATH = Pattern.compile("[A-Za-z]:(?:\\\\\\\\|\\\\|/)+Users(?:\\\\\\\\|\\\\|/)+([^\\\\/\"'\\s]+)");
    private static final long MAX_TEXT = 1024 * 1024;
    /**
     * Anyone who has one of these can act as its owner: a Discord webhook address, a Discord bot's token, a login
     * token of the game. The finding names the files only, never the token.
     */
    private static final Pattern SECRET = Pattern.compile("discord(?:app)?\\.com/api/webhooks/\\d{5,}/[\\w-]{20,}"
            + "|(?<![\\w.-])[MNO][\\w-]{23,27}\\.[\\w-]{6}\\.[\\w-]{27,}|(?<![\\w.-])eyJ[\\w-]{20,}\\.eyJ[\\w-]{20,}\\.[\\w-]{20,}");

    /** @param kind what the files are, for the finding title; @param why what happens if they ship */
    private record Personal(String pattern, String kind, String why) {}

    /** Paths inside the overrides folder that are the pack maker's, not the pack's. */
    private static final List<Personal> PERSONAL = List.of(
            new Personal("servers.dat", "your server list", "Every player gets your list of servers (and their addresses)."),
            new Personal("options.txt", "your game settings",
                    "Every player gets your keybinds, video settings, volume and language. To ship default settings on "
                            + "purpose, use a mod made for it (like Default Options or Yosbr) instead."),
            new Personal("optionsof.txt", "your OptiFine settings", "Every player gets your OptiFine settings."),
            new Personal("optionsshaders.txt", "your shader settings", "Every player gets your shader settings."),
            new Personal("usercache.json", "names of players you've seen", "It lists players your game has met."),
            new Personal("usernamecache.json", "names of players you've seen", "It lists players your game has met."),
            new Personal("command_history.txt", "your command history", "Every command you typed in game."),
            new Personal("saves/", "your worlds", "Your single-player worlds would download with the modpack."),
            new Personal("screenshots/", "your screenshots", "Your screenshots would download with the modpack."),
            new Personal("logs/", "your game logs", "Logs have your user name and PC paths in them."),
            new Personal("crash-reports/", "your crash reports", "Crash reports have your user name and PC details."),
            new Personal("journeymap/data/", "your JourneyMap map", "Your explored map and waypoints."),
            new Personal("xaeroworldmap/", "your Xaero's world map", "Your explored map."),
            new Personal("xaerowaypoints/", "your Xaero's waypoints", "Your waypoints."),
            new Personal("config/spark/activity.json", "your spark activity log",
                    "spark's log of your own profiler runs, with your player name and the servers you ran it on."),
            new Personal("config/jei/world/", "your JEI world data",
                    "JEI's bookmarks and settings per world, with your world and server names."),
            new Personal("xaerominimap/", "your Xaero's minimap data", "Your minimap data."),
            new Personal("backups/", "your backups", "Old world or config backups."),
            new Personal("checkengine/", "Check Engine's files about your game", "They're about your game, not the modpack, "
                    + "and checkengine/lastgood holds a copy of every mod jar from your last launch that worked (in a "
                    + "zip that's the whole mods folder again). Leave the checkengine folder out. Ship "
                    + "config/checkengine-pack.properties instead (it's in config/)."),
            new Personal(".mixin.out/", "debug output", "Debug files from your game."),
            new Personal("debug/", "debug output", "Debug files from your game."),
            new Personal("hs_err_pid", "Java crash files", "Crash files with your PC's details."));

    private ExportCheck() {}

    public static List<Finding> check(Path archive) throws IOException {
        List<Finding> out = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            boolean curseForge = zip.getEntry("manifest.json") != null;
            boolean modrinth = zip.getEntry("modrinth.index.json") != null;
            if (!curseForge && !modrinth) {
                out.add(new Finding(Severity.WARNING, CODE, "Not a CurseForge or Modrinth export",
                        "There's no manifest.json (CurseForge) or modrinth.index.json (Modrinth) in this zip.",
                        "In CurseForge: three dots next to Play > Export Profile. In Modrinth: the modpack's \"...\" > "
                                + "Export modpack.", List.of()));
                return out;
            }
            List<String> overrides = new ArrayList<>();
            long size = 0;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName().replace('\\', '/');
                String rest = stripOverrides(name);
                if (rest == null || e.isDirectory()) continue;
                overrides.add(rest);
                size += Math.max(0, e.getSize());
            }

            // The pack maker's own files.
            for (Personal p : PERSONAL) {
                List<String> hits = overrides.stream().filter(f -> matches(f, p.pattern())).toList();
                if (hits.isEmpty()) continue;
                out.add(new Finding(Severity.WARNING, CODE, "The export has " + p.kind(),
                        p.why() + " Found: " + sample(hits),
                        "Export again and untick it in the export window.", List.copyOf(hits)));
            }

            // Mod jars bundled instead of linked.
            List<String> jars = overrides.stream().filter(f -> f.toLowerCase(Locale.ROOT).startsWith("mods/")
                    && f.toLowerCase(Locale.ROOT).endsWith(".jar")).toList();
            if (!jars.isEmpty()) {
                out.add(new Finding(Severity.WARNING, CODE, jars.size() + " mod jar" + (jars.size() == 1 ? " is" : "s are")
                        + " packed inside the export",
                        "Exports normally only list mods, and players' launchers download them. "
                                + (curseForge ? "CurseForge may reject the upload unless these mods can't be found on "
                                + "CurseForge and their licenses allow it. " : "Check each mod's license allows it. ")
                                + "Found: " + sample(jars),
                        "Install those mods from the launcher's own mod list, then export again.", List.copyOf(jars)));
            }

            // The pack maker's Windows user name in configs (paths like C:\Users\Name\...).
            Set<String> names = new LinkedHashSet<>();
            List<String> withName = new ArrayList<>();
            List<String> withSecret = new ArrayList<>();
            for (String f : overrides) {
                if (!f.matches("(?i).*\\.(toml|json|json5|cfg|txt|properties|snbt|yml|yaml|ini|js|conf)$")) continue;
                ZipEntry e = zip.getEntry(entryName(zip, f));
                if (e == null || e.getSize() > MAX_TEXT) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    if (SECRET.matcher(text).find()) withSecret.add(f);
                    Matcher m = USER_PATH.matcher(text);
                    boolean found = false;
                    while (m.find()) {
                        String user = m.group(1);
                        if (user.equalsIgnoreCase("Public") || user.equalsIgnoreCase("Default")) continue;
                        names.add(user);
                        found = true;
                    }
                    if (found) withName.add(f);
                }
            }
            if (!withName.isEmpty()) {
                out.add(new Finding(Severity.WARNING, CODE, "Your Windows user name is in " + withName.size() + " config file"
                        + (withName.size() == 1 ? "" : "s"),
                        "Paths like C:\\Users\\" + names.iterator().next() + "\\... point at your PC: they show your user "
                                + "name and won't work on players' PCs. Found in: " + sample(withName),
                        "Open those files and remove the paths, or reset those settings to their defaults.",
                        List.copyOf(withName)));
            }

            if (!withSecret.isEmpty()) {
                out.add(new Finding(Severity.WARNING, CODE, "A login token or webhook is in " + withSecret.size() + " config file"
                        + (withSecret.size() == 1 ? "" : "s"),
                        "Everyone who downloads the modpack can use it as if they were you. Found in: " + sample(withSecret),
                        "Empty that setting before you export. If the file was shared before, make a new token or webhook too.",
                        List.copyOf(withSecret)));
            }

            // Two files that only differ in capitals: one file on Windows and Mac, two on Linux.
            for (List<String> same : caseClashes(overrides)) {
                out.add(new Finding(Severity.WARNING, CODE, "Two files with the same name: " + same.get(0),
                        "Only the capitals differ: " + String.join(", ", same) + ". Windows and Mac keep just one of them, "
                                + "Linux keeps both, so players don't all get the same modpack.",
                        "Delete or rename one of them, then export again.", List.copyOf(same)));
            }

            if (size > 200L * 1024 * 1024) {
                out.add(new Finding(Severity.INFO, CODE, "The export is big (" + size / (1024 * 1024) + " MB of files)",
                        "Everything besides the mods is downloaded by every player.",
                        "Check for leftovers: worlds, resource packs you don't need, backups.", List.of()));
            }
        }
        return out;
    }

    /** Files whose paths are the same except for capitals, a folder's name included. */
    static List<List<String>> caseClashes(List<String> files) {
        java.util.Map<String, List<String>> byName = new java.util.TreeMap<>();
        for (String f : new LinkedHashSet<>(files)) byName.computeIfAbsent(f.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(f);
        return byName.values().stream().filter(l -> l.size() > 1).toList();
    }

    /** "overrides/config/x.toml" -> "config/x.toml"; null when it isn't in an overrides folder. */
    private static String stripOverrides(String name) {
        for (String prefix : List.of("overrides/", "client-overrides/", "server-overrides/")) {
            if (name.startsWith(prefix)) return name.substring(prefix.length());
        }
        return null;
    }

    private static String entryName(ZipFile zip, String rest) {
        for (String prefix : List.of("overrides/", "client-overrides/", "server-overrides/")) {
            if (zip.getEntry(prefix + rest) != null) return prefix + rest;
        }
        return rest;
    }

    private static boolean matches(String file, String pattern) {
        String f = file.toLowerCase(Locale.ROOT);
        if (pattern.endsWith("/")) return f.startsWith(pattern);
        if (pattern.equals("hs_err_pid")) return f.startsWith("hs_err_pid");
        return f.equals(pattern);
    }

    private static String sample(List<String> files) {
        List<String> top = files.stream().limit(3).toList();
        return String.join(", ", top) + (files.size() > 3 ? " and " + (files.size() - 3) + " more" : "") + ".";
    }

    /** Plain text for Check Pack.bat. */
    public static String toText(Path archive, List<Finding> findings) {
        StringBuilder sb = new StringBuilder("Export check: " + archive.getFileName() + "\n\n");
        if (findings.isEmpty()) {
            return sb.append("Looks clean: none of your own files (server list, settings, worlds, logs...) are in it.\n")
                    .toString();
        }
        for (Finding f : findings) {
            sb.append("- ").append(f.title()).append('\n').append("  ").append(f.detail()).append('\n');
            if (f.fix() != null) sb.append("  Fix: ").append(f.fix()).append('\n');
            sb.append('\n');
        }
        return sb.toString();
    }
}
