package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27 item 2, what the window before loading says after a launch that stopped while loading with no crash report.
 * The wording rule: the mod the log names is the one that broke, not the cause. Never "remove", never a clash
 * unless the log names both. The label is on the claim: failed to load is Sure, the cause is not known. What changed since the last start that worked is a fact, not
 * blame; nothing changed = Find the Bad Mod.
 */
class StoppedLoadingTest {
    @TempDir
    Path game;
    Path mods;

    private static final String ONE_MOD = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:16:32] [pool-4-thread-1/FATAL]: Mixin apply failed demolib.mixins.json:common.ItemStackMixin -> net.minecraft.world.item.ItemStack: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException Variable modifier target for net/minecraft/world/item/ItemStack::demolib$getTooltip was removed by another injector
            [14:16:32] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
            """;

    private static final String BOTH_NAMED = """
            [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
            [14:16:31] [main/WARN]: @Redirect conflict. Skipping demogrease-common.mixins.json:PlayerEntityMixin->@Redirect::redirectDamage(F)Z with priority 1000, already redirected by demoattributes.mixins.json:PlayerMixin->@Redirect::handleDamage(F)Z with priority 1000
            [14:16:32] [main/INFO]: [java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: Redirector redirectDamage(F)Z in demogrease-common.mixins.json:PlayerEntityMixin failed injection check, (0/1) succeeded.
            """;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private static long today(String time) {
        return LocalDateTime.of(LocalDate.now(), LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static PackSnapshot pack(boolean withNewMod) {
        Map<String, PackSnapshot.Entry> m = new TreeMap<>();
        m.put("demolib", new PackSnapshot.Entry("Demo Lib", "1.0", "demolib-1.0.jar"));
        m.put("demogrease", new PackSnapshot.Entry("Demo Grease", "1.0", "demogrease-1.0.jar"));
        m.put("demoattributes", new PackSnapshot.Entry("Demo Attributes", "1.0", "demoattributes-1.0.jar"));
        if (withNewMod) m.put("demodungeons", new PackSnapshot.Entry("Demo Dungeons", "3.1", "demodungeons-3.1.jar"));
        return new PackSnapshot("2026-12-11T14:00", "1.20.1", "47.4.0", m);
    }

    @BeforeEach
    void aModpack() throws IOException {
        mods = Files.createDirectories(game.resolve("mods"));
        TestJars.neoMod("demolib", "1.0", null).with("demolib.mixins.json", "{}").writeTo(mods, "demolib-1.0.jar");
        TestJars.neoMod("demogrease", "1.0", null).with("demogrease-common.mixins.json", "{}").writeTo(mods, "demogrease-1.0.jar");
        TestJars.neoMod("demoattributes", "1.0", null).with("demoattributes.mixins.json", "{}").writeTo(mods, "demoattributes-1.0.jar");
        Files.createDirectories(ce());
    }

    /** The launch before this one: the same mods, began 14:16:20, never got past loading, left this log. */
    private void stopped(String log, PackSnapshot then) throws IOException {
        Path logs = Files.createDirectories(game.resolve("logs"));
        Files.writeString(logs.resolve("latest.log"), log);
        then.save(ce(), LaunchIntercept.LAST_LAUNCH_FILE, today("14:16:20"));
        LaunchRecord.begin(ce(), today("14:16:20"));
    }

    @Test
    void oneModNamedIsNotBlamedAndWhatChangedIsListedAsAFact() throws IOException {
        pack(false).save(ce(), PackSnapshot.FILE, today("09:00:00")); // the last start that worked: before Demo Dungeons
        stopped(ONE_MOD, pack(true));
        Message m = LaunchIntercept.repeatCrash(game, ce(), pack(true));
        assertNotNull(m, "the log has a fatal patch line");
        assertEquals(Level.STOPPED, m.level());
        String text = m.toText();
        assertTrue(text.startsWith("THE GAME STOPPED WHILE LOADING"), text);
        assertEquals("The cause is not known. It may be Demo Lib itself or another mod.", m.problems().get(0));
        assertEquals(CrashTranslator.Confidence.SURE, m.answer().confidence(), "the log says it failed to load");
        assertEquals("Sure: Demo Lib failed to load", m.answer().line());
        assertTrue(m.details().get(0).contains("stopped while loading and left no crash report"), m.details().toString());
        assertEquals(1, m.changed().size(), m.changed().toString());
        assertTrue(m.changed().get(0).startsWith("+ Demo Dungeons"), m.changed().toString());
        assertTrue(m.fixes().isEmpty(), "what changed is the next step: " + m.fixes());
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        assertFalse(lower.contains("remove"), text);
        assertFalse(lower.contains("two mods") || lower.contains("both change"), "no clash: the log names one mod. " + text);
        assertFalse(lower.contains("demo dungeons caused") || lower.contains("because of"), text);
        assertFalse(text.contains("Demo Grease") || text.contains("Demo Attributes"), "no second mod is named. " + text);
        assertNotNull(m.stripMine(), "the search is offered");
        // "Show full error" opens the answer with the log line it came from
        String saved = Files.readString(ce().resolve(LaunchIntercept.STOP_FILE));
        assertTrue(saved.contains("Mixin apply failed demolib.mixins.json"), saved);
    }

    @Test
    void nothingChangedPointsToTheSearch() throws IOException {
        pack(false).save(ce(), PackSnapshot.FILE, today("09:00:00"));
        stopped(ONE_MOD, pack(false));
        Message m = LaunchIntercept.repeatCrash(game, ce(), pack(false));
        assertNotNull(m);
        assertTrue(m.changed().isEmpty(), m.changed().toString());
        assertEquals(1, m.fixes().size());
        assertTrue(m.fixes().get(0).startsWith("Nothing changed since the game last started fine."), m.fixes().get(0));
        assertTrue(m.fixes().get(0).contains("Find the Bad Mod"), m.fixes().get(0));
        assertFalse(m.toText().toLowerCase(java.util.Locale.ROOT).contains("remove"), m.toText());
    }

    @Test
    void bothAreNamedWhenTheLogNamesBothAndNeitherIsCalledTheCause() throws IOException {
        pack(false).save(ce(), PackSnapshot.FILE, today("09:00:00"));
        stopped(BOTH_NAMED, pack(false));
        Message m = LaunchIntercept.repeatCrash(game, ce(), pack(false));
        assertNotNull(m);
        assertEquals("Demo Grease and Demo Attributes both change the same game code. Which one is at fault is not known.",
                m.problems().get(0));
        assertEquals("Sure: Demo Grease failed to load", m.answer().line());
        String lower = m.toText().toLowerCase(java.util.Locale.ROOT);
        assertFalse(lower.contains("remove"), m.toText());
        assertFalse(lower.contains("cause of") || lower.contains("caused by") || lower.contains("is the cause"), m.toText());
    }

    @Test
    void aLogWithNoFatalLineSaysNothing() throws IOException {
        pack(false).save(ce(), PackSnapshot.FILE, today("09:00:00"));
        stopped("""
                [14:16:14] [main/INFO]: ModLauncher running: args [--username, Steve99, --version, forge-47.4.0]
                [14:16:18] [main/INFO]: Found mod file forge-universal.jar of type MOD with provider MinecraftLocator
                """, pack(false));
        Message m = LaunchIntercept.repeatCrash(game, ce(), pack(false));
        assertNotNull(m, "0.28: a stop while loading is said every time");
        assertEquals(Level.STOPPED, m.level());
        assertTrue(m.toText().contains("stopped suddenly (started ") && m.toText().contains(") while loading"), m.toText());
        assertFalse(m.toText().contains("Demo Lib") || m.toText().contains("Demo Grease") || m.toText().contains("Demo Attributes"),
                "no mod is named: " + m.toText());
        assertNull(m.stripMine(), "no search is offered");

        stopped("[14:16:14] [main/INFO]: ModLauncher running\n", pack(false)); // it stops again, and this time the note is there
        Files.writeString(ce().resolve(checkengine.core.scan.GoodLaunch.SESSION_END), Long.toString(today("14:16:50")));
        assertNull(LaunchIntercept.repeatCrash(game, ce(), pack(false)), "the player or the launcher closed it: the exit note says so");
    }

    @Test
    void modsChangedSinceThatLaunchSaysNothing() throws IOException {
        // the player took a mod out after the stop: "it will stop again" is no longer known
        stopped(ONE_MOD, pack(true));
        assertNull(LaunchIntercept.repeatCrash(game, ce(), pack(false)));
    }

    @Test
    void itHasItsOwnFaultCode() throws IOException {
        Message m = LaunchIntercept.stoppedLoading("Demo Lib", null, today("14:16:20"), null, null, true);
        assertEquals("CE-15", Popup.faultCode(m));
        assertNotNull(checkengine.core.text.Lang.get("window.label.CE-15"));
        assertTrue(checkengine.core.text.Lang.get("window.code.CE-15").startsWith("CE-15, stopped while loading"));
    }
}
