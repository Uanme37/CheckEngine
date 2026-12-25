package checkengine.core.scan;

import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mod names instead of mod IDs in what a player reads ("Just Enough Items", not "jei"). Only when text is shown:
 * findings keep their IDs, so "Got it", a modpack's hide list and the Fixed toast still match what they saved.
 * Only the mods an answer names are swapped (the IDs in its headline, plus its suspects), whole words only, and never
 * when the name is the same word as the ID ("create" stays "create", it could be the verb).
 */
public final class ModNames {
    /** Libraries most often reported missing: they aren't installed, so the scan can't name them. */
    static final Map<String, String> LIBRARIES = Map.ofEntries(
            Map.entry("architectury", "Architectury API"), Map.entry("balm", "Balm"),
            Map.entry("cloth_config", "Cloth Config API"), Map.entry("geckolib", "GeckoLib"),
            Map.entry("curios", "Curios API"), Map.entry("kotlinforforge", "Kotlin for Forge"),
            Map.entry("kotori_scala", "Scalable Cat's Force"), Map.entry("gml", "GroovyModLoader"), Map.entry("kritter", "Kritter"),
            Map.entry("puzzleslib", "Puzzles Lib"), Map.entry("fabric_api", "Forgified Fabric API"),
            Map.entry("bookshelf", "Bookshelf"), Map.entry("citadel", "Citadel"),
            Map.entry("moonlight", "Moonlight Lib"), Map.entry("terrablender", "TerraBlender"),
            Map.entry("patchouli", "Patchouli"), Map.entry("jei", "Just Enough Items"),
            Map.entry("ftblibrary", "FTB Library"), Map.entry("ftbteams", "FTB Teams"),
            Map.entry("resourcefullib", "Resourceful Lib"), Map.entry("framework", "Framework"),
            Map.entry("collective", "Collective"), Map.entry("playeranimator", "playerAnimator"),
            Map.entry("cristellib", "Cristel Lib"), Map.entry("yungsapi", "YUNG's API"),
            Map.entry("lithostitched", "Lithostitched"), Map.entry("supermartijn642corelib", "SuperMartijn642's Core Lib"),
            Map.entry("supermartijn642configlib", "SuperMartijn642's Config Lib"), Map.entry("corgilib", "CorgiLib"),
            Map.entry("zeta", "Zeta"), Map.entry("autoreglib", "AutoRegLib"), Map.entry("placebo", "Placebo"),
            Map.entry("sophisticatedcore", "Sophisticated Core"), Map.entry("glitchcore", "GlitchCore"),
            Map.entry("prickle", "Prickle"), Map.entry("azurelib", "AzureLib"),
            Map.entry("creativecore", "CreativeCore"), Map.entry("owo", "owo-lib"),
            Map.entry("connector", "Sinytra Connector"), Map.entry("iceberg", "Iceberg"),
            Map.entry("configured", "Configured"), Map.entry("caelus", "Caelus API"),
            Map.entry("smartbrainlib", "SmartBrainLib"), Map.entry("cupboard", "Cupboard"),
            Map.entry("ohthetreesyoullgrow", "Oh The Trees You'll Grow"), Map.entry("athena", "Athena"),
            Map.entry("fzzy_config", "Fzzy Config"));

    public static final ModNames NONE = new ModNames(Map.of());

    /** An ID as it appears in text: lowercase letters, digits, _ . - */
    private static final Pattern ID_TOKEN = Pattern.compile("(?<![A-Za-z0-9_.:/@-])[a-z][a-z0-9_.-]*[a-z0-9]"
            + "(?![A-Za-z0-9_:/@])");
    private static final String MISSING = "Missing mod: ";
    private static final Pattern MISSING_TITLE = Pattern.compile("^" + Pattern.quote(MISSING)
            + "([a-z0-9_.-]+)( \\((.*)\\))?$");
    private static final Pattern MISSING_EARLY = Pattern.compile("^([a-z0-9_.-]+) is missing$");

