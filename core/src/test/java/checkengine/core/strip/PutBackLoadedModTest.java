package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import checkengine.core.TestJars;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Put it back while the game holds a mod's file open (NeoForge 26.1 on Windows keeps every loaded jar locked): the
 * mod is switched off at the next start, the way Go back does it, and the result says so by the mod's name. It never
 * reads as "all back" while a mod is still on. The lock is made the way the game makes it: the file is held open.
 */
class PutBackLoadedModTest {
    @TempDir
    Path game;

    private Path mods() throws Exception {
        return Files.createDirectories(game.resolve("mods"));
    }

    private Path ce() throws Exception {
        return Files.createDirectories(game.resolve("checkengine"));
    }

    private void record(String in, String off, String on, String... more) throws Exception {
        List<String> lines = new java.util.ArrayList<>(List.of("in=" + in, "off=" + off, "on=" + on,
                "time=2026-12-13T10\\:21\\:00"));
        lines.addAll(List.of(more));
        Files.write(ce().resolve(GoBack.FILE), lines);
    }

    private List<String> names() throws Exception {
        try (var s = Files.list(mods())) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    /** Opens the file the way a running game holds a loaded jar. Skips the test where that doesn't lock it. */
    private RandomAccessFile heldOpen(Path jar) throws Exception {
        RandomAccessFile held = new RandomAccessFile(jar.toFile(), "r");
        boolean locked;
        try {
            Path probe = jar.resolveSibling(jar.getFileName() + ".probe");
            Files.move(jar, probe);
            Files.move(probe, jar);
            locked = false;
        } catch (java.io.IOException e) {
            locked = true;
        }
        if (!locked) held.close();
        assumeTrue(locked, "an open file can still be renamed on this system: nothing to test here");
        return held;
    }

    @Test
    void aLoadedModIsSwitchedOffAtTheNextStartAndTheResultSaysSo() throws Exception {
        TestJars.neoMod("demomobs", "1.0", null).writeTo(mods(), "demomobs-1.0.jar");
        TestJars.neoMod("demoshiny", "1.0", null).writeTo(mods(), "demoshiny-1.0.jar.disabled");
        record("", "demoshiny-1.0.jar", "demomobs-1.0.jar");

        GoBack.PutBackResult done;
        try (RandomAccessFile game = heldOpen(mods().resolve("demomobs-1.0.jar"))) {
            done = GoBack.putBackNow(this.game, ce());
            assertEquals(List.of("demomobs-1.0.jar", "demoshiny-1.0.jar"), names(), "the loaded mod is still on");
        }

        assertEquals(List.of("Switched back on: Demoshiny"), done.now());
        assertEquals(List.of("Switches off at the next start: Demomobs"), done.nextStart());
        assertEquals(List.of(), done.left());
        assertFalse(done.complete(), "a mod is still on: this is not 'back to how you had it'");
        assertEquals(List.of("demomobs-1.0.jar"), Files.readAllLines(ce().resolve(StripMine.PENDING_FILE)));
        assertFalse(GoBack.done(ce()), "nothing is left for a second Put it back");

        // the next start, before the loader opens the mods folder
        assertEquals(List.of(), StripMine.applyPending(mods()));
        assertEquals(List.of("demomobs-1.0.jar.disabled", "demoshiny-1.0.jar"), names());
    }

    @Test
    void anOldVersionGoBackPlacedThatIsLoadedIsSwitchedOffAtTheNextStartToo() throws Exception {
        TestJars.neoMod("democreate", "6.0.3", null).writeTo(mods(), "democreate-6.0.3.jar");
        record("democreate-6.0.3.jar", "", "",
                "placed.democreate-6.0.3.jar=" + GoBack.sha256(mods().resolve("democreate-6.0.3.jar")));

        GoBack.PutBackResult done;
        try (RandomAccessFile game = heldOpen(mods().resolve("democreate-6.0.3.jar"))) {
            done = GoBack.putBackNow(this.game, ce());
        }

        assertEquals(List.of(), done.now());
        assertEquals(List.of("Switches off at the next start: Democreate"), done.nextStart());
        assertFalse(done.complete());
        StripMine.applyPending(mods());
        assertEquals(List.of("democreate-6.0.3.jar.disabled"), names());
    }

    @Test
    void aLoadedModWhoseSwitchedOffNameIsTakenStaysOnTheRecordAndIsNamed() throws Exception {
        TestJars.neoMod("demomobs", "1.0", null).writeTo(mods(), "demomobs-1.0.jar");
        TestJars.neoMod("demomobs", "2.0", null).writeTo(mods(), "demomobs-1.0.jar.disabled");
        record("", "", "demomobs-1.0.jar");

        GoBack.PutBackResult done;
        try (RandomAccessFile game = heldOpen(mods().resolve("demomobs-1.0.jar"))) {
            done = GoBack.putBackNow(this.game, ce());
        }

        assertEquals(List.of("Not changed: Demomobs"), done.left());
        assertEquals(List.of(), done.nextStart());
        assertFalse(done.complete());
        assertTrue(GoBack.done(ce()), "still on record");
        assertFalse(Files.exists(ce().resolve(StripMine.PENDING_FILE)));
    }

    @Test
    void withNothingHeldOpenEverythingChangesNowAndItIsComplete() throws Exception {
        TestJars.neoMod("demomobs", "1.0", null).writeTo(mods(), "demomobs-1.0.jar");
        TestJars.neoMod("demoshiny", "1.0", null).writeTo(mods(), "demoshiny-1.0.jar.disabled");
        record("", "demoshiny-1.0.jar", "demomobs-1.0.jar");

        GoBack.PutBackResult done = GoBack.putBackNow(game, ce());

        assertEquals(List.of("Switched off: Demomobs", "Switched back on: Demoshiny"), done.now());
        assertTrue(done.complete());
        assertEquals(List.of("demomobs-1.0.jar.disabled", "demoshiny-1.0.jar"), names());
        assertFalse(Files.exists(ce().resolve(StripMine.PENDING_FILE)));
    }
}
