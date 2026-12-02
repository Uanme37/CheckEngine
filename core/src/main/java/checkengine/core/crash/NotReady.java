package checkengine.core.crash;

import checkengine.core.model.Dependency;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.Finding;
import checkengine.core.scan.Report;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * "X is installed, but wasn't ready when a mod asked for it": the crash names one caller at most, so the scan of the
 * modpack adds every installed mod that needs X. Any of them can be the one that asked too early.
 */
public final class NotReady {
    private NotReady() {
    }

    /** The library a not-ready answer is about, or null when {@code main} is another answer. */
    public static String library(Finding main) {
        return main != null && main.is(CrashRules.NOT_READY) ? main.subject() : null;
    }

    /** Installed mods that list {@code library} as required, by name (the ID when a mod has no name), sorted. */
    public static List<String> needing(Report report, String library) {
        if (report == null || library == null) return List.of();
        Map<String, String> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (ModJar jar : report.jars()) {
            for (ModInfo mod : jar.mods()) {
                if (mod.modId().equals(library)) continue;
                for (Dependency d : mod.dependencies()) {
                    if (d.type() == Dependency.Type.REQUIRED && library.equals(d.modId())) {
                        String name = mod.displayName() == null || mod.displayName().isBlank() ? mod.modId()
                                : mod.displayName().strip();
                        out.putIfAbsent(name.toLowerCase(Locale.ROOT) + "\u0000" + mod.modId(), name);
                        break;
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** "Mods in this modpack that need balm (3): Cooking for Blockheads, Crafting Tweaks, Waystones", or null. */
    public static String line(String library, List<String> needing) {
        if (needing == null || needing.isEmpty()) return null;
        return checkengine.core.text.Lang.get("crash.not_ready.needing", library, needing.size(), String.join(", ", needing));
    }

    /** The line for a crash, or null when it isn't a not-ready answer or the scan found nothing. */
    public static String line(Finding main, Report report) {
        String lib = library(main);
        return lib == null ? null : line(lib, needing(report, lib));
    }

    /** The same on a screen: the library by its name, as the rest of the page names it. */
    public static String line(Finding main, Report report, checkengine.core.scan.ModNames names) {
        String lib = library(main);
        return lib == null ? null : line(names == null ? lib : names.shown(lib), needing(report, lib));
    }
}
