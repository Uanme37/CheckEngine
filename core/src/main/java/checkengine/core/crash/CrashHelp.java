package checkengine.core.crash;

import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * "Copy for help": one message to paste in a Discord help channel or an issue. The cause and fix (or "not sure"), the
 * crash's key lines in a code block, what changed since the pack last worked and the versions. The user folder, player
 * names, server addresses and IP addresses are blanked out, and it stays under Discord's 2,000 characters. Nothing is
 * sent anywhere.
 */
public final class CrashHelp {
    /** Discord's limit for one message. */
    public static final int MAX_CHARS = 2000;
    static final String SIGNATURE = "Diagnosed by Check Engine";
    private static final int MAX_CHANGES = 6;

    private CrashHelp() {}

    /**
     * @param crash  the crash
     * @param report a scan of the pack (for the versions and mod count), or null
     * @param player the player's name, blanked out wherever it shows up, or null
     */
    public static String message(LastCrash crash, Report report, String player) {
        return message(crash, report, player, null);
    }

    /**
     * As above; when the scan has no Minecraft or loader version (it can come too early on NeoForge 26.1), they come
     * from the last launch that worked, saved in {@code checkEngineFolder}.
     */
    public static String message(LastCrash crash, Report report, String player, Path checkEngineFolder) {
        return harmless(checkengine.core.ui.Marks.plain(build(crash, report, player, checkEngineFolder))); // Never a mark: what leaves Check Engine names mods plainly (0.31).
    }

    private static String build(LastCrash crash, Report report, String player, Path checkEngineFolder) {
        PackSnapshot saved = checkEngineFolder == null ? null : PackSnapshot.load(checkEngineFolder);
        List<String> keys = new ArrayList<>(crash.keyLines().stream().map(CrashLines.KeyLine::text).toList());
        List<String> changes = new ArrayList<>();
        if (!crash.beforeInstall() && crash.changes() != null && !crash.changes().isEmpty()) {
            for (String l : crash.changes().summary().split("\n")) if (!l.isBlank()) changes.add(l.strip());
        }
        while (changes.size() > MAX_CHANGES) changes.remove(changes.size() - 1);
        int cut = 0;
        Path game = gameDir(crash, checkEngineFolder);
        // names of other players stand in the crash file and the log, not in the few lines that are copied (0.31.1)
        HelpBundle.Redactor blank = blank(player, game).learnFrom(crash.file());
        String text = build(crash, report, saved, keys, changes, cut, blank, game);
        // Too long for one message: fewer changes first, then shorter lines, then fewer key lines.
        while (text.length() > MAX_CHARS) {
            if (!changes.isEmpty()) changes.remove(changes.size() - 1);
            else if (cut < 3) cut++;
            else if (keys.size() > 1) keys.remove(keys.size() - 1);
            else return text.substring(0, MAX_CHARS - SIGNATURE.length() - 6) + "...\n" + SIGNATURE;
            text = build(crash, report, saved, keys, changes, cut, blank, game);
        }
        return text;
    }

    /**
     * Help > Copy for help on a screen without a crash: what the screen says, then the versions. Blanked out and kept
     * under Discord's limit the same way.
     *
     * @param code the fault code, or null
     */
    public static String forScreen(String state, String code, List<String> lines, Report report, String player,
                                   Path checkEngineFolder) {
        return harmless(checkengine.core.ui.Marks.plain(buildForScreen(state, code, lines, report, player, checkEngineFolder))); // Never a mark: what leaves Check Engine names mods plainly (0.31).
    }

    /** Pasted in a chat, a mod's name pings nobody and hides no link behind other words (0.31.4). */
    private static String harmless(String text) {
        return text.replace("@everyone", "everyone").replace("@here", "here").replace("](", "] (");
    }

    private static String buildForScreen(String state, String code, List<String> lines, Report report, String player,
                                         Path checkEngineFolder) {
        PackSnapshot saved = checkEngineFolder == null ? null : PackSnapshot.load(checkEngineFolder);
        StringBuilder sb = new StringBuilder("**Check Engine: ").append(state).append("**");
        if (code != null) sb.append(" (").append(code).append(')');
        sb.append('\n');
        for (String l : lines) sb.append(l).append('\n');
        String versions = versions(report, saved);
        Path game = checkEngineFolder == null ? null : checkEngineFolder.toAbsolutePath().getParent();
        String end = (versions.isEmpty() ? "" : versions + "\n") + modpackLine(game) + SIGNATURE;
        String text = blank(player, game).apply(sb.toString());
        int room = MAX_CHARS - end.length() - 4;
        return (text.length() > room ? text.substring(0, room) + "...\n" : text) + end;
    }

    /** The game folder: next to checkengine/ when that is known, else from where the crash file lies. */
    private static Path gameDir(LastCrash crash, Path checkEngineFolder) {
        if (checkEngineFolder != null) return checkEngineFolder.toAbsolutePath().getParent();
        Path file = crash.file() == null ? null : crash.file().toAbsolutePath();
        Path dir = file == null ? null : file.getParent();
        // crash-reports/crash-....txt is one folder down; an hs_err file lies in the game folder itself
        return dir == null ? null : "crash-reports".equals(String.valueOf(dir.getFileName())) ? dir.getParent() : dir;
    }

