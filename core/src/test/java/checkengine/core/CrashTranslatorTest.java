package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Finding;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Excerpts of real crash reports from a big 1.21.1 NeoForge pack. */
class CrashTranslatorTest {

    private static List<Finding> translate(String report) {
        return CrashTranslator.translate(report).findings();
    }

    private static final String LOADING_HEAD = """
            ---- Minecraft Crash Report ----
            // Why did you do that?

            Time: 2026-10-01 21:30:20
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: Mod loading has failed


            A detailed walkthrough of the error, its code path and all known details is as follows:
            ---------------------------------------------------------------------------------------

            """;

    private static checkengine.core.scan.Finding first(String report) {
        return checkengine.core.crash.CrashTranslator.translate(report).findings().get(0);
    }

    private static String loadingIssue(String failure) {
        return "---- Minecraft Crash Report ----\nDescription: Mod loading failures have occurred; consult the issue "
                + "messages for more details\n\nnet.neoforged.neoforge.logging.CrashReportExtender$ModLoadingCrashException: "
                + "Mod loading has failed\n\n-- Mod loading issue for: x --\nDetails:\n\tFailure message: " + failure
                + "\n\tMod version: 1.0\n";
    }

    /** Wordings from the crash library: each now names the mod and the real problem. */
    @Test
    void loadingErrorsFromTheCrashLibrary() {
        var event = first(loadingIssue("Ender's Delight (endersdelight) encountered an error while dispatching the "
                + "net.neoforged.neoforge.registries.RegisterEvent event java.lang.NullPointerException: boom"));
        org.junit.jupiter.api.Assertions.assertEquals("Ender's Delight crashed while loading", event.title());

        var java = first(loadingIssue("KubeUI (kubeui) has class loading errors java.lang.UnsupportedClassVersionError: "
                + "dev/kubeui/KubeUI has been compiled by a more recent version of the Java Runtime (class file version "
                + "69.0), this version of the Java Runtime only recognizes class file versions up to 65.0"));
        org.junit.jupiter.api.Assertions.assertEquals("KubeUI needs Java 25", java.title());

        var server = first(loadingIssue("Divine Relics (divinerelics) encountered an error during the common_setup "
                + "event phase java.lang.BootstrapMethodError: java.lang.RuntimeException: Attempted to load class "
                + "net/minecraft/client/multiplayer/ClientLevel for invalid dist DEDICATED_SERVER"));
        org.junit.jupiter.api.Assertions.assertEquals("Client-only mod on the server: Divine Relics", server.title());

        var file = first(loadingIssue("File mods\\Textile-0.12.0+1.21.1-neoforge.jar is not a valid mod file"));
        org.junit.jupiter.api.Assertions.assertEquals("Textile-0.12.0+1.21.1-neoforge.jar isn't a valid mod file",
                file.title());
    }

    /** Pasted from chat or a web form: quoted lines, or everything on one line. Still read. */
    @Test
    void mangledPastesAreStillRead() {
        String quoted = "| ---- Minecraft Crash Report ----\n| Time: 2026-06-09\n| Description: Mod loading error has "
                + "occurred\n|\n| java.lang.Exception: Mod Loading has failed\n";
        org.junit.jupiter.api.Assertions.assertNotEquals("unknown-crash", first(quoted).code());
        String squashed = "---- Minecraft Crash Report ----  // Shall we play a game?  Time: 2026-05-10 12:26:13 "
                + "Description: Ticking entity  java.lang.NullPointerException: Cannot invoke \"x\" because \"y\" is "
                + "null at com.example.Mod.tick(Mod.java:1) at net.minecraft.world.entity.Entity.tick(Entity.java:2)"
                + "  -- Head --  Thread: Server thread";
        org.junit.jupiter.api.Assertions.assertNotEquals("unknown-crash", first(squashed).code());
    }

