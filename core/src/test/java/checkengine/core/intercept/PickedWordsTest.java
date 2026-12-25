package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.scan.Changes;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.StartLog;
import checkengine.core.text.Lang;
import checkengine.core.ui.kit.Card;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** 0.31.4, the words that were picked: E6, E9, E13, E14, E15, E27, E28. */
class PickedWordsTest {
    private static final List<String> SCREENS = List.of("../mod/src/main/java/checkengine/client/",
            "../mod-26/src/main/java/checkengine/client/", "../forge-mod/src/main/java/checkengine/forge/client/");
    private static final Pattern ENTRY = Pattern.compile("\"([^\"]+)\": \"((?:[^\"\\\\]|\\\\.)*)\"");

    private static String game() throws Exception {
        return Files.readString(Path.of("../mod/src/main/resources/assets/checkengine/lang/en_us.json"), StandardCharsets.UTF_8);
    }

    private static String gameText(String key) throws Exception {
        Matcher m = Pattern.compile(Pattern.quote("\"" + key + "\": \"") + "((?:[^\"\\\\]|\\\\.)*)\"").matcher(game());
        return m.find() ? m.group(1) : null;
    }

    private static String text(Page page) {
        StringBuilder sb = new StringBuilder();
        page.sections().forEach(s -> s.lines().forEach(l -> sb.append(l.text()).append('\n')));
        return sb.toString();
    }

    private static Page page(LaunchIntercept.Message m) {
        return Popup.mainPage(m, new PackInfo("Demo Realms", null), new AtomicReference<>(LaunchIntercept.Choice.CONTINUE),
                null, () -> {}, () -> {});
    }

    /** E6: "Sure" stood right above "The cause is not known". */
    @Test
    void aStopWhileLoadingDoesNotSaySure() {
        LaunchIntercept.Message m = LaunchIntercept.stoppedLoading("Demo Lib", null, 1797048621272L, null, null, false);
        assertEquals("Demo Lib failed to load", m.answer().line());
        assertFalse(m.toText().contains("Sure"), m.toText());
        assertFalse(text(page(m)).contains("Sure"), text(page(m)));
        assertEquals("Sure: Demo Lib", new LaunchIntercept.CrashAnswer(Confidence.SURE, "Demo Lib").line(), "a crash still says it");
    }

    /** E9: the text says update first, the orange button starts the search: the search is for when that didn't help. */
    @Test
    void theSearchIsForWhenTheFixDidNotHelp() {
        LaunchIntercept.Message m = new LaunchIntercept.Message(LaunchIntercept.Level.MAY_FAIL, List.of("Crash in Demo Machines"),
                List.of(), List.of(), List.of("Update Demo Machines."), null)
                .withAnswer(new LaunchIntercept.CrashAnswer(Confidence.LIKELY, "Demo Machines"));
        assertFalse(text(page(m)).contains("Didn't help?"), "no search to offer");
        assertTrue(text(page(m.withStripMine(() -> {}, 12, () -> false))).contains("Didn't help? Find the Bad Mod"));
    }

    /** E13 */
    @Test
    void theRunningGameIsNotCalledFine() throws Exception {
        assertFalse(game().contains("this one is fine"));
        assertTrue(gameText("checkengine.crash.first_time").endsWith("This one is running, but it can crash again until you fix it."));
    }

    /** E14 */
    @Test
    void afterGoBackThePageSaysWhereTheUndoIsLater() throws Exception {
        assertEquals("You can also do this later: Modpack Health > Go back.", gameText("checkengine.goback.later"));
        for (String s : SCREENS) {
            String src = Files.readString(Path.of(s, "CrashDoctorScreen.java"), StandardCharsets.UTF_8);
            int page = src.indexOf("private static Screen wentBack(");
            assertTrue(src.indexOf("checkengine.goback.later", page) > page, s);
        }
    }

    private static StartLog.Box box(StartLog.Lamp lamp, int day) {
        return new StartLog.Box(lamp, LocalDateTime.of(2026, 12, day, 18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), 90_000);
    }

