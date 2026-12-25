package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.CrashHelp;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import checkengine.core.text.Lang;
import checkengine.core.ui.CheckPackBat;
import checkengine.core.ui.HiddenFixes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31 Prism round (2026-12-18): (1) a mod added right before the crash gets "turn it off", not "try updating it
 * first"; (2) Check Pack.bat is only named when the modpack has the file.
 */
class JustAddedAndCheckPackBatTest {
    @TempDir
    Path game;

    @AfterEach
    void forget() {
        System.clearProperty(CheckPackBat.PROPERTY);
    }

    /** The test mod's crash from the round: its own code throws on a client tick. */
    private static final String CRASH = """
            ---- Minecraft Crash Report ----
            Time: 2026-12-18 18:45:25
            Description: Unexpected error

            java.lang.IllegalStateException: Demo test mod: crashing on purpose
            	at TRANSFORMER/demomachines@1.0/demo.machines.Ticker.lambda$new$1(Ticker.java:34)
            	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.tick(Minecraft.java:1915)

            -- System Details --
            	Mod List:
            		demomachines-1.0.jar                              |Demo Machines                 |demomachines                  |1.0                 |Manifest: NOSIGNATURE
            """;

    private LastCrash crash(Changes.Type type) throws IOException {
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Files.writeString(dir.resolve("crash-2026-12-18_18.45.24-client.txt"), CRASH);
        LastCrash c = CrashDoctor.checkAndStartSession(game, game.resolve("checkengine"));
        // a crash from after Check Engine was installed, as in the round (this temp folder has no install record)
        Changes changes = new Changes("2026-12-18T18:41", List.of(new Changes.Change(type, "demomachines",
                "Demo Machines", type == Changes.Type.ADDED ? null : "0.9", "1.0", "demomachines-1.0.jar")));
        return new LastCrash(c.file(), c.when(), c.explained(), changes, c.keyLines(), c.culprit(), c.culpritVersion(), false);
    }

