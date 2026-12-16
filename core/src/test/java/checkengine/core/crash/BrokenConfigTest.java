package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.30: the one settings file a crash names is renamed, and never a file that could be a good one. */
class BrokenConfigTest {
    private static final long CRASH = 1_797_000_000_000L;
    private static final String COMMON = "Caused by: net.neoforged.fml.config.ConfigFileTypeHandler$ConfigLoadingException: "
            + "Failed loading config file demo-common.toml of type COMMON for modid demolib\n";
    private static final String SERVER = "Failed loading config file demo-server.toml of type SERVER for modid demolib\n";
    @TempDir
    Path game;

    private Path file(String path, String text, long at) throws Exception {
        Path f = game.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
        Files.setLastModifiedTime(f, FileTime.fromMillis(at));
        return f;
    }

    private void world(String name, long opened) throws Exception {
        file("saves/" + name + "/session.lock", "x", opened);
    }

    @Test
    void renamesOnlyTheFileTheCrashNamesAndNeverOverAnOlderOne() throws Exception {
        Path broken = file("config/demo-common.toml", "speed = = 1", CRASH - 60_000);
        Path other = file("config/demo-client.toml", "", CRASH - 60_000);
        file("config/demo-common.toml.broken", "an older one", CRASH - 90_000);
        BrokenConfig.Found f = BrokenConfig.find(game, COMMON, CRASH);
        assertEquals("config/demo-common.toml", f.path());
        assertEquals("demolib", f.mod());
        assertEquals("demo-common.toml.broken2", BrokenConfig.rename(f));
        assertFalse(Files.exists(broken));
        assertTrue(Files.exists(other));
        assertEquals("an older one", Files.readString(game.resolve("config/demo-common.toml.broken")));
        assertEquals("speed = = 1", Files.readString(game.resolve("config/demo-common.toml.broken2")));
        assertNull(BrokenConfig.find(game, COMMON, CRASH), "it is done: not offered again");
    }

    @Test
    void aFileWrittenSinceTheCrashIsLeftAlone() throws Exception {
        file("config/demo-common.toml", "speed = 1", CRASH + 60_000);
        assertNull(BrokenConfig.find(game, COMMON, CRASH));
    }

    @Test
    void aPathOutsideTheConfigFolderIsNeverTaken() throws Exception {
        file("demo-common.toml", "x", CRASH - 60_000);
        assertNull(BrokenConfig.find(game, COMMON.replace("demo-common.toml", "../demo-common.toml"), CRASH));
        assertNull(BrokenConfig.find(game, "nothing about a config here", CRASH));
    }

    @Test
    void aServerConfigIsTheEmptyOneInWhateverWorld() throws Exception {
        world("Old World", CRASH - 900_000);
        world("New World", CRASH - 30_000);
        file("saves/New World/serverconfig/demo-server.toml", "speed = 1", CRASH - 90_000);
        file("saves/Old World/serverconfig/demo-server.toml", "\0\0\0\0", CRASH - 90_000);
        assertEquals("saves/Old World/serverconfig/demo-server.toml", BrokenConfig.find(game, SERVER, CRASH).path());
    }

    @Test
    void elseItIsTheOneOfTheWorldThatWasOpenedLast() throws Exception {
        world("Old World", CRASH - 900_000);
        world("New World", CRASH - 30_000);
        file("saves/Old World/serverconfig/demo-server.toml", "speed = 1", CRASH - 90_000);
        assertNull(BrokenConfig.find(game, SERVER, CRASH), "the world opened last doesn't have it: no guess");
        file("saves/New World/serverconfig/demo-server.toml", "speed = = 1", CRASH - 90_000);
        assertEquals("saves/New World/serverconfig/demo-server.toml", BrokenConfig.find(game, SERVER, CRASH).path());
    }

