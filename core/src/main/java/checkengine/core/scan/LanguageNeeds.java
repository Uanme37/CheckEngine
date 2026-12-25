package checkengine.core.scan;

import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.LoadBlockers.Blocker;
import checkengine.core.scan.LoadBlockers.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Mods written in a language another mod teaches the game (Kotlin, Scala, Groovy...), for the check before loading. The
 * loaders stop without it, but keep it apart from the mods a mod lists as needed, so their rules don't show it (0.31.4).
 */
public final class LanguageNeeds {
    /** One mod and the language in its modLoader line. */
    public record Need(String modId, String modName, String language) {}

    private LanguageNeeds() {}

    /** The needs no mod with that ID answers. Languages nobody checked are left to the loader's own message. */
    public static List<Need> open(List<Need> needs, Set<String> modIds) {
        return needs.stream().filter(n -> JarReader.isLanguage(n.language()) && !n.language().equals(n.modId())
                && !modIds.contains(n.language())).toList();
    }

    /** What is missing for sure. */
    public static List<Blocker> missing(List<Need> open) {
        // any version: the loader's own message covers a wrong one
        return open.stream().map(n -> new Blocker(Kind.MISSING, n.modId(), n.modName(), n.language(), null, "*", null, null))
                .toList();
    }

    /**
     * As above, after a look inside the jars: Scalable Cat's Force has no mod ID, only its jar says what it is.
     *
     * @param jars every jar of the mods folder, asked for only when a need is open; null when they couldn't be read in
     *             time, and then nothing is said: not sure is no reason to say a modpack won't start
     * @param own  the kind of jar this loader reads
     */
    public static List<Blocker> missing(List<Need> needs, Set<String> modIds, Supplier<List<ModJar>> jars, ModJar.Kind own) {
        List<Need> open = open(needs, modIds);
        if (open.isEmpty()) return List.of();
        List<ModJar> read = jars.get();
        if (read == null) return List.of();
        List<ModInfo> there = new ArrayList<>();
        for (ModJar jar : read) {
            if (jar.kind() == own) there.addAll(jar.mods());
            if (jar.kind() != ModJar.Kind.FABRIC) there.addAll(jar.nestedMods());
        }
        return missing(open.stream().filter(n -> there.stream().noneMatch(m -> m.modId().equals(n.language()))).toList());
    }
}
