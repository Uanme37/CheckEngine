package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.PackInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackInfoTest {
    @TempDir
    Path game;

    /** CurseForge: the modpack's own name from the manifest part, not the name the launcher shows (the player's). */
    @Test
    void readsTheModpacksNameFromTheManifestNotTheLaunchersName() throws Exception {
        Files.writeString(game.resolve("minecraftinstance.json"), """
                {"baseModLoader":{"name":"neoforge-21.1.209","forgeVersion":"21.1.209"},
                 "installedAddons":[{"name":"Create","addonID":1}],
                 "manifest":{"minecraft":{"version":"1.21.1"},"name":"Test Pack","version":"1.4"},
                 "name":"Maria Garcia Pack","isUnlocked":true}""");
        PackInfo p = PackInfo.load(game);
        assertEquals("Test Pack", p.name());
        assertEquals("Test Pack", p.headlineName());
        assertNull(p.supportLink());
    }

    /** A profile the player made themselves: the launcher has a name for it, the modpack has no file. No name. */
    @Test
    void neverUsesTheNameTypedIntoALauncher() throws Exception {
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"Maria Garcia Pack\",\"manifest\":null,\"isUnlocked\":true}");
        assertNull(PackInfo.load(game).name());
        assertNull(PackInfo.load(game).headlineName());
        Path instance = game.resolve("Maria Garcia Pack");
        Path dotMinecraft = instance.resolve(".minecraft");
        Files.createDirectories(dotMinecraft);
        Files.writeString(instance.resolve("instance.cfg"), "InstanceType=OneSix\nname=Maria Garcia Pack\n");
        assertNull(PackInfo.load(dotMinecraft).name());
    }

    /** The pack maker's file wins, and a support link must be a web link. */
    @Test
    void thePackMakersSettingsWin() throws Exception {
        Files.createDirectories(game.resolve("config"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"Test Pack (1)\"}");
        Files.writeString(game.resolve("config").resolve(PackInfo.FILE),
                "pack_name=Test Pack\nsupport_link=https://discord.gg/example\n");
        PackInfo p = PackInfo.load(game);
        assertEquals("Test Pack", p.name());
        assertEquals("https://discord.gg/example", p.supportLink());

        Files.writeString(game.resolve("config").resolve(PackInfo.FILE), "support_link=javascript:alert(1)\n");
        assertNull(PackInfo.load(game).supportLink());
    }

    @Test
    void writesAnExampleNotTheRealFile() throws Exception {
        Files.createDirectories(game.resolve("config"));
        PackInfo p = PackInfo.load(game);
        assertNull(p.name());
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(game.resolve("config").resolve(PackInfo.FILE)));
        PackInfo.writeExample(game);
        assertTrue(Files.readString(game.resolve("config").resolve(PackInfo.EXAMPLE_FILE)).contains("support_link="));
    }

    @Test
    void aLongNameIsLeftOutOfTheHeadline() {
        assertNull(new PackInfo("Demo Realms - RPG with Magic Origins Quests Adventure", null).headlineName());
    }

    /** Quiet mode: the pack maker hides warnings players don't need; problems that stop the game always show. */
    @Test
    void quietModeHidesWarningsNeverProblems() throws Exception {
        Files.createDirectories(game.resolve("config"));
        Files.writeString(game.resolve("config").resolve(PackInfo.FILE),
                "hide_warnings=same-job-mods, Xaero's Minimap, update-notes\n");
        PackInfo pack = PackInfo.load(game);
        var sameJob = new checkengine.core.scan.Finding(
                checkengine.core.scan.Finding.Severity.WARNING, "same-job-mods", "2 minimaps: a and b",
                "", "", java.util.List.of());
        var dupe = new checkengine.core.scan.Finding(
                checkengine.core.scan.Finding.Severity.WARNING, "duplicate-mod",
                "Duplicate mod: Xaero's Minimap", "", "", java.util.List.of());
        var other = new checkengine.core.scan.Finding(
                checkengine.core.scan.Finding.Severity.WARNING, "duplicate-mod", "Duplicate mod: JEI",
                "", "", java.util.List.of());
        var missing = new checkengine.core.scan.Finding(
                checkengine.core.scan.Finding.Severity.ERROR, "same-job-mods", "Missing mod: create",
                "", "", java.util.List.of());
        assertEquals(java.util.List.of(other, missing), pack.visible(java.util.List.of(sameJob, dupe, other, missing)));
        assertTrue(pack.hidesScreen("update-notes"));
        assertTrue(!pack.hidesScreen("settings"));

        Files.writeString(game.resolve("config").resolve(PackInfo.FILE), "quiet=true\n");
        PackInfo quiet = PackInfo.load(game);
        assertEquals(java.util.List.of(missing), quiet.visible(java.util.List.of(sameJob, dupe, other, missing)));
        assertTrue(quiet.hidesScreen("settings"));
    }

    @Test
    void goBackPutsModsOnlyFirstWhenTheBlamedModChangedUnlessTheMakerChose() throws Exception {
        assertTrue(PackInfo.goBackConfigsFirst(game, false), "no answer about a changed mod: mods and configs");
        assertEquals(false, PackInfo.goBackConfigsFirst(game, true), "the blamed mod changed: mods only");
        java.nio.file.Files.createDirectories(game.resolve("config"));
        java.nio.file.Files.writeString(game.resolve("config").resolve(PackInfo.FILE), "go_back_configs=true\n");
        assertTrue(PackInfo.goBackConfigsFirst(game, true), "the modpack maker's choice wins");
        java.nio.file.Files.writeString(game.resolve("config").resolve(PackInfo.FILE), "go_back_configs=mods\n");
        assertEquals(false, PackInfo.goBackConfigsFirst(game, false));
    }
}
