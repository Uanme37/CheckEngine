package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27 item 2: on 26.1 a loading crash's log never says where the crash report was saved. Both carry the report's
 * UUID, so the log is found by that. Made-up logs and a made-up UUID.
 */
class GameLogUuidTest {
    static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
    static final String OTHER = "11111111-2222-3333-4444-555555555555";
    static final String NAME = "crash-2026-12-02_11.07.46-fml.txt";

    @TempDir
    Path game;

    private Path report(String uuid) throws IOException {
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        return Files.writeString(reports.resolve(NAME), "---- Minecraft Crash Report ----\nDescription: Mod loading failures have occurred\n\n"
                + "-- System Details --\nDetails:\n\tMinecraft Version: 26.1.2\n"
                + (uuid == null ? "" : "\tCrash Report UUID: " + uuid + "\n") + "\tFML: 10.0\n");
    }

    private void log(String name, String text) throws IOException {
        Files.writeString(Files.createDirectories(game.resolve("logs")).resolve(name), text);
    }

    private static String logWith(String uuid, String mark) {
        return "[02Dec2026 11:07:40.100] [main/INFO] [x/]: " + mark + "\n"
                + "[02Dec2026 11:07:46.607] [main/FATAL] [net.neoforged.neoforge.common.NeoForgeMod/]: Preparing crash report with UUID " + uuid + "\n";
    }

    @Test
    void theLogIsFoundByTheReportsUuidWhenItNeverNamesTheFile() throws IOException {
        Path crash = report(UUID);
        assertEquals(UUID, GameLog.uuidOf(crash));
        log("latest.log", "[02Dec2026 11:09:00.000] [main/INFO] [x/]: this launch\n");
        log("2026-12-02-1.log", logWith(OTHER, "another crash").replace(".log", ""));
        Files.move(game.resolve("logs/2026-12-02-1.log"), game.resolve("logs/older.log.gz.tmp"));
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(game.resolve("logs/2026-12-02-1.log.gz")))) {
            out.write(logWith(OTHER, "another crash").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(game.resolve("logs/2026-12-02-2.log.gz")))) {
            out.write(logWith(UUID, "the launch that crashed").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        String found = GameLog.forCrash(game, crash);
        assertNotNull(found, "found without a 'saved to' line");
        assertTrue(found.contains("the launch that crashed"), found);
    }

    @Test
    void anotherReportsUuidIsNotAMatch() throws IOException {
        Path crash = report(UUID);
        log("latest.log", logWith(OTHER, "another crash"));
        assertNull(GameLog.forCrash(game, crash));
    }

    @Test
    void aReportWithNoUuidIsStillFoundByItsFileName() throws IOException {
        Path crash = report(null);
        assertNull(GameLog.uuidOf(crash));
        log("latest.log", "[12:00:00] [Render thread/FATAL]: Crash report saved to: C:\\Users\\Alex\\Demo Machines\\crash-reports\\" + NAME + "\n");
        assertNotNull(GameLog.forCrash(game, crash));
        Files.writeString(game.resolve("logs/latest.log"), "[12:00:00] [main/INFO]: Preparing crash report with UUID null\n");
        assertNull(GameLog.forCrash(game, crash), "no UUID in the report: a log line about some UUID proves nothing");
    }
}