    /** A crash that names no mod points the player at Misfire. */
    @Test
    void aCrashWithNoModNamedSuggestsStripMine() {
        String report = "Description: Rendering overlay\n\njava.lang.NullPointerException: boom\n"
                + "\tat net.minecraft.client.Minecraft.run(Minecraft.java:1)\n";
        var f = checkengine.core.crash.CrashTranslator.translate(report).findings().get(0);
        org.junit.jupiter.api.Assertions.assertTrue(f.fix().contains("Find the Bad Mod"), f.fix());
    }

    @Test
    void missingDependency() {
        List<Finding> f = translate(LOADING_HEAD + """
                -- Mod loading issue for: create_submarine --
                Details:
                	Mod file: /C:/Games/Instances/MyPack/mods/create_submarine-2.2.4.jar
                	Failure message: Mod create_submarine requires aeronautics 1.1.3 or above
                		Currently, aeronautics is not installed

                	Mod version: 2.2.4
                	Mod issues URL: <No issues URL found>
                	Exception message: <No associated exception found>

                -- System Details --
                """);
        assertEquals(1, f.size());
        assertEquals(Finding.MISSING_DEPENDENCY, f.get(0).code());
        assertEquals("Missing mod: aeronautics", f.get(0).title());
        assertEquals(List.of("create_submarine-2.2.4.jar"), f.get(0).files());
    }

    private static Finding requires(String range, String installed) {
        List<Finding> f = translate(LOADING_HEAD + """
                -- Mod loading issue for: demotools --
                Details:
                	Mod file: /C:/Users/Alex/mods/demotools-2.0.jar
                	Failure message: Mod demotools requires demolib %s
                		Currently, demolib is %s

                	Mod version: 2.0
                	Exception message: <No associated exception found>

                -- System Details --
                """.formatted(range, installed));
        assertEquals(1, f.size());
        assertEquals(Finding.WRONG_VERSION, f.get(0).code());
        return f.get(0);
    }

    @Test
    void installedAboveTheRangeSaysItIsTooNew() {
        Finding f = requires("10.1.0 or above, and below 10.2.0", "10.2.6");
        assertEquals("demolib is newer than demotools supports", f.title());
        assertEquals("demotools needs demolib 10.1.0 or above, and below 10.2.0, but you have 10.2.6.", f.detail());
        assertEquals("Update demotools to a version that supports demolib 10.2.6, or go back to an older demolib.",
                f.fix());
        assertTrue(!f.fix().startsWith("Update demolib"), f.fix());
        // the top of the range itself is already too new ("below" leaves it out), "or below" keeps it in
        assertEquals("demolib is newer than demotools supports", requires("below 10.2.0", "10.2.0").title());
        assertEquals("demolib is newer than demotools supports", requires("1.4 or below", "1.5").title());
    }

    @Test
    void installedBelowTheRangeStillSaysUpdateIt() {
        Finding f = requires("10.1.0 or above, and below 10.2.0", "10.0.3");
        assertEquals("Outdated mod: demolib", f.title());
        assertEquals("Update demolib.", f.fix());
        assertEquals("Outdated mod: demolib", requires("4.2 or above", "4.1.9").title());
    }

    @Test
    void installedInsideTheRangeIsNotCalledTooNew() {
        // the loader still refused it (e.g. a different build): keep the old answer, never "newer than"
        assertEquals("Outdated mod: demolib", requires("10.1.0 or above, and below 10.2.0", "10.1.5").title());
        assertEquals("Outdated mod: demolib", requires("1.4 or below", "1.4").title());
        assertEquals("Outdated mod: demolib", requires("10.1.0 or above, and below 10.2.0", "10.1.9").title());
    }

