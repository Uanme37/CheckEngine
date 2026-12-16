package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.text.Lang;
import checkengine.core.ui.ScreenHelp;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A fault code stands for one thing only: two players who say "CE-11" mean the same screen. */
class OneCodeOneScreenTest {
    private static final Pattern PUT = Pattern.compile("CODES\\.put\\(\"(CE-\\d\\d)\"");

    @Test
    void noCodeIsWrittenDownTwice() throws Exception {
        String help = Files.readString(Path.of("src/main/java/checkengine/core/ui/ScreenHelp.java"));
        Map<String, Integer> seen = new HashMap<>();
        Matcher m = PUT.matcher(help);
        while (m.find()) seen.merge(m.group(1), 1, Integer::sum);
        seen.forEach((code, n) -> assertEquals(1, n, code + " has " + n + " meanings"));
    }

    @Test
    void theWindowAndTheGameNameEachCodeTheSame() {
        TreeSet<String> window = new TreeSet<>();
        for (String key : Lang.english().keySet()) {
            if (key.startsWith("window.code.")) window.add(key.substring("window.code.".length()));
        }
        for (String code : window) {
            assertTrue(ScreenHelp.codes().contains(code), code + " is missing from the help in game");
            String w = Lang.get("window.code." + code), g = ScreenHelp.explain(null, null, code).get(1);
            assertEquals(w.substring(0, w.indexOf(':')), g.substring(0, g.indexOf(':')), code);
            assertTrue(Lang.has("window.label." + code), code + " has no label");
        }
        for (String code : ScreenHelp.codes()) {
            if (!code.equals(ScreenHelp.CRASH_CODE) && !code.equals("CE-10")) assertTrue(window.contains(code), code);
        }
    }

    @Test
    void crashHelpAndStoppedWhileLoadingAreTwoCodes() {
        assertEquals("CE-11", ScreenHelp.CRASH_CODE);
        assertTrue(Lang.get("window.code.CE-15").startsWith("CE-15, stopped while loading"));
        assertNotEquals(ScreenHelp.CRASH_CODE, "CE-15");
        assertTrue(!Lang.has("window.code." + ScreenHelp.CRASH_CODE), "the window has no screen with Crash Help's code");
    }

    @Test
    void everyCodeInTheCodeIsKnown() throws Exception {
        Pattern any = Pattern.compile("\"(CE-\\d\\d)\"");
        TreeSet<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                Matcher m = any.matcher(Files.readString(p));
                while (m.find()) used.add(m.group(1));
            }
        }
        for (String code : used) assertTrue(ScreenHelp.codes().contains(code), code + " is shown but means nothing");
    }
}
