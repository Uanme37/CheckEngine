package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.strip.GoBack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.30: a config file a mod writes back in every launch is no change, and a Go back of only configs is set aside. */
class ConfigRewritesTest {
    @TempDir
    Path game;
    private Path ce, counter, mine;
    private long clock;
    private int n;

    @BeforeEach
    void modpack() throws Exception {
        ce = Files.createDirectories(game.resolve("checkengine"));
        TestJars.neoMod("demolib", "1.0", null).writeTo(Files.createDirectories(game.resolve("mods")), "demolib-1.0.jar");
        Path config = Files.createDirectories(game.resolve("config"));
        counter = config.resolve("demo-activity.json");
        mine = config.resolve("demo.toml");
        clock = System.currentTimeMillis() - 10_000_000;
        write(counter, "{\"starts\": 0}", clock);
        write(mine, "speed = 1\n", clock);
        goodLaunch(false); // the first one only saves
        begin();
    }

    private static void write(Path f, String text, long at) throws Exception {
        Files.writeString(f, text);
        Files.setLastModifiedTime(f, FileTime.fromMillis(at));
    }

    private void begin() {
        clock += 100_000;
        LaunchRecord.begin(ce, clock);
        GoodLaunch.settle(game, ce);
    }

    /** A launch that works; the mod writes its file while the game runs. */
    private void goodLaunch(boolean rewrites) throws Exception {
        begin();
        if (rewrites) write(counter, "{\"starts\": " + ++n + "}", clock + 5_000);
        GoodLaunch.save(game, ce, snapshot());
        snapshot().save(GoodLaunch.pending(ce), PackSnapshot.FILE, clock + 10_000);
        LaunchRecord.reached(ce, LaunchRecord.TITLE);
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(clock + 50_000));
    }

    private PackSnapshot snapshot() {
        return new PackSnapshot("2026-10-28T10:00", "1.21.1", "21.1.1",
                java.util.Map.of("demolib", new PackSnapshot.Entry("Demo Lib", "1.0", "demolib-1.0.jar")));
    }

    private List<String> changed(List<String> rewritten) {
        return ConfigCheckpoint.changes(game, ce, rewritten).stream().map(ConfigCheckpoint.Change::path).toList();
    }

    @Test
    void afterTwoWorkingLaunchesInARowItIsNoChangeAnyMore() throws Exception {
        goodLaunch(true);
        begin();
        write(counter, "{\"starts\": 98}", clock + 1_000); // this launch, so far; it has no exit note yet
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(clock + 50_000));
        assertEquals(List.of("config/demo-activity.json"), changed(new ArrayList<>()), "once is not enough");
        goodLaunch(true);
        goodLaunch(true);
        begin();
        write(counter, "{\"starts\": 99}", clock + 1_000);
        write(mine, "speed = 2\n", clock - 20_000);
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(clock + 50_000));
        List<String> rewritten = new ArrayList<>();
        assertEquals(List.of("config/demo.toml"), changed(rewritten));
        assertEquals(List.of("config/demo-activity.json"), rewritten);
        assertEquals(rewritten, GoBack.plan(game, ce).rewritten());
    }

    @Test
    void anEditWhileTheGameWasClosedIsAlwaysAChange() throws Exception {
        goodLaunch(true);
        goodLaunch(true);
        goodLaunch(true);
        begin();
        write(counter, "{\"starts\": 1000}", clock - 20_000);
        assertEquals(List.of("config/demo-activity.json"), changed(new ArrayList<>()));
    }

    @Test
    void oneLaunchWithoutAWriteStartsTheCountOver() throws Exception {
        goodLaunch(true);
        goodLaunch(true);
        goodLaunch(false);
        begin();
        write(counter, "{\"starts\": 1000}", clock + 1_000);
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(clock + 50_000));
        assertEquals(List.of("config/demo-activity.json"), changed(new ArrayList<>()));
    }

    private Path goBackOfOneConfig() throws Exception {
        write(mine, "speed = 99\n", clock + 60_000);
        GoBack.Plan plan = GoBack.plan(game, ce);
        assertFalse(plan.hasMods());
        GoBack.apply(game, ce, plan);
        assertEquals("speed = 1\n", Files.readString(mine));
        return ce.resolve(GoBack.FILE);
    }

    @Test
    void aGoBackOfOnlyConfigsStaysWhileTheyAreAsItLeftThem() throws Exception {
        Path record = goBackOfOneConfig();
        goodLaunch(false);
        goodLaunch(false);
        begin();
        assertTrue(Files.exists(record), "nothing changed since: Put it back still undoes it");
    }

    @Test
    void aGoBackOfOnlyConfigsIsSetAsideOnceTheyChangedAndTheGameStartedFine() throws Exception {
        Path record = goBackOfOneConfig();
        goodLaunch(false);
        write(mine, "speed = 5\n", clock + 70_000);
        assertTrue(GoBack.movedOn(game, ce));
        goodLaunch(false);
        assertTrue(Files.exists(record), "not before that launch is known to have worked");
        begin();
        assertFalse(Files.exists(record));
        try (var s = Files.list(ce)) {
            assertTrue(s.anyMatch(p -> p.getFileName().toString().startsWith("go-back-retired-")), "renamed, not deleted");
        }
        assertEquals("speed = 5\n", Files.readString(mine));
    }
}