    @Test
    void versionRangeAndIncompatibleInOneReport() {
        List<Finding> f = translate(LOADING_HEAD + """
                -- Mod loading issue for: petrolpark --
                Details:
                	Mod file: /C:/x/mods/petrolpark-1.21.1-1.5.10.jar
                	Failure message: Mod petrolpark only supports jei 19.53.0.426 or above, and below 19.54.0.0
                		Currently, jei is 19.57.0.450
                	Mod version: 1.5.10

                -- Mod loading issue for: deployer --
                Details:
                	Mod file: /C:/x/mods/deployer-0.1.3.jar
                	Failure message: Mod deployer is incompatible with create_factory_logistics any
                		Currently, create_factory_logistics is 1.6.0
                		The reason is: Create Factory logistics is not supported.
                	Mod version: 0.1.3

                -- System Details --
                """);
        assertEquals(2, f.size());
        assertEquals(Finding.WRONG_VERSION, f.get(0).code());
        assertTrue(f.get(0).detail().contains("but you have 19.57.0.450"), f.get(0).detail());
        assertEquals(Finding.INCOMPATIBLE_MOD, f.get(1).code());
        assertTrue(f.get(1).detail().contains("Create Factory logistics is not supported."));
    }

    @Test
    void forgeJarWithNoModInfo() {
        List<Finding> f = translate(LOADING_HEAD + """
                -- Mod loading issue --
                Details:
                	Mod file: <No mod information provided>
                	Failure message: File mods\\alexsmobs-1.22.9.jar is for Minecraft Forge or an older version of NeoForge, and cannot be loaded
                	Mod version: <No mod information provided>

                -- System Details --
                """);
        assertEquals(Finding.WRONG_LOADER, f.get(0).code());
        assertEquals(List.of("alexsmobs-1.22.9.jar"), f.get(0).files());
    }

    @Test
    void knockOnConfigCrashIsNotBlamedOnTheMod() {
        List<Finding> f = translate("""
                Description: Rendering overlay

                java.lang.IllegalStateException: Cannot get config value before config is loaded.
                	at TRANSFORMER/neoforge@21.1.251/net.neoforged.neoforge.common.ModConfigSpec$ConfigValue.get(ModConfigSpec.java:1) ~[neoforge.jar%23586!/:?]
                	at TRANSFORMER/create_tweaked_controllers@1.2.6/com.getitemfromblock.Foo.bar(Foo.java:1) ~[ctc.jar%23200!/:?]

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: Create Tweaked Controllers (create_tweaked_controllers), Minecraft (minecraft), NeoForge (neoforge)
                """);
        assertEquals("knock-on-crash", f.get(0).code());
        assertTrue(f.get(0).detail().contains("Create Tweaked Controllers (create_tweaked_controllers)"));
    }

    @Test
    void missingModAtStartup() {
        List<Finding> f = translate("""
                Description: Initializing game

                java.lang.IllegalStateException: Mod 'architectury' is not available!
                	at TRANSFORMER/architectury@13.0.8/dev.architectury.platform.Platform.getMod(Platform.java:1) ~[a.jar%23100!/:?]

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: Minecraft (minecraft), Omega Config Architectury (omegaconfig), Architectury (architectury)
                """);
        // 0.25: architectury's own code is in the crash, so it is installed: not "missing", just not ready yet.
        assertEquals("architectury is installed, but wasn't ready when a mod asked for it (likely omegaconfig)",
                f.get(0).title());
        assertTrue(f.get(0).detail().contains("Omega Config Architectury"));
    }

    @Test
    void plainCrashNamesTheModFromTheStack() {
        List<Finding> f = translate("""
                Description: Exception in server tick loop

                java.lang.RuntimeException: java.nio.file.NoSuchFileException: C:\\saves\\New World\\missions\\mission_data.nbt
                	at TRANSFORMER/missions@1.0/com.missions.Data.load(Data.java:1) ~[missions.jar%23300!/:?]
                	at TRANSFORMER/minecraft@1.21.1/net.minecraft.server.MinecraftServer.tick(MinecraftServer.java:1) ~[mc.jar%2310!/:?]

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: Missions (missions), Minecraft (minecraft)
                """);
        assertEquals("Missions (missions) couldn't find a file: mission_data.nbt", f.get(0).title());
    }

