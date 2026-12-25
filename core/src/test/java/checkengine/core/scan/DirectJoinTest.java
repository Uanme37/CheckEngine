package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Direct join (0.27): the launcher joins a world or server straight away, so no title screen ever shows. A start
 * that got into the world and closed normally counts as a start that worked; one that was killed or crashed doesn't.
 */
class DirectJoinTest {
    @TempDir
    Path game;

    private static final ScanOptions CLIENT = new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of());

    private Path ce() {
        return game.resolve("checkengine");
    }

    /** What the game does when the player gets into the world without a title screen. Returns when it saved. */
    private long intoTheWorld() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("alpha", "1.0", null).writeTo(mods, "alpha-1.0.jar");
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        GoodLaunch.reachedWorld(ce());
        Report r = PackScanner.scan(mods, CLIENT);
        GoodLaunch.save(game, ce(), PackSnapshot.of(r.jars(), r.options()));
        return PackSnapshot.startedAt(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE));
    }

    @Test
    void gettingIntoTheWorldIsWrittenDownAsItsOwnStep() throws Exception {
        intoTheWorld();
        LaunchRecord.Launch now = LaunchRecord.current(ce());
        assertEquals(LaunchRecord.WORLD, now.step());
        assertTrue(now.gotIn(), "startup worked");
        assertFalse(now.reachedTitle(), "no title screen showed, and the record doesn't say one did");
        assertTrue(GoodLaunch.titleAt(ce()) > 0, "the check before loading sees that startup worked");
    }

    /** The world crashed before the player was in: loading worked all the same, so no "startup will fail again". */
    @Test
    void aWorldThatCrashesAsItOpensIsNotAFailedStart() throws Exception {
        PackSnapshot mods = new PackSnapshot("2026-12-25T17:11", null, null,
                new java.util.TreeMap<>(java.util.Map.of("demo", new PackSnapshot.Entry("Demo", "1.0", "demo-1.0.jar"))));
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(ce());
        for (boolean opened : new boolean[] {false, true}) {
            Files.writeString(ce().resolve("crash-doctor.properties"), "session_started=" + (System.currentTimeMillis() - 60_000));
            checkengine.core.intercept.LaunchIntercept.repeatCrash(game, ce(), mods);
            if (opened) WorldSteps.worldOpens(ce());
            Path reports = Files.createDirectories(game.resolve("crash-reports"));
            Files.writeString(reports.resolve("crash-2026-12-25_17.11." + (opened ? "20" : "10") + "-client.txt"),
                    "---- Minecraft Crash Report ----\n\nTime: 2026-12-25 17:11:20\nDescription: Ticking entity\n\n"
                    + "java.lang.IllegalStateException: demo\n\tat demo.Mob.tick(Mob.java:1) ~[demo-1.0.jar%23!/:?] {}\n");
            assertEquals(opened, LaunchRecord.current(ce()).gotIn());
            assertEquals(opened, checkengine.core.intercept.LaunchIntercept.repeatCrash(game, ce(), mods) == null, "opened: " + opened);
        }
    }

    /** After a title screen the record keeps saying title. */
    @Test
    void openingAWorldFromTheTitleScreenChangesNothing() throws Exception {
        LaunchRecord.begin(ce(), System.currentTimeMillis() - 60_000);
        GoodLaunch.reachedTitle(ce());
        long title = GoodLaunch.titleAt(ce());
        WorldSteps.worldOpens(ce());
        assertEquals(LaunchRecord.TITLE, LaunchRecord.current(ce()).step());
        assertEquals(title, GoodLaunch.titleAt(ce()));
    }

    @Test
    void closedNormallyCountsAsAStartThatWorked() throws Exception {
        long saved = intoTheWorld();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
        assertTrue(Files.isRegularFile(ce().resolve(PackSnapshot.FILE)), "it is the last start that worked now");
    }

    @Test
    void killedInTheWorldDoesNotCount() throws Exception {
        intoTheWorld(); // no normal close after it
        assertEquals(GoodLaunch.Result.UNFINISHED, GoodLaunch.settle(game, ce()));
        assertFalse(Files.exists(ce().resolve(PackSnapshot.FILE)));
    }

    @Test
    void crashedInTheWorldDoesNotCount() throws Exception {
        long saved = intoTheWorld();
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path crash = Files.writeString(reports.resolve("crash-2026-12-11_18.00.00-client.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(crash, java.nio.file.attribute.FileTime.fromMillis(saved + 500));
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        assertEquals(GoodLaunch.Result.CRASHED, GoodLaunch.settle(game, ce()));
        assertFalse(Files.exists(ce().resolve(PackSnapshot.FILE)));
    }

    /** The world can crash in the half second before the game says the player is in: the save comes after the report. */
    @Test
    void crashedJustBeforeThePlayerWasInDoesNotCountEither() throws Exception {
        long saved = intoTheWorld();
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path crash = Files.writeString(reports.resolve("crash-2026-12-25_17.32.27-server.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(crash, java.nio.file.attribute.FileTime.fromMillis(saved - 600));
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 20));
        LaunchRecord.begin(ce(), saved + 10_000); // settled by the next start
        assertEquals(GoodLaunch.Result.CRASHED, GoodLaunch.settle(game, ce()));
        assertFalse(Files.exists(ce().resolve(PackSnapshot.FILE)));
    }

    /** A crash report from an earlier launch says nothing about this one. */
    @Test
    void aCrashFromTheLaunchBeforeChangesNothing() throws Exception {
        long saved = intoTheWorld();
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path crash = Files.writeString(reports.resolve("crash-2026-12-25_17.20.00-client.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(crash, java.nio.file.attribute.FileTime.fromMillis(saved - 5 * 60_000));
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        LaunchRecord.begin(ce(), saved + 10_000);
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
    }
}
