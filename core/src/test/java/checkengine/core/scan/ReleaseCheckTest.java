package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.json.Json;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Release Check: scan, export check and server compare as one pass or fail, as text and as JSON. */
class ReleaseCheckTest {
    @TempDir
    Path dir;

    private Path modpack(boolean broken) throws Exception {
        Path mods = Files.createDirectories(dir.resolve("modpack/mods"));
        TestJars.neoMod("demomachines", "1.0", broken ? TestJars.dep("demomachines", "demolib", "required", "[1,)", "BOTH") : "")
                .writeTo(mods, "demomachines-1.0.jar");
        return mods.getParent();
    }

    private Path export(Map<String, String> files) throws Exception {
        Path z = dir.resolve("Demo 1.0.zip");
        try (OutputStream out = Files.newOutputStream(z); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> e : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return z;
    }

    @Test
    void passesWithACleanModpackAndSaysWhatWasNotChecked() throws Exception {
        var r = ReleaseCheck.run(modpack(false), export(Map.of("manifest.json", "{}", "overrides/config/a.toml", "x = 1")), null);
        assertTrue(r.passed(), ReleaseCheck.toText(r));
        String text = ReleaseCheck.toText(r);
        assertTrue(text.contains("The export file: PASS"), text);
        assertTrue(text.contains("The server matches: not checked"), text);
        assertTrue(text.endsWith("Result: PASS\n"), text);
    }

    @Test
    void aMissingModFailsTheScan() throws Exception {
        var r = ReleaseCheck.run(modpack(true), null, null);
        assertFalse(r.passed());
        assertTrue(ReleaseCheck.toText(r).contains("The modpack starts: FAIL"), ReleaseCheck.toText(r));
    }

    @Test
    void anEmptyModsFolderIsNotAPassAndNoUserFolderIsWrittenOut() throws Exception {
        Path empty = Files.createDirectories(dir.resolve("Users/Steve99/empty/mods"));
        var r = ReleaseCheck.run(empty.getParent(), null, null);
        assertFalse(r.passed());
        assertFalse(ReleaseCheck.toJson(r).contains("Steve99"), ReleaseCheck.toJson(r));
        assertTrue(ReleaseCheck.toJson(r).contains("<user>"), ReleaseCheck.toJson(r));
    }

    @Test
    void theMakersOwnFilesFailTheExport() throws Exception {
        var r = ReleaseCheck.run(modpack(false), export(Map.of("manifest.json", "{}", "overrides/servers.dat", "x")), null);
        assertFalse(r.passed());
        assertFalse(r.parts().get(0).failed());
        assertTrue(r.parts().get(1).failed());
    }

    @Test
    void aServerWithoutOneOfTheModsFails() throws Exception {
        Path server = Files.createDirectories(dir.resolve("server/mods"));
        TestJars.neoMod("demoother", "1.0", "").writeTo(server, "demoother-1.0.jar");
        var r = ReleaseCheck.run(modpack(false), null, server.getParent());
        assertTrue(r.parts().get(2).failed(), ReleaseCheck.toText(r));
    }

    @Test
    void theJsonReadsBack() throws Exception {
        var r = ReleaseCheck.run(modpack(true), export(Map.of("manifest.json", "{}", "overrides/config/\"d\u00e9mo\".txt", "C:\\Users\\Alex\\x")), null);
        Map<String, Object> json = Json.parseObject(ReleaseCheck.toJson(r));
        assertEquals("fail", json.get("result"));
        List<?> parts = (List<?>) json.get("parts");
        assertEquals(3, parts.size());
        Map<?, ?> server = (Map<?, ?>) parts.get(2);
        assertEquals("not_checked", server.get("result"));
        Map<?, ?> finding = (Map<?, ?>) ((List<?>) ((Map<?, ?>) parts.get(1)).get("findings")).get(0);
        assertEquals("warning", finding.get("severity"));
        assertEquals(List.of("config/\"d\u00e9mo\".txt"), finding.get("files"));
    }

    @Test
    void aTokenOrWebhookInAConfigIsFlaggedWithoutShowingIt() throws Exception {
        String hook = "https://discord.com/api/webhooks/123456789012345678/" + "abcDEF123_-".repeat(5);
        List<Finding> f = ExportCheck.check(export(Map.of("manifest.json", "{}", "overrides/config/chat.toml", "url = \"" + hook + "\"")));
        assertEquals(1, f.size(), f.toString());
        assertEquals("A login token or webhook is in 1 config file", f.get(0).title());
        assertFalse(f.toString().contains("abcDEF"), f.toString());
    }

    @Test
    void filesThatOnlyDifferInCapitalsAreFlaggedOnce() throws Exception {
        List<Finding> f = ExportCheck.check(export(Map.of("manifest.json", "{}", "overrides/config/Demo.toml", "a",
                "overrides/config/demo.toml", "b", "overrides/config/other.toml", "c")));
        assertEquals(1, f.size(), f.toString());
        assertEquals(2, f.get(0).files().size());
        // the same file in two overrides folders is one file, not a clash
        assertTrue(ExportCheck.caseClashes(List.of("config/a.toml", "config/a.toml")).isEmpty());
        assertEquals(1, ExportCheck.caseClashes(List.of("Config/a.toml", "config/a.toml")).size());
    }

    @Test
    void theIssueFormSaysWhatIsKnownAndWhatIsNot() throws Exception {
        Path game = modpack(false);
        String none = IssueForm.text(game, null, false);
        assertTrue(none.contains("Modpack and version: (not known)"), none);
        assertTrue(none.contains("Launcher: (not known)"), none);
        assertTrue(none.contains("Logs to add, from this file: none were found"), none);
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"manifest\": {\"name\": \"Demo Realms\", \"version\": \"2.3\"}}");
        Files.createDirectories(game.resolve("logs"));
        Files.writeString(game.resolve("logs/latest.log"), "x");
        Report report = PackScanner.scan(game.resolve("mods"), new ScanOptions(checkengine.core.model.Side.CLIENT, "1.21.1", "21.1.251", java.util.Set.of()));
        String text = IssueForm.text(game, report, true);
        assertTrue(text.contains("Modpack and version: Demo Realms 2.3\nMinecraft: 1.21.1\nMod loader: NeoForge 21.1.251\n"), text);
        assertTrue(text.contains("Launcher: CurseForge\nPlayer or server: player\n"), text);
        assertTrue(text.contains("logs/latest.log and the one in crash-reports"), text);
    }
}
