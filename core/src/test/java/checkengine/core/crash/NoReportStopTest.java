package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27 item 2: a launch that stopped while loading and left no crash report. Made-up logs in the shape of the real
 * ones (the real ones are read by {@link NoReportEvidenceTest}, from a folder outside the repo).
 */
class NoReportStopTest {
    @TempDir
    Path game;

    /** The one-mod case: the patch target "was removed by another injector". The log names the mod that broke only. */
    static final String ONE_MOD = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:16:20] [main/INFO]: Check Engine: requirements checked: no mod is missing and no version is refused
            [14:16:31] [main/WARN]: Error loading class: net/demo/Missing (java.lang.ClassNotFoundException: net.demo.Missing)
            [14:16:32] [pool-4-thread-1/FATAL]: Mixin apply failed demolib.mixins.json:common.ItemStackMixin -> net.minecraft.world.item.ItemStack: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException Variable modifier target for net/minecraft/world/item/ItemStack::demolib$getTooltip was removed by another injector [INJECT Applicator Phase -> demolib.mixins.json:common.ItemStackMixin]
            org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: Variable modifier target for net/minecraft/world/item/ItemStack::demolib$getTooltip was removed by another injector
            [14:16:32] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
            [14:16:32] [main/INFO]: [java.lang.Throwable:printEnclosedStackTrace:-1]: 	... 27 more
            """;

    /** Two earlier ERROR lines of the same mod that did not end the game, then the fatal one. */
    static final String CRITICAL_AFTER_HARMLESS_ERRORS = """
            [14:10:30] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:10:40] [main/ERROR]: Mixin config demounion.mixins.json does not specify "minVersion" property
            [14:10:41] [main/ERROR]: demounion.mixins.json:compat.OtherMixin target net.demo.Other was not found
            [14:10:48] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
            [14:10:48] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: Callback method getHit_inject(Lnet/minecraft/world/entity/player/Player;)D in demounion.mixins.json:attr.ItemMixin failed injection check, (0/1) succeeded. Scanned 1 target(s).
            [14:10:48] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: 	... 34 more
            """;

    /** The log itself names both: one mod's change was skipped because the other's got there first. */
    static final String BOTH_NAMED = """
            [18:00:56] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [18:01:11] [main/WARN]: @Redirect conflict. Skipping demogrease-common.mixins.json:PlayerEntityMixin->@Redirect::redirectDamage(Lnet/minecraft/world/entity/LivingEntity;F)Z with priority 1000, already redirected by demoattributes.mixins.json:PlayerMixin->@Redirect::handleDamage(Lnet/minecraft/world/entity/LivingEntity;F)Z with priority 1000
            [18:01:11] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: Redirector redirectDamage(Lnet/minecraft/world/entity/LivingEntity;F)Z in demogrease-common.mixins.json:PlayerEntityMixin failed injection check, (0/1) succeeded. Scanned 1 target(s).
            [18:01:11] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: 	... 34 more
            """;

    static final String JUST_STOPS = """
            [17:58:49] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [17:58:52] [main/INFO]: Found mod file forge-universal.jar of type MOD with provider MinecraftLocator
            """;

    static final String PLAYER_QUIT = """
            [17:59:47] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [17:59:53] [main/WARN]: Check Engine: STARTUP WILL FAIL demo_core is missing
            [18:00:48] [main/INFO]: Check Engine: the player chose Quit before loading
            """;

    static final String CLOSED_NORMALLY = """
            [17:50:12] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [17:50:59] [Render thread/INFO]: Check Engine: title screen in 48.5 s
            [17:55:39] [Render thread/INFO]: Stopping!
            [17:55:39] [Render thread/INFO]: [DemoParticles] Shutdown complete
            """;

    @Test
    void oneModNamedIsTheOneThatBrokeAndNoSecondModIsNamed() {
        NoReportStop.Answer a = NoReportStop.read(ONE_MOD);
        assertNotNull(a);
        assertEquals("demolib.mixins.json", a.patchFile());
        assertEquals("demolib", a.modId());
        assertFalse(a.namesBoth(), "'removed by another injector' names no other mod");
        assertNull(a.otherId());
        assertTrue(a.line().contains("/FATAL]"), a.line());
    }

    @Test
    void earlierErrorLinesThatDidNotEndTheGameAreSkipped() {
        NoReportStop.Answer a = NoReportStop.read(CRITICAL_AFTER_HARMLESS_ERRORS);
        assertNotNull(a);
        assertEquals("demounion", a.modId());
        assertTrue(a.line().contains("Critical injection failure"), a.line());
        assertFalse(a.line().contains("minVersion") || a.line().contains("was not found"), a.line());
        assertFalse(a.namesBoth());
    }

    @Test
    void bothAreNamedOnlyWhenTheLogNamesBoth() {
        NoReportStop.Answer a = NoReportStop.read(BOTH_NAMED);
        assertNotNull(a);
        assertEquals("demogrease", a.modId());
        assertTrue(a.namesBoth());
        assertEquals("demoattributes", a.otherId());
        assertEquals("demoattributes.mixins.json", a.otherPatch());
        // a conflict line about another patch of another mod is not this failure's partner
        String unrelated = BOTH_NAMED.replace("Skipping demogrease-common.mixins.json:PlayerEntityMixin",
                "Skipping demoother.mixins.json:PlayerEntityMixin");
        assertFalse(NoReportStop.read(unrelated).namesBoth());
    }

    @Test
    void noFatalLineMeansNoAnswer() {
        assertNull(NoReportStop.read(JUST_STOPS), "the log just stops: the player or the launcher may have closed it");
        assertNull(NoReportStop.read(PLAYER_QUIT));
        assertNull(NoReportStop.read(CLOSED_NORMALLY));
        assertNull(NoReportStop.read(""));
        assertNull(NoReportStop.read(null));
        // "Mixin apply failed" below FATAL does not end the game
        assertNull(NoReportStop.read("[14:16:32] [main/WARN]: Mixin apply failed demolib.mixins.json:A -> net.demo.B: skipped\n"));
    }

    private static long at(LocalDate day, String time) {
        return LocalDateTime.of(day, LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private Path log(String name, String text) throws IOException {
        Path logs = Files.createDirectories(game.resolve("logs"));
        Path f = logs.resolve(name);
        if (name.endsWith(".gz")) {
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(f))) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } else {
            Files.writeString(f, text);
        }
        return f;
    }

    private Path ce() {
        return game.resolve("checkengine");
    }

    @Test
    void theLogIsFoundByItsStartTimeNeverAsTheNewestFile() throws IOException {
        LocalDate day = LocalDate.of(2026, 12, 9);
        log("2026-12-09-1.log.gz", CLOSED_NORMALLY);        // began 17:50:12
        log("2026-12-09-2.log.gz", JUST_STOPS);             // began 17:58:49
        Path wanted = log("2026-12-09-3.log.gz", BOTH_NAMED); // began 18:00:56
        log("latest.log", ONE_MOD.replace("[14:16:", "[18:02:")); // this launch: the newest file, and not the one
        // Check Engine's first moment came 5 s after the log's first line
        assertEquals(wanted, NoReportStop.logOf(game, at(day, "18:01:01")));
        assertEquals(game.resolve("logs/2026-12-09-2.log.gz"), NoReportStop.logOf(game, at(day, "17:58:51")));
        assertNull(NoReportStop.logOf(game, at(day, "12:00:00")), "no kept log began then");
        assertNull(NoReportStop.logOf(game, at(day, "18:00:50")), "6 s before the log's first line: another launch");
    }

    @Test
    void aLaunchAcrossMidnightStillFindsItsLog() {
        long started = at(LocalDate.of(2026, 12, 10), "00:00:04");
        assertEquals(6_000, NoReportStop.gap("[23:59:58] [main/INFO]: ModLauncher running", started));
        assertEquals(-1, NoReportStop.gap("[00:10:00] [main/INFO]: ModLauncher running", started));
        assertEquals(-1, NoReportStop.gap("no time here", started));
        assertEquals(4_000, NoReportStop.gap("[10Dec2026 00:00:00.120] [main/INFO] [x/]: ModLauncher running", started));
    }

    /** The launch before this one began at 14:16:20 and never got past loading; this launch begins a minute later. */
    private void stoppedThenThisLaunch(LocalDate day) {
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
    }

    @Test
    void theLaunchBeforeThisOneIsAnsweredFromItsOwnLog() throws IOException {
        LocalDate day = LocalDate.now();
        Path wanted = log(day + "-1.log.gz", ONE_MOD);
        log("latest.log", CLOSED_NORMALLY.replace("[17:5", "[14:1"));
        stoppedThenThisLaunch(day);
        NoReportStop.Answer a = NoReportStop.lastLaunch(game, ce());
        assertNotNull(a);
        assertEquals(wanted, a.log());
        assertEquals("demolib", a.modId());
    }

    @Test
    void aLaunchThatGotInOrLeftACrashReportIsNotAnswered() throws IOException {
        LocalDate day = LocalDate.now();
        log(day + "-1.log.gz", ONE_MOD);
        assertNull(NoReportStop.lastLaunch(game, ce()), "no launch written down");
        LaunchRecord.begin(ce(), at(day, "14:16:20"));
        assertNull(NoReportStop.lastLaunch(game, ce()), "only this launch is known: there is none before it");
        // it reached the title screen (a non-fatal patch line may be in any log)
        LaunchRecord.reached(ce(), LaunchRecord.TITLE);
        LaunchRecord.begin(ce(), at(day, "14:17:33"));
        assertNull(NoReportStop.lastLaunch(game, ce()), "the launch got in");
        // it stopped while loading, but wrote a crash report: Crash Help answers that
        Files.delete(ce().resolve(LaunchRecord.FILE));
        stoppedThenThisLaunch(day);
        assertNotNull(NoReportStop.lastLaunch(game, ce()));
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path crash = Files.writeString(reports.resolve("crash-2026-12-11_14.16.32-fml.txt"), "---- Minecraft Crash Report ----\n");
        Files.setLastModifiedTime(crash, java.nio.file.attribute.FileTime.fromMillis(at(day, "14:16:32")));
        assertNull(NoReportStop.lastLaunch(game, ce()), "that launch left a crash report");
    }

    @Test
    void theModIsNamedByTheJarThatHoldsThePatchFile() throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        // the patch file's own name says "demolib"; the jar that ships it is Demo Machines
        TestJars.neoMod("demomachines", "2.0", null).with("demolib.mixins.json", "{}").writeTo(mods, "demomachines-2.0.jar");
        TestJars.neoMod("other", "1.0", null).writeTo(mods, "other-1.0.jar");
        PackSnapshot pack = new PackSnapshot("2026-12-11T14:16", "1.20.1", "47.4.0", Map.of(
                "demomachines", new PackSnapshot.Entry("Demo Machines", "2.0", "demomachines-2.0.jar"),
                "other", new PackSnapshot.Entry("Other", "1.0", "other-1.0.jar"),
                "demoattributes", new PackSnapshot.Entry("Demo Attributes", "1.0", "attr-1.0.jar")));
        assertEquals("Demo Machines", NoReportStop.modName(mods, pack, "demolib.mixins.json", "demolib"));
        // no jar at the top level holds it (packed inside another jar): the scan's name for the id
        assertEquals("Demo Attributes", NoReportStop.modName(mods, pack, "demoattributes.mixins.json", "demoattributes"));
        // nothing known: the id from the file's name, said as it is
        assertEquals("mystery", NoReportStop.modName(mods, pack, "mystery.mixins.json", "mystery"));
        assertEquals("mystery", NoReportStop.modName(null, null, "mystery.mixins.json", "mystery"));
    }
}