    /** E15: the header said "Crashed" above green ticks. It says both: this start is fine, and what happened before it. */
    @Test
    void healthSaysItStartedFineNowAndWhenItCrashed() {
        StartLog.Box good = box(StartLog.Lamp.WORKED, 17), crash = box(StartLog.Lamp.CRASHED, 18), now = box(StartLog.Lamp.WORKED, 19);
        long file = crash.at();
        assertEquals("Started fine now. Crashed once on 18 Dec", StartLog.crashedLine(List.of(good, crash, now), file));
        assertEquals("Started fine now. Crashed once on 18 Dec", StartLog.crashedLine(List.of(good, crash), file), "this start isn't in the list yet");
        assertEquals("Started fine now. Crashed twice, last on 18 Dec",
                StartLog.crashedLine(List.of(good, box(StartLog.Lamp.CRASHED, 17), crash, now), file));
        assertEquals("Started fine now. Crashed 3 times, last on 18 Dec", StartLog.crashedLine(List.of(good, box(StartLog.Lamp.CRASHED, 15),
                box(StartLog.Lamp.CRASHED, 16), crash, now), file));
        // not in the list, or the list is full of crashes: no number that could be wrong
        assertEquals("Started fine now. Last crash on 18 Dec", StartLog.crashedLine(List.of(good, now), file));
        assertEquals("Started fine now. Last crash on 18 Dec", StartLog.crashedLine(List.of(), file));
        assertEquals("Started fine now. Last crash on 18 Dec", StartLog.crashedLine(List.of(crash, now), file), "older starts may be gone");
    }

    @Test
    void healthUsesThatLineAndMarksTheNewestStart() throws Exception {
        for (String s : SCREENS) {
            String src = Files.readString(Path.of(s, "HubScreen.java"), StandardCharsets.UTF_8);
            assertTrue(src.contains("StartLog.crashedLine("), s);
            assertFalse(src.contains("checkengine.health.state.crashed"), s);
        }
        assertTrue(new Card.Lamps("Last 2 starts", List.of(Card.LampKind.WORKED, Card.LampKind.WORKED)).newestMarked());
        assertTrue(gameText("checkengine.health.help.2").contains("newest"));
    }

    /** E27: one name for one button. "Load anyway" stays: it warns. */
    @Test
    void goBackHasOneNameOnEveryButton() throws Exception {
        assertEquals("Go back", gameText("checkengine.crash.go_back"));
        assertEquals("Go back", LaunchIntercept.t("go_back"));
        assertFalse(LaunchIntercept.t("safe_start.fix").contains("Go back to when it worked"));
        assertFalse(game().contains("\"Go back to when it worked\""));
        assertEquals("Load anyway", LaunchIntercept.t("load_anyway"));
    }

    /** E28: words for the signs, and versions in them are still not taken for addresses. */
    @Test
    void theListOfChangesUsesWords() {
        Changes changes = new Changes("2026-12-11T14:00", List.of(
                new Changes.Change(Changes.Type.ADDED, "a", "Demo Lib", null, "1.0.0.57", "a.jar"),
                new Changes.Change(Changes.Type.REMOVED, "b", "Demo Pipes", "3.1", null, "b.jar"),
                new Changes.Change(Changes.Type.UPDATED, "c", "Demo Gears", "1.0.0.57", "1.0.0.60", "c.jar"),
                new Changes.Change(Changes.Type.UPDATED, "d", "Demo Tools", "2.0", "1.0", "d.jar"),
                new Changes.Change(Changes.Type.CONFIG, null, "config/demo.toml", null, "changed", null)));
        List<String> lines = LaunchIntercept.changedLines(changes);
        assertEquals(List.of("New: Demo Lib 1.0.0.57", "Removed: Demo Pipes 3.1", "Updated: Demo Gears 1.0.0.57 \u2192 1.0.0.60",
                "Older version: Demo Tools 2.0 \u2192 1.0", "Changed: config/demo.toml"), lines);
        HelpBundle.Redactor r = new HelpBundle.Redactor("C:/Users/Alex");
        for (String l : lines) assertEquals(l, r.apply(l));
        for (String l : List.of("New: server at 203.0.113.7", "New: 203.0.113.7", "Updated: Demo 203.0.113.7:25565")) {
            assertFalse(r.apply(l).contains("203.0.113.7"), l);
        }
    }

    /** E28: "mod settings" for "config" in the window's and the game's sentences. Names, buttons of others and paths stay. */
    @Test
    void sentencesSayModSettings() throws Exception {
        assertEquals("Mods and mod settings", gameText("checkengine.goback.both"));
        List<String> left = new ArrayList<>();
        String core = Files.readString(Path.of("src/main/resources/checkengine/text/en_us.json"), StandardCharsets.UTF_8);
        for (String file : List.of(core, game())) {
            Matcher m = ENTRY.matcher(file);
            while (m.find()) {
                if (m.group(2).startsWith("@")) continue;
                String t = m.group(2).replaceAll("(?i)find the bad config|bad config found|undo config changes", "").replace("Mods > Check Engine > Config", "")
                        .replaceAll("[\\w./-]*config[\\w-]*[/.][\\w./<>-]*|checkengine/config-[\\w<>-]+", "");
                if (Pattern.compile("(?i)\\bconfigs?\\b").matcher(t).find()) left.add(m.group(1) + ": " + m.group(2));
            }
        }
        assertEquals(List.of(), left);
    }
}
