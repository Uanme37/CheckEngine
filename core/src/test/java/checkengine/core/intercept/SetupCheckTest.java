package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SetupCheckTest {
    @TempDir
    Path game;

    /** CurseForge pack with the author's 11.5 GB recommendation, launched with 4 GB: warn, in CurseForge's words. */
    @Test
    void farTooLittleMemoryIsCaught() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("minecraftinstance.json"),
                "{\"name\":\"Maria Garcia Pack\",\"manifest\":{\"name\":\"Test Pack\",\"version\":\"1.4\"},\"recommendedRam\":11776,\"isUnlocked\":true}");
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        assertEquals("Low memory for Test Pack", w.headline());
        assertEquals("Has 4 GB, should have 11.5 GB", w.codeLabel(), "the line under the title has the real numbers");
        assertEquals("Has 4 GB, should have 11.5 GB", PageCard.spec(Popup.settingPage(w,
                new java.util.concurrent.atomic.AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> { })).header().subtitle());
        assertEquals("Test Pack recommends 11.5 GB.", w.problem(), "only whose number it is: the two numbers are under the title");
        assertTrue(w.fixNote().startsWith("CurseForge:"), w.fixNote());
        assertTrue(w.fix().contains("helps") && w.detail().contains("can run on less"), w.fix());
        assertTrue(w.quitFirst());
    }

    /** A bit under the recommendation is fine: only far too little gets a window. */
    @Test
    void aLittleUnderIsNotWorthAWindow() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"P\",\"recommendedRam\":12000}");
        assertNull(SetupCheck.memory(game, 8192));
        assertNull(SetupCheck.memory(game, 12544));
    }

    /** A real 26.1 pack: CurseForge said 4 GB, loading alone used 2.7 GB, 4 GB crashed with out of memory: warn. */
    @Test
    void measuredUseBeatsATooLowCurseForgeNumber() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("checkengine"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"Big Pack\",\"recommendedRam\":4096}");
        Files.writeString(game.resolve("checkengine").resolve("ram.properties"), "max_mb=12544\nused_after_load_mb=2714\n");
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        // Rule since 2026-11-30: the author's number and the higher measurement are both shown, each said to be whose.
        // (Before: only "Check Engine measured this on your last launch.")
        assertEquals("The modpack recommends 4 GB. Check Engine measured about 6 GB on your last launch.", w.problem());
        assertEquals("Has 4 GB, should have 6 GB", w.codeLabel(), "the higher of the two is what it should have");
        assertNull(SetupCheck.memory(game, 8192));
    }

    /** A made-up file in the shape CurseForge really writes for an installed modpack (key names from a real one). */
    private static String installedInstance(String name, int recommendedRam) {
        return "{\"baseModLoader\":{\"name\":\"neoforge-21.1.251\"},\"isUnlocked\":false,\"javaArgsOverride\":null,"
                + "\"lastPlayed\":\"2026-11-20T18:39:31Z\",\"playedCount\":3,\"timePlayed\":0,"
                + "\"manifest\":{\"minecraft\":{\"version\":\"1.21.1\",\"modLoaders\":[{\"id\":\"neoforge-21.1.251\",\"primary\":true}],"
                + "\"recommendedRam\":" + recommendedRam + "},\"manifestType\":\"minecraftModpack\",\"manifestVersion\":1,"
                + "\"name\":\"" + name + "\",\"version\":\"1.2.1\",\"author\":\"Demo Author\",\"description\":null,\"projectID\":null,"
                + "\"files\":[],\"overrides\":\"overrides\",\"image\":\"\"},"
                + "\"projectID\":123456,\"fileID\":7654321,\"isMemoryOverride\":false,\"allocatedMemory\":0,"
                + "\"name\":\"Maria Garcia Pack\",\"gameVersion\":\"1.21.1\",\"installedAddons\":[]}";
    }

    /**
     * Found 2026-11-30: the author's number was read from the top of minecraftinstance.json, where no real file has
     * it. CurseForge keeps it at manifest.minecraft.recommendedRam.
     */
    @Test
    void theAuthorsNumberIsReadWhereCurseForgeKeepsIt() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("minecraftinstance.json"), installedInstance("Demo Realms", 12000));
        assertEquals(12000, SetupCheck.curseForgeRecommendedMb(game));
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        assertEquals("Demo Realms recommends 11.7 GB.", w.problem());
        assertEquals("Has 4 GB, should have 11.7 GB", w.codeLabel());
    }

    /** The modpack's own manifest.json beside it holds the same number: read when the instance file has none. */
    @Test
    void theAuthorsNumberIsAlsoReadFromTheModpacksManifest() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("manifest.json"), "{\"minecraft\":{\"version\":\"1.21.1\",\"modLoaders\":[{\"id\":\"neoforge-21.1.251\","
                + "\"primary\":true}],\"recommendedRam\":10240},\"manifestType\":\"minecraftModpack\",\"manifestVersion\":1,"
                + "\"name\":\"Demo Realms\",\"version\":\"1.2.1\",\"author\":\"Demo Author\",\"overrides\":\"overrides\",\"files\":[],\"image\":\"\"}");
        assertEquals(10240, SetupCheck.curseForgeRecommendedMb(game));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"Self-made profile\",\"isUnlocked\":true,\"allocatedMemory\":4096}");
        assertEquals(10240, SetupCheck.curseForgeRecommendedMb(game), "an instance file without the number doesn't hide the manifest's");
        Files.delete(game.resolve("manifest.json"));
        assertEquals(0, SetupCheck.curseForgeRecommendedMb(game), "a self-made profile has no author's number");
    }

    /**
     * Seen in a modpack test: the author recommends 12000 MB, Check Engine's own measurement came to 6 GB, and the page
     * said "should have 6 GB ... 6 GB is best". The author's number is the floor: nothing below it is named as what
     * the modpack should have, or as best.
     */
    @Test
    void theAuthorsNumberIsTheFloorWhenOurMeasurementIsLower() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("checkengine"));
        Files.writeString(game.resolve("minecraftinstance.json"), installedInstance("Demo Realms", 12000));
        Files.writeString(game.resolve("checkengine").resolve("ram.properties"), "max_mb=12544\nused_after_load_mb=2794\n");
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        assertEquals("Has 4 GB, should have 11.7 GB", w.codeLabel());
        assertEquals("Demo Realms recommends 11.7 GB.", w.problem(), "our lower measurement is not mentioned");
        assertTrue(w.fix().endsWith("11.7 GB is best.") || w.fix().equals("Give it 11.7 GB."), w.fix());
        assertFalse((w.codeLabel() + w.problem() + w.fix()).contains("6 GB"), "6 GB is nowhere called enough or best");
    }

    /** The same floor for the modpack maker's own recommended_ram line, as a number of MB. */
    @Test
    void theMakersOwnLineInMegabytesIsTheFloorToo() throws Exception {
        Files.createDirectories(game.resolve("config"));
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("checkengine"));
        Files.writeString(game.resolve("config").resolve("checkengine-pack.properties"), "pack_name=\nrecommended_ram=12000\n");
        Files.writeString(game.resolve("checkengine").resolve("ram.properties"), "max_mb=12544\nused_after_load_mb=2794\n");
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        assertEquals("Has 4 GB, should have 11.7 GB", w.codeLabel());
        assertEquals("The modpack recommends 11.7 GB.", w.problem());
    }

    /** The pack maker's recommended_ram wins over CurseForge's number and Check Engine's measurement. */
    @Test
    void thePackMakersRecommendationWins() throws Exception {
        Files.createDirectories(game.resolve("config"));
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("config").resolve("checkengine-pack.properties"), "pack_name=My Pack\nrecommended_ram=10G\n");
        SetupCheck.Warning w = SetupCheck.memory(game, 2048);
        assertNotNull(w);
        assertTrue(w.problem().contains("My Pack recommends 10 GB"), w.problem());
    }

    /** No number from the modpack and nothing measured yet: the line says it is Check Engine's estimate. */
    @Test
    void anEstimateSaysItIsOurs() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        for (int i = 0; i < 300; i++) Files.writeString(game.resolve("mods").resolve("demo" + i + ".jar"), "");
        SetupCheck.Warning w = SetupCheck.memory(game, 1024);
        assertNotNull(w);
        assertEquals("Check Engine's estimate for 300 mods.", w.problem());
        assertTrue(w.codeLabel().matches("Has 1 GB, should have [0-9.]+ GB"), w.codeLabel());
    }

    /**
     * Seen in a modpack test: the game had 4 GB, loading alone had used 2.8 GB, and the fix said "even about 4 GB
     * helps". The smaller number must be more than the game has now, with room for a world on top of what loading used.
     */
    @Test
    void theFixNeverOffersWhatTheGameAlreadyHas() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("checkengine"));
        for (int i = 0; i < 394; i++) Files.writeString(game.resolve("mods").resolve("demo" + i + ".jar"), "");
        Files.writeString(game.resolve("checkengine").resolve("ram.properties"), "max_mb=12544\nused_after_load_mb=2794\n");
        SetupCheck.Warning w = SetupCheck.memory(game, 4096);
        assertNotNull(w);
        assertFalse(w.fix().contains("about 4 GB"), w.fix());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("about ([0-9.]+) GB helps, ([0-9.]+) GB is best").matcher(w.fix());
        if (m.find()) {
            assertTrue(Double.parseDouble(m.group(1)) >= 5, "room for a world on top of the 2.8 GB loading used: " + w.fix());
            assertTrue(Double.parseDouble(m.group(1)) < Double.parseDouble(m.group(2)), w.fix());
        } else {
            assertTrue(w.fix().matches("Give it [0-9.]+ GB\\."), w.fix());
        }
    }

    @Test
    void onlyAMuchNewerJavaIsWorthAWindow() {
        assertNull(SetupCheck.java(21, 17, game), "Java 21 on 1.20.1 is common and fine");
        assertNull(SetupCheck.java(25, 21, game));
        SetupCheck.Warning w = SetupCheck.java(24, 17, game);
        assertNotNull(w);
        assertEquals("JAVA 24 MAY BREAK SOME MODS", w.headline());
        assertFalse(w.quitFirst(), "continue is the main button: it usually works");
    }

    @Test
    void dontAskAgainSticks() {
        Path folder = game.resolve("checkengine");
        assertFalse(SetupCheck.ignored(folder, "ignore_java"));
        SetupCheck.ignore(folder, "ignore_java");
        assertTrue(SetupCheck.ignored(folder, "ignore_java"));
        assertFalse(SetupCheck.ignored(folder, "ignore_memory"));
    }

    @Test
    void theSettingsPageSwitchTurnsTheWindowOffAndKeepsTheOtherSettings() throws Exception {
        Path folder = game.resolve("checkengine");
        assertTrue(LaunchIntercept.popupOn(folder), "on by default");
        assertFalse(Files.exists(folder.resolve(LaunchIntercept.SETTINGS_FILE)), "reading the switch writes nothing");
        SetupCheck.ignore(folder, "ignore_java");
        LaunchIntercept.setPopup(folder, false);
        assertFalse(LaunchIntercept.popupOn(folder));
        assertFalse(LaunchIntercept.enabled(folder), "the window really stays shut");
        assertTrue(SetupCheck.ignored(folder, "ignore_java"), "other settings kept");
        LaunchIntercept.setPopup(folder, true);
        assertTrue(LaunchIntercept.enabled(folder));
        assertFalse(Files.readString(folder.resolve(LaunchIntercept.SETTINGS_FILE)).matches("(?s).*\\d{2}:\\d{2}:\\d{2}.*"), "no date line");
    }

    // ---- 0.30: the folder and the disk ----

    @Test
    void anAlmostFullDiskGetsAWindowWithTheRealNumber() {
        assertNull(SetupCheck.disk(-1), "can't be read: say nothing");
        assertNull(SetupCheck.disk(SetupCheck.LOW_DISK_MB));
        assertNull(SetupCheck.disk(500_000));
        SetupCheck.Warning w = SetupCheck.disk(350);
        assertEquals("THE DISK IS ALMOST FULL", w.headline());
        assertEquals("Has 350 MB free", w.codeLabel());
        assertEquals("The disk this modpack is on has only 350 MB free.", w.problem());
        assertEquals("CE-14", w.code());
        assertFalse(w.quitFirst(), "the game can still be played: Continue is the main button");
        assertEquals("Has 1.5 GB free", SetupCheck.disk(1536).codeLabel());
    }

    @Test
    void aModpackInsideOneDriveOrProgramFilesGetsAWindowWithoutAnyPath() {
        java.util.Map<String, String> none = java.util.Map.of();
        assertNull(SetupCheck.folder(Path.of("C:/Games/Instances/Demo Realms"), none));
        assertNull(SetupCheck.folder(Path.of("C:/Users/Alex/curseforge/minecraft/Instances/Demo Realms"), none));

        SetupCheck.Warning one = SetupCheck.folder(Path.of("C:/Users/Alex/OneDrive/Games/Instances/Demo Realms"), none);
        assertEquals("THE MODPACK IS INSIDE ONEDRIVE", one.headline());
        assertEquals("CE-13", one.code());
        SetupCheck.Warning work = SetupCheck.folder(Path.of("C:/Users/Alex/OneDrive - Demo Company/Instances/Demo Realms"), none);
        assertEquals("ignore_folder_onedrive", work.key());
        SetupCheck.Warning files = SetupCheck.folder(Path.of("C:/Program Files (x86)/Launcher/Instances/Demo Realms"), none);
        assertEquals("THE MODPACK IS INSIDE PROGRAM FILES", files.headline());
        assertEquals("ignore_folder_program_files", files.key());
        // a OneDrive folder that was renamed is only known from the environment
        SetupCheck.Warning moved = SetupCheck.folder(Path.of("D:/Cloud/Instances/Demo Realms"), java.util.Map.of("OneDrive", "D:/Cloud"));
        assertEquals("ignore_folder_onedrive", moved.key());
        assertNull(SetupCheck.folder(Path.of("D:/Games/Demo Realms"), java.util.Map.of("OneDrive", "D:/Cloud", "ProgramFiles", "C:/Program Files")));

        for (SetupCheck.Warning w : new SetupCheck.Warning[] {one, work, files, moved}) {
            String text = w.toText();
            for (String never : new String[] {"Alex", "Users", "C:", "D:", "Demo Company", "Instances", "Cloud"}) {
                assertFalse(text.contains(never), "no part of the path is shown or saved: '" + never + "' in " + text);
            }
        }
    }

    @Test
    void dontAskAgainWorksForTheFolderAndDiskWindowsToo() {
        assertFalse(SetupCheck.ignored(game, "ignore_disk"));
        SetupCheck.ignore(game, "ignore_disk");
        SetupCheck.ignore(game, "ignore_folder_onedrive");
        assertTrue(SetupCheck.ignored(game, "ignore_disk"));
        assertTrue(SetupCheck.ignored(game, "ignore_folder_onedrive"));
        assertFalse(SetupCheck.ignored(game, "ignore_folder_program_files"));
    }
}
