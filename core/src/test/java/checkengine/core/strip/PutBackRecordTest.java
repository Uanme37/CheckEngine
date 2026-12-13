package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.PackSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Put it back only offers what it would really do, and an old Go back record does not stay forever (0.27): the
 * screen's lines come from the mods folder as it is, a record where nothing can move is set aside, and so is a record
 * the player has moved on from (mods changed after that Go back, then a start that worked). Set aside = renamed.
 */
class PutBackRecordTest {
    @TempDir
    Path game;

    private Path mods() throws Exception {
        return Files.createDirectories(game.resolve("mods"));
    }

    private Path ce() throws Exception {
        return Files.createDirectories(game.resolve("checkengine"));
    }

    /** A record as 0.26.0 wrote it: no list of the jars that were on after Go back. */
    private void oldRecord(String in, String off, String on) throws Exception {
        Files.writeString(ce().resolve(GoBack.FILE), String.join("\n",
                "#Check Engine: what Go back did (Put it back undoes it)",
                "in=" + in,
                "off=" + off,
                "on=" + on,
                "placed.demofiller01-0.9.0.jar=d783e6972c9b05775a2844298ad10d0181dda5596f05785a84c94d26a18847a4",
                "time=2026-12-01T21\\:46\\:59", ""));
    }

    private void mod(String id, String file) throws Exception {
        TestJars.neoMod(id, "1.0", null).writeTo(mods(), file);
    }

    private List<String> names(Path folder) throws Exception {
        try (var s = Files.list(folder)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private List<String> setAside() throws Exception {
        return names(ce()).stream().filter(n -> n.startsWith(GoBack.RETIRED)).toList();
    }

    /** The title screen of a launch with these mods, and the normal close after it. */
    private void titleThenClose() throws Exception {
        assertNull(GoodLaunch.save(game, ce(), new PackSnapshot("2026-12-13T10:00", "1.21.1", "21.1.251", Map.of())));
        long saved = Files.getLastModifiedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE)).toMillis();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
    }

    @Test
    void theScreenListsByModNameOnlyWhatWouldMove() throws Exception {
        mod("demovents", "demovents-2.1.1.jar");
        mod("demodelight", "demodelight-1.6.jar");
        mod("demomobs", "demomobs-2.2.2.jar");
        TestJars.neoMod("demoshiny", "1.0", null).writeTo(mods(), "demoshiny-1.0.jar.disabled");
        // two old versions that are gone, one switched-off jar that is on again, one that is still off, two mods on
        oldRecord("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demoshiny-1.0.jar",
                "demodelight-1.6.jar|demomobs-2.2.2.jar");

        assertEquals(List.of("Switch off: Demodelight", "Switch off: Demomobs", "Switch back on: Demoshiny"),
                GoBack.putBackLines(game, ce()));
        assertEquals("Switch 1 mod back on, switch off the 2 mods Go back brought back (Go back ran 1 Dec 21:46)",
                GoBack.undoSummary(ce()));
        // the lines say what happens
        GoBack.putBack(game, ce());
        assertEquals(List.of("demodelight-1.6.jar.disabled", "demomobs-2.2.2.jar.disabled", "demoshiny-1.0.jar",
                "demovents-2.1.1.jar"), names(mods()));
    }

    @Test
    void aJarThatIsNoLongerTheFileGoBackPlacedIsNotListed() throws Exception {
        Files.writeString(mods().resolve("demofiller01-0.9.0.jar"), "another file of that name");
        oldRecord("demofiller01-0.9.0.jar", "", "");

        assertEquals(List.of(), GoBack.putBackLines(game, ce()));
        assertNull(GoBack.undoSummary(ce()), "nothing to offer: no button");
    }

