package checkengine.core.scan;

import checkengine.core.model.Side;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The answers most modpack makers ask for in a bug report, ready to paste: modpack version, launcher, whether it was
 * changed, player or server, versions and which logs to add. Goes into the help file as issue-form.txt. "Changed" is
 * only what Check Engine saw itself: what differs from the last launch that worked.
 */
final class IssueForm {
    static final String FILE = "issue-form.txt";
    private static final String UNKNOWN = "(not known)";

    private IssueForm() {}

    static String text(Path gameDir, Report report, boolean hasCrash) {
        StringBuilder sb = new StringBuilder("For the modpack's bug report form. Copy the lines it asks for.\n\n");
        String modpack = ModpackId.line(gameDir);
        line(sb, "Modpack and version", modpack == null ? null : modpack.substring("Modpack: ".length()));
        ScanOptions o = report == null ? null : report.options();
        line(sb, "Minecraft", o == null ? null : o.minecraftVersion());
        line(sb, "Mod loader", o == null || o.neoforgeVersion() == null ? null : o.loaderName() + " " + o.neoforgeVersion());
        line(sb, "Java", System.getProperty("java.version"));
        line(sb, "Launcher", launcher(gameDir));
        line(sb, "Player or server", o == null || o.side() == Side.UNKNOWN ? null : o.side() == Side.SERVER ? "server" : "player");
        Changes c = report == null ? null : report.changes();
        sb.append("Changed since it last worked: ").append(c == null ? "(no earlier launch that worked to compare with)"
                : c.isEmpty() ? "no" : "yes\n" + c.summary().strip().indent(2).stripTrailing()).append('\n');
        boolean log = Files.isRegularFile(gameDir.resolve("logs").resolve("latest.log"));
        sb.append("Logs to add, from this file: ").append(!log && !hasCrash ? "none were found"
                : (log ? "logs/latest.log" : "") + (log && hasCrash ? " and " : "") + (hasCrash ? "the one in crash-reports" : ""))
                .append('\n');
        return sb.append("\nWhat happened, and what you did just before:\n").toString();
    }

    private static void line(StringBuilder sb, String what, String value) {
        sb.append(what).append(": ").append(value == null || value.isBlank() ? UNKNOWN : value).append('\n');
    }

    /** Only launchers that leave their own file next to the game; null for any other. */
    static String launcher(Path gameDir) {
        if (Files.isRegularFile(gameDir.resolve("minecraftinstance.json"))) return "CurseForge";
        Path up = gameDir.toAbsolutePath().normalize().getParent();
        if (up != null && Files.isRegularFile(up.resolve("instance.cfg"))) return "Prism Launcher or MultiMC";
        return null;
    }
}
