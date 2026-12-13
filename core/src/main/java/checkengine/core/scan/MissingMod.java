package checkengine.core.scan;

import checkengine.core.model.Dependency;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.text.Lang;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Help with finding a mod that isn't installed. All that's known is its ID, and a page on a mod site goes by a name
 * that can be something else. So: who needs it and who made that mod, that it is an ID, the link the mod that needs it
 * gives, a CurseForge search by ID, and whether a jar added lately looks like it but has another ID. Everything comes
 * from the jars in the mods folder; nothing is looked up.
 *
 * @param id       the missing mod's ID
 * @param neededBy the mod that needs it, by name (the first one when there are several)
 * @param author   who made that mod, or null: unknown, or the mods that need it are by different people
 * @param link     the web address that mod gives for the missing one, or null
 * @param linkFrom the mod that gives the link, by name
 * @param wrongJar a jar added since the modpack last worked that looks like this mod, or null
 * @param wrongId  that jar's own ID
 */
public record MissingMod(String id, String neededBy, String author, String link, String linkFrom, String wrongJar,
                         String wrongId) {
    /** Longer than this isn't a name any more but a thank-you list. */
    private static final int AUTHOR_MAX = 40;
    private static final int LINK_MAX = 200;
    /** A file name has to share at least this many letters with the ID before it counts as a look-alike. */
    private static final int ALIKE = 5;

    /** A web page the player can open; nothing opens without a click. */
    public record Page(String label, String url) {}

    /** @param needs the IDs of the mods that need {@code id}, in order; {@code names} are their names */
    static MissingMod of(String id, List<String> needs, List<String> names, List<ModJar> jars) {
        String author = null, link = null, linkFrom = null;
        boolean sameAuthor = true;
        for (int i = 0; i < needs.size(); i++) {
            ModInfo mod = find(needs.get(i), jars);
            String by = mod == null ? null : author(mod.authors());
            if (i == 0) author = by;
            else if (author == null || !author.equalsIgnoreCase(by)) sameAuthor = false;
            if (mod == null || link != null) continue;
            for (Dependency d : mod.dependencies()) {
                if (!d.modId().equals(id) || web(d.link()) == null) continue;
                link = web(d.link());
                linkFrom = names.get(i);
                break;
            }
        }
        return new MissingMod(id, names.get(0), sameAuthor ? author : null, link, linkFrom, null, null);
    }

    /** With the jar added since the modpack last worked that looks like this mod but has another ID, if there is one. */
    MissingMod checking(List<Changes.Change> changes) {
        for (Changes.Change c : changes) {
            if (c.type() != Changes.Type.ADDED || c.file() == null || c.id() == null || c.id().equals(id)) continue;
            if (alike(id, c.file()) || alike(id, c.name()) || alike(id, c.id())) {
                return new MissingMod(id, neededBy, author, link, linkFrom, c.file(), c.id());
            }
        }
        return this;
    }

    /** "You added Demo-1.0.jar, but its ID is demo, and Demo Machines needs demolib.", or null. */
    public String wrongJarLine() {
        return wrongJar == null ? null : t("wrong_jar", wrongJar, wrongId, neededBy, id);
    }

    /** What helps to find it: that it is an ID, and who made the mod that needs it. */
    public List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(t("is_id", id));
        if (author != null) out.add(t("author", neededBy, author));
        return out;
    }

    /** The link the mod that needs it gives first, then the search. */
    public List<Page> pages() {
        List<Page> out = new ArrayList<>();
        if (link != null) out.add(new Page(t("link", linkFrom, link), link));
        out.add(new Page(t("search", id), search(id)));
        return out;
    }

    /** CurseForge's mod search for {@code words}. */
    public static String search(String words) {
        return JoinFix.SEARCH + URLEncoder.encode(words, StandardCharsets.UTF_8);
    }

    private static ModInfo find(String id, List<ModJar> jars) {
        for (ModJar jar : jars) for (ModInfo m : jar.mods()) if (m.modId().equals(id)) return m;
        for (ModJar jar : jars) for (ModInfo m : jar.nestedMods()) if (m.modId().equals(id)) return m;
        return null;
    }

    private static String author(String authors) {
        if (authors == null) return null;
        String a = authors.strip();
        return a.isEmpty() || a.length() > AUTHOR_MAX || a.contains("$") || a.contains("\n") ? null : a;
    }

    /** {@code link} when it is a plain web address, else null: it was written by the other mod's author. */
    static String web(String link) {
        if (link == null || link.isBlank() || link.length() > LINK_MAX) return null;
        try {
            URI u = URI.create(link.strip());
            boolean http = "https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme());
            return http && u.getHost() != null && u.getUserInfo() == null ? u.toString() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Whether a file, name or ID looks like the missing mod: one starts with the other, letters only. */
    static boolean alike(String id, String other) {
        if (other == null) return false;
        String a = letters(id), b = letters(other.replaceFirst("(?i)\\.jar$", "").replaceFirst("[-_+ ](?:v|mc)?\\d.*$", "")
                .replaceAll("(?i)[-_+ ](?:neoforge|forge|fabric)\\b.*$", ""));
        return Math.min(a.length(), b.length()) >= ALIKE && (a.startsWith(b) || b.startsWith(a));
    }

    private static String letters(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String t(String key, Object... args) {
        return Lang.get("missing." + key, args);
    }
}
