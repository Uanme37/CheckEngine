package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Finding;
import checkengine.core.scan.ModNames;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.Quiet;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Mod names instead of IDs, only where a player reads them: the IDs stay the memory keys. */
class ModNamesTest {
    @TempDir
    Path folder;

    private static final ModNames NAMES = ModNames.of(Map.of("jei", "Just Enough Items", "xaerominimap", "Xaero's Minimap",
            "create", "Create", "zapper", "Zapper Plus"));

    private static Finding warning(String title, String detail, String fix) {
        return new Finding(Finding.Severity.WARNING, "test-kind", title, detail, fix, List.of());
    }

    @Test
    void onlyTheModsTheAnswerNamesAreSwappedWholeWordsOnly() {
        Finding f = warning("jei crashed while drawing a screen",
                "Also in the stack: xaerominimap. Files: jei.jar, jei-1.2.jar, config/jei/client.toml, jei:item",
                "Update jei.");
        Finding shown = NAMES.show(f, List.of());
        assertEquals("Just Enough Items crashed while drawing a screen", shown.title());
        // xaerominimap isn't named by this answer; file names, paths and item IDs stay as they are
        assertEquals("Also in the stack: xaerominimap. Files: jei.jar, jei-1.2.jar, config/jei/client.toml, jei:item",
                shown.detail());
        assertEquals("Update Just Enough Items.", shown.fix());
        // a crash's suspects count as named
        assertEquals("Also in the stack: Xaero's Minimap. Files: jei.jar, jei-1.2.jar, config/jei/client.toml, jei:item",
                NAMES.show(f, List.of("xaerominimap")).detail());
    }

    @Test
    void aNameThatIsTheSameWordIsNotSwapped() {
        assertEquals("Just Enough Items and sodium clash", ModNames.of(Map.of("sodium", "Sodium")).title("jei and sodium clash"));
        Finding f = warning("create crashed", null, "Update create.");
        assertSame(f, NAMES.show(f, List.of()));
    }

    @Test
    void copyForHelpGivesNameAndId() {
        Finding f = warning("zapper crashed", null, "Update zapper, or remove it.");
        Finding help = NAMES.help(f, List.of());
        assertEquals("Zapper Plus (zapper) crashed", help.title());
        assertEquals("Update Zapper Plus (zapper), or remove it.", help.fix());
        assertEquals("Zapper Plus (zapper) crashed", NAMES.help(help, List.of()).title(), "no double brackets");
    }

    @Test
    void aMissingLibraryOnTheBuiltInListIsNamed() {
        assertEquals("Missing mod: Balm (balm)", ModNames.NONE.title("Missing mod: balm"));
        assertEquals("Missing mod: Balm (balm, 3 mods need it)", ModNames.NONE.title("Missing mod: balm (3 mods need it)"));
        assertEquals("Missing mod: Cloth Config API (cloth_config)", NAMES.title("Missing mod: cloth_config"));
        assertEquals("Cloth Config API (cloth_config) is missing", ModNames.NONE.title("cloth_config is missing"));
        // not on the list: the ID, as before
        assertEquals("Missing mod: zzzlib", ModNames.NONE.title("Missing mod: zzzlib"));
        assertEquals("zzzlib is missing", ModNames.NONE.title("zzzlib is missing"));
        // its fix line names it too (the loader's screen and the window before loading)
        assertEquals("Install Cloth Config API (15 or newer), or remove Demo Gadgets.",
                ModNames.NONE.with("cloth_config is missing", "Install cloth_config (15 or newer), or remove Demo Gadgets."));
        assertEquals("Install zzzlib, or remove Demo Gadgets.",
                ModNames.NONE.with("zzzlib is missing", "Install zzzlib, or remove Demo Gadgets."));
        java.util.List<String> screen = checkengine.core.scan.IssueText.problems(List.of(new checkengine.core.scan.RootProblem(
                Finding.MISSING_DEPENDENCY, "cloth_config is missing", "", "Install cloth_config (15 or newer).", null,
                List.of("Demo Gadgets"), List.of(), List.of("cloth_config"))));
        assertTrue(screen.get(0).contains("Cloth Config API (cloth_config) is missing"), screen.get(0));
        assertTrue(screen.get(0).contains("Install Cloth Config API (15 or newer)."), screen.get(0));
    }

    @Test
    void gotItBeforeNamesStillHidesItAfter() {
        Finding raw = warning("jei and xaerominimap both change the same screen", null, "Remove one of them.");
        // saved by an older version: the key is the title with its IDs
        Quiet.gotIt(folder, List.of(raw));
        // the screen now shows names...
        assertEquals("Just Enough Items and Xaero's Minimap both change the same screen", NAMES.title(raw.title()));
        // ...but the next launch's finding is the same as before, so it stays hidden
        assertTrue(Quiet.toShow(folder, List.of(raw)).isEmpty());
        // and Got it on the screen saves the finding itself, not the shown copy
        Quiet.gotIt(folder, List.of(raw));
        assertTrue(Quiet.toShow(folder, List.of(raw)).isEmpty());
    }

    @Test
    void aModpackHideListEntryByIdStillMatches() {
        Finding raw = warning("jei and xaerominimap both change the same screen", null, null);
        PackInfo info = new PackInfo(null, null, 0, false, List.of("jei and xaerominimap"));
        assertTrue(info.hides(raw));
        assertTrue(info.visible(List.of(raw)).isEmpty());
    }

    @Test
    void theCliAnswerNamesItsModsAndKeepsItsCodeAndConfidence() {
        Finding main = new Finding(Finding.Severity.ERROR, "mod-crashed", "zapper crashed", null, "Update zapper.", List.of());
        Finding other = warning("Missing mod: balm", null, null);
        CrashTranslator.Explanation e = new CrashTranslator.Explanation("desc", null, List.of(main, other));
        CrashTranslator.Explanation named = e.named(NAMES);
        assertEquals("Zapper Plus (zapper) crashed", named.findings().get(0).title());
        assertEquals("Update Zapper Plus (zapper).", named.findings().get(0).fix());
        assertEquals("Missing mod: Balm (balm)", named.findings().get(1).title());
        assertEquals(e.confidence(), named.confidence());
        assertEquals("mod-crashed", named.findings().get(0).code());
        // --ids prints the answer as it is
        assertEquals("zapper crashed", e.findings().get(0).title());
    }

    @Test
    void anInstalledLibraryWhoseJarNameIsItsIdGetsTheBuiltInName() {
        // Architectury calls itself "Architectury": the same word as its ID, so the built-in list names it
        ModNames names = ModNames.of(Map.of("architectury", "Architectury", "omegaconfig", "Omega Config Architectury"));
        assertEquals("Architectury API is installed, but wasn't ready when a mod asked for it",
                names.title("architectury is installed, but wasn't ready when a mod asked for it"));
        assertEquals("Architectury API", names.shown("architectury"));
        assertEquals("Omega Config Architectury", names.shown("omegaconfig"));
        assertEquals("sodium", ModNames.of(Map.of("sodium", "Sodium")).shown("sodium"), "not on the list: stays as it was");
    }
}
