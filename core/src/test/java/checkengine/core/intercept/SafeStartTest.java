package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.crash.StoppedSuddenly;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.ConfigCheckpoint;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.WorldsSince;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Safe Start (0.30): two failed starts in a row and Go back is offered, also when the mods changed in between. */
class SafeStartTest {
    @TempDir
    Path game;
    private Path ce, mods;
    private long clock;

    @BeforeEach
    void aModpackThatWorked() throws Exception {
        System.clearProperty(StoppedSuddenly.QUIET);
        ce = Files.createDirectories(game.resolve("checkengine"));
        mods = Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("logs"));
        TestJars.neoMod("demolib", "1.0", null).writeTo(mods, "demolib-1.0.jar");
        clock = System.currentTimeMillis() - 3_600_000;
        now().save(ce, PackSnapshot.FILE, clock);
        ConfigCheckpoint.save(game, ce);
    }

    private PackSnapshot now() throws Exception {
        Map<String, PackSnapshot.Entry> m = new TreeMap<>();
        try (var s = Files.list(mods)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".jar")).toList()) {
                String file = p.getFileName().toString(), id = file.replaceAll("-.*", "");
                m.put(id, new PackSnapshot.Entry(id, "1.0", file));
            }
        }
        return new PackSnapshot("2026-10-28T10:00", "1.21.1", "21.1.1", m);
    }

    /** What the window says at a start, {@code seconds} after the one before; the launch then never gets in. */
    private Message start() throws Exception {
        clock += 60_000;
        System.setProperty("checkengine.launch.started", Long.toString(clock));
        try {
            LaunchRecord.begin(ce, clock);
            GoodLaunch.settle(game, ce);
            return LaunchIntercept.repeatCrash(game, ce, now());
        } finally {
            System.clearProperty("checkengine.launch.started");
        }
    }

    private void add(String id) throws Exception {
        TestJars.neoMod(id, "1.0", null).writeTo(mods, id + "-1.0.jar");
    }

    @Test
    void offeredAfterTwoFailedStartsAlsoWhenTheModsChangedInBetween() throws Exception {
        add("demoone");
        assertNull(start(), "nothing failed yet");
        add("demotwo");
        assertNull(start(), "one failed start is no pattern, and the mods changed");
        add("demothree");
        Message m = start();
        assertNotNull(m);
        assertEquals(Level.SAFE_START, m.level());
        assertNull(m.answer(), "nobody is named");
        assertNull(m.stripMine());
        assertTrue(m.problems().get(0).startsWith("The last 2 starts failed before the title screen, the newest one on "), m.problems().get(0));
        assertEquals(3, m.changed().size(), m.changed().toString());
        assertEquals("CE-12", Popup.faultCode(m));
        Message offered = LaunchIntercept.withGoBack(m, game);
        assertNotNull(offered.goBackRun());
        assertEquals(List.of(), offered.goBackRun().worlds());
    }

    @Test
    void everyStopWhileLoadingGetsItsHistoryRow() throws Exception {
        start();
        add("demoone");
        start();
        add("demotwo");
        start();
        assertEquals(2, StoppedSuddenly.history(ce).size(), "also when the mods changed and the next start failed too");
    }

    @Test
    void neverOfferedWhenThereIsNothingToGoBackTo() throws Exception {
        start();
        // the same mods as when it worked: the launch before this one stopped while loading, and that is all that is said
        Message m = start();
        assertTrue(m == null || m.level() == Level.STOPPED);
        assertNull(LaunchIntercept.safeStart(game, ce, now()));
        start();
        assertNull(LaunchIntercept.safeStart(game, ce, now()), "nothing changed since it worked");
    }

    @Test
    void aWorldPlayedSinceThenIsWarnedAboutByName() throws Exception {
        add("demoone");
        Path level = Files.createDirectories(game.resolve("saves/Demo World")).resolve("level.dat");
        Files.writeString(level, "x");
        Files.setLastModifiedTime(level, FileTime.fromMillis(PackSnapshot.startedAt(ce.resolve(PackSnapshot.FILE)) - 60_000));
        assertEquals(List.of(), WorldsSince.lastGood(game, ce));
        Files.setLastModifiedTime(level, FileTime.fromMillis(System.currentTimeMillis()));
        assertEquals(List.of("Demo World"), WorldsSince.lastGood(game, ce));
        start();
        add("demotwo");
        start();
        add("demothree");
        Message m = LaunchIntercept.withGoBack(start(), game);
        assertEquals(List.of("Demo World"), m.goBackRun().worlds());
        assertEquals("Demo World was played after the modpack last worked.", LaunchIntercept.worldsPlayed(List.of("Demo World")));
        assertEquals("A and 2 more were played after the modpack last worked.", LaunchIntercept.worldsPlayed(List.of("A", "B", "C")));
    }

    @Test
    void theWorldsOfTheLaunchThatWorkedAreNoWarning() throws Exception {
        long title = System.currentTimeMillis() - 600_000;
        LaunchRecord.begin(ce, title - 30_000);
        GoodLaunch.save(game, ce, now());
        now().save(GoodLaunch.pending(ce), PackSnapshot.FILE, title);
        Path level = Files.createDirectories(game.resolve("saves/Demo World")).resolve("level.dat");
        Files.writeString(level, "x");
        Files.setLastModifiedTime(level, FileTime.fromMillis(title + 300_000));
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(title + 300_500));
        LaunchRecord.begin(ce, title + 400_000);
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce));
        assertEquals(List.of(), WorldsSince.lastGood(game, ce));
    }
}
