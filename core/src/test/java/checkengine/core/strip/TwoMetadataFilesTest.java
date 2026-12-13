package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.TestJars;
import checkengine.core.model.ModJar;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A jar may carry META-INF/mods.toml (Forge 1.20.1) and META-INF/neoforge.mods.toml (NeoForge 1.21) with different
 * versions in them. The search, Go back and the changed list read the jars again: they must read the file this
 * modpack's loader reads, or the mod looks changed when it is not (seen in a real Forge modpack, 0.27 test round:
 * Find the Bad Mod switched off two unchanged mods in round 1).
 */
class TwoMetadataFilesTest {
    @TempDir
    Path game;

    private Path modsWith(String toml, int plain) throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        for (int i = 1; i <= plain; i++) {
            TestJars.jar().with(toml, TestJars.modsToml("demomod" + i, "1.0", null)).writeTo(mods, "demomod" + i + "-1.0.jar");
        }
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demonether", "1.3.4", null))
                .with("META-INF/neoforge.mods.toml", TestJars.modsToml("demonether", "1.3.0", null))
                .writeTo(mods, "Demo Nether V1.3.4.jar");
        return mods;
    }

    private static String version(Map<String, ModJar> jars) {
        return jars.get("Demo Nether V1.3.4.jar").mods().get(0).version();
    }

    @Test
    void aForgeModpackReadsModsToml() throws IOException {
        Path mods = modsWith("META-INF/mods.toml", 3);
        Map<String, ModJar> jars = StripMine.readJars(mods, List.of());
        assertEquals("1.3.4", version(jars));
        // the list saved when the modpack last worked has what the game read: 1.3.4
        PackSnapshot lastGood = new PackSnapshot("2026-12-12T08:08", "1.20.1", "47.4.0", Map.of(
                "demomod1", new PackSnapshot.Entry("Demomod1", "1.0", "demomod1-1.0.jar"),
                "demomod2", new PackSnapshot.Entry("Demomod2", "1.0", "demomod2-1.0.jar"),
                "demomod3", new PackSnapshot.Entry("Demomod3", "1.0", "demomod3-1.0.jar"),
                "demonether", new PackSnapshot.Entry("Demonether", "1.3.4", "Demo Nether V1.3.4.jar")));
        assertEquals(Set.of(), StripMine.likelyJars(jars, lastGood, List.of()), "nothing changed: no mod is tested first");
        assertEquals(List.of(), lastGood.changesTo(StripMine.scanNow(mods, lastGood)).changes());
    }

    @Test
    void aSwitchedOffJarIsReadTheSameWay() throws IOException {
        Path mods = modsWith("META-INF/mods.toml", 3);
        Files.move(mods.resolve("Demo Nether V1.3.4.jar"), mods.resolve("Demo Nether V1.3.4.jar.disabled"));
        assertEquals("1.3.4", version(StripMine.readJars(mods, List.of("Demo Nether V1.3.4.jar"))));
    }

    @Test
    void aNeoForgeModpackReadsNeoforgeModsToml() throws IOException {
        Path mods = modsWith("META-INF/neoforge.mods.toml", 3);
        assertEquals("1.3.0", version(StripMine.readJars(mods, List.of())));
    }
}
