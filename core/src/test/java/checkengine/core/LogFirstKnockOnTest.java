package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.intercept.LaunchIntercept;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A mod fails to load first, the game keeps starting, and a library crashes after it: the crash report only has the
 * library's knock-on crash, the game log has the mod that failed. "Likely: X" names the mod from the log, not the
 * library (2026-12-02: the window said "Likely: Architectury API" over "CE Test Crash Mod crashed while loading").
 */
class LogFirstKnockOnTest {
    static final String CRASH_FILE = "crash-2026-12-02_10.25.59-client.txt";

    static final String REPORT = """
            ---- Minecraft Crash Report ----
            // There are four lights!

            Time: 2026-12-02 10:26:00
            Description: Initializing game

            java.lang.IllegalStateException: Mod 'architectury' is not available!
            \tat TRANSFORMER/architectury@13.0.11/dev.architectury.platform.hooks.EventBusesHooks.lambda$whenAvailable$0(EventBusesHooks.java:34) ~[architectury-13.0.11-neoforge.jar%23611!/:?] {re:classloading}
            \tat java.base/java.util.Optional.orElseThrow(Unknown Source) ~[?:?] {re:mixin}
            \tat TRANSFORMER/architectury@13.0.11/dev.architectury.platform.hooks.EventBusesHooks.whenAvailable(EventBusesHooks.java:34) ~[architectury-13.0.11-neoforge.jar%23611!/:?] {re:classloading}
            \tat TRANSFORMER/architectury@13.0.11/dev.architectury.networking.forge.NetworkManagerImpl$1.registerS2C(NetworkManagerImpl.java:70) ~[architectury-13.0.11-neoforge.jar%23611!/:?] {re:classloading}
            \tat TRANSFORMER/architectury@13.0.11/dev.architectury.networking.NetworkManager.registerReceiver(NetworkManager.java:97) ~[architectury-13.0.11-neoforge.jar%23611!/:?] {re:mixin,re:classloading}
            \tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.handler$bpg000$omegaconfig$onReturn(Minecraft.java:13520) ~[client-1.21.1-20240808.144430-srg.jar%23589!/:?] {re:mixin}
            \tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.<init>(Minecraft.java:636) ~[client-1.21.1-20240808.144430-srg.jar%23589!/:?] {re:mixin}
            \tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.main.Main.main(Main.java:214) ~[client-1.21.1-20240808.144430-srg.jar%23589!/:?] {re:mixin}

            -- System Details --
            Details:
            \tMod List:
            \t\tarchitectury-13.0.11-neoforge.jar                 |Architectury                  |architectury                  |13.0.11             |Manifest: NOSIGNATURE
            \t\tdemogadgets-1.0.jar                               |Demo Gadgets                  |demogadgets                   |1.0                 |Manifest: NOSIGNATURE
            \t\tomegaconfig-neoforge-1.6.0.jar                    |Omega Config Architectury     |omegaconfig                   |1.6.0               |Manifest: NOSIGNATURE
            \tSuspected Mods: Minecraft (minecraft), Omega Config Architectury (omegaconfig)
            """;

    static final String LOG = """
            [02Dec2026 10:25:20.101] [main/INFO] [net.neoforged.fml.loading.moddiscovery.ModDiscoverer/SCAN]:
            \tMod List:
            \t\tArchitectury 13.0.11 (architectury)
            \t\tDemo Gadgets 1.0 (demogadgets)
            \t\tOmega Config Architectury 1.6.0 (omegaconfig)
            [02Dec2026 10:25:53.332] [modloading-worker-0/ERROR] [net.neoforged.fml.javafmlmod.FMLModContainer/LOADING]: Failed to create mod instance. ModID: demogadgets, class demo.gadgets.DemoGadgets
            java.lang.IllegalStateException: Demo Gadgets: broken on purpose
            \tat TRANSFORMER/demogadgets@1.0/demo.gadgets.DemoGadgets.<init>(DemoGadgets.java:6) ~[demogadgets-1.0.jar%23639!/:?]
            [02Dec2026 10:26:00.120] [Render thread/ERROR] [net.minecraft.CrashReport/]: This crash report has been saved to: C:\\Users\\Alex\\curseforge\\minecraft\\Instances\\Demo Machines\\crash-reports\\""" + CRASH_FILE + "\n";

    @TempDir
    Path game;

    private LastCrash crash() throws Exception {
        Files.createDirectories(game.resolve("crash-reports"));
        Files.createDirectories(game.resolve("logs"));
        Files.writeString(game.resolve("crash-reports").resolve(CRASH_FILE), REPORT, StandardCharsets.UTF_8);
        Files.writeString(game.resolve("logs").resolve("latest.log"), LOG, StandardCharsets.UTF_8);
        LastCrash crash = CrashDoctor.latest(game);
        assertNotNull(crash);
        return crash;
    }

    @Test
    void theAnswerIsTheModTheLogShowsFailingFirst() throws Exception {
        LastCrash crash = crash();
        assertTrue(crash.main().title().contains("Demo Gadgets"), crash.main().title());
    }

    @Test
    void likelyNamesThatModNotTheLibrary() throws Exception {
        LastCrash crash = crash();
        assertEquals("demogadgets", crash.headline(), "the Likely line (window before loading and Crash Help)");
        // the stack is the knock-on: Check Engine doesn't say it happened inside the library or mark its line
        assertNull(crash.culprit());
        assertTrue(crash.keyLines().stream().noneMatch(k -> k.culprit()), crash.keyLines().toString());
    }

    @Test
    void theWindowBeforeLoadingSaysTheSameMod() throws Exception {
        LaunchIntercept.Message m = LaunchIntercept.mayFail(crash(), null);
        assertNotNull(m.answer());
        assertEquals("demogadgets", m.answer().name(), m.answer().line());
    }
}
