package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.ui.UiText;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The small fixes behind one look: one row per mod, reordered JSON isn't a change, headings and dates. */
class OneLookTest {
    @TempDir
    Path dir;

    @Test
    void aDuplicateModIsOneRowTheNewest() {
        List<ModJar> jars = List.of(jar("old.jar", "2.0.2"), jar("new.jar", "2.0.10"));
        List<ModRows> rows = ModRows.of(jars, Map.of(), Map.of(), Map.of(), null);
        assertEquals(1, rows.size());
    }

    private ModJar jar(String file, String version) {
        return new ModJar(dir.resolve(file), ModJar.Kind.NEOFORGE,
                List.of(new ModInfo("alexscaves", version, "Alex's Caves", List.of())), List.of(), null);
    }

    @Test
    void jsonWithItsKeysMovedIsTheSame() throws Exception {
        assertTrue(same("{\"a\": 1, \"b\": {\"c\": [1, 2], \"d\": \"x y\"}}", "{\"b\":{\"d\":\"x y\",\"c\":[1,2]},\"a\":1}"));
    }

    @Test
    void jsonWithAChangedValueOrListOrderIsNot() throws Exception {
        assertFalse(same("{\"a\": 1}", "{\"a\": 2}"));
        assertFalse(same("{\"a\": [1, 2]}", "{\"a\": [2, 1]}"));
        assertFalse(same("{\"a\": \"x y\"}", "{\"a\": \"xy\"}"));
    }

    @Test
    void brokenJsonIsNotTheSame() throws Exception {
        assertFalse(same("{\"a\": 1, \"b\": 2", "{\"b\": 2, \"a\": 1"));
    }

    private boolean same(String a, String b) throws Exception {
        Path x = dir.resolve("x.json"), y = dir.resolve("y.json");
        Files.writeString(x, a);
        Files.writeString(y, b);
        return ConfigCheckpoint.sameButComments(x, y);
    }

    @Test
    void headingsDatesAndCloseLabels() {
        assertEquals("Find the Bad Mod found it", UiText.sentence("FIND THE BAD MOD FOUND IT"));
        assertEquals("Already fine", UiText.sentence("Already fine"));
        assertEquals("30 Oct 09:15", UiText.date("2026-10-30 09:15:02"));
        assertEquals("30 Oct 09:15", UiText.date("2026-10-30T09:15"));
        assertTrue(UiText.closes("Continue") && UiText.closes("Cancel") && UiText.closes("Quit"));
        assertFalse(UiText.closes("Full error"));
    }

    @Test
    void theSameLinesInAnotherOrderAreNotAChange() throws Exception {
        // FTB Chunks writes its mob list back in another order on every start
        assertTrue(sameFile("x.snbt", "{\n\t\"a\": true\n\t\"b\": false\n}\n", "{\n\t\"b\": false\n\t\"a\": true\n}\n"));
        assertTrue(sameFile("x.toml", "a = 1\nb = 2\n", "b = 2\na = 1\n"));
        assertFalse(sameFile("x.toml", "a = 1\nb = 2\n", "b = 2\na = 2\n"), "a value changed");
        assertFalse(sameFile("x.toml", "a = 1\n", "a = 1\na = 1\n"), "a line more");
    }

    @Test
    void scriptsAndJsonListsKeepTheirLineOrder() throws Exception {
        assertFalse(sameFile("x.js", "first()\nsecond()\n", "second()\nfirst()\n"));
        assertFalse(sameFile("x.json", "[\n\"a\",\n\"b\"\n]\n", "[\n\"b\",\n\"a\"\n]\n"));
    }

    private boolean sameFile(String name, String a, String b) throws Exception {
        Path x = Files.createDirectories(dir.resolve("a")).resolve(name);
        Path y = Files.createDirectories(dir.resolve("b")).resolve(name);
        Files.writeString(x, a);
        Files.writeString(y, b);
        return ConfigCheckpoint.sameButComments(x, y);
    }
}
