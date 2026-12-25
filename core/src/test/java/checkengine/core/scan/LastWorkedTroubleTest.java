package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.4 (audit of 0.31.0): B8. "Last worked" that can't be saved used to fail at every start without a word. */
class LastWorkedTroubleTest {
    @TempDir
    Path game;
    private Path ce, target;
    private long launch = 1_700_000_000_000L;

    @BeforeEach
    void aModpack() throws IOException {
        ce = Files.createDirectories(game.resolve("checkengine"));
        target = ce.resolve(PackSnapshot.FILE);
        TestJars.neoMod("demoa", "1", null).writeTo(Files.createDirectories(game.resolve("mods")), "demoa-1.jar");
    }

    @AfterEach
    void forget() {
        System.clearProperty(LaunchRecord.PROPERTY);
    }

    private void nextStart() {
        System.setProperty(LaunchRecord.PROPERTY, Long.toString(launch += 60_000));
    }

    private Report scan() throws IOException {
        return PackScanner.scan(game.resolve("mods"), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
    }

    /** The title screen saves, the game closes normally. */
    private void playedFine() throws IOException {
        Report r = scan();
        GoodLaunch.save(game, ce, PackSnapshot.of(r.jars(), r.options()));
        long saved = PackSnapshot.startedAt(GoodLaunch.pending(ce).resolve(PackSnapshot.FILE));
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
    }

    /** A folder with something in it where the file belongs: moving the file there fails on every system. */
    private void block() throws IOException {
        Files.createFile(Files.createDirectories(target).resolve("in-the-way.txt"));
    }

    private void unblock() throws IOException {
        Files.delete(target.resolve("in-the-way.txt"));
        Files.delete(target);
    }

    @Test
    void twoStartsThatCannotSaveAreSaid() throws IOException {
        playedFine();
        block();
        nextStart();
        assertEquals(GoodLaunch.Result.NOTHING, GoodLaunch.settle(game, ce));
        assertEquals(GoodLaunch.Result.NOTHING, GoodLaunch.settle(game, ce));
        assertNull(GoodLaunch.trouble(ce), "once can be a virus scanner; asked twice in one start is still once");
        nextStart();
        GoodLaunch.settle(game, ce);
        Finding f = GoodLaunch.trouble(ce);
        assertNotNull(f);
        assertEquals(Finding.Severity.WARNING, f.severity());
        String all = f.title() + "\n" + f.detail() + "\n" + f.fix();
        assertTrue(all.contains("last worked") && all.contains("2 starts"), all);
        assertFalse(all.contains(game.toString()) || all.contains(game.getFileName().toString()), "no folder of the player: " + all);
        assertFalse(all.contains("Go back"), "not every launcher has it: " + all);
    }

    @Test
    void itSaysSinceWhenEverythingCountsAsChanged() throws IOException {
        playedFine();
        nextStart();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce));
        String since = checkengine.core.ui.UiText.date(PackSnapshot.load(ce).time());
        GoodLaunch.failed(ce, new java.nio.file.AccessDeniedException(ce.resolve("good/x.jar").toString()));
        nextStart();
        GoodLaunch.failed(ce, new java.nio.file.AccessDeniedException(ce.resolve("good/x.jar").toString()));
        Finding f = GoodLaunch.trouble(ce);
        assertTrue(f.detail().contains(since), f.detail());
        assertTrue(f.detail().contains("checkengine/good/x.jar"), "the file that is stuck: " + f.detail());
    }

    @Test
    void aSaveThatWorksEndsIt() throws IOException {
        playedFine();
        block();
        nextStart();
        GoodLaunch.settle(game, ce);
        nextStart();
        GoodLaunch.settle(game, ce);
        assertNotNull(GoodLaunch.trouble(ce));
        unblock();
        nextStart();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce));
        assertNull(GoodLaunch.trouble(ce));
        nextStart();
        GoodLaunch.failed(ce, new IOException("x"));
        assertNull(GoodLaunch.trouble(ce), "counted from the start again");
    }

    /** A start that was killed or crashed saved nothing either: it doesn't end the count. */
    @Test
    void aStartThatDidNotWorkDoesNotEndIt() throws IOException {
        nextStart();
        GoodLaunch.failed(ce, new IOException("x"));
        Report r = scan();
        GoodLaunch.save(game, ce, PackSnapshot.of(r.jars(), r.options()));
        nextStart();
        assertEquals(GoodLaunch.Result.UNFINISHED, GoodLaunch.settle(game, ce));
        GoodLaunch.failed(ce, new IOException("x"));
        assertNotNull(GoodLaunch.trouble(ce));
    }

    /** The other half: the title screen's own save fails. */
    @Test
    void aTitleScreenThatCannotSaveCountsToo() throws IOException {
        Report r = scan();
        PackSnapshot snapshot = PackSnapshot.of(r.jars(), r.options());
        Path notAFolder = Files.writeString(game.resolve("not-a-folder"), "x");
        for (int i = 0; i < 2; i++) {
            nextStart();
            assertThrows(IOException.class, () -> GoodLaunch.save(notAFolder, ce, snapshot));
        }
        assertNotNull(GoodLaunch.trouble(ce));
    }

    @Test
    void theReportCarriesItAfterTheProblems() throws IOException {
        Report r = scan();
        assertEquals(r, GoodLaunch.withTrouble(r, ce), "nothing wrong: the same report");
        for (int i = 0; i < 2; i++) {
            nextStart();
            GoodLaunch.failed(ce, new IOException("x"));
        }
        Finding error = new Finding(Finding.Severity.ERROR, "x", "x", "x", null, List.of());
        Finding info = new Finding(Finding.Severity.INFO, "y", "y", "y", null, List.of());
        Report more = GoodLaunch.withTrouble(new Report(r.modsFolder(), r.options(), r.jars(), List.of(error, info), r.roots(), r.changes()), ce);
        assertEquals(List.of("x", GoodLaunch.CODE, "y"), more.findings().stream().map(Finding::code).toList());
    }

    @Test
    void theModPutsItInItsReportBeforeAnythingReadsThat() throws IOException {
        for (String boot : List.of("../mod/src/main/java/checkengine/client/../BootCheck.java",
                "../mod-26/src/main/java/checkengine/client/../BootCheck.java",
                "../forge-mod/src/main/java/checkengine/forge/client/../BootCheck.java")) {
            String src = Files.readString(Path.of(boot), StandardCharsets.UTF_8);
            String save = src.substring(src.indexOf("private static Report save(Report "));
            int at = save.indexOf("GoodLaunch.withTrouble(");
            assertTrue(at > 0 && at < save.indexOf("Files.writeString("), boot);
        }
    }
}
