package checkengine.core;

import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.ServerPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The server modpack's readme goes up with it: no folder of the maker's PC in it, and a login in a config is named. */
class ServerPackLeakTest {
    @TempDir
    Path tmp;

    private Path modpack() throws Exception {
        Path root = Files.createDirectories(tmp.resolve("Users/Alexandra/Instances/Private Folder Name"));
        neoMod("demo", "1.0", null).writeTo(Files.createDirectories(root.resolve("mods")), "demo-1.0.jar");
        Files.createDirectories(root.resolve("config"));
        Files.writeString(root.resolve("config/fine.toml"), "speed = 1\n");
        return root;
    }

    @Test
    void theReadmeNamesTheModpackNotTheFolder() throws Exception {
        Path root = modpack();
        String readme = ServerPack.write(ServerPack.plan(root), tmp.resolve("out"));
        for (String leak : List.of("Alexandra", "Private Folder Name", tmp.toString(), "From:")) assertFalse(readme.contains(leak), readme);
        Files.writeString(root.resolve("manifest.json"), "{\"name\": \"Demo Realms\", \"version\": \"2.3\"}");
        readme = ServerPack.write(ServerPack.plan(root), tmp.resolve("out2"));
        assertTrue(readme.contains("Modpack: Demo Realms 2.3\n"), readme);
        assertFalse(readme.contains("Alexandra") || readme.contains("Private Folder Name"), readme);
        assertEquals(readme, Files.readString(tmp.resolve("out2/SERVER-PACK-README.txt")));
    }

    @Test
    void aWebhookInAConfigIsNamedNotShown() throws Exception {
        Path root = modpack();
        assertEquals(List.of(), ServerPack.secrets(ServerPack.plan(root)));
        Files.createDirectories(root.resolve("config/chat"));
        Files.writeString(root.resolve("config/chat/bridge.toml"),
                "url = \"https://discord.com/api/webhooks/123456789012345678/demoHookToken_abcdefghijklmnop\"\n");
        ServerPack.Plan plan = ServerPack.plan(root);
        assertEquals(List.of("config/chat/bridge.toml"), ServerPack.secrets(plan));
        String readme = ServerPack.write(plan, tmp.resolve("out"));
        assertFalse(readme.contains("demoHookToken"), readme);
        // some servers need it: it is copied, and it's the maker who decides
        assertTrue(Files.isRegularFile(tmp.resolve("out/config/chat/bridge.toml")));
    }
}
