package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.text.Lang;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A round of Find the Bad Mod runs with half the mods off, and a world saved like that loses what is theirs for good.
 * So every page that sends the player to play says it, on the three game versions, and nothing that warns about worlds
 * is held back during a search (0.31.1). The window's page and the command line have their own tests.
 */
class SearchWorldWarningTest {
    private static final List<String> SOURCES = List.of("../mod/src/main/java/checkengine/client/", "../mod-26/src/main/java/checkengine/client/",
            "../forge-mod/src/main/java/checkengine/forge/client/");
    private static final String LINE = "worldLine(body)";

    private static String source(String folder, String file) throws IOException {
        return Files.readString(Path.of(folder).resolve(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** The code between two marks, both of which must be there. */
    private static String between(String text, String from, String to) {
        int a = text.indexOf(from), b = text.indexOf(to, a + from.length());
        assertTrue(a >= 0 && b > a, from + " ... " + to + " not found");
        return text.substring(a, b);
    }

    @Test
    void theLineSaysWhatToUseInstead() {
        String text = Lang.get("window.find.world.1") + " " + Lang.get("window.find.world.2");
        assertTrue(text.contains("a new world or a copy of your world"), text);
        assertTrue(text.contains("gone for good"), text);
    }

    @Test
    void everyModSearchPageThatSendsThePlayerToPlayHasIt() throws IOException {
        for (String f : SOURCES) {
            String s = source(f, "StripMineScreens.java");
            assertTrue(between(s, "private static Screen confirmStart(", "/** \"Find the bad config?\"").contains(LINE), f + ": the start page");
            assertTrue(between(s, "checkengine.find.play.do", "checkengine.find.play.title").contains("if (!s.configs()) " + LINE), f + ": the play page");
            assertFalse(between(s, "private static Screen confirmConfigs(", "/** \"12 mods").contains(LINE), f + ": no mod is off in a config search");
            assertTrue(between(s, "void worldLine(", "\n    }").contains("checkengine.find.world.1"), f);
            assertTrue(between(s, "void worldLine(", "\n    }").contains("checkengine.find.world.2"), f);
        }
    }

    /** The page that names the worlds comes in a round too, without the two buttons that would do harm there. */
    @Test
    void theWorldsPageIsNotHeldBack() throws IOException {
        for (String f : SOURCES) {
            String boot = source(f, "../BootCheck.java");
            assertFalse(between(boot, "worlds = result.thenApplyAsync", "SafeRemove.removed(").contains("StripMine.running"), f);
            assertTrue(between(source(f, "StripMineScreens.java"), "static Screen onTitle(", "private static Screen result(")
                    .contains("SafeRemoveScreen.inSearch(title, BootCheck.worldsUsingRemovedMods())"), f);
        }
    }

    /**
     * The loader's own "warnings while loading" page only lists what the round switched off: a round goes past it by
     * itself, an ordinary start never does, and a page with errors on it always stays.
     */
    @Test
    void onlyTheLoadersWarningsAreSkippedAndOnlyInARound() throws IOException {
        for (String f : SOURCES) {
            String skip = between(source(f, "StripMineScreens.java"), "static boolean skipWarnings(", "\n    }");
            int round = skip.indexOf("if (StripMine.running(BootCheck.outputFolder()) == null) return false;");
            int errors = skip.indexOf("if (!((java.util.List<?>) errors.get(screen)).isEmpty()) return false;");
            int proceeds = skip.indexOf("Minecraft.getInstance().execute(next);");
            assertTrue(round >= 0 && errors > round && proceeds > errors, f + ": " + skip);
            assertTrue(source(f, "ClientEvents.java").contains("if (StripMineScreens.skipWarnings(event.getNewScreen())) {"), f);
        }
    }

    /** What the player changed in a config during a search is kept: the page that ends it says where. */
    @Test
    void thePagesThatEndAConfigSearchSayWhereEditsAre() throws IOException {
        assertEquals("Mod settings files that changed during the search are kept in checkengine/config-undo-x.",
                Lang.get("window.result.edits_kept", "checkengine/config-undo-x"));
        for (String f : SOURCES) {
            String s = source(f, "StripMineScreens.java");
            assertTrue(between(s, "private static Screen result(", "/** \"Stop the search?\"").contains("editsLine(body, s)"), f);
            assertTrue(between(s, "private static void stop(", "private static Screen show(").contains("editsLine(body, "), f);
        }
    }
}
