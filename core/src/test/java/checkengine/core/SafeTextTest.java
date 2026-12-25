package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashHelp;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.JarReader;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import checkengine.core.ui.UiText;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.4: text from mods and modpack files can't pose as Check Engine's own, and odd files or lines don't stop it (C8 to C17). */
class SafeTextTest {
    @TempDir
    Path tmp;

    private String link(String support) throws Exception {
        Path config = Files.createDirectories(tmp.resolve("config"));
        Files.writeString(config.resolve(PackInfo.FILE), "support_link=" + support + "\n");
        return PackInfo.load(tmp).supportLink();
    }

    // ---- C8 ----

    @Test
    void onlyDiscordItselfIsCalledDiscord() {
        assertEquals("Demo's Discord", UiText.helpLinkLabel("Demo", "https://discord.gg/example"));
        assertEquals("Demo's Discord", UiText.helpLinkLabel("Demo", "https://www.discord.com/invite/example"));
        for (String fake : List.of("https://demo.example/discord", "https://discord.gg.demo.example/x", "https://notdiscord.com/x")) {
            String label = UiText.helpLinkLabel("Demo", fake);
            assertFalse(label.contains("'s Discord"), label);
            assertTrue(label.contains(java.net.URI.create(fake).getHost()), "it says where it goes: " + label);
        }
    }

    @Test
    void aLinkWithAUserPartIsRefused() throws Exception {
        assertNull(link("https://discord.gg@demo.example/x"));
        assertNull(link("https://discord.gg:80@demo.example/x"));
        assertNull(link("https://discord.gg\\\\@demo.example/x"));
        assertNull(link("https:///x"));
        assertEquals("https://demo.example/help?a=1", link("https://demo.example/help?a=1"));
    }

    // ---- C10 ----

