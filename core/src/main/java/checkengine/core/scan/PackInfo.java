package checkengine.core.scan;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Who the pack is, for Check Engine's screens: "Test Modpack won't start", and where players can get help.
 * The pack maker sets both in config/checkengine-pack.properties (shipped with the pack's config folder). Without a
 * name there, it's read from the launcher's instance (CurseForge's minecraftinstance.json, Prism's instance.cfg).
 *
 * @param name        the pack's name, or null if unknown
 * @param supportLink an http(s) link for help (Discord, GitHub issues, CurseForge page...), or null
 * @param recommendedMb the memory the pack maker recommends (recommended_ram=10G), or 0
 */
public record PackInfo(String name, String supportLink, long recommendedMb, boolean quiet, List<String> hide) {
    public static final String FILE = "checkengine-pack.properties";
    public static final String EXAMPLE_FILE = "checkengine-pack.example.properties";
    static final String EXAMPLE = """
            # Check Engine: for modpack makers. Copy this file to checkengine-pack.properties, change what you need and ship
            # it in your modpack's config folder. Check Engine only reads that file and never changes it. This example
            # is rewritten each version. Leave a line out for the default.
            #
            # pack_name: shown on Check Engine's screens ("My Modpack won't start"). Empty = the name in the modpack's manifest, if it has one.
            # support_link: where players get help (Discord invite, GitHub issues, CurseForge page). Empty = no help link.
            # recommended_ram: the memory your modpack needs, e.g. 10G. Players who give it far less get a warning.
            #   Empty = CurseForge's recommended RAM, or Check Engine's own measurement.
            # mode: normal = players see everything, warnings and update notes too (the default).
            #   modpack = players only see what stops the game, crashes and the world backup warnings; no update notes.
            #   All warnings stay in checkengine/boot-report.txt and Check Pack.bat, for you.
            # quiet: true = players only see Check Engine when something stops the game or it crashed. Beats mode.
            # hide_warnings: warnings players don't need, comma-separated: a kind (same-job-mods, duplicate-mod,
            #   downgraded-mod, settings, update-notes) or words from the title (Xaero's Minimap).
            # title_button: show or hide the Modpack Health button on the title screen (players can still change it).
            # title_button_pos: auto (beside Accessibility), bottom_left, bottom_right, top_left, top_right, or x,y.
            #   With FancyMenu you can also move it in FancyMenu's editor.
            # go_back_configs: what Go back offers first. Empty = Check Engine picks: mods only when the mod the crash
            #   names is one that changed, else mods and configs. true = always mods and configs, false = always mods
            #   only (your modpack's own config edits stay). Players can always pick the other one.
            # bad_version.1, bad_version.2, ...: a mod version you know breaks your modpack, written as: mod ID, version, why.
            #   A player who has that version gets a warning with your reason. A version ending in * also matches
            #   everything that starts with it. Example: bad_version.1=demomachines, 2.4.*, crashes when a world opens
            # step_aside: false = Check Engine keeps its crash lines and Copy for help when another crash helper mod is installed.
            #
            # Switches, all on unless set to false. Go back and recording what worked have no switch.
            # startup_check: windows before the game loads, startup warnings. Off = the loader's own error screen only.
            # crash_help: the crash screen after a crash.
            # join_help: help when a server kicks a player.
            # find_the_bad_mod: the search for the bad mod.
            # removed_mods: warnings before a world loses a removed mod, and the backup offer after a mod goes back a version.
            # maker_tools: /checkengine scan and the update notes screen.
            pack_name=
            support_link=
            recommended_ram=
            mode=normal
            quiet=false
            hide_warnings=
            title_button=show
            title_button_pos=auto
            go_back_configs=
            step_aside=true
            startup_check=true
            crash_help=true
            join_help=true
            find_the_bad_mod=true
            removed_mods=true
            maker_tools=true
            """;
    /** Longer names don't fit the window's headline. */
    private static final int MAX_HEADLINE_NAME = 26;

    public PackInfo(String name, String supportLink) {
        this(name, supportLink, 0);
    }

    public PackInfo(String name, String supportLink, long recommendedMb) {
        this(name, supportLink, recommendedMb, false, List.of());
    }

    /**
     * Quiet mode: whether players don't get to see this finding. Problems that stop the game always show; with
     * quiet=true no warning does; hide_warnings hides the ones whose kind ("same-job-mods") or title matches.
     */
    public boolean hides(Finding f) {
        if (f.severity() == Finding.Severity.ERROR) return false;
        if (quiet) return true;
        // both sides in today's words: a maker's file may quote a title from an older version
        // an entry is a kind ("same-job-mods"), a key ("duplicate-mod:create"), a mod ID, or words from a title;
        // titles are matched in English as 0.25.1 wrote them too, so a maker's old entry keeps working when a title
        // is reworded or translated
        String title = Wording.now(f.title()).toLowerCase(Locale.ROOT);
        String old = Wording.now(f.oldTitle()).toLowerCase(Locale.ROOT);
        List<String> about = f.subject() == null ? List.of() : List.of(f.subject().toLowerCase(Locale.ROOT).split("\\+"));
        return hide.stream().anyMatch(h -> {
            String words = Wording.now(h).toLowerCase(Locale.ROOT);
            return f.code().equalsIgnoreCase(h) || f.key().equalsIgnoreCase(h) || about.contains(h.toLowerCase(Locale.ROOT))
                    || title.contains(words) || old.contains(words);
        });
    }

    /** The findings players get to see (see {@link #hides}). */
    public List<Finding> visible(List<Finding> findings) {
        return findings.stream().filter(f -> !hides(f)).toList();
    }

    /**
     * Whether a whole screen is switched off: "settings" (the memory and Java windows, also off with quiet=true) or
     * "update-notes" (the "modpack was updated" screen).
     */
    public boolean hidesScreen(String screen) {
        return (quiet && screen.equals("settings")) || hide.stream().anyMatch(h -> h.equalsIgnoreCase(screen));
    }

    /**
     * The pack maker's default for Go back: go_back_configs=false makes "Mods only" the first choice (the pack's own
     * config edits stay), true or empty "Mods and configs".
     */
    public static boolean goBackConfigsByDefault(Path gameDir) {
        if (gameDir == null) return true;
        String v = settings(gameDir).getProperty("go_back_configs", "true").strip();
        return !"false".equalsIgnoreCase(v) && !"mods".equalsIgnoreCase(v);
    }

    /**
     * Which Go back choice comes first (copper) on Crash Help. The modpack maker's go_back_configs wins when it is set;
     * otherwise "Mods only" when the crash's answer blames a mod that was added or updated since the modpack last
     * worked (that mod is the likely cause, the configs probably aren't), else "Mods and configs".
     */
    public static boolean goBackConfigsFirst(Path gameDir, boolean blamedModChanged) {
        String v = gameDir == null ? "" : settings(gameDir).getProperty("go_back_configs", "").strip();
        return v.isEmpty() ? !blamedModChanged : goBackConfigsByDefault(gameDir);
    }

    /** The pack maker's default for Check Engine's title screen button: title_button=hide (or false) turns it off. */
    public static boolean titleButtonByDefault(Path gameDir) {
        if (gameDir == null) return true;
        String v = settings(gameDir).getProperty("title_button", "show").strip();
        return !"hide".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v);
    }

    /**
     * Where the pack maker wants Check Engine's title button: title_button_pos = auto (beside Accessibility, or the
     * bottom-left corner on a custom title screen), bottom_left, bottom_right, top_left, top_right, or x,y.
     */
    public static String titleButtonPos(Path gameDir) {
        if (gameDir == null) return "auto";
        String v = settings(gameDir).getProperty("title_button_pos", "auto").strip();
        return v.isEmpty() ? "auto" : v;
    }

    public static PackInfo load(Path gameDir) {
        if (gameDir == null) return new PackInfo(null, null, 0);
        Properties p = settings(gameDir);
        // The modpack's name comes only from the modpack's own file (its maker's pack_name, or a launcher's
        // manifest of the modpack it installed): ModpackId. Never the name typed into a launcher, never the folder's
        // name: a player may have named those after themselves, and this name goes into headlines and copies.
        String name = ModpackId.name(gameDir);
        String link = blankToNull(p.getProperty("support_link"));
        if (link != null && !isWebPage(link)) link = null;
        List<String> hide = new java.util.ArrayList<>(java.util.Arrays.stream(p.getProperty("hide_warnings", "").split(","))
                .map(String::strip).filter(h -> !h.isEmpty()).toList());
        // mode=modpack is a preset: a quiet= of its own still wins
        boolean modpack = Modules.isModpackMode(p);
        if (modpack) hide.add("update-notes");
        String q = p.getProperty("quiet");
        boolean quiet = q == null || q.isBlank() ? modpack : Modules.isOn(q);
        return new PackInfo(name, link, memoryMb(p.getProperty("recommended_ram")), quiet, List.copyOf(hide));
    }

    /** A plain web address: "https://discord.gg@other.example" looks like one place and opens another (0.31.4). */
    static boolean isWebPage(String link) {
        if (!link.matches("(?i)https?://[^\\s\\\\\\p{Cc}\\p{Cf}]+")) return false;
        try {
            java.net.URI u = java.net.URI.create(link);
            return u.getHost() != null && u.getRawUserInfo() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** "10G", "10 GB", "10240M", "10240" (MB) -> MB; 0 when empty or unreadable. A bare number under 100 means GB. */
    static long memoryMb(String text) {
        String t = blankToNull(text);
        if (t == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^([0-9]+(?:[.][0-9]+)?)\\s*(gb?|mb?)?$")
                .matcher(t);
        if (!m.find()) return 0;
        double n = Double.parseDouble(m.group(1));
        boolean gb = m.group(2) != null ? m.group(2).toLowerCase(Locale.ROOT).startsWith("g") : n < 100;
        return Math.round(gb ? n * 1024 : n);
    }

    /** The name in upper case for a headline ("TEST MODPACK"), or null when unknown or too long. */
    public String headlineName() {
        return name == null || name.length() > MAX_HEADLINE_NAME ? null : name;
    }

    /** config/checkengine-pack.properties, read only: Check Engine never writes or changes the modpack maker's file. */
    static Properties settings(Path gameDir) {
        Path file = gameDir.resolve("config").resolve(FILE);
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException ignored) {
                // unreadable: use the defaults
            }
        }
        return p;
    }

    /**
     * config/checkengine-pack.example.properties, kept up to date each version. Not the real file: mods that ship a
     * modpack's defaults copy a file only if it's missing, so writing the real one could block the modpack maker's.
     */
    public static void writeExample(Path gameDir) {
        Path config = gameDir.resolve("config");
        if (!Files.isDirectory(config)) return;
        Path file = config.resolve(EXAMPLE_FILE);
        try {
            if (Files.isRegularFile(file) && Files.readString(file, StandardCharsets.UTF_8).equals(EXAMPLE)) return;
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                out.write(EXAMPLE);
            }
        } catch (IOException | RuntimeException ignored) {
            // read-only folder: fine
        }
    }

    /** A string value of {@code key} directly inside the outermost JSON object, without a JSON library. */
    static String topLevelString(String json, String key) {
        int depth = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
            else if (c == '"') {
                int end = stringEnd(json, i);
                String text = json.substring(i + 1, end);
                i = end;
                if (depth != 1 || !text.equals(key)) continue;
                int j = i + 1;
                while (j < json.length() && (Character.isWhitespace(json.charAt(j)) || json.charAt(j) == ':')) j++;
                if (j >= json.length() || json.charAt(j) != '"') continue; // a key elsewhere, or not a string
                return blankToNull(unescape(json.substring(j + 1, stringEnd(json, j))));
            }
        }
        return null;
    }

    private static int stringEnd(String s, int open) {
        for (int i = open + 1; i < s.length(); i++) {
            if (s.charAt(i) == '\\') i++;
            else if (s.charAt(i) == '"') return i;
        }
        return s.length();
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                out.append(c);
                continue;
            }
            char n = s.charAt(++i);
            if (n == 'u' && i + 4 < s.length()) {
                out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                i += 4;
            } else {
                out.append(n == 'n' || n == 't' ? ' ' : n);
            }
        }
        return out.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
