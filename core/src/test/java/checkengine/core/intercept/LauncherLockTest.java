package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import checkengine.core.scan.Launcher;
import checkengine.core.strip.GoBack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: in Modrinth App, FTB App and ATLauncher (until a hands-on test passes there) the fixes that rename or move jars
 * that make a NEW change are not offered: Go back, Find the Bad Mod, switching a mod off. One plain line says so
 * instead, and a search over configs (no jar moves) stays. Undoing what Check Engine changed earlier (Put it back, the
 * join fix's Undo) is offered there too, with one line saying the launcher is untested. In CurseForge and Prism
 * Launcher all of it stays as it was.
 */
class LauncherLockTest {
    private static final List<Launcher> UNTESTED = List.of(Launcher.MODRINTH, Launcher.FTB, Launcher.ATLAUNCHER);

    @TempDir
    Path game;

    @AfterEach
    void forget() {
        System.clearProperty(Launcher.PROPERTY);
    }

    private static LaunchIntercept.Message withEveryFix() {
        return new LaunchIntercept.Message(LaunchIntercept.Level.MAY_FAIL, List.of("Demo Mobs stopped the game"), List.of(),
                List.of(), List.of("Go back to when it worked."), null, () -> { }, 12, () -> false, null,
                List.of("Switch off: Demo Mobs"), null, false, null, null, List.of());
    }

    /** A Go back on record that Put it back could undo, and a join fix that Undo could undo. */
    private Path ceWithUndos() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods")), ce = Files.createDirectories(game.resolve("checkengine"));
        TestJars.neoMod("demomobs", "1.0", null).writeTo(mods, "demomobs-2.2.2.jar");
        Files.writeString(ce.resolve(GoBack.FILE), String.join("\n", "#Check Engine: what Go back did (Put it back undoes it)",
                "in=", "off=", "on=demomobs-2.2.2.jar", "time=2026-12-01T21\\:46\\:59", ""));
        Path extra = TestJars.neoMod("demoextra", "1.0", "").writeTo(mods, "demoextra-1.0.jar");
        JoinFix.apply(JoinFix.plan(List.of(new Failure("demoextra:main", Kind.MISSING_ON_SERVER, "")),
                Map.of("demoextra", extra), Map.of("demoextra", "Demo Extra")), mods, ce);
        return ce;
    }

    @Test
    void inTheThreeUntestedLaunchersNoFixMovesAJarAndOneLineSaysSo() throws Exception {
        Path ce = ceWithUndos(), mods = game.resolve("mods");
        for (Launcher l : UNTESTED) {
            System.setProperty(Launcher.PROPERTY, l.name());
            String line = "Check Engine can't switch mods on or off in " + l.shown() + " yet. You can do it in the launcher yourself.";
            LaunchIntercept.Message m = LaunchIntercept.forLauncher(withEveryFix());
            assertNull(m.stripMine(), l + ": Find the Bad Mod");
            assertNull(m.goBackRun(), l + ": Go back");
            assertTrue(m.goBack().isEmpty(), l + ": Go back's list");
            assertEquals(line, m.fixes().get(m.fixes().size() - 1), l.name());
            assertEquals(1, m.fixes().stream().filter(line::equals).count(), "said once");
            // undoing an earlier change is still offered, with its own line
            assertNotNull(GoBack.undoSummary(ce), l + ": Put it back");
            assertTrue(JoinFix.canUndo(mods, ce, List.of()), l + ": Undo the join fix");
            assertEquals(l.shown() + " is untested; this only puts back what Check Engine changed earlier.", Launcher.undoLine());
            // still read and explained
            assertEquals(List.of("Demo Mobs stopped the game"), m.problems());
        }
    }

    @Test
    void withARecordPutItBackAndTheJoinUndoWorkInAnUntestedLauncherButANewGoBackStaysBlocked() throws Exception {
        Path ce = ceWithUndos(), mods = game.resolve("mods");
        System.setProperty(Launcher.PROPERTY, Launcher.FTB.name());
        // a new Go back: not offered
        assertNull(GoBack.readyLine(game, ce, null), "no new Go back");
        assertNull(LaunchIntercept.forLauncher(withEveryFix()).goBackRun(), "no new Go back in the window");
        // the earlier ones are undone
        assertEquals(1, JoinFix.undo(mods, ce));
        assertTrue(Files.exists(mods.resolve("demoextra-1.0.jar")), "join fix undone");
        GoBack.PutBackResult back = GoBack.putBackNow(game, ce);
        assertTrue(back.left().isEmpty(), "nothing left over: " + back);
        assertTrue(Files.exists(mods.resolve("demomobs-2.2.2.jar.disabled")), "Go back's change put back");
        assertFalse(Files.exists(mods.resolve("demomobs-2.2.2.jar")));
        assertNull(GoBack.undoSummary(ce), "nothing left to put back");
    }

    @Test
    void theUndoLineIsOnlyShownWhereSwitchingIsOff() {
        for (Launcher l : Launcher.values()) {
            String line = Launcher.undoLine(l);
            if (l.movesJars()) assertNull(line, l.name());
            else assertTrue(line.endsWith(" is untested; this only puts back what Check Engine changed earlier."), l.name());
        }
        assertEquals("This launcher is untested; this only puts back what Check Engine changed earlier.", Launcher.undoLine(Launcher.UNKNOWN));
    }

    @Test
    void aSearchOverConfigsMovesNoJarAndStays() {
        System.setProperty(Launcher.PROPERTY, Launcher.MODRINTH.name());
        LaunchIntercept.Message configs = new LaunchIntercept.Message(LaunchIntercept.Level.MAY_FAIL, List.of("x"), List.of(),
                List.of(), List.of(), null, () -> { }, 3, () -> false, null, List.of(), null, true, null, null, List.of());
        assertSame(configs, LaunchIntercept.forLauncher(configs));
    }

    @Test
    void inCurseForgeAndPrismEverythingStaysAsItWas() throws Exception {
        Path ce = ceWithUndos(), mods = game.resolve("mods");
        for (Launcher l : List.of(Launcher.CURSEFORGE, Launcher.PRISM)) {
            System.setProperty(Launcher.PROPERTY, l.name());
            LaunchIntercept.Message m = withEveryFix();
            assertSame(m, LaunchIntercept.forLauncher(m));
            assertNotNull(GoBack.undoSummary(ce), l + ": Put it back");
            assertTrue(JoinFix.canUndo(mods, ce, List.of()), l + ": Undo the join fix");
        }
    }

    @Test
    void anUnknownLauncherIsTreatedLikeAnUntestedOne() {
        System.setProperty(Launcher.PROPERTY, Launcher.UNKNOWN.name());
        LaunchIntercept.Message m = LaunchIntercept.forLauncher(withEveryFix());
        assertNull(m.stripMine());
        assertTrue(m.fixes().contains("Check Engine can't switch mods on or off in this launcher yet. You can do it in the launcher yourself."));
    }
}