    @Test
    void pressingItWhenNothingCanMoveChangesNothingAndTheStartStillCounts() throws Exception {
        mod("demovents", "demovents-2.1.1.jar");
        oldRecord("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demofiller01-0.8.0.jar", "");
        titleThenClose();

        assertTrue(GoBack.putBack(game, ce()).isEmpty());

        assertEquals(List.of("demovents-2.1.1.jar"), names(mods()));
        assertFalse(Files.exists(ce().resolve(GoodLaunch.CHANGED)), "nothing changed on disk, so nothing says it did");
        assertFalse(GoBack.done(ce()));
        assertEquals(1, setAside().size(), "the record is renamed, not deleted");
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()), "this start counts as one that worked");
    }

    @Test
    void aRecordWhereNothingCanMoveIsSetAsideAtTheNextStart() throws Exception {
        mod("demovents", "demovents-2.1.1.jar");
        oldRecord("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demofiller01-0.8.0.jar", "");

        GoodLaunch.settle(game, ce()); // what every start does first

        assertFalse(GoBack.done(ce()));
        assertEquals(1, setAside().size());
        assertEquals(List.of("demovents-2.1.1.jar"), names(mods()));
    }

    @Test
    void anOldRecordIsSetAsideOnceTheModsChangedAndTheGameThenStartedFine() throws Exception {
        mod("demovents", "demovents-2.1.1.jar");
        mod("demodelight", "demodelight-1.6.jar");
        mod("demomobs", "demomobs-2.2.2.jar");
        // Go back switched demovents off: it is on again, so the mods are not as Go back left them
        oldRecord("", "demovents-2.1.1.jar", "demodelight-1.6.jar|demomobs-2.2.2.jar");
        assertTrue(GoBack.movedOn(game, ce()));

        GoodLaunch.settle(game, ce());
        assertTrue(GoBack.done(ce()), "not yet: no start has worked with the changed mods");
        titleThenClose();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));

        assertFalse(GoBack.done(ce()));
        assertNull(GoBack.undoSummary(ce()));
        assertEquals(1, setAside().size());
        assertEquals(List.of("demodelight-1.6.jar", "demomobs-2.2.2.jar", "demovents-2.1.1.jar"), names(mods()),
                "the mods are untouched");
    }

    @Test
    void aStartThatWasKilledDoesNotSetTheRecordAside() throws Exception {
        mod("demovents", "demovents-2.1.1.jar");
        mod("demomobs", "demomobs-2.2.2.jar");
        oldRecord("", "demovents-2.1.1.jar", "demomobs-2.2.2.jar");
        assertNull(GoodLaunch.save(game, ce(), new PackSnapshot("2026-12-13T10:00", "1.21.1", "21.1.251", Map.of())));
        // no normal close

        assertEquals(GoodLaunch.Result.UNFINISHED, GoodLaunch.settle(game, ce()));

        assertTrue(GoBack.done(ce()));
    }

    @Test
    void aNewRecordStaysWhileTheModsAreAsGoBackLeftThemAndGoesOnceTheyChange() throws Exception {
        mod("demobase", "demobase-1.0.jar");
        assertNull(GoodLaunch.save(game, ce(), new PackSnapshot("2026-12-10T10:00", "1.21.1", "21.1.251", Map.of(
                "demobase", new PackSnapshot.Entry("Demobase", "1.0", "demobase-1.0.jar")))));
        long saved = Files.getLastModifiedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE)).toMillis();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
        mod("demonew", "demonew-1.0.jar");
        GoBack.apply(game, ce(), GoBack.plan(game, ce()));
        assertEquals(List.of("demobase-1.0.jar", "demonew-1.0.jar.disabled"), names(mods()));
        Files.deleteIfExists(ce().resolve(GoodLaunch.CHANGED)); // the next start has read it

        // the game starts fine with the mods as Go back left them, twice
        for (int i = 0; i < 2; i++) {
            assertFalse(GoBack.movedOn(game, ce()));
            titleThenClose();
            assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
            assertTrue(GoBack.done(ce()), "Put it back is still offered, start " + i);
        }
        assertEquals(List.of("Switch back on: Demonew"), GoBack.putBackLines(game, ce()));

        // then the player adds a mod, and the game starts fine with it
        mod("demoextra", "demoextra-1.0.jar");
        assertTrue(GoBack.movedOn(game, ce()));
        titleThenClose();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));

        assertFalse(GoBack.done(ce()));
        assertEquals(1, setAside().size());
        assertEquals(List.of("demobase-1.0.jar", "demoextra-1.0.jar", "demonew-1.0.jar.disabled"), names(mods()),
                "the mods are untouched");
    }

    @Test
    void aJarTheGameStillHoldsOpenCountsAsSomethingToPutBack() throws Exception {
        // NeoForge 26.1: Go back could not rename the new jar yet, it is switched off at the next start
        mod("demonew", "demonew-1.0.jar");
        oldRecord("", "demonew-1.0.jar", "");
        Files.writeString(ce().resolve(StripMine.PENDING_FILE), "demonew-1.0.jar\n");

        assertEquals(List.of("Switch back on: Demonew"), GoBack.putBackLines(game, ce()));
        assertFalse(GoBack.movedOn(game, ce()), "Go back's own work is still waiting");
        GoodLaunch.settle(game, ce());
        assertTrue(GoBack.done(ce()), "not set aside");
    }
}
