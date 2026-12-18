package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31: which launcher runs a modpack, told by that launcher's own files only, one test per launcher. */
class LauncherTest {
    @TempDir
    Path root;

    @AfterEach
    void forget() {
        System.clearProperty(Launcher.PROPERTY);
    }

    private Path dir(String path) throws Exception {
        return Files.createDirectories(root.resolve(path));
    }

    private static void file(Path p) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "{}");
    }

    @Test
    void curseForge() throws Exception {
        Path game = dir("curseforge/minecraft/Instances/Demo Realms");
        file(game.resolve("minecraftinstance.json"));
        assertEquals(Launcher.CURSEFORGE, Launcher.detect(game).launcher());
    }

    @Test
    void prismLauncher() throws Exception {
        file(root.resolve("PrismLauncher/prismlauncher.cfg"));
        Path game = dir("PrismLauncher/instances/Demo Realms/minecraft");
        file(game.getParent().resolve("instance.cfg"));
        file(game.getParent().resolve("mmc-pack.json"));
        assertEquals(Launcher.PRISM, Launcher.detect(game).launcher());
        // a Prism instance in a folder of the player's choosing: no settings file above it, still Prism's own files
        Path elsewhere = dir("Games/Demo Realms/.minecraft");
        file(elsewhere.getParent().resolve("instance.cfg"));
        assertEquals(Launcher.PRISM, Launcher.detect(elsewhere).launcher());
    }

    @Test
    void multiMc() throws Exception {
        file(root.resolve("MultiMC/multimc.cfg"));
        Path game = dir("MultiMC/instances/Demo Realms/.minecraft");
        file(game.getParent().resolve("instance.cfg"));
        assertEquals(Launcher.MULTIMC, Launcher.detect(game).launcher());
    }

    @Test
    void modrinthApp() throws Exception {
        file(root.resolve("ModrinthApp/app.db"));
        Path game = dir("ModrinthApp/profiles/Demo Realms");
        dir("ModrinthApp/profiles/Demo Realms/mods");
        assertEquals(Launcher.MODRINTH, Launcher.detect(game).launcher());
        // a folder called profiles with no app database beside it is nobody's
        assertEquals(Launcher.UNKNOWN, Launcher.detect(dir("Backups/profiles/Demo Realms")).launcher());
    }

    @Test
    void ftbApp() throws Exception {
        Path game = dir(".ftba/instances/Demo Realms");
        file(game.resolve("instance.json"));
        dir(".ftba/instances/Demo Realms/.ftbapp");
        assertEquals(Launcher.FTB, Launcher.detect(game).launcher());
    }

    @Test
    void atLauncher() throws Exception {
        Path game = dir("ATLauncher/instances/DemoRealms");
        file(game.resolve("instance.json"));
        dir("ATLauncher/instances/DemoRealms/disabledmods");
        assertEquals(Launcher.ATLAUNCHER, Launcher.detect(game).launcher());
        // or by ATLauncher's own settings file, before any mod was switched off
        file(root.resolve("ATLauncher/configs/ATLauncher.json"));
        Path other = dir("ATLauncher/instances/Other");
        file(other.resolve("instance.json"));
        assertEquals(Launcher.ATLAUNCHER, Launcher.detect(other).launcher());
    }

    @Test
    void minecraftLauncher() throws Exception {
        Path game = dir(".minecraft");
        file(game.resolve("launcher_profiles.json"));
        assertEquals(Launcher.MINECRAFT, Launcher.detect(game).launcher());
    }

    @Test
    void noLauncherFilesOrTwoLaunchersFilesIsNotKnown() throws Exception {
        assertEquals(Launcher.UNKNOWN, Launcher.detect(dir("somewhere/Demo Realms")).launcher());
        // a CurseForge record inside a Prism instance: which one is it? Not known, so nothing gets switched
        Path game = dir("PrismLauncher/instances/Demo Realms/minecraft");
        file(game.getParent().resolve("instance.cfg"));
        file(game.resolve("minecraftinstance.json"));
        Launcher.Found found = Launcher.detect(game);
        assertEquals(Launcher.UNKNOWN, found.launcher());
        assertEquals(List.of(Launcher.CURSEFORGE, Launcher.PRISM), found.seen());
    }

    @Test
    void onlyTheLaunchersTriedByHandMayHaveTheirModsSwitched() {
        for (Launcher l : Launcher.values()) {
            boolean on = l == Launcher.CURSEFORGE || l == Launcher.PRISM || l == Launcher.MULTIMC || l == Launcher.MINECRAFT
                    || l == Launcher.DEV;
            assertEquals(on, l.movesJars(), l.name());
        }
    }

    @Test
    void decidedOnceAtTheStartAndADevelopmentGameKeepsEverything() throws Exception {
        assertNull(Launcher.current(), "nothing decided: a test or a tool");
        assertTrue(Launcher.jarsAllowed());
        assertNull(Launcher.lockedLine());
        Path game = dir(".ftba/instances/Demo Realms");
        file(game.resolve("instance.json"));
        dir(".ftba/instances/Demo Realms/.ftbapp");
        assertEquals(Launcher.DEV, Launcher.decide(game, true));
        assertTrue(Launcher.jarsAllowed());
        assertEquals(Launcher.DEV, Launcher.decide(game, false), "decided once for this game");
        System.clearProperty(Launcher.PROPERTY);
        assertEquals(Launcher.FTB, Launcher.decide(game, false));
        assertFalse(Launcher.jarsAllowed());
        assertEquals("Check Engine can't switch mods on or off in FTB App yet. You can do it in the launcher yourself.",
                Launcher.lockedLine());
        System.setProperty(Launcher.PROPERTY, Launcher.UNKNOWN.name());
        assertEquals("Check Engine can't switch mods on or off in this launcher yet. You can do it in the launcher yourself.",
                Launcher.lockedLine());
    }
}