    private final Map<String, String> installed;
    /**
     * Names read from jars that aren't in the modpack now (the mods of the last launch that worked): a removed mod is
     * called what its own jar called it, so a page never has two names for one mod. The built-in list is only for
     * mods no jar was ever seen of.
     */
    private final Map<String, String> remembered;

    /** Whether names are marked to be drawn in blue: only for text that goes to a screen or the window (0.31). */
    private final boolean marking;

    private ModNames(Map<String, String> installed) {
        this(installed, Map.of(), false);
    }

    private ModNames(Map<String, String> installed, Map<String, String> remembered, boolean marking) {
        this.installed = installed;
        this.remembered = remembered;
        this.marking = marking;
    }

    /**
     * These names, marked to be drawn in blue ({@link checkengine.core.ui.Marks}). Only for text built for a screen or
     * the window: Copy for help, the help zip, logs and the command line use the unmarked names.
     */
    public ModNames onScreen() {
        return new ModNames(installed, remembered, true);
    }

    /** A name as this text shows it: marked when it goes to a screen. */
    private String put(String name) {
        return marking ? checkengine.core.ui.Marks.name(name) : name;
    }

    /** These names, plus the jar's own name for every mod that changed since the modpack last worked. */
    public ModNames remembering(Changes changes) {
        if (changes == null) return this;
        Map<String, String> out = new LinkedHashMap<>(remembered);
        for (Changes.Change c : changes.changes()) {
            if (c.type() == Changes.Type.CONFIG || c.id() == null || c.name() == null || c.name().isBlank()) continue;
            if (!c.name().equals(c.id())) out.putIfAbsent(c.id(), c.name().strip());
        }
        return new ModNames(installed, out, marking);
    }

    /** These names, plus names for mods that aren't installed (id -> name, e.g. from a crash report's mod list). */
    public ModNames rememberingNames(Map<String, String> names) {
        if (names == null || names.isEmpty()) return this;
        Map<String, String> out = new LinkedHashMap<>(remembered);
        names.forEach((id, n) -> {
            if (id != null && n != null && !n.isBlank() && !n.equals(id)) out.putIfAbsent(id, n.strip());
        });
        return new ModNames(installed, out, marking);
    }

    /** A missing mod's name: its own jar's when one was seen before, else the built-in list's; null when unknown. */
    private String missingName(String id) {
        String n = remembered.get(id);
        return n != null ? n : LIBRARIES.get(id);
    }

    /** The names of the mods in a scan (null scan: only the built-in libraries list). */
    public static ModNames of(Report report) {
        if (report == null) return NONE;
        Map<String, String> out = new LinkedHashMap<>();
        for (ModJar jar : report.jars()) {
            for (ModInfo m : jar.mods()) put(out, m);
            for (ModInfo m : jar.nestedMods()) if (!out.containsKey(m.modId())) put(out, m);
        }
        return new ModNames(out);
    }

    /** For tests and callers with their own list: ID -> name. */
    public static ModNames of(Map<String, String> installed) {
        return new ModNames(Map.copyOf(installed));
    }

    private static void put(Map<String, String> out, ModInfo m) {
        String n = m.displayName();
        if (n == null || n.isBlank() || n.contains("$") || n.length() > 48) return;
        out.put(m.modId(), n.strip());
    }

    /** The name for a swap, or null: unknown, or the same word as the ID. */
    String name(String id) {
        String n = installed.get(id);
        // A jar whose own name is the same word as its ID ("Architectury" for architectury) gives nothing to swap in:
        // then the remembered or built-in name ("Architectury API") is used, so an installed library is not shown by
        // its ID where a missing one would be shown by its name.
        if (n == null || n.equalsIgnoreCase(id)) {
            String other = missingName(id);
            if (other != null) n = other;
        }
        return n == null || n.equalsIgnoreCase(id) ? null : n;
    }

    /** The name a player reads for {@code id}, or the ID itself when there is none to swap in. */
    public String shown(String id) {
        String n = id == null ? null : name(id);
        return n == null ? id : put(n);
    }

    private boolean known(String id) {
        return installed.containsKey(id) || remembered.containsKey(id) || LIBRARIES.containsKey(id);
    }