    @Test
    void dependencyOnAnyVersion() {
        List<Finding> f = translate(LOADING_HEAD + """
                -- Mod loading issue for: continuity --
                Details:
                	Mod file: /C:/x/mods/continuity-3.0.0+1.21.neoforge.jar
                	Failure message: Mod continuity requires connector any
                		Currently, connector is not installed

                	Mod version: 3.0.0+1.21.neoforge

                -- System Details --
                """);
        assertEquals("Missing mod: connector", f.get(0).title());
        assertTrue(f.get(0).detail().contains("(any version)"), f.get(0).detail());
    }

    @Test
    void mixinCrashNamesTheModWhosePatchFailed() {
        // A Forge 1.20.1 pack with Connector: no module tags in frames, "Suspected Mods: NONE".
        List<Finding> f = translate("""
                Description: Initializing game

                org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
                	at net.minecraft.client.main.Main.main(Main.java:182) ~[forge-47.4.4.jar:?] {re:mixin,pl:mixin:APP:threadtweak.mixins.json:client.MainMixin from mod threadtweak}
                Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: LVT in net/minecraft/client/renderer/LevelRenderer::m_109599_ does not match. [epicfight.json:client.MixinLevelRenderer from mod epicfight->@Inject::epicfight$renderLevel(...)V]

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: NONE
                """);
        assertEquals("mixin-conflict", f.get(0).code());
        assertTrue(f.get(0).detail().contains("belongs to epicfight."), f.get(0).detail());
        // The one mod the report names is the mod that broke, not the cause: no blame, no "remove it".
        assertEquals("epicfight's code patch failed", f.get(0).title());
        assertTrue(f.get(0).detail().contains("another mod may be the cause"), f.get(0).detail());
        assertFalse(f.get(0).fix().toLowerCase().contains("remove"), f.get(0).fix());
        assertFalse(f.get(0).fix().contains("Update epicfight"), f.get(0).fix());
    }

    @Test
    void forgeLogWithMissingAndWrongVersionMods() {
        // Forge 1.20.1 latest.log format (no crash report is written for these).
        CrashTranslator.Explanation e = CrashTranslator.translateLog("""
                [12:00:01] [main/ERROR] [net.minecraftforge.fml.loading.ModSorter/LOADING]: Missing or unsupported mandatory dependencies:
                	Mod ID: 'architectury', Requested by: 'appleskin', Expected range: '[9.1.12,)', Actual version: '[MISSING]'
                	Mod ID: 'architectury', Requested by: 'jade', Expected range: '[9.1.12,)', Actual version: '[MISSING]'
                	Mod ID: 'geckolib', Requested by: 'mowziesmobs', Expected range: '[4.2,)', Actual version: '4.1.0'
                """);
        List<String> titles = e.findings().stream().map(Finding::title).toList();
        assertEquals(List.of("Missing mod: architectury (2 mods need it)", "Wrong version of geckolib for mowziesmobs"),
                titles);
        assertEquals(null, CrashTranslator.translateLog("[12:00] all good"));
    }

    @Test
    void forgeCrashReportModBlock() {
        List<Finding> f = translate("""
                Description: Mod loading error has occurred

                java.lang.Exception: Mod Loading has failed

                A detailed walkthrough of the error, its code path and all known details is as follows:
                -- MOD mowziesmobs --
                Details:
                	Mod File: /C:/x/mods/mowziesmobs-1.6.4.jar
                	Failure message: Mod mowziesmobs requires geckolib 4.2 or above
                		Currently, geckolib is not installed
                	Mod Version: 1.6.4
                	Mod Issue URL: https://example.org
                	Exception message: <No associated exception found>

                -- System Details --
                """);
        assertEquals("Missing mod: geckolib", f.get(0).title());
        assertEquals(List.of("mowziesmobs-1.6.4.jar"), f.get(0).files());
    }

