package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.ConfigCheckpoint;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Find the Bad Config never loses a text the player wrote: not when a round is cut off, not when they edit during it. */
class ConfigSearchKeepsEditsTest {
    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private Path mods() {
        return game.resolve("mods");
    }

    /** Each in a folder of its own, so one can be held while the others move. */
    private static String config(int i) {
        return "config/mod" + i + "/main.toml";
    }

    private void write(String path, String text) throws IOException {
        Path f = game.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
    }

    private String read(String path) throws IOException {
        return Files.readString(game.resolve(path));
    }

    private static String mine(int i) {
        return "value = my own text " + i + "\n";
    }

    @BeforeEach
    void sixEditedConfigs() throws IOException {
        Files.createDirectories(mods());
        for (int i = 0; i < 6; i++) write(config(i), "value = 1\n");
        ConfigCheckpoint.save(game, ce());
        for (int i = 0; i < 6; i++) write(config(i), mine(i));
    }

    private StripMine.State start(boolean applyNow) throws IOException {
        return ConfigStrip.start(game, ce(), ConfigStrip.suspects(game, ce(), null), "boom", true, applyNow);
    }

    private void allMineAreBack() throws IOException {
        for (int i = 0; i < 6; i++) assertEquals(mine(i), read(config(i)), config(i));
    }

    /** Every text in the config-undo folders, by path. */
    private TreeMap<String, String> keptAside() throws IOException {
        TreeMap<String, String> out = new TreeMap<>();
        try (var s = Files.walk(ce())) {
            for (Path f : s.filter(Files::isRegularFile).toList()) {
                Path rel = ce().relativize(f);
                if (rel.getName(0).toString().startsWith("config-undo-")) {
                    out.put(rel.subpath(1, rel.getNameCount()).toString().replace('\\', '/'), Files.readString(f));
                }
            }
        }
        return out;
    }

    @Test
    void aRoundCutOffTwiceByALockedFileLosesNothing() throws IOException {
        start(false);
        try (Held held = new Held(game.resolve(config(2)))) {
            assertThrows(IOException.class, () -> StripMine.advance(game, mods(), ce(), null));
            assertThrows(IOException.class, () -> StripMine.advance(game, mods(), ce(), null));
        }
        StripMine.stop(mods(), ce());
        allMineAreBack();
    }

    /** The game was killed at some point in the round: some files moved, the record says nothing about them. */
    @Test
    void aRoundKilledAfterAnyFileLosesNothing() throws IOException {
        for (int done = 1; done <= 3; done++) {
            StripMine.State planned = start(false);
            for (int i = 0; i < done; i++) {
                Path keep = ce().resolve(ConfigStrip.KEEP).resolve(config(i));
                Files.createDirectories(keep.getParent());
                Files.move(game.resolve(config(i)), keep);
                // the last one was cut between taking the player's away and putting the old one there
                if (i < done - 1) write(config(i), "value = 1\n");
            }
            assertEquals(StripMine.Status.PENDING, planned.status());
            StripMine.State s = StripMine.advance(game, mods(), ce(), null);
            assertEquals(StripMine.Status.RUNNING, s.status());
            for (int i = 0; i < 3; i++) assertEquals("value = 1\n", read(config(i)), "this round tests the old one");
            StripMine.stop(mods(), ce());
            allMineAreBack();
        }
    }

    @Test
    void stopRightAfterACutOffRoundBringsEveryFileBack() throws IOException {
        start(false);
        try (Held held = new Held(game.resolve(config(2)))) {
            assertThrows(IOException.class, () -> StripMine.advance(game, mods(), ce(), null));
        }
        StripMine.stop(mods(), ce());
        allMineAreBack();
        try (var s = Files.walk(ce().resolve(ConfigStrip.KEEP))) {
            assertEquals(List.of(), s.filter(Files::isRegularFile).toList());
        }
    }

    /** A kept file from an older search is the player's too: it goes aside, it isn't mistaken for today's. */
    @Test
    void aLeftoverFromAnOlderSearchGoesAside() throws IOException {
        Path leftover = ce().resolve(ConfigStrip.KEEP).resolve(config(0));
        Files.createDirectories(leftover.getParent());
        Files.writeString(leftover, "value = from last month\n");
        start(true);
        StripMine.stop(mods(), ce());
        allMineAreBack();
        assertEquals("value = from last month\n", keptAside().get(config(0)));
    }

    @Test
    void anEditDuringTheSearchIsKeptWhenThePlayerStops() throws IOException {
        start(true);
        write(config(1), "value = edited during the search\n");
        StripMine.State s = StripMine.stop(mods(), ce());
        allMineAreBack();
        assertEquals("value = edited during the search\n", keptAside().get(config(1)));
        assertEquals(1, keptAside().size(), "only what changed: " + keptAside());
        String folder = ConfigStrip.editsKeptIn(s);
        assertTrue(folder != null && folder.startsWith("checkengine/config-undo-"), folder);
        assertTrue(Files.isRegularFile(game.resolve(folder).resolve(config(1))), folder);
    }

    @Test
    void anEditDuringTheSearchIsKeptWhenItFinishes() throws IOException {
        StripMine.State s = start(true);
        List<String> edited = new ArrayList<>();
        for (int round = 0; round < 10 && s.active(); round++) {
            String f = s.disabled().get(0);
            String text = "value = edited in round " + round + "\n";
            write(f, text);
            edited.add(text);
            boolean crashes = !s.disabled().contains(config(4));
            s = StripMine.advance(game, mods(), ce(), crashes ? StripMine.Outcome.CRASHED : StripMine.Outcome.WORKED);
        }
        assertEquals(config(4), s.found());
        allMineAreBack();
        assertTrue(keptAside().values().containsAll(edited), edited + " not all in " + keptAside());
        assertTrue(ConfigStrip.editsKeptIn(s) != null);
        // still known after the game was closed and started again
        assertEquals(ConfigStrip.editsKeptIn(s), ConfigStrip.editsKeptIn(StripMine.finished(ce())));
    }

    @Test
    void withoutAnEditNothingIsPutAside() throws IOException {
        start(true);
        StripMine.State s = StripMine.stop(mods(), ce());
        assertEquals(new TreeMap<>(), keptAside());
        assertEquals(null, ConfigStrip.editsKeptIn(s));
        assertFalse(Files.exists(ce().resolve(ConfigStrip.KEEP).resolve(config(0))));
    }
}