    /** The mods {@code f} names: known IDs in its headline, plus {@code also} (a crash's suspects). */
    public Set<String> named(Finding f, Collection<String> also) {
        Set<String> out = new LinkedHashSet<>();
        if (f == null) return out;
        Matcher m = ID_TOKEN.matcher(f.title());
        while (m.find()) if (known(m.group())) out.add(m.group());
        // every mod the sentences were built with, as their writer passed them in
        for (String id : f.mods()) if (known(id)) out.add(id);
        if (also != null) for (String id : also) if (id != null && known(id)) out.add(id);
        return out;
    }

    /** {@code f} as a player reads it: names instead of the IDs it names. */
    public Finding show(Finding f, Collection<String> also) {
        return swap(f, also, false);
    }

    /** A saved headline (the warnings log) as a player reads it: the IDs in it as names. */
    public String title(String title) {
        if (title == null) return null;
        Finding f = new Finding(Finding.Severity.WARNING, "", title, null, null, java.util.List.of());
        return show(f, java.util.List.of()).title();
    }

    /** A line that goes with a saved headline (its fix): the mods that headline names, as names. */
    public String with(String title, String text) {
        return with(title, text, java.util.List.of());
    }

    /** The same, also naming the mods the line was built with. */
    public String with(String title, String text, Collection<String> builtWith) {
        if (title == null || text == null) return text;
        Finding f = new Finding(Finding.Severity.WARNING, "", title, null, null, java.util.List.of());
        return text(text, named(f, builtWith), false);
    }

    /** {@code f} for Copy for help: "Name (id)", so a helper can search either one. */
    public Finding help(Finding f, Collection<String> also) {
        return swap(f, also, true);
    }

    private Finding swap(Finding f, Collection<String> also, boolean withIds) {
        if (f == null) return null;
        Set<String> ids = named(f, also);
        String title = f.title();
        // A missing library: "Missing mod: Balm (balm)", even when the name is the same word: it's the one to search for
        Matcher m = MISSING_TITLE.matcher(title), early = MISSING_EARLY.matcher(title);
        String lib = m.find() && !installed.containsKey(m.group(1)) ? missingName(m.group(1)) : null;
        String earlyLib = lib == null && early.find() && !installed.containsKey(early.group(1))
                ? missingName(early.group(1)) : null;
        if (lib != null) {
            title = MISSING + (withIds ? lib : put(lib)) + " (" + m.group(1) + (m.group(3) != null ? ", " + m.group(3) : "") + ")";
        } else if (earlyLib != null) {
            // the launch window's "balm is missing"
            title = (withIds ? earlyLib : put(earlyLib)) + " (" + early.group(1) + ") is missing";
        } else {
            title = text(title, ids, withIds);
        }
        if (title.equals(f.title()) && ids.stream().allMatch(id -> name(id) == null)) return f;
        return f.reworded(title, text(f.detail(), ids, withIds), text(f.fix(), ids, withIds));
    }

    /** {@code text} with each of {@code ids} as its name (or "Name (id)"), whole words only. */
    public String text(String text, Collection<String> ids, boolean withIds) {
        if (text == null || ids == null || ids.isEmpty()) return text;
        StringBuilder out = new StringBuilder();
        Matcher m = ID_TOKEN.matcher(text);
        int last = 0;
        while (m.find()) {
            String id = m.group(), name = ids.contains(id) ? name(id) : null;
            if (name == null) continue;
            // already written as "Name (id)": leave the ID in its brackets
            boolean bracketed = m.start() > 0 && text.charAt(m.start() - 1) == '('
                    && m.end() < text.length() && (text.charAt(m.end()) == ')' || text.charAt(m.end()) == ',');
            if (bracketed) continue;
            // "demolib is the mod's ID": the sentence is about the ID itself
            if (text.startsWith(" is the mod's ID", m.end())) continue;
            out.append(text, last, m.start()).append(withIds ? name + " (" + id + ")" : put(name));
            last = m.end();
        }
        return last == 0 ? text : out.append(text.substring(last)).toString();
    }
}