    @Test
    void outOfMemory() {
        List<Finding> f = translate("""
                Description: Unexpected error

                java.lang.OutOfMemoryError: Java heap space
                """);
        assertEquals("out-of-memory", f.get(0).code());
    }

    /** The Java text fits the crash: the Java the mod was built for, or the game's own version, never a fixed 1.21.1. */
    @Test
    void wrongJavaTextFitsTheGameVersion() {
        Finding built = translate("""
                Description: Unexpected error

                java.lang.UnsupportedClassVersionError: dev/x/Y has been compiled by a more recent version of the Java Runtime (class file version 69.0), this version of the Java Runtime only recognizes class file versions up to 65.0
                """).get(0);
        assertEquals("wrong-java", built.code());
        assertTrue(built.fix().contains("Java 25"), built.fix());
        assertTrue(!built.fix().contains("1.21.1"), built.fix());

        Finding forge = translate("""
                Description: Unexpected error

                java.lang.UnsupportedClassVersionError: dev/x/Y
                	at dev.x.Y.init(Y.java:10)

                -- System Details --
                Details:
                	Minecraft Version: 1.20.1
                """).get(0);
        assertEquals("wrong-java", forge.code());
        assertTrue(forge.fix().contains("Minecraft 1.20.1 needs Java 17"), forge.fix());
    }

    @Test
    void sameModRegisteringTwiceSaysInstalledTwiceOrSetupRanTwice() {
        // Test Pack, 2026-10-08 (Check Engine 0.9.1 made Create's setup run twice).
        List<Finding> f = translate("""
                Description: Initializing game

                net.neoforged.fml.ModLoadingException: Loading errors encountered:
                	- Create (create) encountered an error while dispatching the net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent event
                	  java.lang.IllegalStateException: Duplicate client extensions registration for Block{create:belt} (old: com.simibubi.create.content.kinetics.belt.BeltBlock$RenderProperties@3a1a08af, new: com.simibubi.create.content.kinetics.belt.BeltBlock$RenderProperties@578f4687)

                """);
        assertEquals("duplicate-registration", f.get(0).code());
        assertEquals("Registered twice: create:belt", f.get(0).title());
        assertTrue(f.get(0).detail().startsWith("Create tried to add create:belt a second time."), f.get(0).detail());
        assertTrue(f.get(0).fix().contains("two copies of Create"), f.get(0).fix());
    }

    @Test
    void addonRegisteringAnotherModsNameIsBlamed() {
        List<Finding> f = translate("""
                Description: Initializing game

                net.neoforged.fml.ModLoadingException: Loading errors encountered:
                	- Old Belts Addon (oldbelts) has failed to load correctly
                	  java.lang.IllegalStateException: Adding duplicate key 'ResourceKey[minecraft:block / create:belt]' to registry

                """);
        assertEquals("Registered twice: create:belt", f.get(0).title());
        assertTrue(f.get(0).detail().startsWith("Old Belts Addon tried to add create:belt, but that name belongs to create"),
                f.get(0).detail());
        assertTrue(f.get(0).fix().startsWith("Update Old Belts Addon"), f.get(0).fix());
    }

