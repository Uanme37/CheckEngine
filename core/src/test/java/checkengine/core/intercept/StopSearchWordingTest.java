package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.strip.StripMine;
import checkengine.core.ui.kit.Card;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Seen in the 0.27 test round: after a launch that stopped with no crash report, BAD MOD FOUND said "<jar file> causes
 * the crash" and "The crash: The cause is not known...", and the window put a green tick next to "Sure" on a failure.
 */
class StopSearchWordingTest {
    @TempDir
    Path game;

    private Path modsWithTheFoundMod() throws IOException {
        Path mods = Files.createDirectories(game.resolve("mods"));
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demodungeons", "3.8.0", null)
                .replace("displayName = \"Demodungeons\"", "displayName = \"Demo Dungeons\""))
                .writeTo(mods, "demo_dungeons-forge-3.8.0+1.20.1.jar");
        TestJars.jar().with("META-INF/mods.toml", TestJars.modsToml("demolib", "1.0", null)).writeTo(mods, "demolib-1.0.jar");
        return mods;
    }

    private static StripMine.State found(String whatTheSearchIsFor) {
        return new StripMine.State(whatTheSearchIsFor, true, StripMine.Status.FOUND, 3,
                List.of("demo_dungeons-forge-3.8.0+1.20.1.jar"), List.of(), List.of(), 0, 2, List.of(), List.of(), 0,
                List.of(), false);
    }

    @Test
    void afterAStopTheResultNamesTheModAndNeverSaysCrash() throws IOException {
        Path mods = modsWithTheFoundMod();
        Message m = LaunchIntercept.stripMineResult(found("Demo Lib failed to load"), null, mods, true);
        assertEquals("Demo Dungeons stops the game from loading", m.problems().get(0));
        assertEquals("What the log said: Demo Lib failed to load", m.details().get(0));
        assertEquals("Quit and fix it switches off Demo Dungeons (renamed to .disabled, not deleted).", m.fixes().get(0));
        assertEquals("Or update it, or send the game's log to its author.", m.fixes().get(1));
        String text = m.toText();
        assertFalse(text.toLowerCase(Locale.ROOT).contains("crash"), text);
        assertFalse(text.contains(".jar"), "the mod's name, not its file: " + text);
    }

    @Test
    void afterACrashTheResultStillSaysCrashAndNamesTheMod() throws IOException {
        Path mods = modsWithTheFoundMod();
        Message m = LaunchIntercept.stripMineResult(found("Demo Lib crashed while loading"), null, mods, false);
        assertEquals("Demo Dungeons causes the crash", m.problems().get(0));
        assertEquals("The crash: Demo Lib crashed while loading", m.details().get(0));
    }

    @Test
    void theMarkForASearchAfterAStopGoesWhenTheSearchIsCleared() throws IOException {
        Path ce = Files.createDirectories(game.resolve("checkengine"));
        assertFalse(StripMine.afterStop(ce));
        StripMine.markAfterStop(ce);
        assertTrue(StripMine.afterStop(ce));
        StripMine.clear(ce);
        assertFalse(StripMine.afterStop(ce));
    }

    @Test
    void sureAboutAFailureHasNoGreenTick() {
        Message m = LaunchIntercept.stoppedLoading("Demo Lib", null, 1797048621272L, null, null, false);
        Page page = Popup.mainPage(m, new checkengine.core.scan.PackInfo("Demo Realms", null),
                new AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> {}, () -> {});
        Card.Lamp answer = (Card.Lamp) PageCard.spec(page).tabs().get(0).body().stream()
                .filter(b -> b instanceof Card.Lamp).findFirst().orElseThrow();
        assertEquals(Card.LampKind.CRASHED, answer.lamp());
        assertEquals("Sure: ", answer.parts()[0]);
        assertEquals("Demo Lib failed to load", answer.parts()[2]);
    }

    @Test
    void theSearchPageAfterAStopNeverSaysCrash() {
        Message stop = LaunchIntercept.stoppedLoading("Demo Lib", null, 1797048621272L, null, null, true)
                .withStripMine(() -> {}, 128, () -> false);
        Page page = Popup.stripMinePage(stop, false, new AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> {});
        assertEquals("Finds the mod that stops the game from loading, round by round", page.subline());
        StringBuilder all = new StringBuilder(page.subline());
        page.sections().forEach(sec -> sec.lines().forEach(l -> all.append('\n').append(l.text())));
        assertTrue(all.toString().contains("It stops again: the bad mod is still on. It loads: it's in the half that was off."), all.toString());
        assertFalse(all.toString().toLowerCase(Locale.ROOT).contains("crash"), all.toString());
        // after a crash the page is as it was
        Message crash = WindowPicturesTest.crashAgainMessage().withStripMine(() -> {}, 128, () -> false);
        assertEquals("Finds the mod behind this crash, round by round",
                Popup.stripMinePage(crash, false, new AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> {}).subline());
    }

    @Test
    void aSureCrashAnswerHasNoGreenTickAnywhere() {
        Card.Lamp sure = (Card.Lamp) checkengine.core.ui.Answer.lamp(checkengine.core.crash.CrashTranslator.Confidence.SURE, "Sure", "Demo Machines");
        assertEquals(Card.LampKind.CRASHED, sure.lamp());
        Card.Lamp likely = (Card.Lamp) checkengine.core.ui.Answer.lamp(checkengine.core.crash.CrashTranslator.Confidence.LIKELY, "Likely", "Demo Machines");
        assertEquals(Card.LampKind.WARNING, likely.lamp());
    }
}
