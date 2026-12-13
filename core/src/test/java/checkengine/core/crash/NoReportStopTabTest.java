package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import checkengine.core.TestJars;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.LaunchRecord;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.27 item 2: what the in-game Last crash tab gets for a launch that stopped while loading with no crash report. */
class NoReportStopTabTest {
    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long at(LocalDate day, String time) {
        return LocalDateTime.of(day, LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void packedLog(String name, String text) throws IOException {
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(Files.createDirectories(game.resolve("logs")).resolve(name)))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static ModJar jar(Path file, String id, String name) {
        return new ModJar(file, ModJar.Kind.values()[0], List.of(new ModInfo(id, "1.0", name, List.of())), List.of(), null);
    }

    @Test
    void theTabGetsTheModThatFailedToLoadAndWhen() throws IOException {
        LocalDate day = LocalDate.now();
        packedLog(day + "-1.log.gz", NoReportStopTest.ONE_MOD);
        Path mods = Files.createDirectories(game.resolve("mods"));
        Path file = TestJars.neoMod("demomachines", "2.0", null).with("demolib.mixins.json", "{}").writeTo(mods, "demomachines-2.0.jar");
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
        NoReportStop.Shown shown = NoReportStop.forTab(game, ce(), List.of(jar(file, "demomachines", "Demo Machines")));
        assertNotNull(shown);
        assertEquals("Demo Machines", shown.mod(), "named by the jar that holds the patch file");
        assertNull(shown.other(), "the log names one mod: no second mod");
        assertEquals(day + "T14:16", shown.when());
        // before the scan is there: the id from the patch file's name, never nothing
        assertEquals("demolib", NoReportStop.forTab(game, ce(), null).mod());
    }

    @Test
    void bothAreGivenOnlyWhenTheLogNamesBoth() throws IOException {
        LocalDate day = LocalDate.now();
        packedLog(day + "-1.log.gz", NoReportStopTest.BOTH_NAMED);
        LaunchRecord.begin(ce(), at(day, "18:01:01"));
        LaunchRecord.begin(ce(), at(day, "18:03:00"));
        NoReportStop.Shown shown = NoReportStop.forTab(game, ce(), List.of());
        assertNotNull(shown);
        assertEquals("demogrease", shown.mod());
        assertEquals("demoattributes", shown.other());
    }

    @Test
    void aLaunchThatGotInGivesTheTabNothing() throws IOException {
        LocalDate day = LocalDate.now();
        packedLog(day + "-1.log.gz", NoReportStopTest.ONE_MOD);
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
        assertNull(NoReportStop.forTab(game, ce(), List.of()));
        assertNull(NoReportStop.forTab(game.resolve("nowhere"), game.resolve("nowhere/checkengine"), List.of()), "no launch record");
    }
}