    @Test
    void mixinCrashDoesNotGuessAClashPartnerFromTheStackTrace() {
        List<Finding> f = translate("""
                Description: Initializing game

                org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
                	at net.minecraft.client.renderer.LevelRenderer.renderLevel(LevelRenderer.java:1000) ~[client.jar:?] {re:mixin,pl:mixin:APP:sodium-common.mixins.json:core.LevelRendererMixin from mod sodium,pl:mixin:APP:betterfpsdist.mixins.json:LevelRendererMixin from mod betterfpsdist}
                Caused by: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: @At("INVOKE") cannot inject into net/minecraft/client/renderer/LevelRenderer::renderLevel [betterfpsdist.mixins.json:LevelRendererMixin from mod betterfpsdist]

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: Sodium (sodium), BetterFpsDist (betterfpsdist)
                """);
        assertEquals("mixin-conflict", f.get(0).code());
        // Sodium only patched the same class further up the stack: a guess, so it is not named as the partner.
        assertEquals("BetterFpsDist (betterfpsdist)'s code patch failed", f.get(0).title());
        assertFalse(f.get(0).detail().contains("because Sodium"), f.get(0).detail());
        assertFalse(f.get(0).fix().contains("Sodium"), f.get(0).fix());
        assertFalse(f.get(0).fix().toLowerCase().contains("remove"), f.get(0).fix());
    }

    @Test
    void mixinCrashNamesBothModsOnlyWhenTheReportItselfNamesBoth() {
        List<Finding> f = translate("""
                Description: Initializing game

                org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
                	at net.minecraft.client.main.Main.main(Main.java:182) ~[forge-47.4.4.jar:?] {re:mixin}
                Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: Redirector redirectDamage(F)Z in demogadgets.mixins.json:PlayerMixin from mod demogadgets failed injection check, (0/1) succeeded. @Redirect conflict, already redirected by demomachines.mixins.json:PlayerMixin->@Redirect::handleDamage(F)Z

                A detailed walkthrough of the error, its code path and all known details is as follows:
                	Suspected Mods: NONE
                """);
        assertEquals("mixin-conflict", f.get(0).code());
        assertEquals("Two mods changed the same game code: demogadgets and demomachines", f.get(0).title());
        assertTrue(f.get(0).fix().startsWith("Update both"), f.get(0).fix());
    }

    @Test
    void listBrokenByTwoModsAtOnceIsARandomTimingCrash() {
        // A Forge 1.20.1 pack, 2026-10-11: the next launch loaded fine.
        List<Finding> f = translate("""
                Description: Mod loading error has occurred

                java.lang.Exception: Mod Loading has failed

                -- MOD chillout --
                Details:
                	Mod File: /C:/Games/Instances/Forge Pack/mods/SitChill 1.0.3.jar
                	Failure message: ChillOut (chillout) encountered an error during the sided_setup event phase
                		java.lang.ArrayIndexOutOfBoundsException: Index 1 out of bounds for length 0
                	Mod Version: 1.0.0
                	Exception message: java.lang.ArrayIndexOutOfBoundsException: Index 1 out of bounds for length 0
                Stacktrace:
                	at java.util.ArrayList.add(Unknown Source) ~[?:?] {re:mixin}
                	at java.util.ArrayList.add(Unknown Source) ~[?:?] {re:mixin}
                	at dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory$FactoryHolder.registerFactory(PlayerAnimationFactory.java:38) ~[player-animation-lib-forge-1.0.2-rc1+1.20.jar%23838!/:?] {re:mixin,re:classloading}
                	at net.mcreator.chillout.procedures.ANIMATIONSProcedure.onClientSetup(ANIMATIONSProcedure.java:21) ~[SitChill%201.0.3.jar%23875!/:?] {re:classloading}
                	at java.util.concurrent.ForkJoinWorkerThread.run(Unknown Source) ~[?:?] {re:mixin}
                """);
        assertEquals(Finding.TIMING_CRASH, f.get(0).code());
        assertEquals("Random timing crash while loading (ChillOut)", f.get(0).title());
        assertTrue(f.get(0).detail().contains("player-animation-lib-forge-1.0.2-rc1+1.20.jar"), f.get(0).detail());
        assertTrue(f.get(0).fix().startsWith("Launch again."), f.get(0).fix());
    }

