package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
 * 0.27 item 5, two fixes from the 0.26.0 test: Go back never switches a jar back on that was changed after the
 * modpack last worked, and "Nothing changed" is never said while changed mods are only "not kept".
 */
class GoBackChangedInPlaceTest {
    @TempDir
    Path game;

    private Path mods() throws Exception {
        return Files.createDirectories(game.resolve("mods"));
    }

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static final PackSnapshot WORKED = new PackSnapshot("2026-10-28T10:00", "1.21.1", "21.1.251", Map.of(
            "create", new PackSnapshot.Entry("Create", "6.0.3", "create-6.0.3.jar"),
            "oldie", new PackSnapshot.Entry("Oldie", "1.0", "oldie-1.0.jar")));

    /** The modpack that worked, saved the way the title screen does, closed normally, then settled. */
    private void goodLaunch() throws Exception {
        Path mods = mods();
        TestJars.neoMod("create", "6.0.3", null).writeTo(mods, "create-6.0.3.jar");
        TestJars.neoMod("oldie", "1.0", null).writeTo(mods, "oldie-1.0.jar");
        assertNull(GoodLaunch.save(game, ce(), WORKED));
        long saved = Files.getLastModifiedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE)).toMillis();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
    }

    @Test
    void aSwitchedOffJarThatIsStillTheOldOneIsSwitchedBackOn() throws Exception {
        goodLaunch();
        byte[] old = Files.readAllBytes(mods().resolve("oldie-1.0.jar"));
        Files.move(mods().resolve("oldie-1.0.jar"), mods().resolve("oldie-1.0.jar.disabled"));
        GoBack.Plan plan = GoBack.plan(game, ce());
        assertEquals(List.of("oldie-1.0.jar"), plan.restore().stream().map(GoBack.Restore::oldJar).toList());
        assertTrue(plan.notKept().isEmpty());
        assertTrue(GoBack.apply(game, ce(), plan).isEmpty());
        assertArrayEquals(old, Files.readAllBytes(mods().resolve("oldie-1.0.jar")));
    }

    @Test
    void aSwitchedOffJarReplacedByAnotherFileIsNotSwitchedBackOn() throws Exception {
        goodLaunch();
        byte[] old = Files.readAllBytes(mods().resolve("oldie-1.0.jar"));
        // the player switched it off, then a different build was dropped in under the same name
        Files.delete(mods().resolve("oldie-1.0.jar"));
        byte[] other = TestJars.neoMod("oldie", "1.0", null).with("changed.txt", "a different build").bytes();
        Files.write(mods().resolve("oldie-1.0.jar.disabled"), other);
        GoBack.Plan plan = GoBack.plan(game, ce());
        // the kept copy is still the old jar, so the old jar can come back: from the kept copy, not from the changed file
        assertEquals(List.of("oldie-1.0.jar"), plan.restore().stream().map(GoBack.Restore::oldJar).toList());
        assertTrue(GoBack.apply(game, ce(), plan).isEmpty());
        assertArrayEquals(old, Files.readAllBytes(mods().resolve("oldie-1.0.jar")), "the jar that worked is back");
        assertArrayEquals(other, Files.readAllBytes(mods().resolve("oldie-1.0.jar.disabled")), "the changed file is left alone");
    }

    @Test
    void aSwitchedOffJarOverwrittenInPlaceIsListedAsNotKept() throws Exception {
        goodLaunch();
        Path off = mods().resolve("oldie-1.0.jar.disabled");
        Files.move(mods().resolve("oldie-1.0.jar"), off);
        // written over in place: the kept copy is the same file on disk, so the old jar is gone for good
        byte[] other = TestJars.neoMod("oldie", "1.0", null).with("changed.txt", "a different build").bytes();
        Files.write(off, other, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING, java.nio.file.StandardOpenOption.WRITE);
        GoBack.Plan plan = GoBack.plan(game, ce());
        assertTrue(plan.restore().isEmpty(), "never 'put back' a jar that isn't the one that worked: " + plan.restore());
        assertEquals(List.of("Oldie 1.0"), plan.notKept());
        assertTrue(plan.isEmpty());
        assertTrue(GoBack.apply(game, ce(), plan).isEmpty());
        assertFalse(Files.exists(mods().resolve("oldie-1.0.jar")), "not switched back on");
        assertArrayEquals(other, Files.readAllBytes(off));
    }

    @Test
    void nothingChangedIsOnlySaidWhenNothingChanged() {
        GoBack.Plan none = new GoBack.Plan(List.of(), List.of(), List.of(), List.of(), null, "2026-10-28T10:00");
        assertEquals(1, none.nothingLines().size());
        assertTrue(none.nothingLines().get(0).startsWith("Nothing changed since the modpack last worked"));
        GoBack.Plan notKept = new GoBack.Plan(List.of(), List.of(), List.of("Oldie 1.0", "Create 6.0.3"), List.of(), null, "2026-10-28T10:00");
        assertTrue(notKept.isEmpty());
        String said = String.join("\n", notKept.nothingLines());
        assertFalse(said.contains("Nothing changed"), said);
        assertTrue(said.contains("Oldie 1.0: old version not kept") && said.contains("Create 6.0.3: old version not kept"), said);
    }
}
