package checkengine.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Check Pack.bat's window: no user folder in it, one mod is "1 mod", and mod settings are called that (0.31.4). */
class CliWordsTest {
    @TempDir
    Path home;
    private String was;

    @BeforeEach
    void asAlex() {
        was = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @AfterEach
    void back() {
        System.setProperty("user.home", was);
    }

    private String run(String... args) throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream to = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(to, true, StandardCharsets.UTF_8));
            CheckEngineCli.run(args);
        } finally {
            System.setOut(out);
        }
        return to.toString(StandardCharsets.UTF_8);
    }

    @Test
    void theCrashReportsPlaceHasNoUserFolder() throws Exception {
        Path game = Files.createDirectories(home.resolve("Demo"));
        assertFalse(run("crash", game.toString()).contains(home.toString()), "no crash reports yet");
        Files.writeString(Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-12-10_10.00.00-client.txt"),
                "---- Minecraft Crash Report ----\nDescription: Ticking entity\n\njava.lang.IllegalStateException: wheel fell off\n\tat demo.A.b(A.java:1)\n");
        String out = run("crash", game.toString());
        assertTrue(out.contains("Crash report: <home>"), out);
        assertFalse(out.contains(home.toString()), out);
        assertFalse(run("logs", game.toString()).contains(home.toString()), "no logs yet");
    }

    @Test
    void oneIsNotMany() {
        assertEquals("1 mod is switched off for this test, 1 is still a suspect.", StripMineCli.offLine(1, 1, false));
        assertEquals("12 mods are switched off for this test, 24 are still suspects.", StripMineCli.offLine(12, 24, false));
        assertEquals("1 mod settings file is back to its old version for this test, 2 are still suspects.", StripMineCli.offLine(1, 2, true));
        assertEquals("3 mod settings files are back to their old versions for this test, 6 are still suspects.", StripMineCli.offLine(3, 6, true));
    }
}
