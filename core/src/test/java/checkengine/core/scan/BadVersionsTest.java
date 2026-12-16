package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.30: mod versions the modpack's maker lists as bad give a warning with the maker's reason, and never stop the game. */
class BadVersionsTest {
    @TempDir
    Path game;

    private Report scan(String makersFile) throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("demomachines", "2.4.0", null).writeTo(mods, "demomachines-2.4.0.jar");
        TestJars.neoMod("demolib", "1.0", null).writeTo(mods, "demolib-1.0.jar");
        if (makersFile != null) {
            Files.createDirectories(game.resolve("config"));
            Files.writeString(game.resolve("config").resolve(PackInfo.FILE), makersFile);
        }
        return PackScanner.scan(mods, ScanOptions.of(checkengine.core.model.Side.CLIENT));
    }

    private static List<Finding> bad(Report r) {
        return r.findings().stream().filter(f -> f.code().equals(BadVersions.CODE)).toList();
    }

    @Test
    void theListedVersionGetsAWarningWithTheMakersReason() throws Exception {
        List<Finding> found = bad(scan("bad_version.1=demomachines, 2.4.0, crashes when a world opens\n"));
        assertEquals(1, found.size());
        Finding f = found.get(0);
        assertEquals(Finding.Severity.WARNING, f.severity(), "a warning: the game still loads");
        assertEquals("Known bad version: Demomachines 2.4.0", f.title());
        assertEquals("The modpack's maker lists Demomachines 2.4.0 as a version that breaks this modpack.", f.detail());
        assertEquals("The modpack's maker says: crashes when a world opens. Use another version of Demomachines, "
                + "or ask the modpack's maker which one.", f.fix(), "the warnings screen shows the title and the fix: the reason is there");
        assertEquals(List.of("demomachines-2.4.0.jar"), f.files());
        assertEquals("bad-version:demomachines", f.key());
    }

    @Test
    void anotherVersionOrAnotherModIsLeftAlone() throws Exception {
        assertTrue(bad(scan("bad_version.1=demomachines, 2.4.1, x\nbad_version.2=otherthing, 2.4.0, y\n")).isEmpty());
    }

    @Test
    void withoutTheMakersFileOrLineNothingIsSaid() throws Exception {
        assertTrue(bad(scan(null)).isEmpty(), "Check Engine has no list of its own");
        assertTrue(bad(scan("pack_name=Demo Realms\n")).isEmpty());
    }

    @Test
    void aStarMatchesWhatStartsWithIt() throws Exception {
        assertEquals(1, bad(scan("bad_version.a=DemoMachines, 2.4.*\n")).size(), "no reason given is fine, and the ID's capitals don't matter");
        assertFalse(new BadVersions.Entry("demomachines", "2.4.*", null).matches("2.5.0"));
        assertTrue(new BadVersions.Entry("demomachines", "2.4.0", null).matches("2.4.0"));
        assertFalse(new BadVersions.Entry("demomachines", "2.4.0", null).matches("2.4.01"));
    }

    @Test
    void aLineWithoutAVersionIsSkippedAndALongReasonIsCut() {
        Properties p = new Properties();
        p.setProperty("bad_version.1", "demomachines");
        p.setProperty("bad_version.2", "demomachines, 2.4.0, " + "x".repeat(400));
        p.setProperty("support_link", "https://example.com");
        List<BadVersions.Entry> list = BadVersions.read(p);
        assertEquals(1, list.size());
        assertTrue(list.get(0).why().length() <= 170, "one line, not a page");
    }

    @Test
    void theExampleFileExplainsTheLine() {
        assertTrue(PackInfo.EXAMPLE.contains("bad_version.1"));
    }

    @Test
    void aBadVersionLineIsNotCalledATypo() throws Exception {
        scan("bad_version.1=demomachines, 2.4.0, crashes when a world opens\nbad_version.2=demolib, 0.9\n");
        assertEquals(List.of(), Modules.load(game).unknownKeys(), "the report must not say 'not understood, check the spelling'");
        Files.writeString(game.resolve("config").resolve(PackInfo.FILE), "bad_versoin.1=demomachines, 2.4.0\n");
        assertEquals(List.of("bad_versoin.1"), Modules.load(game).unknownKeys(), "a real typo is still said");
    }
}
