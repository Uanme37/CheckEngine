package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A sentence that sends the player to a tab must use the label of a tab that exists (0.30: "the Changed tab" didn't). */
class TabNamesTest {
    private static final Path GAME_TEXT = Path.of("..", "mod", "src/main/resources/assets/checkengine/lang/en_us.json");
    private static final Path CORE_TEXT = Path.of("src/main/resources/checkengine/text/en_us.json");
    /** "the Fix tab", "The Last crash tab" in a text. "its Files tab" is a tab of a web page, not of ours. */
    private static final Pattern NAMED = Pattern.compile("\\b[Tt]he ([A-Z][a-z]+(?: [a-z]+)?) tab\\b");
    private static final Pattern STRING = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
    /** The tabs as the screens build them: Crash Help's two and Modpack Health's five. */
    private static final List<String> LABELS = List.of("checkengine.crash.tab.fix", "checkengine.crash.tab.lines",
            "checkengine.health.tab.health", "checkengine.health.tab.mods", "checkengine.crash.go_back",
            "checkengine.warnings.name", "checkengine.health.tab.crash");

    private static Set<String> tabs() throws IOException {
        String json = Files.readString(GAME_TEXT, StandardCharsets.UTF_8);
        Set<String> out = new TreeSet<>();
        for (String key : LABELS) {
            Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
            assertTrue(m.find(), "no label " + key);
            out.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    private static Set<String> wrong(String where, String text, Set<String> tabs) {
        Set<String> out = new TreeSet<>();
        Matcher s = STRING.matcher(text);
        while (s.find()) {
            Matcher m = NAMED.matcher(s.group(1));
            while (m.find()) if (!tabs.contains(m.group(1).toLowerCase(java.util.Locale.ROOT))) out.add(where + ": " + m.group());
        }
        return out;
    }

    @Test
    void everyTabASentenceNamesExists() throws IOException {
        Set<String> tabs = tabs(), found = new TreeSet<>();
        found.addAll(wrong("game text", Files.readString(GAME_TEXT, StandardCharsets.UTF_8), tabs));
        found.addAll(wrong("core text", Files.readString(CORE_TEXT, StandardCharsets.UTF_8), tabs));
        for (String src : new String[] {"src/main/java", "../mod/src/main/java", "../cli/src/main/java"}) {
            try (Stream<Path> files = Files.walk(Path.of(src))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    found.addAll(wrong(p.getFileName().toString(), Files.readString(p, StandardCharsets.UTF_8), tabs));
                }
            }
        }
        assertEquals(new TreeSet<String>(), found);
    }

    /** The check itself finds the sentence it was written for, and lets a real tab pass. */
    @Test
    void theOldSentenceWouldFail() throws IOException {
        assertEquals(Set.of("x: the Changed tab"), wrong("x", "\"may be the cause: the Changed tab lists them.\"", tabs()));
        assertEquals(Set.of(), wrong("x", "\"may be the cause: the Fix tab lists what changed. The Last crash tab\"", tabs()));
    }
}
