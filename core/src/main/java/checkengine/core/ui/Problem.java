package checkengine.core.ui;

import checkengine.core.scan.HelpBundle;
import checkengine.core.text.Lang;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Why something failed, in player words, for every screen and chat line (2026-12-02): never the system's own
 * message, which can hold a folder path with the PC's user name, and never a Java error name. The full error goes to
 * checkengine/errors.txt only, with names and addresses blanked like the help file.
 */
public final class Problem {
    /** Check Engine's own record of what failed; blanked when written. */
    public static final String FILE = "errors.txt";

    private Problem() {}

    /** Player words for why it failed: "a file is in use, try again after a restart". */
    public static String say(Throwable e) {
        return Lang.get("problem." + kind(e));
    }

    /** Writes the full error to checkengine/errors.txt (blanked), then gives the player words. */
    public static String say(Path checkEngineFolder, String what, Throwable e) {
        record(checkEngineFolder, what, e);
        return say(e);
    }

    /** "in_use", "denied", "full", "gone" or "log": what the screen can say about it. */
    static String kind(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (m.contains("used by another process") || m.contains("being used") || m.contains("locked")) return "in_use";
            if (m.contains("not enough space") || m.contains("no space left") || m.contains("disk full")
                    || m.contains("disk is full")) return "full";
            if (t instanceof AccessDeniedException || m.contains("access is denied") || m.contains("permission denied")
                    || m.contains("read-only")) return "denied";
            if (t instanceof NoSuchFileException) return "gone";
            if (t instanceof FileSystemException fs && fs.getReason() != null
                    && fs.getReason().toLowerCase(Locale.ROOT).contains("another process")) return "in_use";
        }
        return "log";
    }

    /** The full error, names and addresses blanked, added to checkengine/errors.txt. Never fails. */
    public static void record(Path checkEngineFolder, String what, Throwable e) {
        if (checkEngineFolder == null || e == null) return;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(LocalDateTime.now().withNano(0)).append(' ').append(what).append('\n');
            for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
                sb.append("  ").append(t).append('\n');
                StackTraceElement[] st = t.getStackTrace();
                for (int i = 0; i < Math.min(4, st.length); i++) sb.append("    at ").append(st[i]).append('\n');
            }
            Path gameDir = checkEngineFolder.toAbsolutePath().getParent();
            String text = HelpBundle.Redactor.forGame(gameDir, null).apply(sb.toString());
            Files.createDirectories(checkEngineFolder);
            Files.writeString(checkEngineFolder.resolve(FILE), text, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {
            // the screen still says it in player words
        }
    }
}
