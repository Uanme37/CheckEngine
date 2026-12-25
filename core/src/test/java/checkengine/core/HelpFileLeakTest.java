package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.CrashHelp;
import checkengine.core.crash.CrashLines;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.HelpBundle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a made-up game folder holds about other people and the player's own accounts must not be in anything made to be
 * shared: the help file, Copy for help, the copy of the log and the copy of the crash report (audit of 0.31.0). Every
 * name, address and key here is made up; the addresses are the ones reserved for examples.
 */
class HelpFileLeakTest {
    @TempDir
    Path tmp;

    private static final String LOG = String.join("\n",
            "[12:00:00] [Render thread/INFO]: Setting user: Steve99",
            "[12:00:01] [Render thread/INFO]: Connecting to play.demo-smp.net, 25565",
            "[12:00:02] [Server Pinger #0/ERROR]: Can't ping hidden.demo-friends.org: Timed out",
            "[12:00:02] [Server Pinger #1/ERROR]: Can't ping livingroombox: Timed out",
            "[12:00:03] [Server Connector #1/ERROR]: Couldn't connect to server",
            "java.net.UnknownHostException: vault.demo-guild.net: No such host is known (vault.demo-guild.net)",
            "[12:00:03] [Netty/WARN]: Failed to resolve 'dns.demo-guild.net' [A(1)] after 2 queries",
            "[12:00:04] [main/WARN]: Unknown host attic.demo-guild.net",
            "[12:00:04] [main/WARN]: retry later: play.demo-smp.net said no",
            "[12:00:05] [Render thread/INFO]: [System] [CHAT] <Friend_Bob> my secret base is at spawn",
            "[12:00:06] [Render thread/INFO]: [System] [CHAT] Other_Ann was slain by Zombie",
            "[12:00:07] [Server thread/INFO]: [Not Secure] <Friend_Bob> second secret",
            "[12:00:07] [Server thread/INFO]: <Late_Carl> third secret",
            "[12:00:08] [Server thread/INFO]: Other_Ann was blown up by Creeper",
            "[12:00:08] [Server thread/INFO]: Quiet_Dee joined the game",
            "[12:00:09] [Worker/WARN]: slow tick near Quiet_Dee and Friend_Bob",
            "[12:00:09] [Server thread/INFO]: Early_Eve left the game",
            "[12:00:09] [Worker/WARN]: no profile for GameProfile[id=0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0,name=Prof_Finn,properties={}]",
            "[12:00:10] [main/INFO]: password=hunter2demo",
            "[12:00:10] [main/INFO]: {\"apiKey\": \"demokey12345\", \"client_secret\":\"demosecret678\"}",
            "[12:00:10] [main/INFO]: db_password: 'two words pass'",
            "[12:00:11] [main/DEBUG]: Authorization: Bearer demobearer.abc-123",
            "[12:00:11] [main/DEBUG]: header Bearer demobearer.zzz-999",
            "[12:00:12] [main/INFO]: hook https://discord.com/api/webhooks/123456789012345678/demoHookToken_abcdefghijklmnop",
            "[12:00:12] [main/INFO]: bot MTIzNDU2Nzg5MDEyMzQ1Njc4" + ".GdEmOo.demodemodemodemodemodemodemo123",
            "[12:00:12] [main/INFO]: GET https://api.example.com/x?access_token=demoquerytoken99&page=1",
            "[12:00:13] [main/INFO]: clone https://demouser:demourlpass@git.demo.example/x.git",
            "[12:00:13] [main/WARN]: can't read \\\\DESKTOP-DEMO123\\share\\x.txt",
            "[12:00:13] [main/WARN]: can't read \\\\atticpc\\media\\y.txt",
            "[12:00:13] [main/INFO]: running on LAPTOP-AB12CD3 now",
            "[12:00:14] [main/INFO]: mail demo.person@mail.example about it",
            "[12:00:15] [Server thread/INFO]: Saving chunks for level 'ServerLevel[Bobs Private World]'/minecraft:overworld",
            "[12:00:15] [Server thread/INFO]: Saving chunks for level 'ServerLevel[x]'/demobases:private_for_steve99_0f1e2d",
            "[12:00:15] [Server thread/INFO]: reading saves/Anns Hideout/level.dat",
            "[12:00:15] [Server thread/INFO]: reading C:\\Games\\saves\\Anns Hideout\\level.dat",
            "[12:00:16] [main/INFO]: C:\\Users\\Alex Demoname\\Downloads\\x.jar and /home/carol demoname/x",
            "[12:00:17] [Netty/INFO]: closed (203.0.113.7:51234) and [198.51.100.4:25565]",
            "[12:00:17] [Netty/INFO]: connected to [203.0.113.8]",
            "[12:00:17] [Netty/INFO]: (203.0.113.9) went away",
            "[12:00:18] [Render thread/ERROR]: java.lang.IllegalStateException: demo broke",
            "[12:00:19] [Render thread/ERROR]: Crash report saved to: ./crash-reports/crash-2026-12-24_12.00.00-client.txt", "");

