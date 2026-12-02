package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.text.Lang;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The text reader, and the rule that every sentence is written down in exactly one text file. */
class LangTest {
    private static final Path CORE_TEXT = Path.of("src/main/resources/checkengine/text/en_us.json");
    private static final String GAME_TEXT = "src/main/resources/assets/checkengine/lang/en_us.json";
    private static final String[] GAME_MODULES = {"mod", "mod-26", "forge-mod"};
    private static final Pattern ENTRY = Pattern.compile("^\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*,?\\s*$");

    @AfterEach
    void backToEnglish() {
        Lang.use(Lang.ENGLISH);
    }

    /** key -> sentence, read line by line so a key that is written twice in one file is seen too. */
    private static List<String[]> entries(Path file) throws IOException {
        List<String[]> out = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            Matcher m = ENTRY.matcher(line);
            if (m.matches()) out.add(new String[] {m.group(1), m.group(2)});
        }
        return out;
    }

    private static String same(String sentence) {
        return sentence.strip().toLowerCase(Locale.ROOT);
    }

    @Test
    void noKeyAndNoSentenceIsInBothTextFiles() throws IOException {
        List<String[]> core = entries(CORE_TEXT);
        List<String[]> game = entries(Path.of("..", "mod", GAME_TEXT));
        assertFalse(core.isEmpty(), "core text file not found or empty");
        assertFalse(game.isEmpty(), "game text file not found or empty");

        Map<String, String> keys = new HashMap<>();
        Map<String, String> sentences = new HashMap<>();
        TreeSet<String> problems = new TreeSet<>();
        for (String[] e : core) {
            if (keys.put(e[0], "core") != null) problems.add("key twice in the core file: " + e[0]);
            if (sentences.put(same(e[1]), e[0]) != null) problems.add("sentence twice in the core file: " + e[1]);
        }
        Map<String, String> gameKeys = new HashMap<>();
        Map<String, String> gameSentences = new HashMap<>();
        for (String[] e : game) {
            if (gameKeys.put(e[0], "game") != null) problems.add("key twice in the game file: " + e[0]);
            if (gameSentences.put(same(e[1]), e[0]) != null) problems.add("sentence twice in the game file: " + e[1]);
            if (keys.containsKey(e[0])) problems.add("key in both files: " + e[0]);
            if (sentences.containsKey(same(e[1]))) problems.add("sentence in both files: " + e[1]);
        }
        assertEquals(new TreeSet<String>(), problems);
    }

    @Test
    void theThreeGameVersionsShipTheSameTextFile() throws IOException {
        String first = Files.readString(Path.of("..", GAME_MODULES[0], GAME_TEXT)).replace("\r\n", "\n");
        for (String module : GAME_MODULES) {
            assertEquals(first, Files.readString(Path.of("..", module, GAME_TEXT)).replace("\r\n", "\n"), module);
        }
    }

    @Test
    void theReaderLoadsExactlyWhatTheFileSays() throws IOException {
        List<String[]> core = entries(CORE_TEXT);
        assertEquals(core.size(), Lang.english().size());
        for (String[] e : core) assertTrue(Lang.has(e[0]), e[0]);
    }

    @Test
    void fillsTheGapsInOrderOrByNumber() {
        assertEquals("Mods in this modpack that need demolib (2): Bridges, Zapper",
                Lang.get("crash.not_ready.needing", "demolib", 2, "Bridges, Zapper"));
        Lang.use("xx_test");
        assertEquals("Bridges, Zapper brauchen demolib (2)", Lang.get("crash.not_ready.needing", "demolib", 2, "Bridges, Zapper"));
    }

    @Test
    void aMissingKeyOrLanguageFallsBack() {
        assertEquals("no.such.key", Lang.get("no.such.key"));
        Lang.use("zz_nowhere");
        assertEquals("Mods in this modpack that need a (1): b", Lang.get("crash.not_ready.needing", "a", 1, "b"));
        Lang.use("../../etc");
        assertEquals(Lang.ENGLISH, Lang.language());
    }

    @Test
    void aPercentSignOrAMissingValueNeverBreaksASentence() {
        assertEquals("Mods in this modpack that need 100% (%s): %s", Lang.get("crash.not_ready.needing", "100%"));
    }

    @Test
    void readsThePlayersLanguageFromTheGameSettings(@TempDir Path game) throws IOException {
        assertEquals("en_us", Lang.languageFromOptions(game));
        Files.writeString(game.resolve("options.txt"), "fov:0.0\nlang:de_de\nguiScale:2\n");
        assertEquals("de_de", Lang.languageFromOptions(game));
        Files.writeString(game.resolve("options.txt"), "lang:\"fr_fr\"\n");
        assertEquals("fr_fr", Lang.languageFromOptions(game));
        Files.writeString(game.resolve("options.txt"), "lang:C:/somewhere/else\n");
        assertEquals("en_us", Lang.languageFromOptions(game));
        assertEquals("en_us", Lang.languageFromOptions(null));
    }
}
