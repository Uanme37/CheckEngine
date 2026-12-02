package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.CrashHelp;
import checkengine.core.crash.CrashLines;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.ModpackId;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Everything made to be shared ("names removed": Copy for help, the help file, every copy of a log or a report)
 * blanks the modpack's folder name in paths the same way, from one piece of code. Players name that folder
 * themselves, sometimes after themselves. Which modpack it is comes only from the modpack's own info file.
 */
class NamesRemovedTest {
    @TempDir
    Path tmp;

    private static final String CRASH_NAME = "crash-2026-11-29_12.00.00-client.txt";

    /** A made-up crash whose error line holds a path through the modpack's folder, in three spellings. */
    private static String crashText(String folder) {
        return """
                ---- Minecraft Crash Report ----
                Description: Unexpected error

                java.io.FileNotFoundException: C:\\Users\\Alex\\curseforge\\minecraft\\Instances\\%s\\config\\demo.toml (Access is denied)
                \tat TRANSFORMER/demogadgets@1.0/com.demo.demogadgets.Settings.load(Settings.java:7) ~[demogadgets-1.0.jar%%23211!/:?] {}
                \tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.entity.Entity.tick(Entity.java:850) ~[client-1.21.1.jar%%23236!/:?] {}


                A detailed walkthrough of the error, its code path and all known details is as follows:
                ---------------------------------------------------------------------------------------
                \tMod file: /C:/Users/Alex/curseforge/minecraft/Instances/%s/mods/demogadgets-1.0.jar
                \tGame folder: C:/Users/Alex/curseforge/minecraft/Instances/%s
                """.formatted(folder, folder.replace(" ", "%20"), folder);
    }

    private record Shared(String copyForHelp, String reportCopy, String logCopy, Map<String, String> zip) {
        /** Every text that leaves the PC, in one piece. */
        String everything() {
            return copyForHelp + "\n" + reportCopy + "\n" + logCopy + "\n" + String.join("\n", zip.values());
        }

        /** The error line with the path, as each of the outputs writes it. */
        List<String> errorLines() {
            return List.of(line(copyForHelp), line(reportCopy), line(logCopy), line(zip.get("crash-reports/" + CRASH_NAME)),
                    line(zip.get("logs/latest.log")));
        }

        private static String line(String text) {
            assertNotNull(text);
            // from the error's name on: a log puts its own time and thread in front of it
            return text.lines().filter(l -> l.contains("demo.toml") && l.contains("FileNotFoundException"))
                    .map(l -> l.substring(l.indexOf("FileNotFoundException"))).findFirst()
                    .orElseThrow(() -> new AssertionError("no error line in: " + text));
        }
    }

