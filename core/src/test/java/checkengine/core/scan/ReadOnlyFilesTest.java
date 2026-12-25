package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One read-only jar or config must not stop later starts from counting as "last worked" (0.31.2). */
class ReadOnlyFilesTest {
    @TempDir
    Path game;

    @AfterEach
    void letTheTestFolderGo() throws Exception {
        try (var s = Files.walk(game)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) p.toFile().setWritable(true);
        }
    }

    @Test
    void fourStartsWithAReadOnlyJarAndConfigAllCount() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods")), ce = game.resolve("checkengine");
        Path jar = TestJars.neoMod("a", "1", null).writeTo(mods, "a-1.jar");
        Path config = Files.writeString(Files.createDirectories(game.resolve("config")).resolve("a.toml"), "round=0");
        for (int i = 1; i <= 4; i++) {
            config.toFile().setWritable(true);
            Files.writeString(config, "round=" + i);
            assertTrue(config.toFile().setReadOnly());
            assertTrue(jar.toFile().setReadOnly());
            TestJars.neoMod("m" + i, "1", null).writeTo(mods, "m" + i + "-1.jar");
            var r = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
            GoodLaunch.save(game, ce, PackSnapshot.of(r.jars(), r.options()));
            long saved = PackSnapshot.startedAt(GoodLaunch.pending(ce).resolve(PackSnapshot.FILE));
            Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(saved + 1000));
            assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce), "start " + i);
            assertEquals(i + 1, PackSnapshot.load(ce).mods().size());
            assertEquals("round=" + i, Files.readString(ConfigCheckpoint.savedCopy(ce, "config/a.toml")));
            assertNotNull(KeptJars.usable(ce, "a-1.jar"), "the read-only jar is kept too");
            assertFalse(Files.isWritable(jar), "the player's own mark stays");
            assertFalse(Files.isWritable(config));
        }
    }
}
