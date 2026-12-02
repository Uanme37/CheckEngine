package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.crash.WorldRescue;
import checkengine.core.model.Side;
import checkengine.core.scan.Changes;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import checkengine.core.scan.UpdateNotes;
import checkengine.core.world.SafeRemove;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 2026-12-01, one rule: a start in which a Check Engine action changed the modpack on disk (and then quit) is not
 * saved as "last worked". One test per action that changes the modpack. Each: the modpack worked (A, B, C), was
 * updated (B 0.9, C off, D and E new), reached the title screen (saved, closed normally), then the action ran. The
 * next start must keep the old "last worked", so the update screen still has every change.
 */
class ChangedOnDiskTest {
    @TempDir
    Path game;
    Path mods;

    private static final ScanOptions CLIENT = new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of());

    private Path ce() {
        return game.resolve("checkengine");
    }

    @BeforeEach
    void workedThenUpdatedThenTitle() throws Exception {
        mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("alpha", "1.0", null).writeTo(mods, "alpha-1.0.jar");
        TestJars.neoMod("beta", "1.0", null).writeTo(mods, "beta-1.0.jar");
        TestJars.neoMod("gamma", "1.0", null).writeTo(mods, "gamma-1.0.jar");
        title();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
        // the modpack update
        Files.delete(mods.resolve("beta-1.0.jar"));
        TestJars.neoMod("beta", "0.9", null).writeTo(mods, "beta-0.9.jar");
        Files.move(mods.resolve("gamma-1.0.jar"), mods.resolve("gamma-1.0.jar.disabled"));
        TestJars.neoMod("delta", "1.0", null).writeTo(mods, "delta-1.0.jar");
        TestJars.neoMod("eps", "1.0", null).writeTo(mods, "eps-1.0.jar");
        // this start reached the title screen; a little later the player pressed a Check Engine action
        title();
        Path saved = GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE);
        Files.setLastModifiedTime(saved, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 5000));
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(System.currentTimeMillis() + 60_000));
    }

    /** What the game does at the title screen, and the normal close after it. */
    private void title() throws Exception {
        Report r = PackScanner.scan(mods, CLIENT);
        GoodLaunch.save(game, ce(), PackSnapshot.of(r.jars(), r.options()));
        long saved = Files.getLastModifiedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE)).toMillis();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
    }

    /** The next start: not saved as "last worked", and the update screen still lists every change. */
    private void nextStartKeepsTheOldLastWorked(int changes) throws Exception {
        notWorked();
        PackSnapshot last = PackSnapshot.load(ce());
        assertEquals("1.0", last.mods().get("beta").version(), "last worked is still the modpack before the update");
        assertTrue(last.mods().containsKey("gamma"));
        assertFalse(last.mods().containsKey("delta"));
        assertFalse(Files.exists(ce().resolve(GoodLaunch.CHANGED)), "used once");
        Changes c = PackScanner.scan(mods, CLIENT).changes();
        assertEquals(changes, UpdateNotes.forPlayers(c).size(), c.summary());
    }

    /**
     * The action drops the title screen's save at once (NOTHING left to settle); a save still running in the
     * background finishes later and is dropped at the next start by its time (CHANGED_ON_DISK). Never WORKED.
     */
    private void notWorked() {
        GoodLaunch.Result r = GoodLaunch.settle(game, ce());
        assertTrue(r == GoodLaunch.Result.NOTHING || r == GoodLaunch.Result.CHANGED_ON_DISK, r.toString());
    }

    @Test
    void switchThemBackOnAndQuit() throws Exception {
        assertTrue(SafeRemove.switchBackOn(mods, ce(), List.of("gamma-1.0.jar")).isEmpty());
        assertTrue(Files.exists(mods.resolve("gamma-1.0.jar")));
        nextStartKeepsTheOldLastWorked(3); // beta back a version, delta and eps new; gamma is on again
    }

    @Test
    void goBackThenQuit() throws Exception {
        GoBack.apply(game, ce(), GoBack.plan(game, ce()));
        notWorked();
        assertEquals("1.0", PackSnapshot.load(ce()).mods().get("beta").version());
    }

    @Test
    void putItBackThenQuit() throws Exception {
        GoBack.apply(game, ce(), GoBack.plan(game, ce()));
        GoodLaunch.settle(game, ce()); // the start after Go back
        title(); // that start reached the title screen; then Put it back
        GoBackTest.storedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE), System.currentTimeMillis() - 5000);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(System.currentTimeMillis() + 60_000));
        assertFalse(GoBack.putBack(game, ce()).isEmpty());
        nextStartKeepsTheOldLastWorked(4); // the whole update is back: beta 0.9, gamma off, delta, eps
    }

    @Test
    void fixItOnTheJoinScreen() throws Exception {
        JoinFix.apply(List.of(new JoinFix.Step(JoinFix.Action.SWITCH_OFF, "delta", "Delta", "1.0",
                mods.resolve("delta-1.0.jar"), null)), mods, ce());
        assertFalse(Files.exists(mods.resolve("delta-1.0.jar")));
        nextStartKeepsTheOldLastWorked(3); // beta back a version, gamma off, eps new
    }

    @Test
    void undoOnTheJoinScreen() throws Exception {
        JoinFix.apply(List.of(new JoinFix.Step(JoinFix.Action.SWITCH_OFF, "delta", "Delta", "1.0",
                mods.resolve("delta-1.0.jar"), null)), mods, ce());
        GoodLaunch.settle(game, ce());
        title();
        GoBackTest.storedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE), System.currentTimeMillis() - 5000);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(System.currentTimeMillis() + 60_000));
        assertEquals(1, JoinFix.undo(mods, ce()));
        nextStartKeepsTheOldLastWorked(4);
    }

    @Test
    void findTheBadModStartedInGame() throws Exception {
        StripMine.start(mods, ce(), "Demo crash", true, true);
        notWorked();
        assertEquals("1.0", PackSnapshot.load(ce()).mods().get("beta").version());
    }

    @Test
    void findTheBadModStoppedInGame() throws Exception {
        StripMine.start(mods, ce(), "Demo crash", true, true);
        GoodLaunch.settle(game, ce());
        title();
        GoBackTest.storedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE), System.currentTimeMillis() - 5000);
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(System.currentTimeMillis() + 60_000));
        StripMine.stop(mods, ce());
        nextStartKeepsTheOldLastWorked(4);
    }

    @Test
    void badModFoundSwitchItOffAndQuit() throws Exception {
        StripMine.switchOff(mods, List.of("eps-1.0.jar"));
        nextStartKeepsTheOldLastWorked(3); // beta back a version, gamma off, delta new
    }

    @Test
    void findTheBadConfigStartedInGame() throws Exception {
        Files.createDirectories(game.resolve("config"));
        Files.writeString(game.resolve("config/a.toml"), "a = 1\n");
        Files.writeString(game.resolve("config/b.toml"), "b = 1\n");
        ConfigStrip.start(game, ce(), List.of("config/a.toml", "config/b.toml"), "Demo crash", true, false);
        nextStartKeepsTheOldLastWorked(4);
    }

    @Test
    void undoNewModsAndPutThemBack() throws Exception {
        UndoNewMods.apply(mods, ce(), List.of("eps-1.0.jar"));
        nextStartKeepsTheOldLastWorked(3);
    }

    @Test
    void rescueWorld() throws Exception {
        Path world = Files.createDirectories(game.resolve("saves/Demo World"));
        Files.writeString(world.resolve("level.dat"), "demo");
        WorldRescue.start(game, ce(), world);
        nextStartKeepsTheOldLastWorked(4);
    }

    @Test
    void aChangeBeforeTheTitleScreenStillLetsThatStartCountAsWorked() throws Exception {
        // the window before loading (Go back, Find the Bad Mod) runs before the title screen: the modpack that then
        // loads is the one on disk, so if it reaches the title screen and closes normally, it worked
        GoodLaunch.settle(game, ce());
        GoodLaunch.changedOnDisk(ce());
        Thread.sleep(5);
        title();
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
        assertEquals("0.9", PackSnapshot.load(ce()).mods().get("beta").version());
    }

    @Test
    void anActionAfterTheTitleScreenWinsEvenWhenTheSaveIsStillRunning() throws Exception {
        // the title screen's save runs in the background: it can finish after the action
        GoodLaunch.changedOnDisk(ce());
        title(); // the save ends late, but it holds the time the title screen showed
        GoBackTest.storedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE), System.currentTimeMillis() - 5000);
        assertEquals(GoodLaunch.Result.CHANGED_ON_DISK, GoodLaunch.settle(game, ce()));
    }
}
