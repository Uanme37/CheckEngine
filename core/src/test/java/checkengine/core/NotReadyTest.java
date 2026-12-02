package checkengine.core;

import static checkengine.core.TestJars.dep;
import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import checkengine.core.crash.NotReady;
import checkengine.core.model.Side;
import checkengine.core.scan.Finding;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A library that wasn't ready: the crash screen lists every installed mod that needs it, by name. */
class NotReadyTest {
    @TempDir
    Path pack;

    private Report scan() throws IOException {
        Path mods = Files.createDirectories(pack.resolve("mods"));
        neoMod("demolib", "1.0", null).writeTo(mods, "demolib-1.0.jar");
        neoMod("zapper", "2.0", dep("zapper", "demolib", "required", "[1,)", "BOTH")).writeTo(mods, "zapper-2.0.jar");
        neoMod("bridges", "1.1", dep("bridges", "demolib", "required", "[1,)", "BOTH")).writeTo(mods, "bridges.jar");
        neoMod("extras", "3.0", dep("extras", "demolib", "optional", "[1,)", "BOTH")).writeTo(mods, "extras.jar");
        neoMod("other", "1.0", null).writeTo(mods, "other.jar");
        return PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of()));
    }

    private static Finding answer(String title) {
        Finding f = new Finding(Finding.Severity.ERROR, "loading-issue", title, null, null, List.of());
        int notReady = title.indexOf(" is installed, but wasn't ready");
        return notReady < 0 ? f : f.kind("not-ready").about(title.substring(0, notReady));
    }

    @Test
    void listsEveryInstalledModThatNeedsIt() throws IOException {
        Report report = scan();
        assertEquals(List.of("Bridges", "Zapper"), NotReady.needing(report, "demolib"));
        Finding f = answer("demolib is installed, but wasn't ready when a mod asked for it (likely zapper)");
        assertEquals("demolib", NotReady.library(f));
        assertEquals("Mods in this modpack that need demolib (2): Bridges, Zapper", NotReady.line(f, report));
    }

    @Test
    void otherAnswersAndMissingScansAddNothing() throws IOException {
        Report report = scan();
        assertNull(NotReady.line(answer("Missing mod: demolib"), report));
        assertNull(NotReady.line(answer("demolib is installed, but wasn't ready when a mod asked for it"), null));
        assertNull(NotReady.line(answer("other is installed, but wasn't ready when a mod asked for it"), report));
    }

    @Test
    void onAScreenTheLibraryIsNamedLikeTheRestOfThePage() throws IOException {
        Report report = scan();
        Finding f = answer("demolib is installed, but wasn't ready when a mod asked for it (likely zapper)");
        assertEquals("Mods in this modpack that need Demo Library (2): Bridges, Zapper",
                NotReady.line(f, report, checkengine.core.scan.ModNames.of(java.util.Map.of("demolib", "Demo Library"))));
    }
}
