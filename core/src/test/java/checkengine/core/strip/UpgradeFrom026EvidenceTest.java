package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.JarReader;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Upgrading: a real Forge modpack whose "last worked" list was saved by 0.26.0, read by this version with no mod
 * changed. Nothing may show as changed: not in the game's own check (what "the modpack was updated" comes from), not in
 * the search, not in Go back. The list is real, so it is never committed: the folder is the one the
 * CHECKENGINE_EVIDENCE environment variable names. Skipped, never passed, when it is not set.
 *
 * <p>The jars were not kept, so the mods folder is rebuilt from the list, and as the worst case: every jar carries
 * both metadata files, with another version in neoforge.mods.toml.
 */
class UpgradeFrom026EvidenceTest {
    private static final String EVIDENCE_ENV = "CHECKENGINE_EVIDENCE";

    @TempDir
    Path game;

    private static String toml(Map<String, PackSnapshot.Entry> modsOfOneFile, boolean otherVersion) {
        StringBuilder s = new StringBuilder("modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\nlicense = \"x\"\n");
        modsOfOneFile.forEach((id, e) -> s.append("\n[[mods]]\nmodId = \"").append(id).append("\"\nversion = \"")
                .append(otherVersion ? "0.0.1" : e.version()).append("\"\ndisplayName = \"")
                .append(e.name().replace("\\", "").replace("\"", "'")).append("\"\n"));
        return s.toString();
    }

    @Test
    void aListSavedBy026ShowsNoChangeWhenNoModChanged() throws IOException {
        String set = System.getenv(EVIDENCE_ENV);
        Assumptions.assumeTrue(set != null && !set.isBlank(), EVIDENCE_ENV + " is not set: real files not checked");
        Path saved = Path.of(set).resolve("logs-2026-12-12-before-0.27-round").resolve("checkengine");
        Assumptions.assumeTrue(Files.isDirectory(saved), "the evidence folder of 2026-12-12 is not there: not checked");
        PackSnapshot lastGood = PackSnapshot.load(saved);
        assertNotNull(lastGood);
        assertEquals("2026-12-11T14:12", lastGood.time(), "the list 0.26.0 wrote");
        assertTrue(lastGood.mods().size() > 300, "a real modpack: " + lastGood.mods().size());

        Path mods = Files.createDirectories(game.resolve("mods"));
        Map<String, Map<String, PackSnapshot.Entry>> byFile = new LinkedHashMap<>();
        lastGood.mods().forEach((id, e) -> byFile.computeIfAbsent(e.file(), f -> new LinkedHashMap<>()).put(id, e));
        for (Map.Entry<String, Map<String, PackSnapshot.Entry>> f : byFile.entrySet()) {
            TestJars.jar().with("META-INF/mods.toml", toml(f.getValue(), false))
                    .with("META-INF/neoforge.mods.toml", toml(f.getValue(), true)).writeTo(mods, f.getKey());
        }
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Files.copy(saved.resolve(PackSnapshot.FILE), ce.resolve(PackSnapshot.FILE));

        // the game's own check: jars read the way this modpack's Minecraft version says
        ScanOptions forge = new ScanOptions(Side.CLIENT, lastGood.minecraft(), lastGood.loader(), Set.of());
        assertTrue(forge.legacy(), "Minecraft " + lastGood.minecraft());
        List<ModJar> inGame = new ArrayList<>();
        try (Stream<Path> files = Files.list(mods)) {
            for (Path p : files.toList()) inGame.add(JarReader.read(p, forge.legacy()));
        }
        assertEquals(List.of(), lastGood.changesTo(PackSnapshot.of(inGame, forge)).changes(), "the modpack was updated");

        // the search, Go back and the changed list in the window before loading
        Map<String, ModJar> jars = StripMine.readJars(mods, List.of());
        assertEquals(Set.of(), StripMine.likelyJars(jars, lastGood, List.of()), "mods tested first by the search");
        assertEquals(List.of(), lastGood.changesTo(StripMine.scanNow(mods, lastGood)).changes(), "changed since it last worked");
        assertTrue(GoBack.plan(game, ce).isEmpty(), "Go back has nothing to put back");
    }
}
