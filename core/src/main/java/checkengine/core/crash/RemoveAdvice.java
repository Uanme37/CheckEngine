package checkengine.core.crash;

import checkengine.core.model.Dependency;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.Report;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** What goes with a mod the advice says to remove or turn off (0.31.3): its blocks in a world, and the mods that need it. */
final class RemoveAdvice {
    private static final Pattern REMOVES = Pattern.compile("\\b[Rr]emove \\S|\\bTurn .+? off\\b");
    private static final Pattern CHANGES_IT = Pattern.compile("\\b(?:[Uu]pdat(?:e|ing)|[Rr]emove|Turn)\\b");
    private static final int NAMED = 3;

    private RemoveAdvice() {}

    /**
     * The sentences to put after {@code fix}, or "" when there is nothing to say.
     *
     * @param head    the mod the answer points at; the fix's "it"
     * @param report  the scan, or null when it isn't known
     * @param turnOff the fix tells the player to turn a new mod off: then the world is mentioned without a scan too
     */
    static String lines(String fix, String head, Report report, boolean turnOff) {
        String mod = removed(fix, head, report);
        ModJar jar = mod == null ? null : jarOf(report, mod);
        StringBuilder sb = new StringBuilder();
        boolean removes = REMOVES.matcher(fix).find();
        if (jar != null && jar.mods().stream().noneMatch(m -> m.modId().equals(mod)) && CHANGES_IT.matcher(fix).find()) {
            sb.append(" It comes inside ").append(jar.fileName()).append(", so that is the jar to update or remove.");
        }
        if (turnOff && jar == null || removes && jar != null && hasBlocks(jar, mod)) {
            sb.append(" If you've played a world with it, copy the world first: its blocks and items go when it goes.");
        }
        if (removes && jar != null) {
            List<String> need = needing(report, jar, mod);
            if (!need.isEmpty()) {
                sb.append(' ').append(need.size()).append(need.size() == 1 ? " installed mod needs it: " : " installed mods need it: ")
                        .append(String.join(", ", need.subList(0, Math.min(NAMED, need.size()))))
                        .append(need.size() > NAMED ? " and " + (need.size() - NAMED) + " more" : "").append('.');
            }
        }
        return sb.toString();
    }

    /** The mod the fix says to remove: the one it names, else the one the answer points at; null for "what uses it". */
    private static String removed(String fix, String head, Report report) {
        if (report == null) return head;
        Matcher m = REMOVES.matcher(fix);
        if (!m.find()) return head;
        String from = fix.substring(m.start()).replaceFirst("^(?:[Rr]emove|Turn) ", "");
        String best = null;
        int length = 0; // the longest name wins: "Demo" and "Demo Machines" both start the same words
        for (ModJar j : report.jars()) {
            List<ModInfo> all = new ArrayList<>(j.mods());
            all.addAll(j.nestedMods());
            for (ModInfo i : all) {
                for (String n : new String[] {i.modId(), i.displayName()}) {
                    if (n == null || n.length() <= length || !from.startsWith(n)) continue;
                    if (from.length() > n.length() && (Character.isLetterOrDigit(from.charAt(n.length())) || from.charAt(n.length()) == '_')) continue;
                    best = i.modId();
                    length = n.length();
                }
            }
        }
        return best != null ? best : from.matches("(?s)(?:it|the mod)\\b.*") ? head : null;
    }

    /** The jar this mod is in: its own first, else the one it is packed inside. */
    private static ModJar jarOf(Report report, String mod) {
        if (report == null) return null;
        ModJar inside = null;
        for (ModJar j : report.jars()) {
            if (j.mods().stream().anyMatch(m -> m.modId().equals(mod))) return j;
            if (inside == null && j.nestedMods().stream().anyMatch(m -> m.modId().equals(mod))) inside = j;
        }
        return inside;
    }

    /** Whether the mod adds blocks or items: only then a world can lose something. */
    private static boolean hasBlocks(ModJar jar, String mod) {
        try (ZipFile zip = new ZipFile(jar.file().toFile())) {
            String of = jar.mods().stream().anyMatch(m -> m.modId().equals(mod)) ? Pattern.quote(mod) : "[^/]+";
            Pattern p = Pattern.compile("assets/" + of + "/(?:blockstates|models/item|items)/.+\\.json");
            return zip.stream().anyMatch(e -> p.matcher(e.getName()).matches());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static List<String> needing(Report report, ModJar jar, String mod) {
        List<String> out = new ArrayList<>();
        for (ModJar j : report.jars()) {
            if (j == jar || j.kind() == ModJar.Kind.BROKEN) continue;
            for (ModInfo i : j.mods()) {
                for (Dependency d : i.dependencies()) {
                    if (d.type() == Dependency.Type.REQUIRED && d.modId().equals(mod)) {
                        out.add(i.displayName() == null ? i.modId() : i.displayName());
                        break;
                    }
                }
            }
        }
        return out;
    }
}
