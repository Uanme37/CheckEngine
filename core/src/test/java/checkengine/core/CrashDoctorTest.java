package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.CrashHelp;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Finding;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CrashDoctorTest {
    @TempDir
    Path game;

    private static final String CRASH = """
            ---- Minecraft Crash Report ----
            Time: 2026-10-08 12:30:00
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed

            -- Mod loading issue for: create_submarine --
            Details:
            	Mod file: /C:/x/mods/create_submarine-2.2.4.jar
            	Failure message: Mod create_submarine requires aeronautics 1.1.3 or above
            		Currently, aeronautics is not installed

            -- System Details --
            """;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private Path crash(String name, long ageMillis) throws IOException {
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Path f = Files.writeString(dir.resolve(name), CRASH);
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() - ageMillis));
        return f;
    }

    /**
     * Build 12, launch 3 in a big modpack: a crash an hour ago was shown; the modpack then worked; this launch a texture
     * crash happened while the game loaded, another crash mod caught it and the game went on to the title screen. The
     * header, the Last crash tab and the title button must all go by that newest crash (2026-12-01).
     */
    @Test
    void aCrashCaughtWhileLoadingIsTheLatestCrashEverywhere() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // first launch with Check Engine
        Path old = crash("crash-2026-12-01_16.42.00-client.txt", 0);
        Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() - 3_600_000));
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // older than this session's start: none to explain
        // the modpack worked after that crash
        Files.createDirectories(ce());
        Path good = Files.writeString(ce().resolve("last-good-launch.properties"), "loader=21.1.251\n");
        Files.setLastModifiedTime(good, FileTime.fromMillis(System.currentTimeMillis() - 120_000));
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()));
        // this launch: caught while loading, the game carried on; the report is on disk at once
        Path caught = Files.writeString(game.resolve("crash-reports").resolve("crash-2026-12-01_18.39.05-client.txt"), """
                ---- Minecraft Crash Report ----
                Time: 2026-12-01 18:39:05
                Description: Unexpected error

                java.lang.ArrayIndexOutOfBoundsException: Index 1 out of bounds for length 1
                	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.texture.SpriteContents.upload(SpriteContents.java:131)
                	at TRANSFORMER/demotracks@0.2.1/demo.tracks.SpriteManager.renderTick(SpriteManager.java:82)

                -- System Details --
                """);
        Files.setLastModifiedTime(caught, FileTime.fromMillis(System.currentTimeMillis() - 40_000));

        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "the header: crashed since it last worked");
        assertEquals(caught, CrashDoctor.newestCrashFile(game));
        LastCrash tab = CrashDoctor.latest(game);
        assertNotNull(tab, "the Last crash tab has it");
        assertEquals(caught, tab.file(), "the Last crash tab shows the same crash as the header, not the older one");
        // the title button, with Only show problems on and nothing else open: red with "!"
        checkengine.core.scan.TitleButtonState button = checkengine.core.scan.TitleButtonState.of(92_000, false, 0, 0, false, true);
        assertEquals(checkengine.core.scan.TitleButtonState.Lamp.RED, button.lamp(true));
        assertTrue(button.showsAlert(true), "a crash is never calm");
        assertFalse(button.showsAlert(false));
        assertEquals(checkengine.core.scan.TitleButtonState.Lamp.GREEN, button.lamp(false));
    }

    /** The last good start, saved the way the title screen saves it: the start time inside the file. */
    private Path goodStart(long startedMillis) throws IOException {
        checkengine.core.scan.PackSnapshot snap = new checkengine.core.scan.PackSnapshot("2026-12-01T18:55", "1.21.1",
                "21.1.251", new java.util.TreeMap<>());
        snap.save(ce(), checkengine.core.scan.PackSnapshot.FILE, startedMillis);
        Path file = ce().resolve(checkengine.core.scan.PackSnapshot.FILE);
        Files.setLastModifiedTime(file, FileTime.fromMillis(startedMillis));
        return file;
    }

    /**
     * 2026-12-01: a crash older than the last good start does not open Crash Help at startup; it stays in the Last
     * crash tab, said honestly, and the header and the title button stay calm. Both orders.
     */
    @Test
    void aCrashBeforeTheLastGoodStartStaysQuietAndOneAfterItShows() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // first launch with Check Engine
        long now = System.currentTimeMillis();

        // 1. Crash, then a start that worked (another crash mod caught it while loading, the game went on and closed fine)
        Path before = crash("crash-2026-12-01_18.39.05-client.txt", -1_000);
        goodStart(now + 2_000);
        assertNull(CrashDoctor.peek(game, ce()), "the window before loading: no Crash Help");
        assertTrue(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)), "the Last crash tab: started fine since");
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()), "header and title button calm");
        assertEquals(before, CrashDoctor.latest(game).file(), "it stays in the Last crash tab");
        assertNull(CrashDoctor.checkAndStartSession(game, ce()), "Crash Help does not open at startup");

        // 2. A start that worked, then a crash
        Path after = crash("crash-2026-12-01_20.36.00-client.txt", -4_000);
        assertNotNull(CrashDoctor.peek(game, ce()));
        assertFalse(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)));
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "header red, title button red with '!'");
        assertEquals(after, CrashDoctor.latest(game).file());
        LastCrash shown = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(shown, "Crash Help opens at startup");
        assertEquals(after, shown.file());
    }

    /**
     * 0.28: a start that reached the title screen and was then stopped from outside left no crash report. A crash
     * from before it is no longer "crashed since it last worked"; a crash after it still is.
     */
    @Test
    void aKilledStartThatReachedTheTitleClearsTheRedHeadline() throws IOException {
        long now = System.currentTimeMillis();
        goodStart(now - 3_600_000);                                   // worked an hour ago
        crash("crash-2026-12-02_11.30.00-client.txt", 1_800_000);     // crashed half an hour ago
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()));

        // twenty minutes ago: reached the title screen, then killed. Filed as unfinished, not as worked.
        new checkengine.core.scan.PackSnapshot("2026-12-02T11:34", "1.21.1", "21.1.251", new java.util.TreeMap<>())
                .save(ce(), checkengine.core.scan.GoodLaunch.UNFINISHED, now - 1_200_000);
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()), "a killed start is not a crash");
        assertEquals(now - 3_600_000, CrashDoctor.lastGoodStart(ce()), "and it is still not the last start that worked");

        crash("crash-2026-12-02_12.10.00-client.txt", 600_000);        // a crash after it
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "red again");
    }

    /**
     * 2026-12-01: the last good start is the time stored inside its file. A restored copy of the file (a newer file
     * date) must not change the answer. Older files without the stored time still go by the file's date.
     */
    @Test
    void aRestoredCopyOfTheLastGoodStartDoesNotChangeTheAnswer() throws IOException {
        long now = System.currentTimeMillis();
        Path good = goodStart(now - 3_600_000);                       // worked an hour ago
        Path crashed = crash("crash-2026-12-01_18.39.05-client.txt", 1_800_000); // crashed half an hour ago
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()));
        assertFalse(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)));

        Files.copy(good, game.resolve("copy.properties"));               // the put-back copies it back now
        Files.copy(game.resolve("copy.properties"), good, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.setLastModifiedTime(good, FileTime.fromMillis(now));
        assertEquals(now - 3_600_000, CrashDoctor.lastGoodStart(ce()), "the stored time, not the file's date");
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "still crashed since it last worked");
        assertFalse(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)));

        // an older file without the stored time: the file's date
        Files.writeString(good, "loader=21.1.251\nminecraft=1.21.1\n");
        Files.setLastModifiedTime(good, FileTime.fromMillis(now - 600_000));
        assertEquals(now - 600_000, CrashDoctor.lastGoodStart(ce()));
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()));
        assertEquals(crashed, CrashDoctor.latest(game).file());
    }

    /** 2026-12-01, one clock: the header/title button check. Only the file's date moves; the answer stays. */
    @Test
    void crashedSinceItWorkedIgnoresAChangedFileDate() throws IOException {
        long now = System.currentTimeMillis();
        Path good = goodStart(now - 3_600_000);
        crash("crash-2026-12-01_20.36.00-client.txt", 600_000);
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()));
        Files.setLastModifiedTime(good, FileTime.fromMillis(now));               // newer than the crash
        assertTrue(CrashDoctor.crashedSinceItWorked(game, ce()), "a newer date alone changes nothing");
        Path good2 = goodStart(now - 60_000);                                     // worked after the crash
        Files.setLastModifiedTime(good2, FileTime.fromMillis(now - 7_200_000));  // older than the crash
        assertFalse(CrashDoctor.crashedSinceItWorked(game, ce()), "an older date alone changes nothing");
    }

    /** 2026-12-01, one clock: the Crash Help at startup and Last crash tab check. Only the file's date moves. */
    @Test
    void startedFineSinceIgnoresAChangedFileDate() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // first launch with Check Engine
        long now = System.currentTimeMillis();
        crash("crash-2026-12-01_18.39.05-client.txt", -1_000);
        Path good = goodStart(now + 2_000);                                       // worked after the crash
        Files.setLastModifiedTime(good, FileTime.fromMillis(now - 3_600_000));   // date older than the crash
        assertTrue(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)), "an older date alone changes nothing");
        assertNull(CrashDoctor.peek(game, ce()), "still no Crash Help at startup");
        Path good2 = goodStart(now - 3_600_000);                                  // worked before the crash
        Files.setLastModifiedTime(good2, FileTime.fromMillis(now + 60_000));     // date newer than the crash
        assertFalse(CrashDoctor.startedFineSince(ce(), CrashDoctor.latest(game)), "a newer date alone changes nothing");
        assertNotNull(CrashDoctor.peek(game, ce()), "Crash Help still opens at startup");
    }

    @Test
    void theCrashFolderDateChangesWhenAReportIsWritten() throws IOException {
        assertEquals(-1, CrashDoctor.crashFolderStamp(game), "no folder yet");
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Files.setLastModifiedTime(dir, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        long before = CrashDoctor.crashFolderStamp(game);
        assertEquals(before, CrashDoctor.crashFolderStamp(game), "nothing new: the same date, nothing else is read");
        Files.writeString(dir.resolve("crash-2026-12-01_18.39.05-client.txt"), CRASH);
        assertTrue(CrashDoctor.crashFolderStamp(game) > before, "a new report changes the folder's date");
    }

    @Test
    void explainsTheLastSessionsCrashOnce() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // first launch with Check Engine
        crash("crash-2026-10-08_12.30.00-fml.txt", 0);

        LastCrash c = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(c);
        assertEquals("Missing mod: aeronautics", c.main().title());
        assertTrue(c.save(ce()).toFile().isFile());
        assertTrue(Files.readString(ce().resolve(CrashDoctor.REPORT_FILE)).contains("your last game crashed"));

        assertNull(CrashDoctor.checkAndStartSession(game, ce()), "already shown");
    }

    /** The Game log button's copy is the file players paste to others. Made-up names and addresses. */
    @Test
    void savedGameLogHasPersonalBitsBlanked() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce())); // first launch with Check Engine
        String name = "crash-2026-10-08_12.30.00-client.txt";
        crash(name, 0);
        String token = "eyJhbGciOiJIUzI1NiJ9.FAKEFAKEFAKEFAKEFAKE.FAKEFAKEFAKE";
        String original = String.join("\n",
                "[12:00:01] [main/INFO]: Setting user: Steve99",
                "[12:00:02] [main/INFO]: Launcher --username Steve99 --accessToken " + token,
                "[12:00:03] [main/INFO]: Mod file C:\\Users\\Alex\\curseforge\\Instances\\Demo Machines\\mods\\create-6.0.4.jar",
                "[12:10:00] [Render thread/INFO]: Connecting to play.demo-server.example, 25565",
                "[12:10:00] [Netty Client IO #1/INFO]: mc.demo-realm.example/203.0.113.8:25565",
                "[12:10:00] [Render thread/ERROR]: Couldn't connect, server address: join.demo-hub.example:25570",
                "\t   |-- demo_lib 0.1.5.1",
                "[12:10:01] [Server thread/INFO]: Bob_42[/203.0.113.7:51234] logged in with entity id 12",
                "[12:10:02] [Render thread/INFO]: [CHAT] <Bob_42> hi, Dana_7 here too",
                "[12:29:59] [Render thread/ERROR]: java.lang.IllegalStateException: Create 6.0.4 belt went wrong",
                "[12:30:00] [Render thread/FATAL]: #@!@# Game crashed! Crash report saved to: #@!@# "
                        + "C:\\Users\\Alex\\curseforge\\Instances\\Demo Machines\\crash-reports\\" + name, "");
        Path logs = Files.createDirectories(game.resolve("logs"));
        Files.writeString(logs.resolve("latest.log"), original);
        LastCrash c = CrashDoctor.peek(game, ce());
        assertNotNull(c);

        Path saved = CrashDoctor.saveLog(game, c, ce(), "Dana_7");

        assertEquals(ce().resolve(CrashDoctor.LOG_FILE), saved);
        String text = Files.readString(saved);
        for (String leak : new String[] {"Steve99", "Alex", token, "203.0.113.7", "203.0.113.8", "demo-server",
                "demo-realm", "demo-hub", "Bob_42", "Dana_7"}) {
            assertTrue(!text.contains(leak), leak + " left in:\n" + text);
        }
        assertTrue(text.contains("Connecting to <server>, 25565"), text);
        assertTrue(text.contains("|-- demo_lib 0.1.5.1"), text);
        // what a helper needs is still there
        assertTrue(text.contains("IllegalStateException: Create 6.0.4 belt went wrong"), text);
        assertTrue(text.contains("create-6.0.4.jar"), text);
        assertTrue(text.contains(name), text);
        assertEquals(original, Files.readString(logs.resolve("latest.log")), "the game's own log is not touched");
        // without a name from the game, the names the log writes are still blanked
        String again = Files.readString(CrashDoctor.saveLog(game, c, ce()));
        assertTrue(!again.contains("Steve99") && !again.contains("Bob_42") && !again.contains("Alex"), again);
    }

    /** From a real test run: a mod that throws while loading, with Check Engine's own clues in the same report. */
    @Test
    void modThatCrashedWhileLoadingIsNamedAndOurOwnNotesAreSkipped() {
        String report = """
                ---- Minecraft Crash Report ----
                Description: Mod loading failures have occurred; consult the issue messages for more details

                net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed

                -- Mod loading issue --
                Details:
                	Mod file: <No mod information provided>
                	Failure message: Check Engine clue: Duplicate mod: AppleSkin
                		Fix: Keep appleskin-neoforge-mc1.21-3.0.9.jar (the newest) and remove the others.
                	Mod version: <No mod information provided>

                -- Mod loading issue for: cecrash --
                Details:
                	Mod file: /C:/x/mods/cecrash-1.0.0.jar
                	Failure message: CE Test Crash Mod (cecrash) has failed to load correctly
                		java.lang.IllegalStateException: CE test: this mod crashes on purpose
                	Mod version: 1.0.0
                	Exception message: java.lang.IllegalStateException: CE test: this mod crashes on purpose
                """;
        var f = checkengine.core.crash.CrashTranslator.translate(report).findings();
        assertEquals(1, f.size(), f.toString());
        assertEquals("CE Test Crash Mod crashed while loading", f.get(0).title());
        assertTrue(f.get(0).detail().endsWith("Its error: IllegalStateException: CE test: this mod crashes on purpose"),
                f.get(0).detail());
        assertEquals(java.util.List.of("cecrash-1.0.0.jar"), f.get(0).files());
    }

    /** NeoForge 26.1 lists loading errors under the exception, without "-- Mod loading issue --" blocks. */
    @Test
    void readsTheNeoForge261LoadingErrorList() {
        String report = """
                ---- Minecraft Crash Report ----
                Description: Bootstrap

                net.neoforged.fml.ModLoadingException: Loading errors encountered:
                	- CE Test Crash Mod (cecrash) has failed to load correctly
                	  java.lang.IllegalStateException: CE test: this mod crashes on purpose
                Loading warnings encountered:
                	- Check Engine clue: Duplicate mod: CE Test Dupe
                	  Fix: Keep cedupe-1.1.0.jar (the newest) and remove the others.

                	at net.neoforged.fml.ModLoader.waitForFuture(ModLoader.java:253) ~[loader-11.0.15.jar:11.0] {}
                """;
        var f = checkengine.core.crash.CrashTranslator.translate(report).findings();
        assertEquals(1, f.size(), f.toString());
        assertEquals("CE Test Crash Mod crashed while loading", f.get(0).title());
    }

    @Test
    void ignoresCrashesFromBeforeCheckEngine() throws IOException {
        crash("crash-2025-01-01_10.00.00-client.txt", 86_400_000L * 30);
        assertNull(CrashDoctor.checkAndStartSession(game, ce()));
        assertNull(CrashDoctor.checkAndStartSession(game, ce()));
    }

    /** A mod fails to load, then architectury trips over it: the report blames architectury, the log knows better. */
    @Test
    void theGameLogNamesTheModThatFailedFirst() throws IOException {
        assertNull(CrashDoctor.checkAndStartSession(game, ce()));
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Files.writeString(dir.resolve("crash-2026-10-14_01.27.44-client.txt"), """
                ---- Minecraft Crash Report ----
                Description: Initializing game

                java.lang.IllegalStateException: Mod 'architectury' is not available!
                	at TRANSFORMER/architectury@13.0.11/dev.architectury.platform.hooks.EventBusesHooks.whenAvailable(EventBusesHooks.java:34) ~[architectury-13.0.11-neoforge.jar%23607!/:?] {}
                """);
        // Linux stamps files with a coarser clock than currentTimeMillis: make "after the session started" certain
        Files.setLastModifiedTime(dir.resolve("crash-2026-10-14_01.27.44-client.txt"),
                FileTime.fromMillis(System.currentTimeMillis() + 2000));
        Path logs = Files.createDirectories(game.resolve("logs"));
        String log = """
                [14Oct2026 01:27:30.001] [main/INFO] [LOADING]: Mod list:
                		Architectury 13.0.11 (architectury)
                		CE Test Crash Mod 1.0.0 (cecrash)
                [14Oct2026 01:27:40.182] [modloading-worker-0/ERROR] [net.neoforged.fml.javafmlmod.FMLModContainer/LOADING]: Failed to create mod instance. ModID: cecrash, class ce.crash.CeCrash
                java.lang.reflect.InvocationTargetException: null
                	at TRANSFORMER/cecrash@1.0.0/ce.crash.CeCrash.<init>(CeCrash.java:6) ~[cecrash-1.0.0.jar%23147!/:?]
                Caused by: java.lang.IllegalStateException: CE test: this mod crashes on purpose
                	at TRANSFORMER/cecrash@1.0.0/ce.crash.CeCrash.<init>(CeCrash.java:6) ~[cecrash-1.0.0.jar%23147!/:?]
                [14Oct2026 01:27:46.300] [Render thread/FATAL] [net.minecraft.client.Minecraft/]: Crash report saved to: #@!@# C:\\pack\\crash-reports\\crash-2026-10-14_01.27.44-client.txt
                """;
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(logs.resolve("2026-10-14-1.log.gz")))) {
            out.write(log.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        Files.writeString(logs.resolve("latest.log"), "[14Oct2026 01:30:00.000] [main/INFO] [x/]: a new session\n");

        LastCrash c = CrashDoctor.checkAndStartSession(game, ce());
        assertNotNull(c);
        assertEquals("CE Test Crash Mod crashed while loading", c.main().title());
        assertTrue(c.main().detail().contains("IllegalStateException: CE test"), c.main().detail());
        assertTrue(c.main().detail().contains("failed first"), c.main().detail());
        assertEquals(java.util.List.of("cecrash-1.0.0.jar"), c.main().files());
        assertEquals("architectury is installed, but wasn't ready when a mod asked for it",
                c.explained().findings().get(1).title());
    }

    /** One broken mixin makes many mods fail with the same error: that's not each mod's fault, leave the report be. */
    @Test
    void manyModsWithTheSameErrorAreNotBlamed() {
        var report = checkengine.core.crash.CrashTranslator.translate("""
                Description: Initializing game

                java.lang.IllegalStateException: Mod 'architectury' is not available!
                """);
        StringBuilder log = new StringBuilder();
        for (String id : new String[] {"citadel", "xaerominimap", "colorwheel"}) {
            log.append("[18:09:40] [modloading-worker-0/ERROR]: Failed to create mod instance. ModID: ").append(id)
                    .append(", class x.Y\norg.spongepowered.asm.mixin.injection.throwables.InjectionError: LVT in LevelRenderer\n");
        }
        var e = checkengine.core.crash.CrashTranslator.withLog(report, log.toString());
        assertEquals(1, e.findings().size(), e.findings().toString());
    }

    /** The row "Open the game log" promises a copy with names removed, also when it has to fall back to the report. */
    @Test
    void theCopyOfTheCrashReportHasNoNamesOrFoldersInIt() throws IOException {
        Path dir = Files.createDirectories(game.resolve("copy").resolve("crash-reports"));
        Path report = Files.writeString(dir.resolve("crash-2026-11-29_12.00.00-client.txt"), demoCrash("demogadgets", null)
                + "\tMod file: C:/Users/Alex/curseforge/minecraft/Instances/Demo Realms/mods/demogadgets-1.0.jar\n"
                + "\tPlayer: Steve99 connected from 203.0.113.7\n");
        LastCrash crash = new LastCrash(report, "2026-11-29 12:00", CrashTranslator.translate(Files.readString(report)), null,
                List.of(), "demogadgets", null, false);
        Path copy = CrashDoctor.saveReportCopy(crash, game.resolve("copy").resolve("checkengine"), "Steve99");
        String text = Files.readString(copy);
        assertEquals(CrashDoctor.REPORT_COPY_FILE, copy.getFileName().toString());
        assertTrue(text.contains("demogadgets-1.0.jar"), "the crash itself is still there");
        assertTrue(!text.contains("Alex") && !text.contains("Steve99") && !text.contains("203.0.113.7"), text);
        assertTrue(Files.readString(report).contains("Steve99"), "the original report is not touched");
    }

    private static LastCrash answer(String title, CrashTranslator.Confidence c, String happenedIn, CrashTranslator.Suspect... suspects) {
        Finding f = new Finding(Finding.Severity.ERROR, "crash", title, null, null, List.of());
        return new LastCrash(Path.of("crash.txt"), "2026-11-29 12:00",
                new CrashTranslator.Explanation("Unexpected error", "java.lang.IllegalStateException", List.of(f), c, List.of(suspects)),
                null, List.of(), happenedIn, null, false);
    }

    /** The line "Likely: X" names the mod the answer points at, and the list under it never names a mod twice. */
    @Test
    void theHeadlineModIsTheAnswersFirstSuspectAndIsNotListedAgain() {
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.of(java.util.Map.of(
                "demogadgets", "Demo Gadgets", "demomachines", "Demo Machines", "stevetools", "Steve Tools"));
        // the crash happened in no mod's code, the answer suspects one: that one is the headline, and it isn't repeated
        LastCrash one = answer("demolib is installed, but wasn't ready when a mod asked for it (likely demogadgets)",
                CrashTranslator.Confidence.LIKELY, null, new CrashTranslator.Suspect("demogadgets", null, "it shows up next to demolib"));
        assertEquals("demogadgets", one.headline());
        assertTrue(one.otherSuspects(names).isEmpty());
        // two suspects, the sentence names both (one by ID, as the core writes it): nothing left to list
        LastCrash both = answer("A machine keeps crashing the world (maybe demogadgets, or demomachines that adds it)",
                CrashTranslator.Confidence.MAYBE, "demogadgets", new CrashTranslator.Suspect("demogadgets", null, "its code is where it crashed"),
                new CrashTranslator.Suspect("demomachines", null, "it adds the thing that crashed"));
        assertEquals("demogadgets", both.headline());
        assertTrue(both.otherSuspects(names).isEmpty());
        // a suspect the sentence doesn't name is still listed, once
        LastCrash third = answer("Crash in demogadgets", CrashTranslator.Confidence.LIKELY, "demogadgets",
                new CrashTranslator.Suspect("demogadgets", null, null), new CrashTranslator.Suspect("stevetools", null, "new since it last worked"),
                new CrashTranslator.Suspect("stevetools", null, "new since it last worked"));
        assertEquals(List.of("stevetools"), third.otherSuspects(names).stream().map(CrashTranslator.Suspect::id).toList());
        // "demo" is not "demogadgets": only whole names count as named
        LastCrash part = answer("Crash in demo", CrashTranslator.Confidence.LIKELY, "demo",
                new CrashTranslator.Suspect("demo", null, null), new CrashTranslator.Suspect("demogadgets", null, null));
        assertEquals(1, part.otherSuspects(names).size());
        // no suspects: the mod it happened in; not sure: none
        assertEquals("demogadgets", answer("Crash in demogadgets", CrashTranslator.Confidence.SURE, "demogadgets").headline());
        assertNull(answer("Game crashed", CrashTranslator.Confidence.NOT_SURE, "demogadgets").headline());
    }

    /** A made-up crash in Demo Gadgets: frames, and the report's own "Suspected Mods" line when given. */
    private static String demoCrash(String frameMod, String suspected) {
        return """
                ---- Minecraft Crash Report ----
                Description: Unexpected error

                java.lang.NullPointerException: Cannot invoke "Object.toString()" because "x" is null
                """ + (frameMod == null ? "" : "\tat TRANSFORMER/" + frameMod + "@1.0/com.demo." + frameMod
                + ".Magnet.pull(Magnet.java:7) ~[" + frameMod + "-1.0.jar%23211!/:?] {}\n")
                + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.entity.Entity.tick(Entity.java:850) ~[client-1.21.1.jar%23236!/:?] {}\n"
                + """


                A detailed walkthrough of the error, its code path and all known details is as follows:
                ---------------------------------------------------------------------------------------
                """ + (suspected == null ? "" : "\tSuspected Mods: " + suspected + "\n");
    }

    /**
     * The screen and Copy for help must say what the CLI says (2026-11-27: "Crash in Quark" was Sure in the CLI
     * and "not sure" in game). Fails as soon as the two disagree on any of the four words.
     */
    @Test
    void theScreenAndTheCliAlwaysAgreeOnHowSure() throws IOException {
        String[][] cases = {
                {"demogadgets", "Demo Gadgets (demogadgets)", "Sure"},
                {"demogadgets", null, "Likely"},
                {"demogadgets", "Steve Tools (stevetools)", "Maybe"},
                {null, null, "Not sure"},
        };
        int n = 0;
        for (String[] c : cases) {
            String text = demoCrash(c[0], c[1]);
            Path g = game.resolve("g" + n++), ce = g.resolve("checkengine");
            assertNull(CrashDoctor.checkAndStartSession(g, ce));
            Path dir = Files.createDirectories(g.resolve("crash-reports"));
            Path f = Files.writeString(dir.resolve("crash-2026-11-27_12.00.0" + n + "-client.txt"), text);
            Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() + 2000));
            LastCrash shown = CrashDoctor.checkAndStartSession(g, ce);
            assertNotNull(shown, c[2]);
            CrashTranslator.Confidence cli = CrashTranslator.translate(text).confidence();
            assertEquals(c[2], cli.word(), "the made-up crash should be " + c[2]);
            assertEquals(cli, shown.confidence(), c[2]);
            assertEquals(cli == CrashTranslator.Confidence.SURE, shown.sure(), c[2]);
            String help = CrashHelp.message(shown, null, null);
            switch (c[2]) {
                case "Sure" -> {
                    assertEquals("demogadgets", shown.headline());
                    assertTrue(help.contains("**Cause:** Crash in "), help);
                }
                case "Likely" -> {
                    assertEquals("demogadgets", shown.headline());
                    assertTrue(help.contains("**Cause (likely):** "), help);
                    assertTrue(shown.main().fix().startsWith("Try updating demogadgets first."), shown.main().fix());
                }
                case "Maybe" -> {
                    assertTrue(help.contains("**Cause (maybe):** "), help);
                    assertTrue(shown.main().fix().startsWith("Try updating demogadgets first."), shown.main().fix());
                }
                default -> {
                    assertNull(shown.headline());
                    assertTrue(help.contains("**Cause:** not sure"), help);
                }
            }
        }
    }

    /** Copy for help has no "Likely: X" line, so the sentence's "(likely X)" goes into the lead, not after it. */
    @Test
    void copyForHelpPutsTheLikelyModInTheLead() {
        LastCrash one = answer("demolib is installed, but wasn't ready when a mod asked for it (likely demogadgets)",
                CrashTranslator.Confidence.LIKELY, null, new CrashTranslator.Suspect("demogadgets", null, "it shows up next to demolib"));
        String help = CrashHelp.message(one, null, null);
        assertTrue(help.contains("**Cause (likely demogadgets):** demolib is installed, but wasn't ready when a mod asked for it\n"), help);
        assertFalse(help.contains("it (likely"), help);
        // a sentence without its own bracket keeps the plain lead
        String plain = CrashHelp.message(answer("Crash in demogadgets", CrashTranslator.Confidence.LIKELY, "demogadgets"), null, null);
        assertTrue(plain.contains("**Cause (likely):** Crash in demogadgets\n"), plain);
    }
}
