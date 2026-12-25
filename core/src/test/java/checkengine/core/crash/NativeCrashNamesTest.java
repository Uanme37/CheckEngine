package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.crash.CrashTranslator.Explanation;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Java's own crash logs (0.31.3): read on every Windows, and no mod is blamed for a file that isn't a mod's. */
class NativeCrashNamesTest {
    @TempDir
    Path game;

    private static String hsErr(String file, String more) {
        return "#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n"
                + "#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ff8a1b2c3d4, pid=1234, tid=5678\n#\n"
                + "# Problematic frame:\n# C  [" + file + "+0x1234]\n#\n" + more;
    }

    private static Explanation explain(String file, String more) {
        return CrashTranslator.translate(hsErr(file, more));
    }

    @Test
    void aLetterOutsideEnglishInAPathStillGetsTheAnswer() throws IOException {
        String log = hsErr("nvoglv64.dll", "java_command: C:/Users/x/J\u00f6rg/natives\n");
        String cyrillic = log.replace("J\u00f6rg", "\u0418\u0433\u0440\u044b");
        Path f = game.resolve("hs_err_pid42.log");
        for (byte[] bytes : List.of(log.getBytes(StandardCharsets.UTF_8), log.getBytes(Charset.forName("windows-1252")),
                cyrillic.getBytes(Charset.forName("windows-1251")))) {
            Files.write(f, bytes);
            CrashDoctor.LastCrash c = CrashDoctor.latest(game);
            assertNotNull(c);
            assertEquals("Graphics driver crash (NVIDIA)", c.main().title());
            assertEquals(Confidence.SURE, c.confidence());
        }
    }

    @Test
    void windowsJavaAndAntivirusFilesBlameNoMod() {
        for (String file : List.of("USER32.dll", "win32u.dll", "d3d11.dll", "opengl32.dll", "combase.dll", "wdmaud.drv",
                "WS2_32.dll", "mfplat.dll", "java.dll", "net.dll", "nio.dll", "verify.dll", "aswhook.dll")) {
            Explanation e = explain(file, "");
            assertNotEquals(Confidence.SURE, e.confidence(), file);
            assertFalse(e.findings().get(0).title().contains("mod"), file + ": " + e.findings().get(0).title());
            assertFalse(e.findings().get(0).fix().contains("mod that comes with"), file);
        }
    }

    @Test
    void aFileFromTheWindowsFolderIsNeverAModsEvenWhenItsNameIsUnknown() {
        Explanation e = explain("demosystem.dll", "\nDynamic libraries:\n"
                + "0x00007ff8a1b00000 - 0x00007ff8a1c00000 \tC:\\WINDOWS\\System32\\demosystem.dll\n");
        assertFalse(e.findings().get(0).title().contains("mod"), e.findings().get(0).title());
        assertNotEquals(Confidence.SURE, e.confidence());
    }

    @Test
    void onlyObsItselfIsCalledObs() {
        for (String file : List.of("jobsystem.dll", "libjobs.so")) {
            assertFalse(explain(file, "").findings().get(0).title().contains("OBS"), file);
        }
        for (String file : List.of("graphics-hook64.dll", "obs-vulkan64.dll")) {
            assertTrue(explain(file, "").findings().get(0).title().contains("OBS"), file);
        }
    }

    @Test
    void nvidiasOverlayIsTheOverlayNotTheDriver() {
        assertEquals("An overlay program crashed the game (NVIDIA's overlay (ShadowPlay))",
                explain("nvspcap64.dll", "").findings().get(0).title());
    }

    @Test
    void aLibraryThatComesWithMinecraftIsNotAModToUpdate() {
        Explanation e = explain("jvm.dll", "\nJava frames:\nj  org.joml.Matrix4f.mul(Lorg/joml/Matrix4f;)V+5\n");
        assertFalse(e.toText().contains("org.joml"), e.toText());
    }

    @Test
    void aFileFoundInAModJarIsSureAndNamesTheJar() throws IOException {
        Files.createDirectories(game.resolve("mods"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(game.resolve("mods/demophysics-1.0.jar")))) {
            zip.putNextEntry(new ZipEntry("natives/windows/demophysics64.dll"));
            zip.write(1);
        }
        Files.writeString(game.resolve("hs_err_pid42.log"), hsErr("demophysics64.dll", ""));
        CrashDoctor.LastCrash c = CrashDoctor.latest(game);
        assertEquals(Confidence.SURE, c.confidence());
        assertTrue(c.main().fix().contains("demophysics-1.0.jar"), c.main().fix());
        Files.writeString(game.resolve("hs_err_pid42.log"), hsErr("demoother64.dll", ""));
        assertNotEquals(Confidence.SURE, CrashDoctor.latest(game).confidence(), "in no jar: a guess");
    }
}
