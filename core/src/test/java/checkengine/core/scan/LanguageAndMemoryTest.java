package checkengine.core.scan;

import static checkengine.core.TestJars.jar;
import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.4 (audit of 0.31.0): D7 (memory steps) and D9 (language loaders besides Kotlin for Forge). */
class LanguageAndMemoryTest {
    @TempDir
    Path game;
    private static final String FORGE_SERVICE = "META-INF/services/net.minecraftforge.forgespi.language.IModLanguageProvider";
    private static final String NEO_SERVICE = "META-INF/services/net.neoforged.neoforgespi.language.IModLanguageLoader";
    private static final ScanOptions NEO = new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of());
    private static final ScanOptions FORGE = new ScanOptions(Side.CLIENT, "1.20.1", "47.4.0", Set.of(), ScanOptions.Loader.FORGE);

    @AfterEach
    void forget() {
        System.clearProperty(Launcher.PROPERTY);
    }

    private Path mods() throws IOException {
        return Files.createDirectories(game.resolve("mods"));
    }

    private List<String> missing(ScanOptions o) throws IOException {
        return PackScanner.scan(mods(), o).findings().stream().filter(f -> f.code().equals(Finding.MISSING_DEPENDENCY))
                .map(f -> ModNames.NONE.title(f.title())).toList();
    }

    private void modWritten(String loader, boolean forge) throws IOException {
        String toml = TestJars.modsToml("demomod", "1.0", null).replace("\"javafml\"", "\"" + loader + "\"");
        jar().with(forge ? "META-INF/mods.toml" : "META-INF/neoforge.mods.toml", toml).writeTo(mods(), "demomod.jar");
    }

    /** The Scala loader is a jar without a mod ID: only the language it teaches the game says what it is. */
    @Test
    void theScalaLoaderIsNamedWhenMissingAndSeenWhenThere() throws IOException {
        for (boolean forge : new boolean[] {true, false}) {
            ScanOptions o = forge ? FORGE : NEO;
            modWritten("kotori_scala", forge);
            assertEquals(List.of("Missing mod: Scalable Cat's Force (kotori_scala)"), missing(o));
            Path there = jar().with(forge ? FORGE_SERVICE : NEO_SERVICE, "com.kotori316.scala_lib.ScalaLanguageProvider\n")
                    .writeTo(mods(), "ScalableCatsForce-with-library.jar");
            assertEquals(List.of(), missing(o), "forge: " + forge);
            Files.delete(there);
        }
    }

    @Test
    void theGroovyLoaderIsNamedWhenMissingAndSeenWhenThere() throws IOException {
        modWritten("gml", false);
        assertEquals(List.of("Missing mod: GroovyModLoader (gml)"), missing(NEO));
        neoMod("gml", "6.0.2", null).writeTo(mods(), "gml-6.0.2.jar");
        assertEquals(List.of(), missing(NEO));
    }

    /** On Forge its mod sits inside the language jar. */
    @Test
    void theGroovyLoaderOfForgeIsSeenInsideItsJar() throws IOException {
        modWritten("gml", true);
        assertEquals(1, missing(FORGE).size());
        jar().with(FORGE_SERVICE, "org.groovymc.gml.internal.GMLLangProvider")
                .nest("META-INF/jarjar/mod-4.0.11.jar", jar().with("META-INF/mods.toml", TestJars.modsToml("gml", "4.0.11", null))).writeTo(mods(), "gml-4.0.11-all.jar");
        assertEquals(List.of(), missing(FORGE));
    }

    @Test
    void theKritterLoaderIsNamedWhenMissingAndSeenInsideTheModThatBringsIt() throws IOException {
        modWritten("kritter", false);
        assertEquals(List.of("Missing mod: Kritter (kritter)"), missing(NEO));
        neoMod("demobringer", "1", null).nest("META-INF/jars/kritter.jar", neoMod("kritter", "2.0.0", null)).writeTo(mods(), "demobringer.jar");
        assertEquals(List.of(), missing(NEO));
    }

    /** The game's own loaders, and one nobody checked: never called missing. */
    @Test
    void anUnknownLanguageIsLeftToTheLoader() throws IOException {
        for (String l : List.of("lowcodefml", "javafml", "demolang")) {
            modWritten(l, false);
            assertEquals(List.of(), missing(NEO), l);
        }
    }

    private String memorySteps() throws IOException {
        StringBuilder all = new StringBuilder();
        for (long mb : new long[] {0, 2048}) {
            RamAdvisor.Facts f = RamAdvisor.facts(game, mods());
            RamAdvisor.advise(new RamAdvisor.Facts(300, f.heavy(), mb, "x", 0, 32768, f.launcher()))
                    .forEach(x -> all.append(x.fix()).append('\n'));
        }
        return all.toString();
    }

    @Test
    void onlyCurseForgeGetsCurseForgesMemorySteps() throws IOException {
        String none = memorySteps();
        assertFalse(none.contains("CurseForge"), none);
        assertTrue(none.contains("memory setting (-Xmx) in your launcher"), none);
        Files.writeString(game.resolve("launcher_profiles.json"), "{}");
        assertFalse(memorySteps().contains("CurseForge"), "the Minecraft Launcher");
        Files.delete(game.resolve("launcher_profiles.json"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{}");
        assertTrue(memorySteps().contains("In CurseForge: right-click the modpack"), memorySteps());
    }

    /** What the game worked out about its launcher counts when the folder isn't known. */
    @Test
    void anUnknownLauncherInTheGameGetsNoCurseForgeStepsEither() {
        RamAdvisor.Facts f = new RamAdvisor.Facts(300, List.of(), 2048, "x", 0, 32768);
        System.setProperty(Launcher.PROPERTY, Launcher.UNKNOWN.name());
        assertFalse(RamAdvisor.advise(f).get(0).fix().contains("CurseForge"));
        System.setProperty(Launcher.PROPERTY, Launcher.PRISM.name());
        assertTrue(RamAdvisor.advise(f).get(0).fix().contains("Edit > Settings"));
        System.setProperty(Launcher.PROPERTY, Launcher.CURSEFORGE.name());
        assertTrue(RamAdvisor.advise(f).get(0).fix().contains("In CurseForge"));
    }
}
