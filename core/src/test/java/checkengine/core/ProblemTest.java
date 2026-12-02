package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.ui.Problem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * No folder path and no Java error name reach a screen or a chat line (2026-12-02): the screens say why in player
 * words, and the full error goes to checkengine/errors.txt, blanked like the help file.
 */
class ProblemTest {
    private static final String PATH = "C:\\Users\\Alex\\curseforge\\minecraft\\Instances\\Demo Machines\\mods\\demomachines-2.0.jar";

    /** What must never be on a screen: a folder path, a user folder, a Java error or class name. */
    private static final Pattern LEAK = Pattern.compile("(?i:[a-z]:[\\\\/]|[\\\\/](?:users|home)[\\\\/])|\\bAlex\\b|"
            + "[A-Z]\\w*(?:Exception|Error)\\b|\\bjava\\.|\\bnet\\.minecraft|\\.jar\\b");

    @TempDir
    Path dir;

    static List<Throwable> errors() {
        return List.of(
                new FileSystemException(PATH, PATH + ".disabled", "The process cannot access the file because it is being used by another process"),
                new AccessDeniedException(PATH),
                new NoSuchFileException(PATH),
                new FileSystemException(PATH, null, "There is not enough space on the disk"),
                new UncheckedIOException(new IOException(PATH + ": something odd")),
                new RuntimeException(new IllegalStateException("couldn't read " + PATH)),
                new NullPointerException(),
                new IllegalArgumentException("java.lang.String cannot be cast to java.lang.Integer"));
    }

    @Test
    void theWordsOnScreenHaveNoPathAndNoErrorName() {
        for (Throwable e : errors()) {
            String said = Problem.say(e);
            assertFalse(said.isBlank(), e.toString());
            assertFalse(LEAK.matcher(said).find(), "leaks: " + said + " for " + e);
        }
    }

    @Test
    void theWordsSayWhatKindOfProblemItIs() {
        List<Throwable> e = errors();
        assertTrue(Problem.say(e.get(0)).contains("in use"), Problem.say(e.get(0)));
        assertTrue(Problem.say(e.get(1)).contains("didn't allow"), Problem.say(e.get(1)));
        assertTrue(Problem.say(e.get(2)).contains("no longer there"), Problem.say(e.get(2)));
        assertTrue(Problem.say(e.get(3)).contains("disk is full"), Problem.say(e.get(3)));
        assertTrue(Problem.say(e.get(6)).contains("error file"), Problem.say(e.get(6)));
    }

    @Test
    void theFullErrorGoesToTheFileBlankedLikeTheHelpFile() throws Exception {
        Path ce = Files.createDirectories(dir.resolve("Demo Machines").resolve("checkengine"));
        String home = System.getProperty("user.home");
        Problem.say(ce, "go back", new FileSystemException(home + "\\mods\\x.jar", null, "being used by another process"));
        Problem.say(ce, "rescue world", new AccessDeniedException(PATH));
        String file = Files.readString(ce.resolve(Problem.FILE), StandardCharsets.UTF_8);
        assertTrue(file.contains("go back") && file.contains("rescue world"), file);
        assertTrue(file.contains("FileSystemException"), "the file keeps the full error: " + file);
        assertFalse(file.contains(home), "user folder blanked: " + file);
        assertFalse(file.contains("\\Alex\\"), "any user folder blanked: " + file);
        assertFalse(file.contains("Demo Machines"), "the modpack folder's name blanked: " + file);
    }

    /** The errors file is not in the help zip or Copy for help; if it ever is, it is blanked already. */
    @Test
    void theErrorsFileIsNotPackedIntoTheHelpFile() throws Exception {
        String bundle = Files.readString(Path.of("src/main/java/checkengine/core/scan/HelpBundle.java"));
        String crashHelp = Files.readString(Path.of("src/main/java/checkengine/core/crash/CrashHelp.java"));
        assertFalse(bundle.contains("errors.txt") || bundle.contains("Problem.FILE"));
        assertFalse(crashHelp.contains("errors.txt") || crashHelp.contains("Problem.FILE"));
    }

    /**
     * Source check: in every screen, window and chat command, an error's own message, its Java name or its full text
     * never goes into what the player sees. Log lines, thrown errors and widget labels (w.getMessage()) are fine.
     */
    @Test
    void noScreenOrChatLineShowsAnErrorsOwnMessage() throws IOException {
        Pattern bad = Pattern.compile("\\b(?:e|ex|err|error|cause|t|x)\\.(?:getMessage|getLocalizedMessage|toString)\\(\\)"
                + "|\\b(?:e|ex|err|error|cause)\\.getClass\\(\\)\\.getSimpleName\\(\\)|String\\.valueOf\\((?:e|error|cause)\\)");
        Pattern fine = Pattern.compile("LOGGER|\\.warn\\(|\\.error\\(|\\.info\\(|\\.debug\\(|throw new|Problem\\.record");
        List<Path> roots = new ArrayList<>();
        for (String m : List.of("../mod/src/main/java", "../mod-26/src/main/java", "../forge-mod/src/main/java")) roots.add(Path.of(m));
        roots.add(Path.of("src/main/java/checkengine/core/intercept"));
        roots.add(Path.of("src/main/java/checkengine/core/ui"));
        List<String> found = new ArrayList<>();
        int files = 0;
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> s = Files.walk(root)) {
                for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                    String name = p.getFileName().toString();
                    // only files that put text in front of the player: screens, windows, commands
                    boolean ui = name.endsWith("Screen.java") || name.endsWith("Screens.java") || name.equals("Popup.java")
                            || name.equals("CheckEngine.java") || name.equals("DataScan.java") || name.endsWith("Pages.java")
                            || p.toString().replace('\\', '/').contains("core/ui/");
                    if (!ui) continue;
                    files++;
                    List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        String l = lines.get(i);
                        if (bad.matcher(l).find() && !fine.matcher(l).find() && !p.endsWith("Problem.java")) {
                            found.add(p + ":" + (i + 1) + ": " + l.strip());
                        }
                    }
                }
            }
        }
        assertTrue(files > 20, "the screens were found: " + files);
        assertEquals(List.of(), found);
    }
}