    private static final String CRASH = """
            ---- Minecraft Crash Report ----
            Description: Ticking entity

            java.lang.IllegalStateException: demo broke near Crash_Gil
            \tat TRANSFORMER/demogadgets@1.0/com.demo.demogadgets.Gadget.tick(Gadget.java:7) ~[demogadgets-1.0.jar%23211!/:?] {}
            \tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.entity.Entity.tick(Entity.java:850) ~[client-1.21.1.jar%23236!/:?] {}


            A detailed walkthrough of the error, its code path and all known details is as follows:
            ---------------------------------------------------------------------------------------

            -- Affected level --
            Details:
            \tAll players: 2 total; [LocalPlayer['Steve99'/12, l='ClientLevel', x=1.0, y=2.0, z=3.0], RemotePlayer['Crash_Gil'/44, l='ClientLevel', x=1.0, y=2.0, z=3.0]]
            \tLevel name: Bobs Private World
            \tPlayer Count: 1 / 8; [ServerPlayer['Crash_Hal'/45, l='ServerLevel[Bobs Private World]', x=1.0, y=2.0, z=3.0]]
            """;

    private static final List<String> LEAKS = List.of("Steve99", "steve99", "Friend_Bob", "Other_Ann", "Late_Carl", "Quiet_Dee", "Early_Eve",
            "Prof_Finn", "Crash_Gil", "Crash_Hal", "secret base", "second secret", "third secret",
            "demo-smp", "demo-friends", "demo-guild", "livingroombox",
            "hunter2demo", "demokey12345", "demosecret678", "two words pass", "words pass", "demobearer", "demoHookToken", "GdEmOo",
            "demoquerytoken99", "demourlpass", "DEMO123", "atticpc", "AB12CD3", "demo.person", "Bobs Private World", "Anns Hideout",
            "Alex Demo", "Demoname", "demoname", "203.0.113.", "198.51.100.");

    /** Every text that leaves the PC, by what it is. */
    private Map<String, String> shared() throws IOException {
        Path game = Files.createDirectories(tmp.resolve("Demo Realms"));
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("saves/Anns Hideout"));
        Path report = Files.writeString(Files.createDirectories(game.resolve("crash-reports"))
                .resolve("crash-2026-12-24_12.00.00-client.txt"), CRASH);
        Files.writeString(Files.createDirectories(game.resolve("logs")).resolve("latest.log"), LOG);
        Files.writeString(ce.resolve("boot-report.txt"), "World \"Anns Hideout\" still has:\n  Demo Gadgets: 12 blocks\n");
        LastCrash crash = new LastCrash(report, "2026-12-24 12:00", CrashTranslator.translate(CRASH), null,
                CrashLines.pick(CRASH), null, null, false);
        Map<String, String> out = new LinkedHashMap<>();
        out.put("Copy for help", CrashHelp.message(crash, null, null, ce));
        out.put("the copy of the crash report", Files.readString(CrashDoctor.saveReportCopy(crash, ce, null)));
        Path log = CrashDoctor.saveLog(game, crash, ce, null);
        assertNotNull(log, "the log of that session is found");
        out.put("the copy of the log", Files.readString(log));
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(HelpBundle.create(game, null, null)))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                out.put("help file, " + e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertTrue(out.containsKey("help file, logs/latest.log") && out.containsKey("help file, checkengine/boot-report.txt")
                || out.containsKey("help file, boot-report.txt"), out.keySet().toString());
        return out;
    }

    @Test
    void nothingPlantedIsInAnythingThatGetsShared() throws IOException {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, String> f : shared().entrySet()) {
            for (String leak : LEAKS) {
                for (String line : f.getValue().split("\n")) if (line.contains(leak)) found.add(f.getKey() + ": " + leak + " in: " + line);
            }
        }
        assertEquals(List.of(), found, found.size() + " leaks:\n" + String.join("\n", found) + "\n");
    }

    /** All chat goes, and one line says how much it was. */
    @Test
    void chatIsRemovedWholeWithItsCount() throws IOException {
        String log = shared().get("help file, logs/latest.log");
        assertEquals(1, log.split("4 chat lines removed", -1).length - 1, log);
        assertFalse(log.contains("[CHAT]"), log);
        assertTrue(new HelpBundle.Redactor(null).apply("a\n[12:00:00] [Render thread/INFO]: [CHAT] <Friend_Bob> hi\nb\n")
                .contains("a\n[1 chat line removed]\nb\n"));
    }

    /** What a helper needs to see that something was there. */
    @Test
    void whatWasThereIsStillClear() throws IOException {
        String log = shared().get("help file, logs/latest.log");
        for (String line : List.of("Can't ping <server>: Timed out", "UnknownHostException: <server>: No such host is known",
                "Unknown host <server>", "password=<hidden>", "Authorization: <hidden>", "ServerLevel[<world>]", "saves/<world>/level.dat",
                "java.lang.IllegalStateException: demo broke")) {
            assertTrue(log.contains(line), line + " not in:\n" + log);
        }
    }
}