    @Test
    void indexErrorOnTheMainThreadIsNotATimingCrash() {
        List<Finding> f = translate("""
                Description: Ticking entity

                java.lang.ArrayIndexOutOfBoundsException: Index 5 out of bounds for length 5
                	at java.util.ArrayList.add(Unknown Source) ~[?:?]
                	at com.example.Foo.tick(Foo.java:1) ~[foo-1.0.jar%2312!/:?]
                	at net.minecraft.server.MinecraftServer.run(MinecraftServer.java:1) ~[?:?]
                """);
        assertTrue(!Finding.TIMING_CRASH.equals(f.get(0).code()), f.get(0).code());
    }

    @Test
    void mixinRefsBecomeModIds() {
        assertEquals("supplementaries", CrashTranslator.modFromMixinRef("supplementaries.mixins.json:LevelChunkMixin->@Redirect"));
        assertEquals("oculus", CrashTranslator.modFromMixinRef("mixins.oculus.vertexformat.json:block_rendering.Foo"));
        assertEquals("immersive_weathering", CrashTranslator.modFromMixinRef("immersive_weathering-common.mixins.json:X"));
        assertEquals("sodium", CrashTranslator.modFromMixinRef("me.jellysquid.mods.sodium.mixin.features.Foo"));
        assertEquals("starlight", CrashTranslator.modFromMixinRef("ca.spottedleaf.starlight.mixin.common.Bar"));
    }

    @Test
    void notACrashReport() {
        assertEquals("unknown-crash", translate("hello").get(0).code());
    }

    /** Shape of a real Create belt startup race (2026-11-14), made-up paths and IDs, RivaTuner only loaded. */
    private static String beltRace(String modListRows) {
        return """
                ---- Minecraft Crash Report ----
                Description: Initializing game

                net.neoforged.fml.ModLoadingException: Loading errors encountered:
                	- Create (create) encountered an error while dispatching the net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent event
                	  java.lang.IllegalStateException: Duplicate client extensions registration for Block{create:belt} (old: com.simibubi.create.content.kinetics.belt.BeltBlock$RenderProperties@1a2b3c4d, new: com.simibubi.create.content.kinetics.belt.BeltBlock$RenderProperties@5e6f7a8b)

                	at MC-BOOTSTRAP/fml_loader@4.0.44/net.neoforged.fml.ModContainer.acceptEvent(ModContainer.java:181) ~[loader-4.0.44.jar%23107!/:4.0] {re:mixin}
                	at TRANSFORMER/neoforge@21.1.251/net.neoforged.neoforge.client.extensions.common.ClientExtensionsManager.init(ClientExtensionsManager.java:79) ~[neoforge-21.1.251-universal.jar%23587!/:?] {}

                -- System Details --
                Details:
                	Minecraft Version: 1.21.1
                	Loaded modules:
                		RPCRT4.dll:Remote Procedure Call Runtime:10.0.10000.1:Microsoft Corporation
                		RTSSHooks64.dll
                		SHELL32.dll:Windows Shell Common Dll:10.0.10000.1:Microsoft Corporation
                	Mod List:\s
                		demomachines-1.0.jar                              |Demo Machines                 |demomachines                  |1.0                 |Manifest: NOSIGNATURE
                """ + modListRows;
    }

    private static final String CREATE_ROW =
            "\t\tcreate-1.21.1-6.0.10.jar                          |Create                        |create                        |6.0.10              |Manifest: NOSIGNATURE\n";
    private static final String CREATE_ADDON_ROW =
            "\t\tcreate-demo-addon-1.0.jar                         |Create Demo Addon             |createdemoaddon               |1.0                 |Manifest: NOSIGNATURE\n";

    @Test
    void createBeltRaceWithOneCreateSaysJustRelaunchAndNotRivaTuner() {
        List<Finding> f = translate(beltRace(CREATE_ROW + CREATE_ADDON_ROW));
        assertEquals("Rare Create startup race", f.get(0).title());
        assertEquals(Finding.TIMING_CRASH, f.get(0).code());
        assertTrue(f.get(0).fix().startsWith("Just launch again."), f.get(0).fix());
        assertTrue(f.stream().noneMatch(x -> x.title().contains("RivaTuner")), f.toString());
    }

