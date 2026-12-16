package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.crash.DatapackFail.Kind;
import checkengine.core.crash.DatapackFail.Result;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.30: what is behind "Errors in currently selected datapacks", in the order it is looked for. */
class DatapackFailTest {
    private static final Set<String> INSTALLED = Set.of("minecraft", "demolib", "demodungeons");
    @TempDir
    Path game;
    private Path world, mods;

    @BeforeEach
    void folders() throws Exception {
        world = Files.createDirectories(game.resolve("saves/Demo World"));
        Files.writeString(world.resolve("session.lock"), "x");
        mods = Files.createDirectories(game.resolve("mods"));
    }

    private Result of(String log) {
        return DatapackFail.of(game, log + "\n[12:00:00] [Render thread/WARN]: Failed to load datapacks, can't proceed with server load\n",
                INSTALLED, DatapackFail.switchedOff(mods, false));
    }

    private static final String GONE = "java.lang.IllegalStateException: Failed to get element ResourceKey[minecraft:dimension_type / demosky:floating]";

    @Test
    void anEmptySettingsFileOfThatWorldIsNoReason() throws Exception {
        Files.createDirectories(world.resolve("serverconfig"));
        Files.writeString(world.resolve("serverconfig/demolib-server.toml"), "");
        Result r = of(GONE);
        assertEquals(Kind.MISSING, r.kind(), "the loader fills an empty one by itself: seen in real games on two loaders");
    }

    @Test
    void aSwitchedOffModIsNamedAndCanBeSwitchedOn() throws Exception {
        Path jar = TestJars.neoMod("demosky", "1.0", null).writeTo(mods, "demosky-1.0.jar.disabled");
        Result r = of(GONE);
        assertEquals(Kind.SWITCHED_OFF, r.kind());
        assertEquals("demosky", r.mod());
        assertTrue(r.dimension());
        DatapackFail.switchOn(r.jar().file());
        assertFalse(Files.exists(jar));
        assertTrue(Files.exists(mods.resolve("demosky-1.0.jar")));
    }

    @Test
    void switchingOnNeverWritesOverAnotherJar() throws Exception {
        Path jar = TestJars.neoMod("demosky", "1.0", null).writeTo(mods, "demosky-1.0.jar.disabled");
        Files.writeString(mods.resolve("demosky-1.0.jar"), "the player's own");
        assertThrows(java.io.IOException.class, () -> DatapackFail.switchOn(jar));
        assertEquals("the player's own", Files.readString(mods.resolve("demosky-1.0.jar")));
    }

    @Test
    void aMissingModIsNamedByItsId() {
        Result r = of(GONE);
        assertEquals(Kind.MISSING, r.kind());
        assertEquals("demosky", r.mod());
        r = of("java.lang.IllegalStateException: Unbound values in registry ResourceKey[minecraft:root / minecraft:worldgen/biome]: "
                + "[minecraft:plains, demoplants:meadow]");
        assertEquals(Kind.MISSING, r.kind());
        assertEquals("demoplants", r.mod());
        assertFalse(r.dimension());
    }

    @Test
    void oneInstalledModWhoseDataFailedIsNamedSeveralAreNot() {
        String one = "java.lang.IllegalStateException: Failed to parse demodungeons:worldgen/structure/crypt.json from pack mod/demodungeons\n";
        Result r = of(one);
        assertEquals(Kind.MOD, r.kind());
        assertEquals("demodungeons", r.mod());
        assertNull(of(one + one.replace("demodungeons", "demolib")));
    }

    @Test
    void nothingIsSaidWhenTheLogNamesNobody() {
        assertNull(of("[12:00:00] [main/INFO]: Loading 12 mods"));
        assertNull(of("Failed to parse minecraft:worldgen/biome/plains.json from pack vanilla"));
        assertEquals(Map.of(), DatapackFail.switchedOff(game.resolve("no such folder"), false));
    }

    /** 0.30: the fix mod is only named where its own page lists a file (Forge 1.20.1, NeoForge 1.21.1; none for 26.x). */
    @Test
    void theDimensionFixModIsOnlyNamedWhereItExists() {
        assertTrue(DatapackFail.dimensionFixMod("1.20.1"));
        assertTrue(DatapackFail.dimensionFixMod("1.21.1"));
        assertFalse(DatapackFail.dimensionFixMod("26.1.2"));
        assertFalse(DatapackFail.dimensionFixMod(null));
    }
}
