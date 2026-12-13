package checkengine.core.scan;

import checkengine.core.model.Side;
import checkengine.core.scan.Finding.Severity;
import checkengine.core.text.Lang;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Release Check, for modpack makers: one answer before an upload, pass or fail. Three parts that already exist, run
 * together: the scan of the modpack, the check of the export file, and the comparison with the server. The export and
 * the server are optional; a part that wasn't asked for says so and never counts as a pass.
 */
public final class ReleaseCheck {
    private static final Pattern USER_FOLDER = Pattern.compile("([\\\\/]+(?:Users|home)[\\\\/]+)[^\\\\/\\s,;:\"'<>]+", Pattern.CASE_INSENSITIVE);

    private ReleaseCheck() {}

    /** @param findings null when this part was not asked for */
    public record Part(String id, List<Finding> findings, boolean failed) {
        public boolean checked() {
            return findings != null;
        }
    }

    public record Result(List<Part> parts) {
        public boolean passed() {
            return parts.stream().noneMatch(Part::failed);
        }
    }

    /**
     * @param modpack the modpack's folder
     * @param export  the exported .zip or .mrpack, or null
     * @param server  the server's folder or a server .zip, or null
     */
    public static Result run(Path modpack, Path export, Path server) throws IOException {
        PackFolder folder = PackFolder.locate(modpack, Side.CLIENT);
        List<Finding> scan = PackScanner.scan(folder.modsFolder(), folder.options()).findings();
        return new Result(List.of(
                // scan and server: only what stops the game or a join. Export: anything in it that shouldn't ship
                part("scan", scan, Severity.ERROR),
                part("export", export == null ? null : ExportCheck.check(export), Severity.WARNING),
                part("server", server == null ? null : ServerCompare.compare(modpack, server), Severity.ERROR)));
    }

    /** @param fails the mildest kind of finding that fails this part */
    static Part part(String id, List<Finding> findings, Severity fails) {
        // an empty mods folder is only a warning for a player, but nothing was checked: never a pass
        return new Part(id, findings == null ? null : List.copyOf(findings), findings != null && findings.stream()
                .anyMatch(f -> f.severity().ordinal() <= fails.ordinal() || f.code().equals("no-mods")));
    }

    /** Without the user's own folder name: this text ends up in build logs others can read. */
    private static String clean(String s) {
        return USER_FOLDER.matcher(s).replaceAll("$1<user>");
    }

    public static String toText(Result r) {
        StringBuilder sb = new StringBuilder(t("title")).append("\n\n");
        for (Part p : r.parts()) {
            sb.append(t("part." + p.id())).append(": ")
                    .append(t(!p.checked() ? "not_checked" : p.failed() ? "fail" : "pass")).append('\n');
            if (!p.checked()) continue;
            for (Finding f : p.findings()) {
                if (f.severity() == Severity.INFO) continue;
                sb.append("  - ").append(clean(f.title())).append('\n');
                if (f.fix() != null) sb.append("    ").append(Lang.get("window.fix")).append(": ").append(clean(f.fix()).replace("\n", "\n    ")).append('\n');
            }
        }
        return sb.append('\n').append(t("result")).append(": ").append(t(r.passed() ? "pass" : "fail")).append('\n').toString();
    }

    /** For build scripts: the same answer as JSON. The words in "result" and "severity" never change or get translated. */
    public static String toJson(Result r) {
        List<String> parts = new ArrayList<>();
        for (Part p : r.parts()) {
            List<String> findings = new ArrayList<>();
            if (p.checked()) for (Finding f : p.findings()) {
                findings.add("{\"severity\":" + str(f.severity().name().toLowerCase(java.util.Locale.ROOT)) + ",\"code\":" + str(f.code())
                        + ",\"title\":" + str(f.title()) + ",\"detail\":" + str(f.detail()) + ",\"fix\":" + str(f.fix())
                        + ",\"files\":[" + String.join(",", f.files().stream().map(ReleaseCheck::str).toList()) + "]}");
            }
            parts.add("{\"part\":" + str(p.id()) + ",\"result\":" + str(!p.checked() ? "not_checked" : p.failed() ? "fail" : "pass")
                    + ",\"findings\":[" + String.join(",", findings) + "]}");
        }
        return "{\"result\":" + str(r.passed() ? "pass" : "fail") + ",\"parts\":[" + String.join(",", parts) + "]}\n";
    }

    /** A JSON text; plain letters only, so no console or file encoding can break it. */
    private static String str(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : clean(s).toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c < 32 || c > 126) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static String t(String key) {
        return Lang.get("release." + key);
    }
}
