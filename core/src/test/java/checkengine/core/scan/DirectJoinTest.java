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
}
