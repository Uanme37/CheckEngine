package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * This version, then an older Check Engine for a few days, then this one again (0.31.4). The older one writes its last
 * start that worked straight away, with only a date in it, and leaves the save of this version waiting. That old save
 * must not take the place of the newer start.
 */
class OlderSaveTest {
    private static final long DAY = 86_400_000L;
    @TempDir
    Path game;
    private Path ce;
    private final long now = System.currentTimeMillis();

    @BeforeEach
    void thisVersionTenDaysAgo() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        ce = Files.createDirectories(game.resolve("checkengine"));
        LaunchRecord.begin(ce, now - 10 * DAY);
        modpack("1.0", now - 10 * DAY).save(Files.createDirectories(GoodLaunch.pending(ce)), PackSnapshot.FILE, now - 10 * DAY + 60_000);
        Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(now - 9 * DAY));
    }

    private static PackSnapshot modpack(String version, long at) {
        return new PackSnapshot(LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()).withSecond(0).withNano(0).toString(),
                "1.20.1", "47.4.0", Map.of("demolib", new PackSnapshot.Entry("Demo Lib", version, "demolib.jar")));
    }

    private String lastWorked() {
        return PackSnapshot.load(ce).mods().get("demolib").version();
    }

    @Test
    void theNewerStartOfTheOlderVersionStays() throws Exception {
        modpack("2.0", now - 5 * DAY).save(ce); // no start time in it
        LaunchRecord.begin(ce, now);
        assertEquals(GoodLaunch.Result.NOTHING, GoodLaunch.settle(game, ce));
        assertEquals("2.0", lastWorked());
        assertFalse(Files.exists(GoodLaunch.pending(ce).resolve(PackSnapshot.FILE)), "not looked at again at every start");
    }

    @Test
    void anUpdateFromTheOlderVersionStillCountsTheNewSave() throws Exception {
        modpack("0.9", now - 20 * DAY).save(ce);
        LaunchRecord.begin(ce, now);
        assertEquals(GoodLaunch.Result.WORKED, GoodLaunch.settle(game, ce));
        assertEquals("1.0", lastWorked());
    }
}
