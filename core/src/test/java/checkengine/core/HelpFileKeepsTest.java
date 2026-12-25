package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.scan.HelpBundle;
import org.junit.jupiter.api.Test;

/** What a helper needs stays readable: errors, versions, code and the addresses everyone's game talks to. */
class HelpFileKeepsTest {
    @Test
    void theseLinesAreLeftAsTheyAre() {
        for (String line : new String[] {
                "com.google.gson.JsonSyntaxException: Unexpected token '}' at line 3",
                "Unexpected token: } in recipe demo:gear",
                "password=",
                "password: null",
                "\"apiKey\": \"\"",
                "Password is required to join",
                "java.net.UnknownHostException: sessionserver.mojang.com: No such host is known",
                "Unknown host api.modrinth.com",
                "Unknown host files.minecraftforge.net",
                "\tat TRANSFORMER/jei@19.21.0.247/mezz.jei.Foo.bar(Foo.java:3) ~[jei-19.21.0.247.jar%23211!/:?] {re:classloading}",
                "\tat MC-BOOTSTRAP/cpw.mods.modlauncher@11.0.4/cpw.mods.modlauncher.Launcher.run(Launcher.java:103)",
                "com.demo.Thing@1a2b3c4d is not ready",
                "demo@mc1.21.1.jar was skipped",
                "Mixin demo.mixins.json:EntityMixin@Inject.tick failed",
                "requires demo_lib [1.0.0.57]",
                "Mod demo_lib version (1.2.3.4)",
                "Loading \\\\d+\\\\w pattern",
                "C:\\\\Games\\\\Demo\\\\mods\\\\x.jar",
                "Villager Villager['Villager'/77, l='ServerLevel[<world>]'] died",
                "[12:00:00] [Server thread/INFO]: Server died",
                "[12:00:00] [main/INFO]: <init> took 3 ms",
                "\tDeployerFakePlayer['Deployer'/9, l='ServerLevel[<world>]'], next to a Deployer",
                "java.lang.NoSuchMethodError: 'void demo.Foo.<init>(int)'",
                "[12:00:00] [main/WARN]: Zombie was slain by Creeper"}) {
            assertEquals(line, new HelpBundle.Redactor("C:\\Users\\Alex").apply(line));
        }
    }

    /** A line that only looks like a death doesn't blank an ordinary word everywhere else. */
    @Test
    void ordinaryWordsAreNotTakenForNames() {
        String text = "[12:00:00] [Server thread/INFO]: Server left the game\n[12:00:01] [main/INFO]: Server started, Minecraft 1.21.1\n"
                + "[12:00:02] [Server thread/INFO]: Player joined the game\nPlayer data saved";
        assertEquals(text, new HelpBundle.Redactor(null).apply(text));
    }
}
