package checkengine.core.scan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How findings read on the mod loader's own error screen. § colour codes: c red, 6 gold, e yellow, a green,
 * l bold, r reset.
 */
public final class IssueText {
    /** Codes the early check already reports as problems (with the loader's own rules), so they aren't repeated. */
    private static final Set<String> LOADER_RULES = Set.of(Finding.MISSING_DEPENDENCY, Finding.WRONG_VERSION,
            Finding.INCOMPATIBLE_MOD);

    private IssueText() {}

    /** On the loader's error screen during a Find the Bad Mod round, instead of advice about mods switched off on purpose. */
    public static String findRound() {
        return checkengine.core.text.Lang.get("find.round.loader_screen");
    }

    /** Something that stops the pack from loading: what, why, and the fix. */
    public static String problem(Finding f) {
        return checkengine.core.ui.Marks.plain(problemText(f)); // Never a mark: what leaves Check Engine names mods plainly (0.31).
    }

    private static String problemText(Finding f) {
        return "§c§lCheck Engine:§r §e" + f.title() + "§r\n" + f.detail() + "\n§aFix:§r " + f.fix();
    }

    /** Where the loader's screen sends players for everything else. */
    public static final String REPORT_HINT = "§7Full details: checkengine/early-report.txt§r";

    /**
     * The loader's error screen, short: per problem one line (what, and how many mods it stops) and the fix, in the
     * same words as the Check Engine window. The last one says where the full report is.
     */
    public static List<String> problems(List<RootProblem> roots) {
        return problems(roots, null);
    }

    /** The same; a mod removed since the modpack last worked is called what its own jar called it. */
    public static List<String> problems(List<RootProblem> roots, Changes changes) {
        ModNames names = ModNames.NONE.remembering(changes);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < roots.size(); i++) {
            RootProblem r = roots.get(i);
            int stopped = r.affected().size();
            // a missing library by its name too, same as the Check Engine window
            String line = "§c§lCheck Engine:§r §e" + names.title(r.title()) + "§r"
                    + (stopped > 0 ? " §7(" + stopped + (stopped == 1 ? " mod can't load)" : " mods can't load)") + "§r" : "")
                    + (r.fix() == null ? "" : "\n§aFix:§r " + names.with(r.title(), r.fix()));
            out.add(i == roots.size() - 1 ? line + "\n" + REPORT_HINT : line);
        }
        return out;
    }

    /** A warning that might explain a failure: kept short, the report file has the details. */
    public static String clue(Finding f) {
        return checkengine.core.ui.Marks.plain(clueText(f)); // Never a mark: what leaves Check Engine names mods plainly (0.31).
    }

    private static String clueText(Finding f) {
        // The list of changes is the clue itself, so it's shown in full.
        String what = f.code().equals(Changes.CODE) ? f.detail() + "\n" : "";
        return "§6Check Engine clue:§r §e" + f.title() + "§r\n" + what + "§aFix:§r " + f.fix();
    }

    /** The scan's findings worth showing as clues next to a loading error. */
    public static List<Finding> clues(Report report) {
        return clues(report, List.of());
    }

    /** Same, leaving out what the root problems already explain (e.g. "Fabric mod: Create" under "Create is the Fabric version"). */
    public static List<Finding> clues(Report report, List<RootProblem> roots) {
        if (report == null) return List.of();
        Set<String> explained = new HashSet<>();
        roots.forEach(r -> explained.addAll(r.files()));
        List<Finding> clues = new ArrayList<>();
        // "It worked yesterday": what changed since then is often the best clue, so it goes first.
        if (report.changes() != null && !report.changes().isEmpty()) clues.add(report.changes().toFinding());
        report.findings().stream()
                .filter(f -> f.severity() != Finding.Severity.INFO && !LOADER_RULES.contains(f.code()))
                .filter(f -> f.files().isEmpty() || !explained.containsAll(f.files()))
                .forEach(clues::add);
        return clues;
    }
}
