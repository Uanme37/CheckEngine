package checkengine.core.scan;

import static checkengine.core.TestJars.dep;
import static checkengine.core.TestJars.jar;
import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.data.DataScanner;
import checkengine.core.model.ModInfo;
import checkengine.core.model.Side;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the scan says on modpacks that start fine, and what it used to miss (0.31.3). */
class StartupChecksTest {
    @TempDir
    Path game;

    private static final ScanOptions FORGE = new ScanOptions(Side.CLIENT, "1.20.1", "47.4.0", Set.of(), ScanOptions.Loader.FORGE);
    private static final ScanOptions NEO = new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of(), ScanOptions.Loader.NEOFORGE);

    private Path mods() throws IOException {
        return Files.createDirectories(game.resolve("mods"));
    }

    private static TestJars forgeMod(String id, String version, String extra) {
        return jar().with("META-INF/mods.toml", TestJars.modsToml(id, version, extra));
    }

    private List<Finding> found(ScanOptions o, String code) throws IOException {
        return PackScanner.scan(mods(), o).findings().stream().filter(f -> f.code().equals(code)).toList();
    }

    @Test
    void forgeAcceptsARangeWithItsOwnException() throws IOException {
        forgeMod("demoa", "1.0", dep("demoa", "forge", "required", "[47.1.79,47.2.0)", "BOTH")).writeTo(mods(), "demoa.jar");
        assertEquals(List.of(), found(FORGE, Finding.WRONG_VERSION));
        forgeMod("demob", "1.0", dep("demob", "forge", "required", "[47.2.0,47.3.0)", "BOTH")).writeTo(mods(), "demob.jar");
        assertEquals(1, found(FORGE, Finding.WRONG_VERSION).size(), "Forge does refuse this one");
    }

    @Test
    void aMinecraftRangeIsJudgedByTheLoadersOwnRule() throws IOException {
        forgeMod("demoa", "1.0", dep("demoa", "minecraft", "required", "[1.20]", "BOTH")).writeTo(mods(), "demoa.jar");
        assertEquals(1, found(FORGE, Finding.WRONG_VERSION).size(), "Forge 1.20.1 has no exception for 1.20 mods");
    }

    @Test
    void neoForgeStillTakes121ModsOn1211() throws IOException {
        neoMod("demoa", "1.0", dep("demoa", "minecraft", "required", "[1.21,1.21.1)", "BOTH")).writeTo(mods(), "demoa.jar");
        assertEquals(List.of(), found(NEO, Finding.WRONG_VERSION));
    }

    @Test
    void aPackedInModWithNoVersionFitsAnyRangeAndTheNewestCopyCounts() {
        ModInfo none = new ModInfo("demolib", "unknown", null, List.of());
        ModInfo old = new ModInfo("other", "1.0", null, List.of()), newer = new ModInfo("other", "1.10", null, List.of());
        ModInfo newest = new ModInfo("other", "1.9", null, List.of());
        Map<String, String> v = PackedIn.versions(List.of(none, old, newer, newest));
        assertEquals("0.0NONE", v.get("demolib"), "how the loader itself writes \"no version\", which fits any range");
        assertEquals("1.10", v.get("other"));
        assertFalse(v.containsKey("reallymissing"));
    }

    @Test
    void bothEarlyChecksUseIt() throws IOException {
        for (String f : List.of("../early-forge/src/main/java/checkengine/early/EarlyCheck.java",
                "../early-26/src/main/java/checkengine/early/DependencyRules.java")) {
            assertTrue(Files.readString(Path.of(f), StandardCharsets.UTF_8).contains("PackedIn.versions("), f);
        }
    }

    @Test
    void aFabricJarOnForgeIsOnlyAWarning() throws IOException {
        jar().with("fabric.mod.json", "{\"id\":\"demofab\",\"version\":\"1.0\",\"name\":\"Demo Fab\"}").writeTo(mods(), "demofab.jar");
        List<Finding> f = found(FORGE, Finding.WRONG_LOADER);
        assertEquals(1, f.size());
        assertEquals(Finding.Severity.WARNING, f.get(0).severity());
        assertEquals(Finding.Severity.ERROR, found(NEO, Finding.WRONG_LOADER).get(0).severity(), "NeoForge as before");
    }

    @Test
    void aFabricJarThatExplainsAMissingModStaysRed() throws IOException {
        jar().with("fabric.mod.json", "{\"id\":\"demofab\",\"version\":\"1.0\",\"name\":\"Demo Fab\"}").writeTo(mods(), "demofab.jar");
        forgeMod("demoa", "1.0", dep("demoa", "demofab", "required", "[1,)", "BOTH")).writeTo(mods(), "demoa.jar");
        assertEquals(Finding.Severity.ERROR, found(FORGE, Finding.WRONG_LOADER).get(0).severity());
    }

    @Test
    void forgeWaitsForThePackedInListOnlyAndCountsIt() throws IOException {
        String src = Files.readString(Path.of("../early-forge/src/main/java/checkengine/early/EarlyCheck.java"), StandardCharsets.UTF_8);
        assertTrue(src.contains("CostClock.holding(\"waiting for the packed-in mods\")"));
        java.util.concurrent.atomic.AtomicReference<Integer> read = new java.util.concurrent.atomic.AtomicReference<>();
        neoMod("demoa", "1.0", null).writeTo(mods(), "demoa.jar");
        PackScanner.scan(mods(), NEO, jars -> read.set(jars.size()));
        assertEquals(1, read.get(), "the jars are handed out before the checks run");
    }

    @Test
    void whatAModsMainCodeUsesIsKeptPerJar() throws IOException {
        Path file = game.resolve("checkengine").resolve(HiddenDependencies.CACHE_FILE);
        byte[] cls = ("\u0001\u0000\u0020Lnet/neoforged/fml/common/Mod;\u0001\u0000\u0020com/simibubi/create/Create")
                .getBytes(StandardCharsets.ISO_8859_1);
        Path demo = neoMod("demoa", "1.0", null).with("demo/Main.class", cls).writeTo(mods(), "demoa.jar");
        List<checkengine.core.model.ModJar> jars = List.of(JarReader.read(demo));
        assertEquals(1, HiddenDependencies.check(jars, Set.of("demoa"), "Forge", file).size());
        String kept = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(kept.contains("create"), kept);
        // the kept answer is what the second scan uses
        Files.writeString(file, kept.replace("create", "balm"), StandardCharsets.UTF_8);
        assertTrue(HiddenDependencies.check(jars, Set.of("demoa"), "Forge", file).get(0).title().endsWith("uses balm"));
        // another file under the same name is read again
        neoMod("demoa", "1.0", null).with("demo/Main.class", "nothing").writeTo(mods(), "demoa.jar");
        assertEquals(List.of(), HiddenDependencies.check(jars, Set.of("demoa"), "Forge", file));
    }

    @Test
    void hiddenMissingModNamesThisLoader() throws IOException {
        byte[] cls = ("\u0001\u0000\u0020Lnet/minecraftforge/fml/common/Mod;\u0001\u0000\u0020com/simibubi/create/Create")
                .getBytes(StandardCharsets.ISO_8859_1);
        forgeMod("demoa", "1.0", null).with("demo/Main.class", cls).writeTo(mods(), "demoa.jar");
        String said = found(FORGE, Finding.MISSING_DEPENDENCY).get(0).detail();
        assertTrue(said.contains("so Forge can't warn you"), said);
    }

    @Test
    void aMissingKotlinLoaderIsNamed() throws IOException {
        String toml = TestJars.modsToml("demokt", "1.0", null).replace("\"javafml\"", "\"kotlinforforge\"");
        jar().with("META-INF/neoforge.mods.toml", toml).writeTo(mods(), "demokt.jar");
        List<Finding> f = found(NEO, Finding.MISSING_DEPENDENCY);
        assertEquals(1, f.size());
        assertEquals("Missing mod: kotlinforforge", f.get(0).title());
        jar().nest("META-INF/jarjar/kff.jar", neoMod("kotlinforforge", "5.6.0", null)).writeTo(mods(), "kotlinforforge-5.6.0-all.jar");
        assertEquals(List.of(), found(NEO, Finding.MISSING_DEPENDENCY));
    }

    @Test
    void aMissingModThatIsOnlySwitchedOffSaysSwitchItOn() throws IOException {
        neoMod("demoa", "1.0", dep("demoa", "demolib", "required", "[1,)", "BOTH")).writeTo(mods(), "demoa.jar");
        neoMod("demolib", "1.2", null).writeTo(mods(), "Library-Of-Demo-1.2.jar.disabled");
        Finding f = found(NEO, Finding.MISSING_DEPENDENCY).get(0);
        assertTrue(f.fix().startsWith("Switch Demolib on") && f.fix().contains("Library-Of-Demo-1.2.jar.disabled"), f.fix());
    }

    @Test
    void theScanOutsideTheGameWritesNothing() throws IOException {
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Path now = Files.createDirectories(game.resolve("config")).resolve("create-common.toml");
        Files.writeString(now, "speed = 1\n");
        Path old = ConfigCheckpoint.savedCopy(ce, "config/create-common.toml");
        Files.createDirectories(old.getParent());
        Files.writeString(old, "speed = 5\n");
        Changes changes = new Changes("2026-12-01T10:00", List.of(
                new Changes.Change(Changes.Type.UPDATED, "create", "Create", "1.0", "2.0", "create.jar"),
                new Changes.Change(Changes.Type.CONFIG, "config", "config/create-common.toml", null, "changed", "config/create-common.toml")));
        List<Finding> f = SettingsReset.check(changes, game, ce, false);
        assertEquals(1, f.size());
        assertFalse(Files.exists(ce.resolve(SettingsReset.FOLDER)));
        assertFalse(f.get(0).fix().contains("is saved as"), f.get(0).fix());
    }

    @Test
    void gunPacksAndCustomDataAreNoMissingMod() {
        DataScanner s = new DataScanner(Set.of("minecraft", "tacz")::contains);
        s.recipe("tacz:gun/demo", "file/demo.zip", "{\"type\":\"tacz:gun_smith_table_crafting\",\"materials\":[{\"item\":"
                + "{\"item\":\"minecraft:iron_ingot\"},\"count\":3}],\"result\":{\"type\":\"gun\",\"id\":\"demoguns:rifle\"}}");
        s.recipe("mypack:book", "file/demo.zip", "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[\"minecraft:book\"],"
                + "\"result\":{\"id\":\"minecraft:enchanted_book\",\"components\":{\"minecraft:custom_data\":{\"id\":\"mystory:page\"}}}}");
        s.recipe("mypack:old", "file/demo.zip", "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[{\"item\":\"minecraft:book\","
                + "\"nbt\":{\"id\":\"mystory:page\"}}],\"result\":{\"item\":\"minecraft:stone\"}}");
        assertEquals(List.of(), s.findings());
        s.recipe("mypack:real", "file/demo.zip", "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[{\"type\":\"item\","
                + "\"item\":\"gonemod:gear\"}],\"result\":{\"id\":\"othergone:thing\"}}");
        assertEquals(2, s.findings().size(), "items of a mod that isn't there are still found");
    }

    @Test
    void theStoreLaunchersProfilesFileCountsToo() throws IOException {
        Files.writeString(game.resolve("launcher_profiles_microsoft_store.json"), "{}");
        assertEquals(Launcher.MINECRAFT_STORE, Launcher.detect(game).launcher());
        Files.writeString(game.resolve("launcher_profiles.json"), "{}");
        assertEquals(Launcher.MINECRAFT_STORE, Launcher.detect(game).launcher(), "with both files nothing says which one runs it: locked");
    }

    @Test
    void aCurseForgeFileLeftInAPrismInstanceDoesNotSetTheMemory() throws IOException {
        Path g = prism();
        assertEquals(10240, RamAdvisor.facts(g, g.resolve("mods")).allocatedMb());
    }

    @Test
    void anOldReadingOfAMuchBiggerModpackIsDropped() throws IOException {
        for (int i = 0; i < 20; i++) Files.writeString(mods().resolve("demo" + i + ".jar"), "x");
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Files.writeString(ce.resolve(RamAdvisor.MEASURED_FILE), "used_after_load_mb=6500\nmax_mb=8192\nmods=300\n");
        assertEquals(0, RamAdvisor.facts(game, mods()).measuredMb());
        Files.writeString(ce.resolve(RamAdvisor.MEASURED_FILE), "used_after_load_mb=6500\nmax_mb=8192\nmods=22\n");
        assertEquals(6500, RamAdvisor.facts(game, mods()).measuredMb());
    }

    @Test
    void theSearchResultAsksTheLauncherSwitch() throws IOException {
        for (String f : List.of("../mod/src/main/java/checkengine/client/", "../mod-26/src/main/java/checkengine/client/",
                "../forge-mod/src/main/java/checkengine/forge/client")) {
            assertTrue(Files.readString(Path.of(f, "StripMineScreens.java"), StandardCharsets.UTF_8).contains("Launcher.lockedLine()"), f);
        }
    }

    private Path prism() throws IOException {
        Path instance = Files.createDirectories(game.resolve("instances").resolve("Demo"));
        Files.writeString(instance.resolve("instance.cfg"), "name=Demo");
        Path g = Files.createDirectories(instance.resolve("minecraft"));
        Files.createDirectories(g.resolve("mods"));
        Files.createDirectories(g.resolve("checkengine"));
        Files.writeString(g.resolve("minecraftinstance.json"), "{\"isMemoryOverride\":true,\"allocatedMemory\":4096}");
        Files.writeString(g.resolve("checkengine").resolve(RamAdvisor.MEASURED_FILE), "used_after_load_mb=3000\nmax_mb=10240\n");
        return g;
    }
}
