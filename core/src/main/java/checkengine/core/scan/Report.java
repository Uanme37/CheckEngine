package checkengine.core.scan;

import checkengine.core.model.ModJar;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything a scan found.
 *
 * @param modsFolder the folder that was scanned
 * @param options    what we knew about the pack
 * @param jars       every jar we looked at
 * @param findings   problems, worst first
 * @param roots      what to fix first: the causes behind the loading errors, biggest first
 * @param changes    what changed since the last launch that worked, or null if there's no record of one
 */
public record Report(Path modsFolder, ScanOptions options, List<ModJar> jars, List<Finding> findings,
                     List<RootProblem> roots, Changes changes) {

    public Report(Path modsFolder, ScanOptions options, List<ModJar> jars, List<Finding> findings) {
        this(modsFolder, options, jars, findings, List.of(), null);
    }

    /**
     * One line on how the pack is doing, counted per jar: "394 jars: 381 OK, 3 with warnings, 10 can't load".
     * A jar counts as "can't load" if a problem names it or a root problem stops it.
     */
    public String health() {
        Map<String, Finding.Severity> worst = new HashMap<>();
        for (Finding f : findings) {
            if (f.severity() == Finding.Severity.INFO) continue;
            for (String file : f.files()) worst.merge(file, f.severity(), (a, b) -> a.compareTo(b) <= 0 ? a : b);
        }
        for (RootProblem p : roots) {
            for (String file : p.files()) worst.put(file, Finding.Severity.ERROR);
        }
        long broken = jars.stream().filter(j -> worst.get(j.fileName()) == Finding.Severity.ERROR).count();
        long warned = jars.stream().filter(j -> worst.get(j.fileName()) == Finding.Severity.WARNING).count();
        long ok = jars.size() - broken - warned;
        return jars.size() + " jars: " + ok + " OK, " + warned + " with warnings, " + broken + " can't load";
    }

    public long count(Finding.Severity s) {
        return findings.stream().filter(f -> f.severity() == s).count();
    }

    public boolean hasErrors() {
        return count(Finding.Severity.ERROR) > 0;
    }

    /** Plain text report for a console or a .txt file. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Check Engine report\n");
        sb.append("Folder: ").append(folder()).append('\n');
        sb.append("Checked as: ").append(switch (options.side()) {
            case CLIENT -> "client (player's game)";
            case SERVER -> "server";
            case UNKNOWN -> "unknown side";
        });
        if (options.minecraftVersion() != null) sb.append(", Minecraft ").append(options.minecraftVersion());
        if (options.neoforgeVersion() != null) sb.append(", ").append(options.loaderName()).append(" ").append(options.neoforgeVersion());
        sb.append('\n');
        sb.append("Modpack health: ").append(health()).append('\n');
        if (changes != null && !changes.isEmpty()) {
            sb.append("Changed since it last worked (").append(changes.when()).append("):\n  ")
                    .append(changes.onScreen().replace("\n", "\n  ")).append('\n');
        }
        sb.append('\n');
        if (!roots.isEmpty()) {
            sb.append("FIX THESE FIRST (").append(roots.size()).append(roots.size() == 1 ? " root problem" : " root problems")
                    .append(")\n\n");
            int n = 1;
            for (RootProblem p : roots) {
                sb.append(n++).append(". ").append(p.title()).append('\n');
                sb.append("   ").append(p.detail().replace("\n", "\n   ")).append('\n');
                if (p.certainty() != null) sb.append("   How sure: ").append(p.certainty()).append('\n');
                sb.append("   Fix: ").append(p.fix()).append("\n\n");
            }
            List<Finding> rest = findings.stream().filter(f -> !told(f)).toList();
            // said once: the root problems above already are the list of problems (0.31.4)
            sb.append("In all: ").append(summary(findings)).append(".\n");
            if (rest.isEmpty()) return sb.toString();
            sb.append("What else Check Engine found:\n\n");
            appendList(sb, rest);
            return sb.toString();
        }
        appendFindings(sb, findings);
        return sb.toString();
    }

    /** Whether a root problem above already says this one. */
    private boolean told(Finding f) {
        return f.severity() == Finding.Severity.ERROR && roots.stream().anyMatch(r -> r.title().equals(f.title())
                || !f.files().isEmpty() && r.files().containsAll(f.files()));
    }

    /** The mods folder without the Windows user name and without the name the player gave the folder (0.31.4). */
    private String folder() {
        if (modsFolder == null) return "not known";
        Path mods = modsFolder.toAbsolutePath().normalize();
        return HelpBundle.Redactor.forGame(mods.getParent(), null).paths(mods.toString());
    }

    /** The summary line plus every finding. Shared with the in-game data scan report. */
    public static void appendFindings(StringBuilder sb, List<Finding> findings) {
        if (findings.isEmpty()) {
            sb.append("No problems found.\n");
            return;
        }
        sb.append(summary(findings)).append("\n\n");
        appendList(sb, findings);
    }

    private static void appendList(StringBuilder sb, List<Finding> findings) {
        for (Finding f : findings) {
            sb.append('[').append(f.severity()).append("] ").append(f.title()).append('\n');
            sb.append("  ").append(f.detail().replace("\n", "\n  ")).append('\n');
            if (f.fix() != null) sb.append("  Fix: ").append(f.fix()).append('\n');
            if (!f.files().isEmpty()) sb.append("  Files: ").append(String.join(", ", f.files())).append('\n');
            sb.append('\n');
        }
    }

    /**
     * For chat: the summary plus what the problems and warnings are, e.g. "0 problems, 2 warnings: 25 recipe clashes,
     * 1 recipe can't be crafted". Up to 3 named, then "+N more".
     */
    public static String chatSummary(List<Finding> findings) {
        List<String> names = findings.stream().filter(f -> f.severity() != Finding.Severity.INFO).map(Finding::title).toList();
        if (names.isEmpty()) return findings.isEmpty() ? "no problems found" : summary(findings) + " (only notes)";
        String listed = String.join(", ", names.subList(0, Math.min(3, names.size())));
        return summary(findings) + ": " + listed + (names.size() > 3 ? " +" + (names.size() - 3) + " more" : "");
    }

    /** e.g. "2 problems, 1 warning" (notes are left out). */
    public static String summary(List<Finding> findings) {
        long errors = findings.stream().filter(f -> f.severity() == Finding.Severity.ERROR).count();
        long warnings = findings.stream().filter(f -> f.severity() == Finding.Severity.WARNING).count();
        return errors + (errors == 1 ? " problem, " : " problems, ")
                + warnings + (warnings == 1 ? " warning" : " warnings");
    }
}