    /** Makes a game folder with this name, a crash and a log in it, and collects all the outputs that get shared. */
    private Shared share(String folder, String instanceJson) throws IOException {
        Path game = Files.createDirectories(tmp.resolve("Instances").resolve(folder));
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Files.createDirectories(game.resolve("mods"));
        if (instanceJson != null) Files.writeString(game.resolve("minecraftinstance.json"), instanceJson);
        String crashText = crashText(folder);
        Path report = Files.writeString(Files.createDirectories(game.resolve("crash-reports")).resolve(CRASH_NAME), crashText);
        // the game log of that session: it names the crash report it saved, and repeats the error
        Files.writeString(Files.createDirectories(game.resolve("logs")).resolve("latest.log"),
                "[12:00:00] [Render thread/INFO]: Setting user: Steve99\n"
                        + "[12:00:01] [Render thread/ERROR]: " + crashText.lines().filter(l -> l.contains("demo.toml")).findFirst().orElseThrow() + "\n"
                        + "[12:00:02] [Render thread/ERROR]: Crash report saved to: C:\\Users\\Alex\\curseforge\\minecraft\\Instances\\"
                        + folder + "\\crash-reports\\" + CRASH_NAME + "\n");
        CrashTranslator.Explanation explained = CrashTranslator.translate(crashText);
        LastCrash crash = new LastCrash(report, "2026-11-29 12:00", explained, null,
                CrashLines.pick(crashText), null, null, false);
        String copy = CrashHelp.message(crash, null, "Steve99", ce);
        String reportCopy = Files.readString(CrashDoctor.saveReportCopy(crash, ce, "Steve99"));
        Path log = CrashDoctor.saveLog(game, crash, ce, "Steve99");
        assertNotNull(log, "the log names the crash report, so it is found");
        String logCopy = Files.readString(log);
        Map<String, String> zip = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(HelpBundle.create(game, null, "Steve99")))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) zip.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return new Shared(copy, reportCopy, logCopy, zip);
    }

    @Test
    void aFolderNamedAfterAPersonIsNowhereInAnythingThatGetsShared() throws IOException {
        Shared s = share("Maria Garcia Pack", null);
        String all = s.everything();
        assertFalse(all.contains("Maria") || all.contains("Garcia"), "the folder's name is gone: " + all);
        assertFalse(all.contains("Maria%20Garcia"), "also in its web-style spelling");
        assertFalse(all.contains("Alex") || all.contains("Steve99"), "and so are the user folder and the player's name");
        assertTrue(s.copyForHelp().contains("\\Instances\\<modpack folder>\\config\\demo.toml"), s.copyForHelp());
        assertTrue(s.reportCopy().contains("/Instances/<modpack folder>/mods/demogadgets-1.0.jar"), s.reportCopy());
        assertTrue(s.reportCopy().contains("Game folder: C:/Users/<user>/curseforge/minecraft/Instances/<modpack folder>"), s.reportCopy());
        assertTrue(s.zip().get("README.txt").contains("<modpack folder>"), s.zip().get("README.txt"));
        // no info file of its own: nothing says which modpack it is, least of all the folder's name
        assertFalse(all.contains("Modpack: "), all);
    }

    @Test
    void copyForHelpTheHelpFileAndTheCopiesAllWriteTheSameLineTheSameWay() throws IOException {
        for (String folder : List.of("Maria Garcia Pack", "Demo Realms")) {
            List<String> lines = share(folder, null).errorLines();
            assertEquals(5, lines.size());
            assertEquals(1, lines.stream().distinct().count(), "one piece of code, one result: " + lines);
            assertTrue(lines.get(0).contains("C:\\Users\\<user>\\curseforge\\minecraft\\Instances\\<modpack folder>\\config\\demo.toml"), lines.get(0));
        }
    }

    @Test
    void aModpackWithItsOwnInfoFileKeepsOneLineSayingWhichModpackItIs() throws IOException {
        // CurseForge's file for an installed modpack: the top-level name is what the launcher shows (the player can
        // change it), the manifest inside is the modpack's own
        Shared s = share("Demo Realms", """
                {"name": "Demo Realms", "gameVersion": "1.21.1",
                 "manifest": {"minecraft": {"version": "1.21.1"}, "name": "Demo Realms", "version": "2.3", "author": "Demo Team"},
                 "installedAddons": [{"name": "Demo Gadgets"}]}
                """);
        String line = "Modpack: Demo Realms 2.3";
        for (String out : List.of(s.copyForHelp(), s.reportCopy(), s.logCopy(), s.zip().get("README.txt"))) {
            assertEquals(1, out.split(java.util.regex.Pattern.quote(line), -1).length - 1, "exactly once in: " + out);
        }
        // the folder is still blanked in every path, though it has the modpack's name
        assertFalse(s.everything().contains("Instances\\Demo Realms") || s.everything().contains("Instances/Demo Realms")
                || s.everything().contains("Demo%20Realms"), s.everything());
        assertTrue(s.reportCopy().startsWith(line + "\n\n---- Minecraft Crash Report ----"), s.reportCopy());
    }

    @Test
    void theModpackLineComesOnlyFromTheModpacksOwnFile() throws IOException {
        // a profile the player made and named themselves: the launcher's file has a name, but no manifest
        Path own = Files.createDirectories(tmp.resolve("Instances").resolve("Maria Garcia Pack"));
        Files.writeString(own.resolve("minecraftinstance.json"), "{\"name\": \"Maria Garcia Pack\", \"manifest\": null, \"baseModLoader\": {\"name\": \"neoforge-21.1.209\"}}");
        assertNull(ModpackId.line(own));
        // no file at all
        assertNull(ModpackId.line(Files.createDirectories(tmp.resolve("empty"))));
        assertNull(ModpackId.line(null));
        // an exported modpack's manifest.json
        Path exported = Files.createDirectories(tmp.resolve("exported"));
        Files.writeString(exported.resolve("manifest.json"), "{\"minecraft\": {\"version\": \"1.21.1\"}, \"name\": \"Demo Realms\", \"version\": \"2.3\", \"files\": [{\"name\": \"x\"}]}");
        assertEquals("Modpack: Demo Realms 2.3", ModpackId.line(exported));
        // Modrinth's index
        Path modrinth = Files.createDirectories(tmp.resolve("modrinth"));
        Files.writeString(modrinth.resolve("modrinth.index.json"), "{\"formatVersion\": 1, \"game\": \"minecraft\", \"versionId\": \"4.0.1\", \"name\": \"Demo Skies\"}");
        assertEquals("Modpack: Demo Skies 4.0.1", ModpackId.line(modrinth));
        // the modpack maker's own name in Check Engine's file wins; a manifest without a version gives none
        Path made = Files.createDirectories(tmp.resolve("made").resolve("config")).getParent();
        Files.writeString(made.resolve("config").resolve("checkengine-pack.properties"), "pack_name=Demo Realms Deluxe\n");
        Files.writeString(made.resolve("manifest.json"), "{\"name\": \"demo-realms\"}");
        assertEquals("Modpack: Demo Realms Deluxe", ModpackId.line(made));
    }

    @Test
    void onlyAWholeFolderNameInAPathIsBlanked() throws IOException {
        Path game = Files.createDirectories(tmp.resolve("Instances").resolve("Garcia"));
        HelpBundle.Redactor r = HelpBundle.Redactor.forGame(game, null);
        assertEquals("at D:\\Games\\Instances\\<modpack folder>\\mods and D:/Games/Instances/<modpack folder>.",
                r.apply("at D:\\Games\\Instances\\Garcia\\mods and D:/Games/Instances/Garcia."));
        // not part of a longer folder name, and not a word in a sentence
        assertEquals("D:/Games/GarciaTools/x.jar by Garcia", r.apply("D:/Games/GarciaTools/x.jar by Garcia"));
        // Prism / MultiMC: the game folder is .minecraft, the folder the player named is one up
        Path prism = Files.createDirectories(tmp.resolve("instances").resolve("Maria Garcia Pack").resolve(".minecraft"));
        Files.writeString(prism.getParent().resolve("instance.cfg"), "name=Maria Garcia Pack\n");
        assertEquals("D:/Prism/instances/<modpack folder>/.minecraft/mods/x.jar",
                HelpBundle.Redactor.forGame(prism, null).apply("D:/Prism/instances/Maria Garcia Pack/.minecraft/mods/x.jar"));
        // the game's own launcher: .minecraft in a system folder, nothing of the player's to blank
        Path plain = Files.createDirectories(tmp.resolve("Roaming").resolve(".minecraft"));
        assertEquals("D:/AppData/Roaming/.minecraft/mods/x.jar",
                HelpBundle.Redactor.forGame(plain, null).apply("D:/AppData/Roaming/.minecraft/mods/x.jar"));
    }
}
