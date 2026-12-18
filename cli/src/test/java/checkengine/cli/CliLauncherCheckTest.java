package checkengine.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: the command line tool checks the launcher like the game does. In Modrinth App, FTB App, ATLauncher and unknown
 * launchers the commands that switch mods stop, unless --anyway is added; the ones that only read run as before.
 */
class CliLauncherCheckTest {
    private static final String STOP = "Check Engine can't switch mods on or off in FTB App yet. You can do it in the "
            + "launcher yourself. To do it anyway, add --anyway.";

    @TempDir
    Path root;

    private record Ran(int code, String out, String err) {
    }

    private static Ran run(String... args) {
        PrintStream out = System.out, err = System.err;
        ByteArrayOutputStream o = new ByteArrayOutputStream(), e = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(o, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(e, true, StandardCharsets.UTF_8));
            int code = CheckEngineCli.run(args);
            return new Ran(code, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
    }

    private Path ftb() throws Exception {
        Path game = Files.createDirectories(root.resolve(".ftba/instances/Demo Realms"));
        Files.writeString(game.resolve("instance.json"), "{}");
        Files.createDirectories(game.resolve(".ftbapp"));
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("mods/demomobs-1.0.jar"), "not a real jar");
        return game;
    }

    private Path curseForge() throws Exception {
        Path game = Files.createDirectories(root.resolve("curseforge/minecraft/Instances/Demo Realms"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{}");
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("mods/demomobs-1.0.jar"), "not a real jar");
        return game;
    }

    @Test
    void theCommandsThatSwitchModsAreKnown() {
        for (String[] a : List.of(new String[] {"goback", "x", "go"}, new String[] {"goback", "x", "go-mods"},
                new String[] {"newmods", "x", "off"}, new String[] {"findbadmod", "x"}, new String[] {"findbadmod", "x", "start"},
                new String[] {"misfire", "x"}, new String[] {"stripmine", "x", "replan"})) {
            assertTrue(CheckEngineCli.switchesMods(a), String.join(" ", a));
            assertFalse(CheckEngineCli.undoes(a), String.join(" ", a));
        }
        // undoing an earlier change: allowed on every launcher
        for (String[] a : List.of(new String[] {"goback", "x", "putback"}, new String[] {"newmods", "x", "putback"},
                new String[] {"findbadmod", "x", "stop"})) {
            assertFalse(CheckEngineCli.switchesMods(a), String.join(" ", a));
            assertTrue(CheckEngineCli.undoes(a), String.join(" ", a));
        }
        for (String[] a : List.of(new String[] {"goback", "x"}, new String[] {"goback", "x", "list"}, new String[] {"newmods", "x"},
                new String[] {"newmods", "x", "list"}, new String[] {"findbadmod", "x", "status"}, new String[] {"scan", "x"},
                new String[] {"crash", "x"}, new String[] {"export", "x"}, new String[] {"undo-configs", "x"},
                new String[] {"serverpack", "x"}, new String[] {"logs", "x"}, new String[] {"journal", "x"})) {
            assertFalse(CheckEngineCli.switchesMods(a), String.join(" ", a));
        }
    }

    @Test
    void inAnUntestedLauncherASwitchingCommandStopsWithoutAnyway() throws Exception {
        Path game = ftb();
        for (String[] a : List.of(new String[] {"goback", game.toString(), "go"}, new String[] {"newmods", game.toString(), "off"},
                new String[] {"findbadmod", game.toString(), "start"})) {
            Ran r = run(a);
            assertEquals(2, r.code(), String.join(" ", a));
            assertEquals(STOP, r.err().strip(), String.join(" ", a));
            assertEquals("", r.out());
        }
        assertTrue(Files.exists(game.resolve("mods/demomobs-1.0.jar")), "nothing renamed");
    }

    @Test
    void withAnywayItRunsAsTodayAndSaysTheLauncherIsUntested() throws Exception {
        Path game = ftb();
        Ran r = run("goback", game.toString(), "go", "--anyway");
        assertTrue(r.out().startsWith("FTB App is untested: switching mods there anyway (--anyway)."), r.out());
        assertFalse(r.err().contains("can't switch mods"), r.err());
        // the same command where it is allowed: the same answer after that one line
        Path cf = curseForge();
        Ran there = run("goback", cf.toString(), "go");
        assertEquals(there.code(), r.code());
        assertEquals(there.out().strip(), r.out().substring(r.out().indexOf('\n') + 1).strip());
    }

    @Test
    void readOnlyCommandsRunAsBefore() throws Exception {
        Path game = ftb(), cf = curseForge();
        for (String cmd : List.of("goback", "newmods")) {
            Ran untested = run(cmd, game.toString()), tested = run(cmd, cf.toString());
            assertFalse(untested.err().contains("can't switch mods"), cmd);
            assertFalse(untested.out().contains("untested"), cmd);
            assertEquals(tested.code(), untested.code(), cmd);
        }
        Ran status = run("findbadmod", game.toString(), "status");
        assertEquals(0, status.code());
        assertEquals("No search.", status.out().strip());
    }

    @Test
    void anUnknownLauncherStopsToo() throws Exception {
        Path game = Files.createDirectories(root.resolve("somewhere/Demo Realms/mods")).getParent();
        Ran r = run("goback", game.toString(), "go");
        assertEquals(2, r.code());
        assertTrue(r.err().startsWith("Check Engine can't switch mods on or off in this launcher yet."), r.err());
    }

    @Test
    void withARecordPutItBackRunsInAnUntestedLauncherWithoutAnywayAndANewGoBackStillStops() throws Exception {
        Path game = ftb(), ce = Files.createDirectories(game.resolve("checkengine"));
        Files.delete(game.resolve("mods/demomobs-1.0.jar"));
        Files.writeString(game.resolve("mods/demomobs-1.0.jar.disabled"), "not a real jar");
        // Go back switched Demo Mobs off earlier: Put it back switches it on again
        Files.writeString(ce.resolve(checkengine.core.strip.GoBack.FILE), String.join("\n", "#Check Engine: what Go back did (Put it back undoes it)",
                "in=", "off=demomobs-1.0.jar", "on=", "time=2026-12-01T21\\:46\\:59", ""));
        Ran go = run("goback", game.toString(), "go");
        assertEquals(2, go.code(), "a new Go back still stops");
        assertTrue(go.err().contains("To do it anyway, add --anyway."), go.err());
        Ran back = run("goback", game.toString(), "putback");
        assertTrue(back.out().startsWith("FTB App is untested; this only puts back what Check Engine changed earlier."), back.out());
        assertFalse(back.err().contains("can't switch mods"), back.err());
        assertEquals(0, back.code(), back.out() + back.err());
        assertTrue(Files.exists(game.resolve("mods/demomobs-1.0.jar")), "switched back on");
        assertFalse(Files.exists(game.resolve("mods/demomobs-1.0.jar.disabled")));
    }

    @Test
    void inCurseForgeNothingStops() throws Exception {
        Ran r = run("goback", curseForge().toString(), "go");
        assertFalse(r.err().contains("can't switch mods"), r.err());
        assertFalse(r.out().contains("untested"), r.out());
    }

    @Test
    void theLauncherCommandOnlyReadsAndTellsCheckPackBatWhetherToOffer() throws Exception {
        Path game = ftb();
        Ran untested = run("launcher", game.toString());
        assertEquals(1, untested.code());
        assertEquals("Check Engine can't switch mods on or off in FTB App yet. You can do it in the launcher yourself.",
                untested.out().strip());
        Ran tested = run("launcher", curseForge().toString());
        assertEquals(0, tested.code());
        assertEquals("Launcher: CurseForge. Check Engine can switch mods on and off here.", tested.out().strip());
        assertFalse(CheckEngineCli.switchesMods(new String[] {"launcher", game.toString()}));
        assertTrue(Files.exists(game.resolve("mods/demomobs-1.0.jar")));
    }
}
