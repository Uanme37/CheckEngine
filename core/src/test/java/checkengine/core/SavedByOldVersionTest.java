package checkengine.core;

import static checkengine.core.TestJars.dep;
import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.model.Side;
import checkengine.core.scan.Finding;
import checkengine.core.scan.FixedProblems;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.Quiet;
import checkengine.core.scan.ScanOptions;
import checkengine.core.scan.WarningLog;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Saved choices match on a key (kind of warning plus mod ID), never on a sentence. The files in
 * src/test/resources/written-by-0.25.1 were written by the released 0.25.1 code for the modpack built here: the player
 * hid the duplicate mod and the two minimaps, and left the zip file warning showing.
 */
class SavedByOldVersionTest {
    @TempDir
    Path game;
    Path ce;

    @BeforeEach
    void anUpdatedPlayer() throws IOException {
        ce = Files.createDirectories(game.resolve("checkengine"));
        for (String name : List.of("seen-warnings.txt", "last-problems.txt", "warning-log.properties")) {
            try (InputStream in = getClass().getResourceAsStream("/written-by-0.25.1/" + name)) {
                assertNotNull(in, name);
                Files.copy(in, ce.resolve(name));
            }
        }
    }

    private List<Finding> scan(boolean withZip) throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        neoMod("demotools", "1.0", null).writeTo(mods, "demotools-1.0.jar");
        neoMod("demotools", "2.0", null).writeTo(mods, "demotools-2.0.jar");
        neoMod("xaerominimap", "1.0", null).writeTo(mods, "xaerominimap-1.0.jar");
        neoMod("journeymap", "1.0", null).writeTo(mods, "journeymap-1.0.jar");
        neoMod("zapper", "2.0", dep("zapper", "demolib", "required", "[1,)", "BOTH")).writeTo(mods, "zapper-2.0.jar");
        Path zip = mods.resolve("shaders-pack.zip");
        if (withZip) Files.write(zip, new byte[] {80, 75, 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        else Files.deleteIfExists(zip);
        return PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of())).findings().stream()
                .filter(f -> f.severity() != Finding.Severity.INFO).toList();
    }

    /** Every title in other words, as a rename or a translation would do. */
    private static List<Finding> reworded(List<Finding> findings) {
        return findings.stream().map(f -> f.reworded("Neu: " + f.code(), "anders", "anders")).toList();
    }

    private static List<String> codes(List<Finding> findings) {
        return findings.stream().map(Finding::code).toList();
    }

    @Test
    void everyWarningHasItsOwnKeyAndNoKeyIsASentence() throws IOException {
        List<Finding> found = scan(true);
        assertEquals(List.of("missing-dependency:demolib", "duplicate-mod:demotools",
                "same-job-mods:xaerominimap+journeymap", "stray-file:shaders-pack.zip"),
                found.stream().map(Finding::key).toList());
        assertEquals(found.size(), new HashSet<>(found.stream().map(Finding::key).toList()).size());
        assertEquals(found.stream().map(Finding::key).toList(), reworded(found).stream().map(Finding::key).toList());
    }

    @Test
    void aFileWrittenBy0251StillHidesTheSameWarnings() throws IOException {
        byte[] oldFile = Files.readAllBytes(ce.resolve("seen-warnings.txt"));
        List<Finding> shown = Quiet.toShow(ce, scan(true));
        assertEquals(List.of("missing-dependency", "stray-file"), codes(shown));
        assertEquals(List.of("duplicate-mod:demotools", "same-job-mods:xaerominimap+journeymap"),
                Files.readAllLines(ce.resolve("hidden-warnings.txt")));
        assertArrayEquals(oldFile, Files.readAllBytes(ce.resolve("seen-warnings.txt")), "the old file is left alone");
        // and from then on the old file plays no part
        Files.delete(ce.resolve("seen-warnings.txt"));
        assertEquals(List.of("missing-dependency", "stray-file"), codes(Quiet.toShow(ce, scan(true))));
    }

    @Test
    void theyStayHiddenWhenTheSentencesChangeOnUpdateDayOrLater() throws IOException {
        // update day: the new version already words every title differently
        assertEquals(List.of("missing-dependency", "stray-file"), codes(Quiet.toShow(ce, reworded(scan(true)))));
        // later: reworded again (another language), nothing comes back
        List<Finding> again = scan(true).stream().map(f -> f.reworded("Encore: " + f.code(), "x", "x")).toList();
        assertEquals(List.of("missing-dependency", "stray-file"), codes(Quiet.toShow(ce, again)));
    }

    @Test
    void dontShowAgainStillForgetsAWarningThatWentAway() throws IOException {
        Quiet.toShow(ce, scan(true));
        List<Finding> noMinimaps = scan(true).stream().filter(f -> !f.code().equals("same-job-mods")).toList();
        Quiet.toShow(ce, noMinimaps);
        assertEquals(List.of("missing-dependency", "same-job-mods", "stray-file"), codes(Quiet.toShow(ce, scan(true))),
                "gone and back: it shows again");
    }

    @Test
    void theFixedToastSaysNothingOnUpdateDayAndTheRightThingAfter() throws IOException {
        assertEquals(List.of(), FixedProblems.update(ce, reworded(scan(true))), "nothing was fixed by updating");
        assertEquals(List.of("Neu: stray-file"), FixedProblems.update(ce, reworded(scan(false))));
        assertEquals(List.of(), FixedProblems.update(ce, reworded(scan(false))), "said once");
    }

    @Test
    void theFixedToastStillWorksStraightFromTheOldFile() throws IOException {
        assertEquals(List.of("Zip file in mods folder: shaders-pack.zip"), FixedProblems.update(ce, scan(false)));
    }

    @Test
    void theWarningsLogKeepsItsDatesAndTakesTodaysWords() throws IOException {
        List<WarningLog.Entry> log = WarningLog.update(ce, reworded(scan(true)), "2026-11-29T09:00");
        assertEquals(4, log.size());
        for (WarningLog.Entry e : log) {
            assertTrue(e.stillThere(), e.title());
            assertEquals("2026-11-20T18:02", e.firstSeen(), e.title());
            assertTrue(e.title().startsWith("Neu: "), e.title());
            assertFalse(e.key().contains(" "), e.key());
        }
        log = WarningLog.update(ce, reworded(scan(false)), "2026-11-30T09:00");
        assertEquals(4, log.size());
        assertEquals(List.of("Neu: stray-file"), log.stream().filter(e -> !e.stillThere()).map(WarningLog.Entry::title).toList());
    }

    private boolean hides(String entry, Finding f) throws IOException {
        Path config = Files.createDirectories(game.resolve("config"));
        Files.writeString(config.resolve("checkengine-pack.properties"), "hide_warnings=" + entry + "\n");
        return PackInfo.load(game).hides(f);
    }

    @Test
    void aMakersHideEntryMatchesByOldTitleByIdByKeyAndByKind() throws IOException {
        Finding duplicate = scan(true).stream().filter(f -> f.code().equals("duplicate-mod")).findFirst().orElseThrow();
        Finding minimaps = scan(true).stream().filter(f -> f.code().equals("same-job-mods")).findFirst().orElseThrow();
        for (Finding f : List.of(duplicate, reworded(List.of(duplicate)).get(0))) {
            assertTrue(hides("Duplicate mod: Demotools", f), "old title, " + f.title());
            assertTrue(hides("duplicate mod", f), "words from the old title, " + f.title());
            assertTrue(hides("demotools", f), "mod ID, " + f.title());
            assertTrue(hides("duplicate-mod:demotools", f), "key, " + f.title());
            assertTrue(hides("duplicate-mod", f), "kind, " + f.title());
            assertFalse(hides("journeymap", f), "another mod's ID, " + f.title());
            assertFalse(hides("duplicate-mod:journeymap", f), "another mod's key, " + f.title());
        }
        Finding other = reworded(List.of(minimaps)).get(0);
        assertTrue(hides("2 minimaps", other), "old title");
        assertTrue(hides("journeymap", other), "one of its two mod IDs");
        assertTrue(hides("xaerominimap", other), "the other one");
        assertFalse(hides("demotools", other));
    }
}
