package checkengine.core.scan;

import java.util.List;

/**
 * One problem found in a pack, written for pack makers, not programmers.
 *
 * @param severity how bad it is
 * @param code     stable id for the kind of problem (handy for tests and for linking docs later)
 * @param title    one line, e.g. "Duplicate mod: Create"
 * @param detail   what's wrong, in plain English
 * @param fix      what to do about it
 * @param files    jar file names involved
 * @param kind     which answer of this code it is when the code has several ("not-ready"); null when the code says it
 * @param subject  what it is about, never a sentence: a mod ID, two IDs joined with "+", or a file name; may be null
 * @param oldTitle the English title as 0.25.1 wrote it, when today's title is worded differently; null = same as title
 * @param shortfallMb for the "too little memory" warning: how many MB are missing; null for everything else
 * @param mods     the IDs of the mods the title, detail and fix were built with (see {@link #naming}); never saved
 */
public record Finding(Severity severity, String code, String title, String detail, String fix, List<String> files,
        String kind, String subject, String oldTitle, Long shortfallMb, List<String> mods) {

    public Finding(Severity severity, String code, String title, String detail, String fix, List<String> files) {
        this(severity, code, title, detail, fix, files, null, null, null, null, List.of());
    }

    public Finding {
        mods = mods == null ? List.of() : List.copyOf(mods);
    }

    /**
     * This finding, remembering the mods its sentences were built with (their IDs, as the code that wrote the
     * sentence had them in hand). Shown to a player, every one of them is written by name: never by searching the text.
     */
    public Finding naming(String... ids) {
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(mods);
        for (String id : ids) if (id != null && !id.isBlank()) all.add(id);
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle, shortfallMb, List.copyOf(all));
    }

    /** This finding, about {@code subject} (a mod ID or file name). */
    public Finding about(String subject) {
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle, shortfallMb, mods);
    }

    /** This finding, marked as one answer of its code. */
    public Finding kind(String kind) {
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle, shortfallMb, mods);
    }

    /** This finding, remembering the English title an older version saved for it. */
    public Finding was(String oldTitle) {
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle, shortfallMb, mods);
    }

    /** Same answer, new words: keeps what it is and what it is about. */
    public Finding reworded(String title, String detail, String fix) {
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle(), shortfallMb, mods);
    }

    /** This finding, saying how many MB of memory are missing. */
    public Finding shortBy(long mb) {
        return new Finding(severity, code, title, detail, fix, files, kind, subject, oldTitle, mb, mods);
    }

    public boolean is(String kind) {
        return kind.equals(this.kind);
    }

    /** The English title older versions saved on disk for this finding. */
    public String oldTitle() {
        return oldTitle == null ? title : oldTitle;
    }

    /**
     * What saved choices match on ("Don't show again", a modpack's hide_warnings, the Fixed toast, the warnings log):
     * the code, the kind when there is one, and the subject. Never a sentence, so rewording or translating a title
     * changes nothing on disk. Example: {@code duplicate-mod:create}.
     */
    public String key() {
        String k = kind == null || kind.isBlank() ? code : code + "/" + kind;
        String about = subject != null && !subject.isBlank() ? subject
                : files == null || files.isEmpty() ? null : String.join("+", files); // no subject given: its files
        return about == null ? k : k + ":" + about.strip().toLowerCase(java.util.Locale.ROOT);
    }

    public enum Severity {
        /** The game will crash or the mod won't load. */
        ERROR,
        /** Probably a problem; worth a look. */
        WARNING,
        /** Good to know, nothing broken. */
        INFO
    }

    public static final String DUPLICATE_MOD = "duplicate-mod";
    public static final String MISSING_DEPENDENCY = "missing-dependency";
    public static final String WRONG_VERSION = "wrong-version";
    public static final String INCOMPATIBLE_MOD = "incompatible-mod";
    public static final String DISCOURAGED_MOD = "discouraged-mod";
    public static final String CLIENT_ONLY_ON_SERVER = "client-only-on-server";
    public static final String WRONG_LOADER = "wrong-loader";
    public static final String BROKEN_JAR = "broken-jar";
    public static final String NOT_A_MOD = "not-a-mod";
    public static final String UNREADABLE_METADATA = "unreadable-metadata";
    public static final String STRAY_FILE = "stray-file";
    public static final String NO_MODS = "no-mods";
    public static final String ITEMS_FROM_MISSING_MOD = "items-from-missing-mod";
    public static final String BROKEN_QUEST_ITEM = "broken-quest-item";
    /** Two crafting recipes with the same grid that make different things: only one can be crafted. */
    public static final String RECIPE_CLASH = "recipe-clash";
    /** A recipe slot asks for a tag with no items, so the recipe can never be crafted. */
    public static final String DEAD_RECIPE = "dead-recipe";
    /** Something needs an item that no recipe, loot table or quest reward gives. */
    public static final String UNOBTAINABLE_ITEM = "unobtainable-item";
    /** A crash that depends on timing (two mods racing during parallel loading): the next launch usually works. */
    public static final String TIMING_CRASH = "timing-crash";
}
