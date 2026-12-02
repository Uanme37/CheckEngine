package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Finding;
import checkengine.core.scan.ModNames;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A fix line shows the name of every mod it was built with, also a mod that isn't the one in the headline; and a page
 * has one name per mod: the jar's own when a jar of it was ever seen, the built-in list only when not.
 */
class FixNamesTest {
    private static final String MISSING_LIB = """
            ---- Minecraft Crash Report ----
            Time: 2026-10-08 12:30:00
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed

            -- Mod loading issue for: demomachines --
            Details:
            	Mod file: /C:/x/mods/demomachines-2.0.jar
            	Failure message: Mod demomachines requires demolib 1.1.3 or above
            		Currently, demolib is not installed

            -- System Details --
            """;

    private static final ModNames NAMES = ModNames.of(Map.of("demomachines", "Demo Machines", "demolib", "Demo Lib",
            "demogadgets", "Demo Gadgets"));

    /** Seen in a modpack test: "Install Cloth Config v15 API (15.0.0 or above), or remove moreculling." */
    @Test
    void theFixNamesTheModThatIsNotInTheHeadlineToo() {
        Finding f = CrashTranslator.translate(MISSING_LIB).findings().get(0);
        assertEquals("Missing mod: demolib", f.title(), "the headline is about the library only");
        assertTrue(f.mods().containsAll(List.of("demomachines", "demolib")), "the sentence remembers both mods: " + f.mods());
        Finding shown = NAMES.show(f, List.of());
        assertTrue(shown.fix().startsWith("Install Demo Lib (") && shown.fix().endsWith(", or remove Demo Machines."), shown.fix());
        assertFalse(shown.fix().contains("demomachines") || shown.detail().contains("demomachines"), shown.detail());
        assertEquals(f.key(), shown.key(), "what is saved on disk still goes by the IDs");
    }

    /** Only the mods that were passed in are renamed: a word that merely looks like an installed mod's ID stays. */
    @Test
    void namesComeFromTheModsPassedInNotFromSearchingTheText() {
        Finding f = new Finding(Finding.Severity.ERROR, "demo", "Demo problem", "It broke.",
                "Update demomachines. The file demogadgets was left alone.", List.of()).naming("demomachines");
        assertEquals("Update Demo Machines. The file demogadgets was left alone.", NAMES.show(f, List.of()).fix());
    }

    @Test
    void severalModsNeedingOneLibraryKeepAllTheirNames() {
        Finding a = new Finding(Finding.Severity.ERROR, Finding.MISSING_DEPENDENCY, "Missing mod: demolib",
                "demomachines needs demolib.", "Install demolib, or remove demomachines.", List.of()).naming("demolib", "demomachines");
        Finding again = a.naming("demogadgets").naming("demolib");
        assertEquals(List.of("demolib", "demomachines", "demogadgets"), again.mods(), "each mod once, in the order given");
    }

    /**
     * Seen in a modpack test: the headline said "Cloth Config API", the Changed list under it "Cloth Config v15 API".
     * A removed mod is called what its own jar called it; the built-in list is for mods no jar was seen of.
     */
    @Test
    void aRemovedModKeepsItsJarsNameEverywhereOnThePage() {
        Changes changes = new Changes("2026-11-27T20:25", List.of(
                new Changes.Change(Changes.Type.REMOVED, "cloth_config", "Cloth Config v15 API", "15.0.140", null, "cloth-config-15.0.140.jar")));
        ModNames names = ModNames.NONE.remembering(changes);
        assertEquals("Cloth Config v15 API (cloth_config) is missing", names.title("cloth_config is missing"));
        assertEquals("Install Cloth Config v15 API (15.0.0 or newer), or remove Demo Machines.",
                names.with("cloth_config is missing", "Install cloth_config (15.0.0 or newer), or remove Demo Machines."));
        // no jar ever seen: the built-in list
        assertEquals("Cloth Config API (cloth_config) is missing", ModNames.NONE.title("cloth_config is missing"));
        assertEquals("Cloth Config API (cloth_config) is missing", ModNames.NONE.remembering(null).title("cloth_config is missing"));
    }

    /** A mod that is installed goes by its installed jar's name, whatever the last working launch called it. */
    @Test
    void anInstalledJarsNameWinsOverARememberedOne() {
        Changes changes = new Changes("2026-11-27T20:25", List.of(
                new Changes.Change(Changes.Type.UPDATED, "demolib", "Demo Lib Classic", "1.0", "1.2", "demolib-1.2.jar")));
        Finding f = new Finding(Finding.Severity.ERROR, "demo", "Demo problem", null, "Update demolib.", List.of()).naming("demolib");
        assertEquals("Update Demo Lib.", NAMES.remembering(changes).show(f, List.of()).fix());
    }
}
