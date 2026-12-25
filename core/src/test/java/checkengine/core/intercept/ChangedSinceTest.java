package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.Changes;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.strip.StripMine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * "Changed since it last worked" in the window before loading. The saved list is Check Engine's own read of the jars,
 * the list of this launch is the loader's, and the two read a mod differently. Compared as they are, a Forge modpack
 * showed four changes that never happened next to the two real ones (seen in a real modpack, 0.27 test round):
 * the loader lists Minecraft and itself, gives 0.0NONE for a version that comes from the jar's manifest, and has no
 * entry for a Fabric jar that is still in the folder.
 */
class ChangedSinceTest {
    @TempDir
    Path game;
    Path mods;
    PackSnapshot lastGood;

    @BeforeEach
    void aForgeModpackThatWorked() throws IOException {
        mods = Files.createDirectories(game.resolve("mods"));
        for (String id : List.of("demolib", "demomachines", "demofarm")) {
            TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml(id, "1.0", null)).writeTo(mods, id + "-1.0.jar");
        }
        // the version is filled in from the manifest: Check Engine reads 1.10.2, the loader says 0.0NONE
        TestJars.jar().with("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Version: 1.10.2\n")
                .with("META-INF/mods.toml", TestJars.modsToml("demotowns", "${file.jarVersion}", null))
                .writeTo(mods, "demotowns-1.12.jar");
        // a Fabric jar in a Forge modpack: Check Engine lists it (and warns), the loader has no entry for it
        TestJars.jar().with("fabric.mod.json", "{\"id\":\"demotweaks\",\"version\":\"1.11.5\",\"name\":\"Demo Tweaks\"}")
                .writeTo(mods, "demotweaks-1.11.5.jar");
        lastGood = StripMine.scanNow(mods, null);
        assertEquals("1.10.2", lastGood.mods().get("demotowns").version());
        assertTrue(lastGood.mods().containsKey("demotweaks"));
    }

    /** What the loader hands over at the next launch. */
    private PackSnapshot loaderList(Map<String, PackSnapshot.Entry> extra) {
        Map<String, PackSnapshot.Entry> m = new TreeMap<>();
        m.put("minecraft", new PackSnapshot.Entry("Minecraft", "1.20.1", "client-1.20.1-srg.jar"));
        m.put("forge", new PackSnapshot.Entry("Forge", "47.4.0", "forge-1.20.1-47.4.0-universal.jar"));
        for (String id : List.of("demolib", "demomachines", "demofarm")) {
            m.put(id, new PackSnapshot.Entry(Character.toUpperCase(id.charAt(0)) + id.substring(1), "1.0", id + "-1.0.jar"));
        }
        m.put("demotowns", new PackSnapshot.Entry("Demotowns", "0.0NONE", "demotowns-1.12.jar"));
        m.putAll(extra);
        return new PackSnapshot("2026-12-12T08:10:21", null, null, m);
    }

    private static List<String> lines(Changes c) {
        return c.changes().stream().map(x -> x.type() + " " + x.id()).sorted().toList();
    }

    @Test
    void onlyTheModThatWasAddedIsListed() throws IOException {
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demodungeons", "3.8.0", null))
                .writeTo(mods, "demodungeons-3.8.0.jar");
        PackSnapshot now = loaderList(Map.of("demodungeons",
                new PackSnapshot.Entry("Demodungeons", "3.8.0", "demodungeons-3.8.0.jar")));
        // the two lists as they are: the real change and four that never happened
        assertEquals(List.of("ADDED demodungeons", "ADDED forge", "ADDED minecraft", "REMOVED demotweaks", "UPDATED demotowns"),
                lines(lastGood.changesTo(now)));
        assertEquals(List.of("ADDED demodungeons"), lines(LaunchIntercept.changedSince(lastGood, now, mods)));
    }

    @Test
    void nothingChangedIsNothingListed() {
        assertEquals(List.of(), lines(LaunchIntercept.changedSince(lastGood, loaderList(Map.of()), mods)));
    }

    @Test
    void aRemovedAndAnUpdatedModAreStillListed() throws IOException {
        Files.delete(mods.resolve("demofarm-1.0.jar"));
        Files.delete(mods.resolve("demolib-1.0.jar"));
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demolib", "2.0", null)).writeTo(mods, "demolib-2.0.jar");
        Map<String, PackSnapshot.Entry> m = new TreeMap<>(loaderList(Map.of()).mods());
        m.remove("demofarm");
        m.put("demolib", new PackSnapshot.Entry("Demolib", "2.0", "demolib-2.0.jar"));
        PackSnapshot now = new PackSnapshot("2026-12-12T08:10:21", null, null, m);
        assertEquals(List.of("REMOVED demofarm", "UPDATED demolib"), lines(LaunchIntercept.changedSince(lastGood, now, mods)));
    }

    /** The loader lists a mod packed inside another jar too: it came with that jar and was there when it worked (0.31.4). */
    @Test
    void aModPackedInsideAnotherJarIsNotNew() throws IOException {
        TestJars inner = TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demodeep", "3.0", null));
        TestJars middle = TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demopacked", "2.0", null))
                .nest("META-INF/jarjar/demodeep-3.0.jar", inner);
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demobig", "1.0", null))
                .nest("META-INF/jarjar/demopacked-2.0.jar", middle).writeTo(mods, "demobig-1.0.jar");
        lastGood = StripMine.scanNow(mods, null);
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demodungeons", "3.8.0", null))
                .writeTo(mods, "demodungeons-3.8.0.jar");
        PackSnapshot now = loaderList(Map.of("demobig", new PackSnapshot.Entry("Demobig", "1.0", "demobig-1.0.jar"),
                "demopacked", new PackSnapshot.Entry("Demopacked", "2.0", "demopacked-2.0.jar"),
                "demodeep", new PackSnapshot.Entry("Demodeep", "3.0", "demodeep-3.0.jar"),
                "demodungeons", new PackSnapshot.Entry("Demodungeons", "3.8.0", "demodungeons-3.8.0.jar")));
        assertEquals(List.of("ADDED demodungeons"), lines(LaunchIntercept.changedSince(lastGood, now, mods)));
    }

    @Test
    void aModTheLoaderHasFromOutsideTheModsFolderIsListedToo() {
        PackSnapshot now = loaderList(Map.of("demoextra", new PackSnapshot.Entry("Demo Extra", "1.0", "demoextra-1.0.jar")));
        assertEquals(List.of("ADDED demoextra"), lines(LaunchIntercept.changedSince(lastGood, now, mods)));
    }
}
