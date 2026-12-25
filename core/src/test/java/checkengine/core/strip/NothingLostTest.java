package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.ConfigCheckpoint;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.ScanOptions;
import checkengine.core.model.Side;
import checkengine.core.world.SafeRemove;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.2: whatever Check Engine switches off or moves can be put back, also after a cut-off, a lock or damage. */
class NothingLostTest {
    @TempDir
    Path game;
    private Path mods, ce;

    @BeforeEach
    void folders() throws Exception {
        mods = Files.createDirectories(game.resolve("mods"));
        ce = Files.createDirectories(game.resolve("checkengine"));
    }

    private void mod(String id) throws Exception {
        TestJars.neoMod(id, "1", null).writeTo(mods, id + "-1.jar");
    }

    private List<String> names() throws Exception {
        try (var s = Files.list(mods)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private List<String> live() throws Exception {
        return names().stream().filter(n -> n.endsWith(".jar")).toList();
    }

    /** The mods and configs as they are now count as the last start that worked. */
    private void worked() throws Exception {
        var r = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
        PackSnapshot.of(r.jars(), r.options()).save(ce);
        ConfigCheckpoint.save(game, ce);
    }

    private Path config(String name, String text) throws Exception {
        Files.createDirectories(game.resolve("config"));
        return Files.writeString(game.resolve("config").resolve(name), text);
    }

    // ---- B6: an old x.jar.disabled is already there ----

    @Test
    void theSearchFindsTheRightModWithAnOldSwitchedOffCopyBesideIt() throws Exception {
        for (String id : List.of("a", "b", "c", "d", "e", "f", "g", "h")) mod(id);
        Path old = Files.writeString(mods.resolve("a-1.jar.disabled"), "the player's own old copy");
        List<String> all = live();
        StripMine.State s = StripMine.start(mods, ce, "x", true, true);
        for (int i = 0; i < 20 && s.active(); i++) {
            s = StripMine.advance(game, mods, ce, live().contains("a-1.jar") ? StripMine.Outcome.CRASHED : StripMine.Outcome.WORKED);
        }
        assertEquals("a-1.jar", s.found());
        assertEquals(all, live(), "every mod is back on");
        assertEquals("the player's own old copy", Files.readString(old));
        assertEquals(9, names().size(), names().toString());
    }

    @Test
    void goBackReallySwitchesItOffAndPutItBackBringsBackTheRightFile() throws Exception {
        mod("a");
        worked();
        mod("n");
        byte[] mine = Files.readAllBytes(mods.resolve("n-1.jar"));
        Path old = Files.writeString(mods.resolve("n-1.jar.disabled"), "an old copy");
        GoBack.apply(game, ce, GoBack.plan(game, ce));
        assertEquals(List.of("a-1.jar"), live());
        assertEquals("an old copy", Files.readString(old));
        GoBack.putBack(game, ce);
        assertEquals(List.of("a-1.jar", "n-1.jar"), live());
        org.junit.jupiter.api.Assertions.assertArrayEquals(mine, Files.readAllBytes(mods.resolve("n-1.jar")));
        assertEquals("an old copy", Files.readString(old));
    }

    @Test
    void undoNewModsToo() throws Exception {
        mod("a");
        worked();
        mod("n");
        Files.writeString(mods.resolve("n-1.jar.disabled"), "an old copy");
        UndoNewMods.apply(mods, ce, UndoNewMods.plan(mods, ce));
        assertEquals(List.of("a-1.jar"), live());
        assertEquals(List.of("n-1.jar"), UndoNewMods.putBack(mods, ce));
        assertEquals(List.of("a-1.jar", "n-1.jar"), live());
        assertEquals("an old copy", Files.readString(mods.resolve("n-1.jar.disabled")));
    }

    // ---- B7: the game died between a rename and its record ----

    private void state(String key, String value) throws Exception {
        Path f = ce.resolve(StripMine.STATE_FILE);
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(f)) {
            p.load(in);
        }
        p.setProperty(key, value);
        try (var out = Files.newBufferedWriter(f)) {
            p.store(out, null);
        }
    }

    @Test
    void theRecordNamesEveryJarBeforeItIsRenamed() throws Exception {
        for (String id : List.of("a", "b", "c", "d")) mod(id);
        StripMine.State s = StripMine.start(mods, ce, "x", true, false);
        // stop the round at its second rename: that jar can't be moved, and what is on the record then is what a
        // game that died right there leaves behind
        List<String> want = s.toDisable();
        assertEquals(2, want.size());
        List<String> seen = new java.util.ArrayList<>();
        StripMine.beforeRename = f -> seen.add(f + (StripMine.load(ce).disabled().contains(f) ? " on record" : " NOT on record"));
        try {
            StripMine.advance(game, mods, ce, null);
        } finally {
            StripMine.beforeRename = null;
        }
        assertEquals(want.stream().map(f -> f + " on record").toList(), seen);
    }

    @Test
    void aRoundCutOffBeforeItsRenamesIsFinishedAndStopPutsAllBack() throws Exception {
        for (String id : List.of("a", "b", "c", "d")) mod(id);
        StripMine.State s = StripMine.start(mods, ce, "x", true, false);
        state("disabled", String.join("\n", s.toDisable())); // saved, then the PC went off: nothing renamed yet
        s = StripMine.advance(game, mods, ce, null);
        assertEquals(2, live().size(), "the round really switches them off");
        StripMine.stop(mods, ce);
        assertEquals(4, live().size());
    }

    // ---- B10: a jar that can't go back on ----

    @Test
    void stopGoesOnPastALockedJarNamesItAndTheNextStartSwitchesItOn() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"),
                "only Windows can lock a single file");
        for (String id : List.of("a", "b", "c", "d", "e", "f")) mod(id);
        StripMine.State s = StripMine.start(mods, ce, "x", true, true);
        String first = s.disabled().get(0);
        assertEquals(3, s.disabled().size());
        try (Held held = new Held(mods.resolve(first + ".disabled"))) {
            StripMine.State stopped = StripMine.stop(mods, ce);
            assertEquals(StripMine.Status.STOPPED, stopped.status());
            assertEquals(List.of(first), stopped.disabled(), "the one that is still off, by name");
            StripMine.clear(ce);
        }
        assertEquals(5, live().size());
        StripMine.applyPending(mods);
        assertEquals(6, live().size(), "switched on at the next start, also after the result was shown");
    }

    @Test
    void aModSwitchedOffOnPurposeAfterwardsStaysOff() throws Exception {
        for (String id : List.of("a", "b", "c", "d", "e", "f")) mod(id);
        String first = StripMine.start(mods, ce, "x", true, true).disabled().get(0);
        try (Held held = new Held(mods.resolve(first + ".disabled"))) {
            StripMine.stop(mods, ce);
            StripMine.switchOff(mods, List.of(first)); // "Quit and fix it" on the result
        }
        StripMine.applyPending(mods);
        assertFalse(live().contains(first));
    }

    // ---- B9: two join fixes, one Undo ----

    @Test
    void oneUndoBringsBackTheModsOfBothJoinFixes() throws Exception {
        for (String id : List.of("a", "b", "c")) mod(id);
        JoinFix.apply(List.of(off("a")), mods, ce);
        JoinFix.apply(List.of(off("b")), mods, ce);
        assertEquals(List.of("c-1.jar"), live());
        assertEquals(2, JoinFix.undo(mods, ce));
        assertEquals(3, live().size());
    }

    private JoinFix.Step off(String id) {
        return new JoinFix.Step(JoinFix.Action.SWITCH_OFF, id, id, null, mods.resolve(id + "-1.jar"), null);
    }

    // ---- B17: paths out of the folder, and a file in the way ----

    @Test
    void aRecordCanNeverMoveAFileOutsideItsFolder() throws Exception {
        Path outside = Files.writeString(game.resolve("notes.txt.disabled"), "mine");
        Files.writeString(ce.resolve(JoinFix.UNDO_FILE), "enable\t../notes.txt.disabled\npending\t../notes.txt\nremove\t../notes.txt.disabled\n");
        JoinFix.undo(mods, ce);
        assertTrue(Files.exists(outside), "join undo");

        for (String id : List.of("a", "b", "c", "d")) mod(id);
        StripMine.start(mods, ce, "x", true, true);
        state("disabled", "../notes.txt");
        StripMine.stop(mods, ce);
        assertTrue(Files.exists(outside), "search");

        config("a.toml", "a=1");
        worked();
        Path index = ce.resolve("last-good-configs").resolve("index.properties");
        if (!Files.exists(index)) {
            try (var s = Files.walk(ce)) {
                index = s.filter(p -> p.getFileName().toString().equals("index.properties")).findFirst().orElseThrow();
            }
        }
        Files.writeString(index, Files.readString(index) + "\n../outside.toml=abc\n");
        Path live = Files.writeString(game.resolveSibling(game.getFileName() + "-outside.toml"), "mine");
        ConfigCheckpoint.restoreOne(game, ce, "../" + live.getFileName());
        assertEquals("mine", Files.readString(live), "config restore");
        Files.move(live, game.resolve("outside-done.toml"));
    }

    @Test
    void anOldRemoveLineNeverReplacesASwitchedOffJar() throws Exception {
        mod("a");
        Path old = Files.writeString(mods.resolve("a-1.jar.disabled"), "an old copy");
        Files.writeString(ce.resolve(JoinFix.UNDO_FILE), "remove\ta-1.jar\n");
        JoinFix.undo(mods, ce);
        assertEquals("an old copy", Files.readString(old));
        assertEquals(List.of(), live());
    }

    // ---- B11: a cut-off "last worked" list ----

    @Test
    void aCutOffListOfTheModsThatWorkedIsNoList() throws Exception {
        for (String id : List.of("a", "b", "c", "d", "e", "f")) mod(id);
        worked();
        Path f = ce.resolve(PackSnapshot.FILE);
        List<String> lines = Files.readAllLines(f);
        for (int keep = 0; keep < lines.size(); keep++) {
            Files.write(f, lines.subList(0, keep));
            assertTrue(GoBack.plan(game, ce).turnOff().isEmpty(), "cut off after line " + keep);
        }
        // one mod's line lost in the middle
        Files.write(f, lines.stream().filter(l -> !l.startsWith("mod.c")).toList());
        assertNull(PackSnapshot.load(ce));
        // a file from before 0.31.2 has no count and still counts
        Files.write(f, lines.stream().filter(l -> !l.startsWith("count")).toList());
        assertEquals(6, PackSnapshot.load(ce).mods().size());
    }

    // ---- B12: Put it back while the game runs ----

    @Test
    void inTheGameTheConfigsWaitForTheNextStart() throws Exception {
        Path f = config("a.toml", "worked=1");
        worked();
        Files.writeString(f, "mine=1");
        GoBack.apply(game, ce, GoBack.plan(game, ce));
        assertEquals("worked=1", Files.readString(f));

        GoBack.PutBackResult r = GoBack.putBackNow(game, ce, true);
        assertFalse(r.complete());
        assertEquals("worked=1", Files.readString(f), "a running mod would write over it as the game closes");
        assertFalse(GoBack.done(ce), "nothing more to press");
        assertNull(GoBack.undoSummary(ce));
        Files.writeString(f, "saved as the game closed=1"); // the mod's own save
        GoBack.tidy(game, ce, true);
        GoBack.applyPendingConfigs(game, ce);
        assertEquals("mine=1", Files.readString(f));
        GoBack.applyPendingConfigs(game, ce);
        assertEquals("mine=1", Files.readString(f));
    }

    @Test
    void aSecondGoBackBeforeTheRestartCallsThatOff() throws Exception {
        mod("a");
        Path f = config("a.toml", "worked=1");
        worked();
        Files.writeString(f, "mine=1");
        GoBack.apply(game, ce, GoBack.plan(game, ce));
        GoBack.putBackNow(game, ce, true);
        mod("n");
        GoBack.apply(game, ce, GoBack.plan(game, ce), true, true);
        GoBack.applyPendingConfigs(game, ce);
        assertEquals("worked=1", Files.readString(f));
        GoBack.putBack(game, ce);
        assertEquals("mine=1", Files.readString(f), "still undone by Put it back");
        assertTrue(live().contains("n-1.jar"));
    }

    // ---- B13: damaged records ----

    @Test
    void anEmptiedGoBackRecordIsSaidWithTheModsThatAreOff() throws Exception {
        mod("a");
        worked();
        mod("n");
        GoBack.apply(game, ce, GoBack.plan(game, ce));
        Files.writeString(ce.resolve(GoBack.FILE), "");
        GoBack.tidy(game, ce, false);
        assertTrue(Files.exists(ce.resolve(GoBack.FILE)), "not put aside without a word");
        GoBack.PutBackResult r = GoBack.putBackNow(game, ce);
        assertFalse(r.complete());
        assertTrue(String.join("\n", r.left()).contains("n-1.jar"), r.toString());
        assertTrue(String.join("\n", r.said()).contains("n-1.jar"), r.toString());
    }

    @Test
    void theCheckNamesTheModsOfADamagedRecord() throws Exception {
        for (String id : List.of("a", "b", "c", "d")) mod(id);
        List<String> off = StripMine.start(mods, ce, "x", true, true).disabled();
        for (String text : List.of("", "status=RUN", "suspects=a")) {
            Files.writeString(ce.resolve(StripMine.STATE_FILE), text);
            var r = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
            assertTrue(r.findings().stream().anyMatch(f -> (f.title() + f).contains(off.get(0)) && f.toString().contains(off.get(1))),
                    r.findings().toString());
        }
    }

    // ---- B14: a damaged copy of a config ----

    @Test
    void aDamagedOrMissingCopyIsNeverPutBack() throws Exception {
        Path a = config("a.toml", "worked=1"), b = config("b.toml", "worked=1"), c = config("c.toml", "worked=1");
        worked();
        for (Path p : List.of(a, b, c)) Files.writeString(p, "mine=1");
        Files.writeString(ConfigCheckpoint.savedCopy(ce, "config/a.toml"), "wor");
        Files.move(ConfigCheckpoint.savedCopy(ce, "config/b.toml"), game.resolve("gone.toml"));
        GoBack.Plan plan = GoBack.plan(game, ce);
        assertEquals(List.of("config/c.toml"), plan.configs().stream().map(ConfigCheckpoint.Change::path).toList());
        assertEquals(Set.of("config/a.toml", "config/b.toml"), Set.copyOf(plan.notKept()));
        GoBack.apply(game, ce, plan);
        assertEquals("mine=1", Files.readString(a));
        assertEquals("mine=1", Files.readString(b));
        assertEquals("worked=1", Files.readString(c));
        ConfigCheckpoint.restore(game, ce);
        ConfigCheckpoint.restoreOne(game, ce, "config/a.toml");
        ConfigCheckpoint.restoreOne(game, ce, "config/b.toml");
        assertEquals("mine=1", Files.readString(a));
        assertEquals("mine=1", Files.readString(b));
    }
}
