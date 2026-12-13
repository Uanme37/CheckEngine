package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27, seen in a modpack test: two launches died while mods were patched (no crash report), and the next launch said
 * "the last game crashed: Missing mod" about a report three launches old, whose missing mod was installed by then.
 * "The last game" now begins at the launch before this one, taken from the launch record.
 */
class EarlierCrashTest {
    @TempDir
    Path game;

    private static final String MISSING_LIB = """
            ---- Minecraft Crash Report ----
            Time: 2026-10-08 12:30:00
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed

            -- Mod loading issue for: demomachines --
            Details:
            	Mod file: /C:/x/mods/demomachines-2.0.jar
            	Failure message: Mod demomachines requires demolib 1.1.3 or above
            		Currently, demolib is not installed

            -- System Details --
            """;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private long now = System.currentTimeMillis();

    /** Crash Help's own session began {@code minutesAgo} ago (the last time the mod part started). */
    private void modPartStarted(long minutesAgo) throws IOException {
        Files.createDirectories(ce());
        Files.writeString(ce().resolve("crash-doctor.properties"), "session_started=" + (now - minutesAgo * 60_000) + "\n");
    }

    private Path crashed(long minutesAgo) throws IOException {
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Path f = Files.writeString(dir.resolve("crash-2026-10-08_12.30.00-fml.txt"), MISSING_LIB);
        Files.setLastModifiedTime(f, FileTime.fromMillis(now - minutesAgo * 60_000));
        return f;
    }

    private void launched(long minutesAgo) {
        LaunchRecord.begin(ce(), now - minutesAgo * 60_000);
    }

    @Test
    void aCrashFromBeforeTheLastLaunchIsAnEarlierGame() throws IOException {
        modPartStarted(10);
        crashed(9);     // that launch crashed with a report
        launched(6);    // died while mods were patched: no report, the mod part never started
        launched(3);    // the same again
        launched(0);    // this launch
        LastCrash crash = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(crash, "still worth one mention");
        assertTrue(crash.earlier(), "older than the launch before this one: not the last game");
        assertTrue(crash.toText().startsWith("Check Engine: an earlier game crashed ("), crash.toText());
        assertFalse(crash.toText().contains("your last game crashed"), crash.toText());
        assertTrue(crash.withChanges(null).earlier(), "stays an earlier game when the changes are added");
        // said once
        launched(-1);
        assertNull(CrashDoctor.checkAndStartSession(game, ce()));
    }

    /** A report written after the launch before this one began always counts as the last game. */
    @Test
    void aCrashFromTheLastLaunchIsTheLastGame() throws IOException {
        modPartStarted(10);
        launched(6);
        launched(3);
        crashed(2);     // the launch before this one crashed
        launched(0);
        LastCrash crash = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(crash);
        assertFalse(crash.earlier());
        assertTrue(crash.toText().startsWith("Check Engine: your last game crashed ("), crash.toText());
    }

    /** No launch record (first start with this version): as before, it is the last game. */
    @Test
    void withoutALaunchRecordNothingChanges() throws IOException {
        modPartStarted(10);
        crashed(9);
        LastCrash crash = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(crash);
        assertFalse(crash.earlier());
        // and with only this launch written down, there is no launch before it to compare with
        modPartStarted(10);
        Files.writeString(ce().resolve("crash-doctor.properties"), "session_started=" + (now - 600_000) + "\n");
        launched(0);
        LastCrash again = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(again);
        assertFalse(again.earlier());
    }

    /** The Last crash tab uses the same rule, so it can say "An earlier game crashed". */
    @Test
    void theLastCrashTabKnowsAnEarlierGameToo() throws IOException {
        crashed(9);
        assertFalse(CrashDoctor.latest(game, ce()).earlier(), "no launch record: as before");
        launched(6);
        launched(0);
        assertTrue(CrashDoctor.latest(game, ce()).earlier(), "older than the launch before this one");
        crashed(4);
        assertFalse(CrashDoctor.latest(game, ce()).earlier(), "written during the launch before this one");
        assertFalse(CrashDoctor.latest(game).earlier(), "the plain lookup is unchanged");
    }

    private static Report pack(String id, boolean nested) {
        List<ModJar> jars = new ArrayList<>();
        ModInfo other = new ModInfo("other", "1.0", "Other", List.of());
        if (id == null) {
            jars.add(new ModJar(Path.of("other-1.0.jar"), ModJar.Kind.NEOFORGE, List.of(other), List.of(), null));
        } else if (nested) {
            jars.add(new ModJar(Path.of("other-1.0.jar"), ModJar.Kind.NEOFORGE, List.of(other),
                    List.of(new ModInfo(id, "1.2", id, List.of())), null));
        } else {
            jars.add(new ModJar(Path.of(id + "-1.2.jar"), ModJar.Kind.NEOFORGE,
                    List.of(new ModInfo(id, "1.2", id, List.of())), List.of(), null));
        }
        return new Report(Path.of("mods"), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.209", Set.of()), jars, List.of());
    }

    /** "Install demolib" while demolib is installed: the answer retires itself. */
    @Test
    void aMissingModAnswerIsOutOfDateOnceTheModIsInstalled() throws IOException {
        modPartStarted(10);
        crashed(2);
        LastCrash crash = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(crash);
        assertTrue(crash.main().title().startsWith("Missing mod: demolib"), crash.main().title());
        assertEquals("demolib", crash.missingModNowInstalled(pack("demolib", false)));
        assertEquals("demolib", crash.missingModNowInstalled(pack("demolib", true)), "packed inside another jar counts");
        assertNull(crash.missingModNowInstalled(pack(null, false)), "still missing: the answer holds");
        assertNull(crash.missingModNowInstalled(pack("demolibrary", false)), "another mod with a longer name is not it");
        assertNull(crash.missingModNowInstalled(null), "no scan yet: nothing is retired");
    }
}