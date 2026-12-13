package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.Changes;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The changed list on the real files of the 0.27 test round in a real Forge modpack. The files hold a real mod list,
 * so they are never committed: the folder is the one the CHECKENGINE_EVIDENCE environment variable names. Skipped,
 * never passed, when it is not set.
 *
 * <p>What really changed between the start that worked and the launch that stopped is known from the loader's own two
 * lists (the same reader both times). The window must list exactly that. The jars themselves were not kept, so the
 * mods folder is rebuilt from the saved list: one small jar per file, with the id, name and version saved then.
 */
class ChangedSinceEvidenceTest {
    private static final String EVIDENCE_ENV = "CHECKENGINE_EVIDENCE";

    @TempDir
    Path game;

    private static Path evidence(String folder) {
        String set = System.getenv(EVIDENCE_ENV);
        Assumptions.assumeTrue(set != null && !set.isBlank(), EVIDENCE_ENV + " is not set: real files not checked");
        Path dir = Path.of(set).resolve(folder).resolve("checkengine");
        Assumptions.assumeTrue(Files.isDirectory(dir), "no folder " + folder + " in the evidence folder: not checked");
        return dir;
    }

    private static List<String> lines(Changes c) {
        return c.changes().stream().map(x -> x.type() + " " + x.id()).sorted().toList();
    }

    private static String toml(Map<String, PackSnapshot.Entry> modsOfOneFile) {
        StringBuilder s = new StringBuilder("modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\nlicense = \"x\"\n");
        modsOfOneFile.forEach((id, e) -> s.append("\n[[mods]]\nmodId = \"").append(id).append("\"\nversion = \"")
                .append(e.version()).append("\"\ndisplayName = \"").append(e.name().replace("\\", "").replace("\"", "'"))
                .append("\"\n"));
        return s.toString();
    }

    private static void writeJars(Path mods, Map<String, PackSnapshot.Entry> entries) throws IOException {
        Map<String, Map<String, PackSnapshot.Entry>> byFile = new LinkedHashMap<>();
        entries.forEach((id, e) -> byFile.computeIfAbsent(e.file(), f -> new LinkedHashMap<>()).put(id, e));
        for (Map.Entry<String, Map<String, PackSnapshot.Entry>> f : byFile.entrySet()) {
            if (Files.exists(mods.resolve(f.getKey()))) continue;
            TestJars.jar().with("META-INF/mods.toml", toml(f.getValue())).writeTo(mods, f.getKey());
        }
    }

    @Test
    void theWindowListsExactlyWhatChangedInTheRealModpack() throws IOException {
        // the start that worked (08:08) and the launch that stopped (08:10), as the loader listed them
        PackSnapshot loaderThen = PackSnapshot.load(evidence("logs-2026-12-12-round-F2"), LaunchIntercept.LAST_LAUNCH_FILE);
        Path after = evidence("logs-2026-12-12-round-F4");
        PackSnapshot loaderNow = PackSnapshot.load(after, LaunchIntercept.LAST_LAUNCH_FILE);
        // what Check Engine saved in game at the start that worked
        PackSnapshot lastGood = PackSnapshot.load(after);
        assertNotNull(loaderThen);
        assertNotNull(loaderNow);
        assertNotNull(lastGood);

        List<String> truth = lines(loaderThen.changesTo(loaderNow));
        assertEquals(2, truth.size(), "two mods were added for the test: " + truth);
        assertTrue(truth.stream().allMatch(l -> l.startsWith("ADDED ")), truth.toString());

        // the two lists as they are (0.26.0 and the first 0.27 build): six lines, four of them false
        List<String> before = lines(lastGood.changesTo(loaderNow));
        assertEquals(6, before.size(), before.toString());
        assertTrue(before.containsAll(truth), before.toString());

        Path mods = Files.createDirectories(game.resolve("mods"));
        writeJars(mods, lastGood.mods());
        Map<String, PackSnapshot.Entry> added = new LinkedHashMap<>();
        for (Changes.Change c : loaderThen.changesTo(loaderNow).changes()) added.put(c.id(), loaderNow.mods().get(c.id()));
        writeJars(mods, added);

        assertEquals(truth, lines(LaunchIntercept.changedSince(lastGood, loaderNow, mods)));
    }
}
