package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.crash.CrashTranslator.Explanation;
import checkengine.core.scan.Finding;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Crash answers that blamed the wrong thing or were surer than they could be (0.31.3). */
class CrashAnswersTest {
    private static final String MODS = "demomachines-1.0.jar |Demo Machines |demomachines |1.0 |Manifest: NOSIGNATURE\n";

    private static String report(String error, String frames, String suspects, String details) {
        return "---- Minecraft Crash Report ----\nTime: 2026-12-18 18:45:25\nDescription: Unexpected error\n\n" + error + "\n"
                + frames + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.tick(Minecraft.java:1915)\n\n\n"
                + "A detailed walkthrough of the error, its code path and all known details is as follows:\n"
                + "-".repeat(87) + "\n\n" + suspects + "-- System Details --\nDetails:\n\tMinecraft Version: 1.21.1\n" + details
                + "\tMod List:\n\t\t" + MODS;
    }

    private static final String DEMO = "\tat TRANSFORMER/demomachines@1.0/demo.machines.Ticker.tick(Ticker.java:34)\n";

    private static Explanation say(String report) {
        return CrashTranslator.translate(report);
    }

    // ---- out of memory ----

    @Test
    void onlyAFullHeapIsToldToGetMoreMemory() {
        for (String heap : List.of("Java heap space", "GC overhead limit exceeded")) {
            Explanation e = say(report("java.lang.OutOfMemoryError: " + heap, DEMO, "", ""));
            assertEquals(Confidence.SURE, e.confidence(), heap);
            assertTrue(e.findings().get(0).fix().startsWith("Give it more RAM"), heap);
        }
        for (String other : List.of("unable to create native thread: possibly out of memory or process/resource limits reached",
                "Cannot reserve 16777216 bytes of direct buffer memory (allocated: 1, limit: 2)", "Direct buffer memory",
                "Metaspace", "Requested array size exceeds VM limit")) {
            Explanation e = say(report("java.lang.OutOfMemoryError: " + other, DEMO, "", ""));
            assertNotEquals(Confidence.SURE, e.confidence(), other);
            assertFalse(e.findings().get(0).fix().contains("Give it more RAM"), other);
            assertFalse(e.findings().get(0).detail().contains("used all the RAM it was given"), other);
        }
    }

    @Test
    void anAbsurdListNamesTheModThatAskedForIt() {
        Explanation e = say(report("java.lang.OutOfMemoryError: Requested array size exceeds VM limit", DEMO, "", ""));
        assertEquals("demomachines", e.suspects().get(0).id());
    }

    // ---- a mod that only reads a class ----

    @Test
    void aPatchThatOnlyReadsIsNotBlamedFirst() {
        String top = "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.block.state.StateHolder.getValue(StateHolder.java:94)"
                + " ~[client.jar:?] {re:mixin,pl:mixin:APP:demopeek.mixins.json:%s from mod demopeek,pl:mixin:A}\n";
        for (String patch : List.of("StateHolderAccessor", "accessor.StateHolderAccess", "StateHolderInvoker")) {
            Explanation e = say(report("java.lang.IllegalArgumentException: no such property", top.formatted(patch) + DEMO, "", ""));
            assertEquals("demomachines", e.suspects().get(0).id(), patch);
        }
        assertEquals("demopeek", say(report("java.lang.IllegalArgumentException: no such property",
                top.formatted("StateHolderMixin") + DEMO, "", "")).suspects().get(0).id(), "a patch that changes code still counts");
    }

    // ---- one clue counted twice ----

    @Test
    void aFeatureOrderCycleNamesTheBiomesAndBlamesNobodyForSure() {
        Explanation e = say(report("java.lang.IllegalStateException: Feature order cycle found, involved sources: "
                        + "[Reference{ResourceKey[minecraft:worldgen/biome / demobiomes:red_hills]=x}, "
                        + "Reference{ResourceKey[minecraft:worldgen/biome / steveworld:blue_lake]=y}]",
                "\tat TRANSFORMER/demoapi@1.0/demo.api.Biomes.apply(Biomes.java:3)\n", "Suspected Mods: Demo API (demoapi)\n", ""));
        assertNotEquals(Confidence.SURE, e.confidence());
        assertFalse(e.findings().get(0).fix().contains("remove demoapi"), e.toText());
        assertTrue(e.toText().contains("demobiomes") && e.toText().contains("steveworld"), e.toText());
    }

    // ---- pasted text without its indentation ----

    @Test
    void aLoadedOverlayIsNotBlamedWhenThePasteLostItsIndentation() {
        String modules = "\tModules: \n\t\tRTSSHooks64.dll:RivaTuner Statistics Server:7.3.6\n\t\tDiscordHook64.dll:Discord:1.0.0\n";
        String f3c = report("java.lang.Throwable: Manually triggered debug crash", "", "-- Head --\nDetails:\n" + modules + "\n", "");
        assertEquals("Test crash (F3+C)", say(f3c).findings().get(0).title());
        assertEquals("Test crash (F3+C)", say(f3c.replaceAll("(?m)^\\s+", "")).findings().get(0).title());
        String demo = report("java.lang.IllegalStateException: x", DEMO, "-- Head --\nDetails:\n" + modules + "\n", "");
        assertEquals(say(demo).findings().get(0).title(), say(demo.replaceAll("(?m)^\\s+", "")).findings().get(0).title());
    }

    // ---- missing, not "wrong version" ----

