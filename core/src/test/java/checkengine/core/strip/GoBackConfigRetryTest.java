package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.ConfigCheckpoint;
import checkengine.core.scan.GoodLaunch;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Go back from inside the game does its configs at the next start. One is locked then: it tries again, and loses nothing. */
class GoBackConfigRetryTest {
    private static final List<String> CONFIGS = List.of("config/a/main.toml", "config/b/main.toml", "config/c/main.toml",
            "config/d/main.toml");

    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private void write(String path, String text) throws IOException {
        Path f = game.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
    }

    private static String mine(String config) {
        return "speed = my own for " + config + "\n";
    }

    @BeforeEach
    void goBackFromInsideTheGame() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("demo", "1.0", null).writeTo(mods, "demo-1.0.jar");
        for (String c : CONFIGS) write(c, "speed = 1\n");
        GoodLaunch.save(game, ce(), new PackSnapshot("2026-10-28T10:00", "1.21.1", "21.1.251",
                Map.of("demo", new PackSnapshot.Entry("Demo", "1.0", "demo-1.0.jar"))));
        long saved = Files.getLastModifiedTime(GoodLaunch.pending(ce()).resolve(PackSnapshot.FILE)).toMillis();
        Files.writeString(ce().resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce()));
        for (String c : CONFIGS) write(c, mine(c));
        GoBack.apply(game, ce(), GoBack.plan(game, ce()), true, true);
        for (String c : CONFIGS) assertEquals(mine(c), Files.readString(game.resolve(c)), "nothing yet, the game runs");
    }

    private void nextStartWithOneLocked() throws IOException {
        try (Held held = new Held(game.resolve(CONFIGS.get(1)))) {
            GoBack.applyPendingConfigs(game, ce());
        }
    }

    private void everyTextIsMineAndNothingElseIsThere() throws IOException {
        for (String c : CONFIGS) assertEquals(mine(c), Files.readString(game.resolve(c)), c);
        try (var s = Files.walk(game.resolve("config"))) {
            assertEquals(new TreeSet<>(CONFIGS), new TreeSet<>(s.filter(Files::isRegularFile)
                    .map(f -> game.relativize(f).toString().replace('\\', '/')).toList()));
        }
    }

    @Test
    void aRetryKeepsTheFirstCopy() throws IOException {
        nextStartWithOneLocked();
        // the game runs with that: every mod writes its own file again
        for (String c : CONFIGS) if (!c.equals(CONFIGS.get(1))) write(c, "speed = 5 # written by the mod\n");
        GoBack.applyPendingConfigs(game, ce()); // the next start, nothing locked
        assertEquals("speed = 1\n", Files.readString(game.resolve(CONFIGS.get(1))), "the locked one went back too");
        GoBack.putBack(game, ce());
        everyTextIsMineAndNothingElseIsThere();
    }

    /** Put it back pressed while one config still waits: what did go back comes back, and the next start leaves it alone. */
    @Test
    void putItBackBeforeTheRetry() throws IOException {
        nextStartWithOneLocked();
        GoBack.putBack(game, ce());
        everyTextIsMineAndNothingElseIsThere();
        GoBack.applyPendingConfigs(game, ce());
        everyTextIsMineAndNothingElseIsThere();
    }

    @Test
    void withNothingLockedItAllGoesBackAndComesBack() throws IOException {
        GoBack.applyPendingConfigs(game, ce());
        for (String c : CONFIGS) assertEquals("speed = 1\n", Files.readString(game.resolve(c)), c);
        assertTrue(ConfigCheckpoint.changes(game, ce()).isEmpty());
        GoBack.putBack(game, ce());
        everyTextIsMineAndNothingElseIsThere();
        assertFalse(Files.exists(ce().resolve(GoBack.FILE)));
    }
}