    @Test
    void saysDovetailHasACopyOnlyWhenItDoesAndTheCopyIsNotEmpty() throws Exception {
        file("config/demo-common.toml", "", CRASH - 60_000);
        Path copy = file("dovetail/mine/demo-common.toml", "speed = 4", CRASH - 900_000);
        TestJars.neoMod("demolib", "1.0", null).writeTo(Files.createDirectories(game.resolve("mods")), "demolib-1.0.jar");
        BrokenConfig.Found f = BrokenConfig.find(game, COMMON, CRASH);
        assertNull(BrokenConfig.dovetailCopy(f), "Dovetail isn't installed any more: its copy can be old");
        TestJars.neoMod("dovetail", "1.1.0", null).writeTo(game.resolve("mods"), "dovetail-neoforge-1.21.1-1.1.0.jar");
        assertEquals(StoppedSuddenly.minute(CRASH - 900_000), BrokenConfig.dovetailCopy(f));
        Files.writeString(copy, "");
        assertNull(BrokenConfig.dovetailCopy(f));
    }

    // ---- 0.30: the copy Check Engine kept at the last start that worked goes back first ----

    private Path ce() {
        return game.resolve("checkengine");
    }

    private Path kept(String path, String text) throws Exception {
        Path f = checkengine.core.scan.ConfigCheckpoint.savedCopy(ce(), path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
        Files.setLastModifiedTime(f, FileTime.fromMillis(CRASH - 3_600_000));
        return f;
    }

    @Test
    void theKeptCopyGoesBackAndTheBrokenFileIsMovedAsideNeverDeleted() throws Exception {
        Path broken = file("config/demo-common.toml", "speed = = 1", CRASH - 60_000);
        Path copy = kept("config/demo-common.toml", "speed = 4");
        file("config/demo-common.toml.broken", "an older one", CRASH - 90_000);
        BrokenConfig.Found f = BrokenConfig.find(game, COMMON, CRASH);
        assertEquals(copy, BrokenConfig.goodCopy(f, ce()));
        assertEquals(StoppedSuddenly.minute(CRASH - 3_600_000), BrokenConfig.goodCopyDate(f, ce()));

        assertEquals("demo-common.toml.broken2", BrokenConfig.putBack(f, ce()));

        assertEquals("speed = 4", Files.readString(broken), "the player's settings from the start that worked");
        assertEquals("speed = = 1", Files.readString(game.resolve("config/demo-common.toml.broken2")), "the broken file is kept");
        assertEquals("an older one", Files.readString(game.resolve("config/demo-common.toml.broken")), "never written over");
        assertEquals("speed = 4", Files.readString(copy), "the kept copy stays where it is");
        assertNull(BrokenConfig.find(game, COMMON, CRASH), "it is done: not offered again");
    }

    @Test
    void noKeptCopyNoOffer() throws Exception {
        file("config/demo-common.toml", "speed = = 1", CRASH - 60_000);
        BrokenConfig.Found f = BrokenConfig.find(game, COMMON, CRASH);
        assertNull(BrokenConfig.goodCopy(f, ce()), "none kept");
        assertThrows(java.io.IOException.class, () -> BrokenConfig.putBack(f, ce()));
        assertEquals("speed = = 1", Files.readString(game.resolve("config/demo-common.toml")), "nothing was moved");
        kept("config/demo-common.toml", "   ");
        assertNull(BrokenConfig.goodCopy(f, ce()), "an empty copy is no help");
        kept("config/demo-common.toml", "speed = = 1");
        assertNull(BrokenConfig.goodCopy(f, ce()), "the same text as the broken file is no help");
    }

    @Test
    void aWorldsOwnSettingsFileHasNoKeptCopy() throws Exception {
        world("Alpha", CRASH - 5_000);
        file("saves/Alpha/serverconfig/demo-server.toml", "x = = 1", CRASH - 60_000);
        kept("saves/Alpha/serverconfig/demo-server.toml", "x = 1");
        BrokenConfig.Found f = BrokenConfig.find(game, SERVER, CRASH);
        assertNotNull(f);
        assertNull(BrokenConfig.goodCopy(f, ce()), "only files in the config folder are kept: rename is the only offer");
    }
}
