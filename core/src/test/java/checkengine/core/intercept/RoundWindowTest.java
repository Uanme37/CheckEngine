package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import checkengine.core.scan.ConfigCheckpoint;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import checkengine.core.strip.ConfigStrip;
import checkengine.core.strip.StripMine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The window during a search (audit of 0.31.0: E23): only when the last round crashed before the title screen, because
 * then the title screen's Stop can't be reached.
 */
class RoundWindowTest {
    @TempDir
    Path game;
    private Path mods, ce;
    private int reports;

    @BeforeEach
    void folders() throws Exception {
        mods = Files.createDirectories(game.resolve("mods"));
        ce = Files.createDirectories(game.resolve("checkengine"));
        Files.createDirectories(game.resolve("crash-reports"));
        for (String id : List.of("a", "b", "c", "d", "e", "f", "g", "h")) TestJars.neoMod(id, "1", null).writeTo(mods, id + "-1.jar");
    }

    /** A running search tells the rest of this program to keep quiet; the tests after this one must not hear it. */
    @AfterEach
    void loudAgain() {
        System.clearProperty(checkengine.core.crash.StoppedSuddenly.QUIET);
    }

    private void crash() throws Exception {
        Path f = Files.writeString(game.resolve("crash-reports/crash-" + ++reports + "-client.txt"), "---- Minecraft Crash Report ----\n\n"
                + "Time: 2026-01-01 12:00:00\nDescription: Mod loading failures have occurred; consult the issue messages for more details\n\n"
                + "java.lang.IllegalStateException: demo went wrong\n\tat demo.Machines.load(Machines.java:10)\n");
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() + 1000));
    }

    /** A search in its first round, its files in place. */
    private void search() throws Exception {
        crash();
        String title = StripMine.crashTitle(game, 0);
        Files.setLastModifiedTime(game.resolve("crash-reports/crash-1-client.txt"), FileTime.fromMillis(1_000_000));
        StripMine.start(mods, ce, title, true, true);
    }

    /** The game closes: Check Engine reads how the round went and sets up the next one. */
    private StripMine.State closed() throws Exception {
        StripMine.State s = StripMine.advance(game, mods, ce, null);
        for (int i = 1; i <= reports; i++) {
            Files.setLastModifiedTime(game.resolve("crash-reports/crash-" + i + "-client.txt"), FileTime.fromMillis(1_000_000));
        }
        return s;
    }

    private LaunchIntercept.Message window() {
        return LaunchIntercept.repeatCrash(game, ce, PackSnapshot.of(List.of(), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of())));
    }

    private long on() throws Exception {
        try (var s = Files.list(mods)) {
            return s.filter(p -> p.toString().endsWith(".jar")).count();
        }
    }

    @Test
    void aRoundThatCrashedWhileLoadingGetsItsWindow() throws Exception {
        search();
        assertNull(window(), "round 1: nothing crashed in this search yet");
        crash();
        StripMine.State s = closed();
        assertTrue(s.active());
        LaunchIntercept.Message m = window();
        assertNotNull(m);
        String said = m.toText();
        assertTrue(said.contains("Round " + s.round() + " of ") && said.contains("The last round crashed while loading"), said);
        int of = Integer.parseInt(said.replaceAll("(?s).*Round \\d+ of (\\d+).*", "$1"));
        assertTrue(of >= s.round() && of <= 5, said);
    }

    @Test
    void aRoundThatReachesTheTitleScreenHasNoWindow() throws Exception {
        search();
        StripMine.markWorked(ce);
        assertTrue(closed().active());
        assertNull(window());
    }

    @Test
    void aCrashAfterTheTitleScreenHasNoWindow() throws Exception {
        search();
        StripMine.titleSeen(ce); // the game got past loading, then crashed
        crash();
        assertTrue(closed().active());
        assertNull(window());
    }

    @Test
    void aRoundThePlayerClosedTakesTheWindowAway() throws Exception {
        search();
        crash();
        closed();
        assertNotNull(window());
        closed(); // no crash and no title screen: the same round again
        assertNull(window());
    }

    @Test
    void theNextRoundThatWorksTakesItAway() throws Exception {
        search();
        crash();
        closed();
        StripMine.markWorked(ce);
        if (closed().active()) assertNull(window());
    }

    @Test
    void theConfigSearchToo() throws Exception {
        Path config = Files.createDirectories(game.resolve("config"));
        List<String> files = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Files.writeString(config.resolve("demo" + i + ".toml"), "a = 1\n");
            files.add("config/demo" + i + ".toml");
        }
        var r = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
        PackSnapshot.of(r.jars(), r.options()).save(ce);
        ConfigCheckpoint.save(game, ce);
        for (String f : files) Files.writeString(game.resolve(f), "a = 2\n");
        ConfigStrip.start(game, ce, files, "x", true, true);
        crash();
        assertTrue(closed().active());
        LaunchIntercept.Message m = window();
        assertNotNull(m);
        assertTrue(m.toText().contains("The last round crashed while loading"), m.toText());
    }

    @Test
    void theModNotesTheTitleScreenBeforeAnythingElse() throws Exception {
        for (String boot : List.of("mod/src/main/java/checkengine/client/", "mod-26/src/main/java/checkengine/client/",
                "forge-mod/src/main/java/checkengine/forge/client/")) {
            String text = Files.readString(Path.of("../" + boot + "../BootCheck.java"), StandardCharsets.UTF_8).replace("\r\n", "\n");
            String first = text.substring(text.indexOf("private static void recordGoodLaunch() {"));
            assertTrue(first.substring(0, first.indexOf(';')).contains("StripMine.titleSeen("), boot);
        }
    }

    @Test
    void stopPutsEverythingBackAndEndsTheSearch() throws Exception {
        search();
        crash();
        closed();
        assertTrue(on() < 8);
        window().quitFix().run();
        assertEquals(8, on());
        assertNull(StripMine.running(ce));
        assertNull(window());
    }

    @Test
    void anotherSearchStartsWithoutIt() throws Exception {
        search();
        crash();
        closed();
        StripMine.stop(mods, ce);
        StripMine.clear(ce);
        search();
        assertNull(window());
    }

    @Test
    void nothingElseOpensDuringARound() throws Exception {
        search();
        assertFalse(LaunchIntercept.enabled(ce), "the memory and Java windows stay away");
    }

    @Test
    void theWindowComesBeforeTheLoaderCanStopTheGame() throws Exception {
        for (String early : List.of("early/", "early-26/", "early-forge/")) {
            String text = Files.readString(Path.of("../" + early + "src/main/java/checkengine/early/EarlyCheck.java"), StandardCharsets.UTF_8);
            int asked = text.indexOf("Level.ROUND"), rules = text.indexOf("if (rules.isEmpty()");
            assertTrue(asked > 0 && asked < rules, early);
        }
        assertEquals(8, on());
    }
}