    @Test
    void createBeltErrorWithTwoCreatesStillSaysRegisteredTwice() {
        List<Finding> f = translate(beltRace(CREATE_ROW
                + "\t\tcreate-1.21.1-6.0.8.jar                           |Create                        |create                        |6.0.8               |Manifest: NOSIGNATURE\n"));
        assertEquals("Registered twice: create:belt", f.get(0).title());
        assertTrue(f.get(0).fix().contains("two copies of Create"), f.get(0).fix());
    }

    private static String serverClientClassCrash(String frame) {
        return """
                ---- Minecraft Crash Report ----
                Description: Exception in server tick loop

                java.lang.NoClassDefFoundError: net/minecraft/client/gui/screens/Screen
                """ + frame + """
                	at TRANSFORMER/minecraft@1.21.1/net.minecraft.server.MinecraftServer.runServer(MinecraftServer.java:700) ~[server-1.21.1.jar%2399!/:?] {}

                -- System Details --
                Details:
                	Minecraft Version: 1.21.1
                """;
    }

    @Test
    void clientOnlyOnServerIsShownWhenTheModIsKnown() {
        Finding stack = first(serverClientClassCrash(
                "\tat TRANSFORMER/demomachines@1.0/com.demo.machines.CrusherScreen.open(CrusherScreen.java:12) ~[demomachines-1.0.jar%23200!/:?] {}\n"));
        assertEquals(Finding.CLIENT_ONLY_ON_SERVER, stack.code());
        assertEquals("Client-only mod on the server, likely: demomachines", stack.title());
        assertTrue(stack.fix().startsWith("Remove demomachines from the server (players keep it)."), stack.fix());

        Finding loading = first(loadingIssue("Demo Machines (demomachines) encountered an error during the "
                + "common_setup event phase java.lang.RuntimeException: Attempted to load class "
                + "net/minecraft/client/multiplayer/ClientLevel for invalid dist DEDICATED_SERVER"));
        assertEquals("Client-only mod on the server: Demo Machines", loading.title());
    }

    @Test
    void clientOnlyOnServerIsHiddenWhenNoModCanBeNamed() {
        List<Finding> stack = translate(serverClientClassCrash(""));
        assertTrue(stack.stream().noneMatch(f -> f.code().equals(Finding.CLIENT_ONLY_ON_SERVER)), stack.toString());

        // A mod class is missing, not client code: a client frame in the stack doesn't make it a client-only mod.
        List<Finding> modClass = translate(serverClientClassCrash(
                "\tat TRANSFORMER/demomachines@1.0/com.demo.machines.Crusher.tick(Crusher.java:12) ~[demomachines-1.0.jar%23200!/:?] {}\n"
                        + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.run(Minecraft.java:1) ~[client.jar%2399!/:?] {}\n")
                .replace("net/minecraft/client/gui/screens/Screen", "com/demo/machines/CrusherData"));
        assertTrue(modClass.stream().noneMatch(f -> f.code().equals(Finding.CLIENT_ONLY_ON_SERVER)), modClass.toString());

        List<Finding> loading = translate(loadingIssue("java.lang.RuntimeException: Attempted to load class "
                + "net/minecraft/client/multiplayer/ClientLevel for invalid dist DEDICATED_SERVER"));
        assertTrue(loading.stream().noneMatch(f -> f.code().equals(Finding.CLIENT_ONLY_ON_SERVER)), loading.toString());
    }

    @Test
    void modListCountReadsOnlyTheModIdColumn() {
        assertEquals(1, CrashTranslator.modListCount(beltRace(CREATE_ROW + CREATE_ADDON_ROW), "create"));
        assertEquals(0, CrashTranslator.modListCount(beltRace(CREATE_ADDON_ROW), "create"));
    }
}
