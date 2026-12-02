package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.strip.StripMine;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** BAD MOD FOUND's "The crash:" line names the mod, not its ID (2026-12-02). */
class BadModFoundNameTest {
    @TempDir
    Path dir;

    private Path mods() throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        try (OutputStream o = Files.newOutputStream(mods.resolve("demogadgets-1.0.jar")); ZipOutputStream z = new ZipOutputStream(o)) {
            z.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            z.write("""
                    modLoader = "javafml"
                    loaderVersion = "[1,)"
                    license = "All Rights Reserved"
                    [[mods]]
                    modId = "demogadgets"
                    version = "1.0"
                    displayName = "Demo Gadgets"
                    """.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return mods;
    }

    @Test
    void theCrashLineUsesTheModsName() throws Exception {
        assertEquals("Demo Gadgets failed to load", StripMine.crashWithNames("demogadgets failed to load", mods()));
    }

    @Test
    void withoutNamesTheLineStaysAsItIs() throws Exception {
        assertEquals("demogadgets failed to load", StripMine.crashWithNames("demogadgets failed to load", dir.resolve("none")));
        assertEquals("Something else failed", StripMine.crashWithNames("Something else failed", mods()));
    }
}