    @Test
    void codeFromAModThatIsNotInstalledIsAMissingMod() {
        String error = "java.lang.NoClassDefFoundError: com/simibubi/create/Create";
        Explanation e = say(report(error, DEMO, "", ""));
        assertEquals(Finding.MISSING_DEPENDENCY, e.findings().get(0).code());
        assertEquals("Missing mod: create", e.findings().get(0).title());
        assertTrue(e.findings().get(0).fix().startsWith("Install create"), e.findings().get(0).fix());
        String with = report(error, DEMO, "", "").replace(MODS, MODS + "\t\tcreate-6.0.jar |Create |create |6.0 |x\n");
        assertEquals(Finding.WRONG_VERSION, say(with).findings().get(0).code());
        String noList = report(error, DEMO, "", "").replace(MODS, "");
        assertEquals(Finding.WRONG_VERSION, say(noList).findings().get(0).code(), "without a mod list nobody knows");
    }

    @Test
    void aMissingMethodMeansTheModIsThereInAnotherVersion() {
        assertEquals(Finding.WRONG_VERSION, say(report("java.lang.NoSuchMethodError: 'void com.simibubi.create.Create.x()'", DEMO,
                "", "")).findings().get(0).code());
        String seen = DEMO + "\tat TRANSFORMER/create@6.0/com.simibubi.create.Create.y(Create.java:3)\n";
        assertEquals(Finding.WRONG_VERSION, say(report("java.lang.NoClassDefFoundError: com/simibubi/create/Old", seen, "", ""))
                .findings().get(0).code(), "its code runs in the stack: a cut list doesn't make it missing");
    }

    @Test
    void lodestoneAndNotEnoughAnimationsAreKnownByTheirCode() {
        assertEquals("Missing mod: lodestone", say(report("java.lang.NoClassDefFoundError: team/lodestar/lodestone/Demo", DEMO,
                "", "")).findings().get(0).title());
        assertEquals("Missing mod: notenoughanimations", say(report(
                "java.lang.NoClassDefFoundError: dev/tr7zw/notenoughanimations/Demo", DEMO, "", "")).findings().get(0).title());
    }

    @Test
    void aFolderNameIsNotAMod() {
        assertEquals("keywizard", CrashTranslator.modFromMixinRef("com.keywizard.client.mixin.KeyMappingMixin"));
        assertEquals("demogrease", CrashTranslator.modFromMixinRef("demo.demogrease.common.mixin.Foo"));
        assertEquals(null, CrashTranslator.modFromMixinRef("client.mixin.Foo"));
    }

    // ---- side lines ----

    @Test
    void aLineInTheSystemDetailsChangesNothing() {
        String plain = say(report("java.lang.IllegalStateException: x", DEMO, "", "")).toText();
        for (String side : List.of("\tMod sodiumextras is incompatible with embeddium 1.0, compat layer active\n",
                "\tDemo cache: java.io.FileNotFoundException: demo.json (not found)\n", "\tUnknown particle: steveworld:spark\n")) {
            assertEquals(plain, say(report("java.lang.IllegalStateException: x", DEMO, "", side)).toText(), side);
        }
    }

    @Test
    void anUnknownParticleWithoutAModListIsNotSure() {
        String cut = "---- Minecraft Crash Report ----\nDescription: Unexpected error\n\n"
                + "java.lang.IllegalStateException: Unknown particle: steveworld:spark\n" + DEMO;
        assertNotEquals(Confidence.SURE, say(cut).confidence());
    }

    // ---- Java that is too new ----

    @Test
    void aTooNewJavaBlamesNoMod() {
        Explanation e = say(report("java.lang.IllegalArgumentException: Unsupported class file major version 69", DEMO, "",
                "\tJava Version: 25.0.1, Eclipse Adoptium\n"));
        assertEquals("wrong-java", e.findings().get(0).code());
        assertTrue(e.suspects().isEmpty(), e.toText());
        assertTrue(e.toText().contains("too new"), e.toText());
        assertFalse(e.toText().contains("demomachines"), e.toText());
    }

    // ---- words that match the score ----

    @Test
    void knockOnAndClientOnlyGuessesAreMaybe() {
        assertEquals(Confidence.MAYBE, say(report("java.lang.IllegalStateException: Cannot get config value before config is loaded",
                DEMO, "", "")).confidence());
        assertEquals(Confidence.MAYBE, say(report("java.lang.NoClassDefFoundError: net/minecraft/client/gui/screens/Screen",
                DEMO, "", "")).confidence());
    }

    // ---- smaller ones ----

    @Test
    void aTimingCrashInAWorldIsNotCalledLoading() {
        String frames = "\tat java.util.ArrayList$Itr.next(ArrayList.java:1)\n" + DEMO
                + "\tat java.util.concurrent.ForkJoinWorkerThread.run(ForkJoinWorkerThread.java:1)\n";
        String loading = report("java.util.ConcurrentModificationException", frames, "", "").replace("Unexpected error", "Initializing game");
        assertTrue(say(loading).findings().get(0).title().contains("while loading"));
        String playing = report("java.util.ConcurrentModificationException", frames,
                "-- Affected level --\nDetails:\n\tAll players: 1 total\n\n", "").replace("Unexpected error", "Ticking entity");
        assertFalse(say(playing).findings().get(0).title().contains("loading"), say(playing).toText());
        assertFalse(say(playing).findings().get(0).detail().contains("load faster"), say(playing).toText());
    }

    @Test
    void aFailedPatchWithAKnownFileNamesIt() {
        Explanation e = say(report("org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered",
                "Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: @Inject annotation"
                        + " on x could not find any targets in demogrease.mixins.json:PlayerMixin failed injection check\n", "", ""));
        assertTrue(e.findings().get(0).title().contains("demogrease"), e.toText());
    }
}