    private static Report pack() {
        return new Report(Path.of("mods"), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of()),
                List.of(new ModJar(Path.of("demomachines-1.0.jar"), ModJar.Kind.NEOFORGE,
                        List.of(new ModInfo("demomachines", "1.0", "Demo Machines", List.of())), List.of(), null)),
                List.of());
    }

    @Test
    void aLeadForAJustAddedModSaysTurnItOff() {
        String fix = "Try updating Demo Machines first. If it still crashes, press Find the Bad Mod to search for the real one.";
        assertEquals("Turn Demo Machines off first: it is new since the modpack last worked. If it still crashes, press "
                + "Find the Bad Mod to search for the real one.", CrashTranslator.forJustAdded(fix));
    }

    @Test
    void aSureAnswerForAJustAddedModSaysTurnItOffToo() {
        String fix = "If there's a newer version of Demo Machines, update it. If you already have the newest one, remove "
                + "Demo Machines or send this crash report to its author.";
        String said = CrashTranslator.forJustAdded(fix);
        assertTrue(said.startsWith("Turn Demo Machines off: it is new since the modpack last worked."), said);
        assertFalse(said.contains("update it."), said);
    }

    @Test
    void anyOtherFixStaysAsItIs() {
        String fix = "Install Architectury API for NeoForge 1.21.1.";
        assertEquals(fix, CrashTranslator.forJustAdded(fix));
        assertEquals(null, CrashTranslator.forJustAdded(null));
    }

    @Test
    void copyForHelpSaysTurnItOffWhenTheBlamedModWasJustAdded() throws IOException {
        LastCrash c = crash(Changes.Type.ADDED);
        assertEquals("demomachines", c.headline());
        assertTrue(c.headlineJustAdded());
        String msg = CrashHelp.message(c, pack(), null);
        assertTrue(msg.contains("**Fix:** Turn Demo Machines"), msg);
        assertTrue(msg.contains("off first: it is new since the modpack last worked ("
                + checkengine.core.ui.UiText.date("2026-12-18T18:41") + ")."), msg);
        assertFalse(msg.contains("Try updating"), msg);
    }

    @Test
    void anUpdatedModStillGetsTryUpdatingFirst() throws IOException {
        LastCrash c = crash(Changes.Type.UPDATED);
        assertFalse(c.headlineJustAdded());
        String msg = CrashHelp.message(c, pack(), null);
        assertTrue(msg.contains("**Fix:** Try updating Demo Machines"), msg);
    }

    @Test
    void checkPackBatIsFoundInTheGameFolderOrTheInstanceFolderAbove() throws IOException {
        Path minecraft = Files.createDirectories(game.resolve("instance").resolve("minecraft"));
        assertFalse(CheckPackBat.present(minecraft));
        Files.writeString(minecraft.getParent().resolve(CheckPackBat.FILE), "");
        assertTrue(CheckPackBat.present(minecraft), "Prism / MultiMC: next to the minecraft folder");
        Path curseforge = Files.createDirectories(game.resolve("cf"));
        Files.writeString(curseforge.resolve(CheckPackBat.FILE), "");
        assertTrue(CheckPackBat.present(curseforge), "CurseForge: in the game folder");
    }

    @Test
    void withoutTheFileNoSentenceNamesCheckPackBat() {
        assertFalse(CheckPackBat.decide(game), "this temp modpack has no Check Pack.bat");
        String rounds = Lang.get("crash.find.rounds");
        for (String key : List.of("crash.find.hint", "crash.find.other_hint", "crash.find.real_one",
                "window.goback.safe.2", "window.goback.failed.safe")) {
            String said = Lang.get(key, rounds);
            assertFalse(said.contains("Check Pack"), key + ": " + said);
        }
        assertTrue(Lang.get("crash.find.real_one", rounds).startsWith("press Find the Bad Mod to search for the real one."));
        assertEquals("Nothing is deleted.", Lang.get("window.goback.failed.safe"));
        // a sentence an earlier game saved, shown again on a screen
        assertEquals("Check Engine couldn't tell which mod did this. Press Find the Bad Mod to search for it.",
                HiddenFixes.reword("Check Engine couldn't tell which mod did this. Press Find the Bad Mod to search for it (or run Check Pack.bat)."));
        // the server answer for a client-only mod
        assertEquals("Remove x from the server. Players keep it in their own modpack.", CheckPackBat.reword(
                "Remove x from the server. Players keep it in their own modpack. Check Pack.bat's serverpack command builds a server copy without these mods."));
    }

    @Test
    void withTheFileOrOutsideAGameEverySentenceStays() throws IOException {
        String rounds = Lang.get("crash.find.rounds");
        assertTrue(Lang.get("crash.find.hint", rounds).contains("(or run Check Pack.bat)"), "nothing decided: the command line");
        Files.writeString(game.resolve(CheckPackBat.FILE), "");
        assertTrue(CheckPackBat.decide(game));
        assertTrue(Lang.get("crash.find.hint", rounds).contains("(or run Check Pack.bat)"));
        assertTrue(Lang.get("window.goback.safe.2").contains("Check Pack.bat"));
    }

    /** The loading failure on a server that names a client-only mod (the server answer's only Check Pack.bat line). */
    private static final String SERVER_LOADING = "---- Minecraft Crash Report ----\nDescription: Mod loading failures have "
            + "occurred; consult the issue messages for more details\n\nnet.neoforged.neoforge.logging.CrashReportExtender"
            + "$ModLoadingCrashException: Mod loading has failed\n\n-- Mod loading issue for: demomachines --\nDetails:\n"
            + "\tFailure message: Demo Machines (demomachines) encountered an error during the common_setup event phase "
            + "java.lang.RuntimeException: Attempted to load class net/minecraft/client/multiplayer/ClientLevel for "
            + "invalid dist DEDICATED_SERVER\n\tMod version: 1.0\n";

    private static String serverFix() {
        return CrashTranslator.translate(SERVER_LOADING).findings().stream()
                .filter(f -> f.code().equals(checkengine.core.scan.Finding.CLIENT_ONLY_ON_SERVER))
                .findFirst().orElseThrow().fix();
    }

    @Test
    void theServerAnswerForAClientOnlyModNamesCheckPackBatOnlyWhenItIsThere() throws IOException {
        // outside a game (the command line, which Check Pack.bat runs): as before
        assertTrue(serverFix().endsWith("Check Pack.bat's serverpack command builds a server copy without these mods."), serverFix());
        // a server folder without the file: the sentence ends after "Players keep it in their own modpack."
        assertFalse(CheckPackBat.decide(game));
        assertEquals("Remove Demo Machines from the server. Players keep it in their own modpack.", serverFix());
        // the console line and any screen reword a fix an earlier game saved with the file named
        assertEquals("Remove Demo Machines from the server. Players keep it in their own modpack.", CheckPackBat.reword(
                "Remove Demo Machines from the server. Players keep it in their own modpack. Check Pack.bat's serverpack command builds a server copy without these mods."));
        // a server folder with the file: named again
        System.clearProperty(CheckPackBat.PROPERTY);
        Files.writeString(game.resolve(CheckPackBat.FILE), "");
        assertTrue(CheckPackBat.decide(game));
        assertTrue(serverFix().contains("Check Pack.bat's serverpack command"), serverFix());
    }
}
