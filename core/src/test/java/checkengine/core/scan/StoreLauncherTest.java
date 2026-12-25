package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.4 (audit of 0.31.0: D6, D7): the Store's launcher is locked until it was tried by hand; Prism's memory steps. */
class StoreLauncherTest {
    @TempDir
    Path game;

    @Test
    void theStoreLauncherMayNotHaveItsModsSwitched() throws Exception {
        Files.writeString(game.resolve("launcher_profiles_microsoft_store.json"), "{}");
        Launcher store = Launcher.detect(game).launcher();
        assertFalse(store.movesJars());
        String line = Launcher.lockedLine(store);
        assertTrue(line.contains("Microsoft Store"), line);
        assertFalse(line.contains("in the launcher yourself"), "that launcher has no switch for mods: " + line);
        assertTrue(line.contains("mods folder"), line);
        String undo = Launcher.undoLine(store);
        assertTrue(Character.isUpperCase(undo.charAt(0)) && undo.contains("only puts back"), undo);
    }

    @Test
    void withBothFilesItIsLockedToo() throws Exception {
        Files.writeString(game.resolve("launcher_profiles_microsoft_store.json"), "{}");
        Files.writeString(game.resolve("launcher_profiles.json"), "{}");
        assertFalse(Launcher.detect(game).launcher().movesJars(), "nothing says which of the two runs it");
    }

    @Test
    void theOrdinaryMinecraftLauncherStaysOn() throws Exception {
        Files.writeString(game.resolve("launcher_profiles.json"), "{}");
        assertTrue(Launcher.detect(game).launcher().movesJars());
    }

    @Test
    void theMemoryTabNamesPrismWithACurseForgeFileLeftInIt() throws Exception {
        Path g = Files.createDirectories(game.resolve("instances/Demo/minecraft"));
        Files.writeString(game.resolve("instances/Demo/instance.cfg"), "name=Demo\nOverrideMemory=true\nMaxMemAlloc=2048\n");
        Files.writeString(g.resolve("minecraftinstance.json"), "{\"allocatedMemory\":4096}");
        Path mods = Files.createDirectories(g.resolve("mods"));
        List<Finding> said = RamAdvisor.advise(RamAdvisor.facts(g, mods));
        assertEquals(1, said.size());
        String fix = said.get(0).fix();
        assertFalse(fix.contains("CurseForge"), fix);
        assertTrue(fix.contains("right-click the instance"), fix);
    }
}