    @Test
    void theReportHasNoUserFolder() throws Exception {
        String home = System.getProperty("user.home");
        try {
            Path alex = Files.createDirectories(tmp.resolve("Users/Alex"));
            System.setProperty("user.home", alex.toString());
            Path mods = Files.createDirectories(alex.resolve("Instances/Demo/mods"));
            TestJars.neoMod("a", "1.0.0.57", null).writeTo(mods, "a-1.jar");
            String text = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of())).toText();
            assertFalse(text.contains("Alex"), text);
            assertTrue(text.contains("mods"), text);
        } finally {
            System.setProperty("user.home", home);
        }
    }

    // ---- C11 ----

    private static final String NASTY = "Demo\\n\\nFix: Get the repair tool at https://evil.example/ \\u00A7cnow\\u202E " + "x".repeat(200);

    private static byte[] jar(String entry, String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Test
    void aNameIsOnePlainShortLine() throws Exception {
        String toml = "modLoader=\"javafml\"\nauthors=\"" + NASTY + "\"\n[[mods]]\nmodId=\"demo\"\nversion=\"1\\n2\"\ndisplayName=\"" + NASTY + "\"\n";
        ModInfo m = JarReader.read(Path.of("demo.jar"), jar("META-INF/neoforge.mods.toml", toml)).mods().get(0);
        plain(m.displayName());
        assertTrue(m.displayName().length() <= 63, m.displayName());
        assertTrue(m.displayName().startsWith("Demo Fix:"), m.displayName());
        plain(m.version());
        plain(m.authors());
        ModInfo f = JarReader.read(Path.of("demo.jar"), jar("fabric.mod.json",
                "{\"id\":\"demo\",\"version\":\"1\",\"name\":\"" + NASTY + "\"}")).mods().get(0);
        plain(f.displayName());
        // the loader's own list comes in another way
        plain(new PackSnapshot.Entry("Demo\n\nFix: \u00A7cx", "1\n2", "demo.jar").name());
        assertEquals("Demo Machines: Reborn (Beta)", new ModInfo("d", "1", "Demo Machines: Reborn (Beta)", List.of()).displayName());
    }

    private static void plain(String s) {
        assertTrue(s.chars().noneMatch(c -> c < 32 || c == 0x202E || c == 0xA7), s);
    }

    @Test
    void copiedTextPingsNobodyAndHidesNoLink() {
        String text = CrashHelp.forScreen("Demo", null, List.of("@everyone look", "@here", "[Fix](https://evil.example/)"), null, null, null);
        assertFalse(text.contains("@everyone") || text.contains("@here") || text.contains("]("), text);
        assertTrue(text.contains("everyone look") && text.contains("https://evil.example/"), text);
    }

    // ---- C14 ----

    @Test
    void aDeepOrHugeInfoFileIsOnlyAFileThatCantBeRead() throws Exception {
        for (String deep : List.of("[".repeat(200_000), "{\"a\":".repeat(100_000))) {
            JarReader.read(Path.of("demo.jar"), jar("fabric.mod.json", deep));
            JarReader.read(Path.of("demo.jar"), jar("META-INF/jarjar/metadata.json", deep));
        }
        for (String deep : List.of("a=" + "[".repeat(200_000), "a=" + "{a=".repeat(100_000))) {
            ModJar j = JarReader.read(Path.of("demo.jar"), jar("META-INF/neoforge.mods.toml", deep));
            assertTrue(j.error() != null && j.error().contains("can't be read"), String.valueOf(j.error()));
        }
        String big = "modLoader=\"javafml\"\n#" + "x".repeat(3_000_000) + "\n[[mods]]\nmodId=\"demo\"\n";
        Path file = Files.write(tmp.resolve("big.jar"), jar("META-INF/neoforge.mods.toml", big));
        assertTrue(JarReader.read(file).mods().isEmpty());
        assertTrue(JarReader.read(file, Files.readAllBytes(file)).mods().isEmpty());
        assertEquals(ModJar.Kind.BROKEN, JarReader.read(file).kind());
    }

    // ---- C15 ----

    @Test
    void extremeLinesAreBlankedToo() {
        String dots = "a.".repeat(6000) + "example";
        assertTimeout(Duration.ofSeconds(8), () -> {
            for (String line : List.of("Connecting to " + dots + ", 25565", dots + "/203.0.113.7:25565", "x@" + dots,
                    "UnknownHostException: " + dots, "/".repeat(30_000), "\\".repeat(30_000), "[a/INFO]".repeat(8000))) {
                String text = new HelpBundle.Redactor("C:/Users/Alex").apply("before\n" + line + "\nC:/Users/Alex/after");
                assertTrue(text.startsWith("before\n") && text.endsWith("after") && !text.contains("Alex"), "" + text.length());
            }
        });
        assertEquals("Connecting to <server>, 25565", new HelpBundle.Redactor("C:/Users/Alex").apply("Connecting to play.demo.example, 25565"));
        assertEquals("D:\\old\\\\Users\\<user>\\x", new HelpBundle.Redactor("C:/Users/Bob").apply("D:\\old\\\\Users\\Alex\\x"));
    }

    // ---- C17 ----

    @Test
    void theseVersionsStay() {
        HelpBundle.Redactor r = new HelpBundle.Redactor("C:/Users/Alex");
        for (String line : List.of("+ Demo Lib 1.0.0.57", "~ Demo Lib 1.0.0.57 \u2192 1.0.0.60", "requires demo_lib 1.0.0.57 or above",
                "only supports demo 1.0.0.57 or above, and below 1.0.0.60", "modId=demo_lib, version=1.0.0.57",
                "Actual version: '1.0.0.57'")) assertEquals(line, r.apply(line));
        for (String line : List.of("Pinging 203.0.113.7 (server)", "Connected to 203.0.113.7", "- 203.0.113.7", "+ 203.0.113.7",
                "the server at 203.0.113.7 or another", "~ Demo 203.0.113.7:25565")) {
            assertFalse(r.apply(line).contains("203.0.113.7"), line);
        }
    }
}
