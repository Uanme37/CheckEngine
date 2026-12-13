package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The switches got plain names in 0.27. A file written for 0.26 or older must keep working, line for line. */
class SwitchRenameTest {
    /** New name -> the name up to 0.26. */
    private static final Map<String, String> NAMES = Map.of(
            "startup_check", "ignition",
            "crash_help", "mechanic",
            "join_help", "pit_pass",
            "find_the_bad_mod", "misfire",
            "removed_mods", "scrapyard",
            "maker_tools", "pit_crew");

    @TempDir
    Path game;

    @BeforeEach
    void folders() throws IOException {
        Files.createDirectories(game.resolve("config"));
    }

    private Modules file(String text) throws IOException {
        Files.writeString(game.resolve("config").resolve(PackInfo.FILE), text);
        return Modules.load(game);
    }

    @Test
    void everySwitchHasItsNewNameAndItsOldOne() {
        assertEquals(NAMES.size(), Modules.Part.values().length);
        for (Modules.Part p : Modules.Part.values()) assertEquals(NAMES.get(p.key()), p.oldKey(), p.key());
    }

    @Test
    void theNewNameSwitchesOff() throws IOException {
        for (Modules.Part p : Modules.Part.values()) {
            Modules m = file(p.key() + "=false\n");
            assertFalse(m.on(p), p.key());
            for (Modules.Part other : Modules.Part.values()) if (other != p) assertTrue(m.on(other), other.key());
            assertEquals(List.of(), m.unknownKeys(), p.key());
        }
    }

    @Test
    void theOldNameStillSwitchesOff() throws IOException {
        for (Modules.Part p : Modules.Part.values()) {
            Modules m = file(p.oldKey() + "=false\n");
            assertFalse(m.on(p), p.oldKey());
            for (Modules.Part other : Modules.Part.values()) if (other != p) assertTrue(m.on(other), other.key());
            assertEquals(List.of(), m.unknownKeys(), "an old name is not a typo: " + p.oldKey());
        }
    }

    @Test
    void anOldNameSetToTrueLeavesThePartOn() throws IOException {
        for (Modules.Part p : Modules.Part.values()) assertTrue(file(p.oldKey() + "=true\n").on(p), p.oldKey());
    }

    @Test
    void withBothNamesTheNewOneWins() throws IOException {
        for (Modules.Part p : Modules.Part.values()) {
            assertTrue(file(p.oldKey() + "=false\n" + p.key() + "=true\n").on(p), "new says on: " + p.key());
            assertTrue(file(p.key() + "=true\n" + p.oldKey() + "=false\n").on(p), "line order doesn't matter: " + p.key());
            Modules off = file(p.oldKey() + "=true\n" + p.key() + "=false\n");
            assertFalse(off.on(p), "new says off: " + p.key());
            assertEquals(List.of(), off.unknownKeys(), p.key());
        }
    }

    /** A new-name line the file's author left empty or misspelled the value of still decides: it means on. */
    @Test
    void aNewNameWithAnUnclearValueStillDecides() throws IOException {
        assertTrue(file("mechanic=false\ncrash_help=\n").on(Modules.Part.MECHANIC));
        assertTrue(file("mechanic=false\ncrash_help=flase\n").on(Modules.Part.MECHANIC));
    }

    @Test
    void theReportUsesTheNewNamesAndSaysWhenAnOldLineDidIt() throws IOException {
        String block = file("pit_crew=false\ncrash_help=false\n").reportBlock(List.of());
        assertTrue(block.contains("  maker_tools: OFF, set in the file as pit_crew ("), block);
        assertTrue(block.contains("  crash_help: OFF, set in the file ("), block);
        assertTrue(block.contains("  startup_check: on ("), block);
        for (String old : NAMES.values()) {
            if (!old.equals("pit_crew")) assertFalse(block.contains(old), old + " in:\n" + block);
        }
    }

    @Test
    void aRealTypoIsStillReported() throws IOException {
        Modules m = file("crash_helps=false\nmechanics=false\nstartup_check=false\n");
        assertEquals(List.of("crash_helps", "mechanics"), m.unknownKeys());
        assertTrue(m.on(Modules.Part.MECHANIC));
        assertFalse(m.on(Modules.Part.IGNITION));
    }

    @Test
    void theExampleShowsOnlyTheNewNamesWithACommentEach() {
        String example = PackInfo.EXAMPLE;
        for (Map.Entry<String, String> e : NAMES.entrySet()) {
            assertTrue(example.contains("\n" + e.getKey() + "=true\n"), e.getKey());
            assertTrue(example.contains("\n# " + e.getKey() + ": "), "a comment for " + e.getKey());
            assertFalse(example.contains(e.getValue()), "old name in the example: " + e.getValue());
        }
    }

    /** A whole file as a 0.26 modpack shipped it. */
    @Test
    void aFileWrittenForTheOldVersionBehavesAsBefore() throws IOException {
        Modules m = file("""
                pack_name=Demo Machines
                ignition=true
                mechanic=false
                pit_pass=true
                misfire=off
                scrapyard=true
                pit_crew=no
                """);
        assertTrue(m.on(Modules.Part.IGNITION));
        assertFalse(m.on(Modules.Part.MECHANIC));
        assertTrue(m.on(Modules.Part.PIT_PASS));
        assertFalse(m.on(Modules.Part.MISFIRE));
        assertTrue(m.on(Modules.Part.SCRAPYARD));
        assertFalse(m.on(Modules.Part.PIT_CREW));
        assertEquals(List.of(), m.unknownKeys());
    }
}