    /** "Modpack: Demo Realms 2.3" and a line break, from the modpack's own info file; empty when it has none. */
    private static String modpackLine(Path gameDir) {
        String line = checkengine.core.scan.ModpackId.line(gameDir);
        return line == null ? "" : line + "\n";
    }

    private static String build(LastCrash crash, Report report, PackSnapshot saved, List<String> keys, List<String> changes, int cut,
                                HelpBundle.Redactor blank, Path game) {
        int lineMax = cut == 0 ? 100_000 : 160 - cut * 40;
        StringBuilder sb = new StringBuilder();
        // "Name (id)" for the mods the answer names, so a helper can search either one
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.of(report);
        checkengine.core.scan.Finding main = names.help(crash.main(), crash.blamed());
        sb.append("**Minecraft crashed** (").append(crash.when()).append(")");
        if (crash.beforeInstall()) sb.append(", before Check Engine was installed");
        sb.append('\n');
        if (crash.sure() || crash.lead()) {
            // A lead says how sure it is: "**Cause (likely):**", the same word the screen and the CLI use.
            // There is no "Likely: X" line here, so a sentence's own "(likely X)" moves into the lead instead of
            // trailing it (2026-12-01): "**Cause (likely omegaconfig):** Architectury API is installed, but ..."
            String title = main.title();
            String lead = crash.confidence().word().toLowerCase(java.util.Locale.ROOT);
            String tail = " (" + lead + " ";
            int at = title.lastIndexOf(tail);
            if (!crash.sure() && at > 0 && title.endsWith(")")) {
                lead = lead + " " + title.substring(at + tail.length(), title.length() - 1);
                title = title.substring(0, at);
            }
            sb.append(crash.sure() ? "**Cause:** " : "**Cause (" + lead + "):** ").append(title).append('\n');
            String fix = checkengine.core.ui.CheckPackBat.reword(crash.fixShown(main.fix(), report));
            if (fix != null) sb.append("**Fix:** ").append(shorten(CrashTranslator.withoutSearchHint(fix), lineMax * 2)).append('\n');
        } else {
            sb.append("**Cause:** not sure");
            if (crash.culprit() != null) sb.append(" (it happened inside ")
                    .append(names.text(crash.culprit(), List.of(crash.culprit()), true)).append(')');
            sb.append('\n');
        }
        if (!keys.isEmpty()) {
            sb.append("```\n");
            for (String k : keys) sb.append(shorten(k.replace("```", "'''"), lineMax)).append('\n');
            sb.append("```\n");
        }
        if (!changes.isEmpty()) {
            sb.append("**Changed since it last worked");
            if (crash.changes().when() != null) sb.append(" (").append(crash.changes().when()).append(')');
            sb.append(":**\n");
            for (String c : changes) sb.append("- ").append(shorten(c, lineMax)).append('\n');
        }
        // Versions go on after the blanking: "Java 21.0.8.1" isn't an IP address
        String versions = versions(report, saved);
        return blank.apply(sb.toString()) + (versions.isEmpty() ? "" : versions + "\n") + modpackLine(game) + SIGNATURE;
    }

    /** "Minecraft 1.21.1 | NeoForge 21.1.209 | Java 21.0.8 | 312 mods" */
    static String versions(Report report, PackSnapshot saved) {
        List<String> parts = new ArrayList<>();
        ScanOptions o = report == null ? null : report.options();
        String minecraft = o != null && o.minecraftVersion() != null ? o.minecraftVersion()
                : saved != null ? saved.minecraft() : null;
        String loader = o != null && o.neoforgeVersion() != null ? o.neoforgeVersion()
                : saved != null ? saved.loader() : null;
        if (minecraft != null) parts.add("Minecraft " + minecraft);
        // no scan to say which loader: Check Engine's 1.20.1 build is the Forge one
        if (loader != null) parts.add((o != null ? o.loaderName() : "1.20.1".equals(minecraft) ? "Forge" : "NeoForge")
                + " " + loader);
        String java = System.getProperty("java.version");
        if (java != null) parts.add("Java " + java);
        if (report != null && !report.jars().isEmpty()) parts.add(report.jars().size() + " mods");
        // the launcher, when this game decided it at its start (0.31): a helper knows where the mods are switched
        checkengine.core.scan.Launcher l = checkengine.core.scan.Launcher.current();
        if (l != null && l != checkengine.core.scan.Launcher.DEV) parts.add(l.shown() == null ? "launcher not known" : l.shown());
        return String.join(" | ", parts);
    }

    private static HelpBundle.Redactor blank(String player, Path game) {
        // The same blanking as the help file and the log copies: one shared piece of code.
        HelpBundle.Redactor r = HelpBundle.Redactor.forGame(game, player);
        return game == null ? r : r.learnFrom(game.resolve("logs").resolve("latest.log"));
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, Math.max(10, max - 3)) + "...";
    }
}
