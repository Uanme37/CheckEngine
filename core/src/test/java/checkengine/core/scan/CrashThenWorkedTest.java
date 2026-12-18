package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.model.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: a start after a crash that closed normally counts as "last worked" at the next start,
 * so the red header clears and Go back points at it. Only the same mods as a crash in a world must first get into a
 * world and close cleanly {@link GoodLaunch#CLEAN_STARTS_NEEDED} times: no red that never goes away.
 */
class CrashThenWorkedTest {
    @TempDir
    Path game;

    private static final ScanOptions CLIENT = new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of());

    /** What the start before this one settled to. */
    private GoodLaunch.Result settled;

    private Path ce() {
        return game.resolve("checkengine");
    }

    /** One start with alpha at {@code version}: begins, settles the one before, and stops before the title screen. */
    private void beginWith(String version) throws Exception {
        Thread.sleep(20);
        Path mods = Files.createDirectories(game.resolve("mods"));
        try (Stream<Path> old = Files.list(mods)) {
            for (Path p : old.toList()) Files.delete(p);
        }
        TestJars.neoMod("alpha", version, null).writeTo(mods, "alpha-" + version + ".jar");
        LaunchRecord.begin(ce(), System.currentTimeMillis());
        settled = GoodLaunch.settle(game, ce());
    }

    /** The start reached the title screen (and a world when {@code world}) and saved: returns when it saved. */
    private long reachTitle(boolean world) throws Exception {
        GoodLaunch.reachedTitle(ce());
        if (world) LaunchRecord.now(ce(), LaunchRecord.WORLD);
        Report r = PackScanner.scan(game.resolve("mods"), CLIENT);
        GoodLaunch.save(game, ce(), PackSnapshot.of(r.jars(), r.options()));
        return PackSnapshot.startedAt(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE));
    }

    private void closeNormally(long saved) throws Exception {
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 2));
    }

    private void crash(long at) throws Exception {
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path f = Files.writeString(reports.resolve("crash-" + at + "-client.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(f, FileTime.fromMillis(at));
    }

    private boolean red() {
        return CrashDoctor.crashedSinceItWorked(game, ce());
    }

    private long lastWorked() {
        return PackSnapshot.startedAt(ce().resolve(PackSnapshot.FILE));
    }

    /** A first start that worked, with alpha 1.0. */
    private void worked() throws Exception {
        beginWith("1.0");
        closeNormally(reachTitle(false));
    }

    @Test
    void crashWhileLoadingThenGoBackThenAGoodStartCountsAtOnce() throws Exception {
        worked();
        beginWith("2.0"); // updated, crashes while loading: no title screen, a crash report
        assertEquals(GoodLaunch.Result.WORKED, settled);
        crash(System.currentTimeMillis());
        beginWith("1.0"); // Go back put 1.0 back; this start shows Crash Help and still saves
        long helpStart = reachTitle(false);
        closeNormally(helpStart);
        assertTrue(red(), "during that start: it hasn't closed yet");
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.WORKED, settled);
        assertFalse(red(), "the start after Go back closed normally: no more red");
        assertEquals(helpStart, lastWorked(), "Go back points at that start, not the older one");
    }

    @Test
    void sameModsAsACrashInAWorldNeedTwoCleanStartsInAWorld() throws Exception {
        worked();
        beginWith("1.0");
        long first = reachTitle(true);
        crash(first + 1); // crashed in the world
        closeNormally(first + 1);
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.CRASHED, settled);
        closeNormally(reachTitle(true)); // clean start in a world: 1
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.HELD, settled);
        assertTrue(red());
        assertTrue(Files.readString(ce().resolve(GoodLaunch.CLEAN_AFTER_CRASH)).endsWith("|1"));
        closeNormally(reachTitle(false)); // closed normally at the title screen, never in a world: adds nothing
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.HELD, settled);
        assertTrue(red());
        assertTrue(Files.readString(ce().resolve(GoodLaunch.CLEAN_AFTER_CRASH)).endsWith("|1"));
        long second = reachTitle(true); // clean start in a world: 2
        closeNormally(second);
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.WORKED, settled);
        assertFalse(red(), "two clean starts in a world: the red clears");
        assertEquals(second, lastWorked(), "and Go back points at the second one");
        assertFalse(Files.exists(ce().resolve(GoodLaunch.CLEAN_AFTER_CRASH)));
    }

    @Test
    void changedModsAfterACrashInAWorldCountAtOnce() throws Exception {
        worked();
        beginWith("1.0");
        long first = reachTitle(true);
        crash(first + 1);
        closeNormally(first + 1);
        beginWith("1.1"); // the player (or Go back) changed the mods
        assertEquals(GoodLaunch.Result.CRASHED, settled);
        long fixed = reachTitle(false);
        closeNormally(fixed);
        beginWith("1.1");
        assertEquals(GoodLaunch.Result.WORKED, settled);
        assertFalse(red());
        assertEquals(fixed, lastWorked());
    }

    @Test
    void aNewCrashStartsTheCountAgain() throws Exception {
        worked();
        beginWith("1.0");
        long first = reachTitle(true);
        crash(first + 1);
        closeNormally(first + 1);
        beginWith("1.0");
        closeNormally(reachTitle(true)); // clean in a world: 1
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.HELD, settled);
        long again = reachTitle(true);
        crash(again + 1); // the same mods crash in a world again
        closeNormally(again + 1);
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.CRASHED, settled);
        closeNormally(reachTitle(true)); // clean in a world: 1 again, not 2
        beginWith("1.0");
        assertEquals(GoodLaunch.Result.HELD, settled);
        assertTrue(red());
    }
}
