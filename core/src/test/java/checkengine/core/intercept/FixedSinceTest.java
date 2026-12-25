package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The windows before loading go quiet once the player did something about the crash, or plays fine as it is (0.31.3). */
class FixedSinceTest {
    @TempDir
    Path game;

    private static final long MINUTE = 60_000;
    /** The moment this Java started: what is older was there before "this launch". */
    private static final long LAUNCH = ManagementFactory.getRuntimeMXBean().getStartTime();
    private static final PackSnapshot MODS = new PackSnapshot("t", "1.21.1", "21.1.251",
            Map.of("demomachines", new PackSnapshot.Entry("Demo Machines", "2.0", "demomachines-2.0.jar")));

    /** A launch 40 minutes ago that ran out of memory 30 minutes ago. */
    private Path crashed() throws IOException {
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Files.createDirectories(game.resolve("mods"));
        Path config = Files.createDirectories(game.resolve("config")).resolve("demo.toml");
        Files.writeString(config, "a = 1\n");
        at(config, 60);
        at(config.getParent(), 60);
        Files.writeString(ce.resolve("crash-doctor.properties"), "session_started=" + (LAUNCH - 50 * MINUTE) + "\n");
        MODS.save(ce, LaunchIntercept.LAST_LAUNCH_FILE);
        at(ce.resolve(LaunchIntercept.LAST_LAUNCH_FILE), 40);
        LaunchSetup.now().save(ce);
        Path report = Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-10-08_12.30.00-client.txt");
        Files.writeString(report, "---- Minecraft Crash Report ----\nDescription: Initializing game\n\n"
                + "java.lang.OutOfMemoryError: Java heap space\n\tat java.util.HashMap.resize(HashMap.java:1)\n");
        at(report, 30);
        return ce;
    }

    private static void at(Path p, long minutesBefore) throws IOException {
        Files.setLastModifiedTime(p, FileTime.fromMillis(LAUNCH - minutesBefore * MINUTE));
    }

    @Test
    void anUnchangedStartStillWarns() throws IOException {
        Path ce = crashed();
        assertNotNull(LaunchIntercept.repeatCrash(game, ce, MODS));
    }

    @Test
    void moreMemoryIsAFix() throws IOException {
        Path ce = crashed();
        LaunchSetup now = LaunchSetup.now();
        new LaunchSetup(now.heapMb() / 2, now.java()).save(ce);
        assertNull(LaunchIntercept.repeatCrash(game, ce, MODS));
        assertEquals(now, LaunchSetup.load(ce), "and this launch is what the next one compares with");
    }

    @Test
    void anotherJavaIsAFix() throws IOException {
        Path ce = crashed();
        new LaunchSetup(LaunchSetup.now().heapMb(), "8 Demo").save(ce);
        assertNull(LaunchIntercept.repeatCrash(game, ce, MODS));
    }

    @Test
    void aConfigRepairedByHandIsAFix() throws IOException {
        Path ce = crashed();
        at(game.resolve("config").resolve("demo.toml"), 10);
        assertNull(LaunchIntercept.repeatCrash(game, ce, MODS));
    }

    @Test
    void aConfigThisStartWroteItselfIsNoFix() throws IOException {
        Path ce = crashed();
        Files.setLastModifiedTime(game.resolve("config").resolve("demo.toml"), FileTime.fromMillis(LAUNCH + 2_000));
        assertNotNull(LaunchIntercept.repeatCrash(game, ce, MODS));
    }

    @Test
    void aLaunchWithNothingOnRecordStillWarns() throws IOException {
        Path ce = crashed();
        Files.move(ce.resolve(LaunchSetup.FILE), ce.resolve("aside.txt"));
        assertNotNull(LaunchIntercept.repeatCrash(game, ce, MODS));
    }

    // ---- the memory window ----

    private Path plays(int heapMb) throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        for (int i = 0; i < 160; i++) Files.writeString(mods.resolve("demo" + i + ".jar"), "x");
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        long title = System.currentTimeMillis() - 90 * MINUTE;
        Files.writeString(ce.resolve("ram.properties"), "used_after_load_mb=2100\nmax_mb=" + heapMb + "\nmods=160\nmeasured="
                + LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(title + 3000), java.time.ZoneId.systemDefault()).withNano(0) + "\n");
        MODS.save(ce, PackSnapshot.FILE, title);
        return ce;
    }

    @Test
    void oneGoodSessionOnThisMemorySilencesTheWindow() throws IOException {
        plays(4096);
        assertNull(SetupCheck.memory(game, 4096));
    }

    @Test
    void aGoodSessionOnMoreMemoryDoesNot() throws IOException {
        plays(8192);
        assertNotNull(SetupCheck.memory(game, 4096));
    }

    @Test
    void aCrashSinceTheGoodSessionBringsItBack() throws IOException {
        plays(4096);
        Files.writeString(Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-10-08_12.30.00-client.txt"), "x");
        assertNotNull(SetupCheck.memory(game, 4096));
    }

    @Test
    void aLeftoverCurseForgeFileOnPrismGivesNoCurseForgeStep() throws IOException {
        Path instance = Files.createDirectories(game.resolve("Demo"));
        Files.writeString(instance.resolve("instance.cfg"), "name=Demo");
        Path g = Files.createDirectories(instance.resolve("minecraft"));
        Files.createDirectories(g.resolve("mods"));
        Files.writeString(g.resolve("minecraftinstance.json"), "{\"name\":\"P\",\"recommendedRam\":12000}");
        SetupCheck.Warning w = SetupCheck.memory(g, 4096);
        assertFalse(w.toText().contains("CurseForge"), w.toText());
        assertTrue(w.toText().contains("Prism"), w.toText());
    }
}
