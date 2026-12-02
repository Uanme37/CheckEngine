package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.GoBackOffer;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.StartupTimes;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JDialog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Closing the window before loading: its X and Esc both mean "load the game as it is", the same as Load anyway. Neither
 * ever means Quit; only the Quit button does. The windows here are built but never shown.
 */
class WindowCloseTest {
    private static final PackInfo PACK = new PackInfo("Demo Realms", null);

    @TempDir
    Path tmp;

    @AfterEach
    void forgetTheWindow() {
        System.clearProperty(StartupTimes.WINDOW_OPEN_PROPERTY);
    }

    private static Message wontStart() {
        return new Message(Level.WILL_FAIL, List.of("Demo Machines needs Demo Lib, which isn't in the modpack"),
                List.of("3 mods can't load without it."), List.of(), List.of("Install Demo Lib 2.0 or newer."), Path.of("report.txt"));
    }

    private static Popup.CardPanel panel(JDialog d) {
        return (Popup.CardPanel) d.getContentPane();
    }

    private static void pressX(JDialog d) {
        d.dispatchEvent(new WindowEvent(d, WindowEvent.WINDOW_CLOSING));
    }

    private static void pressEsc(JDialog d) {
        panel(d).getActionMap().get("ce:ESCAPE").actionPerformed(null);
    }

    private static void press(JDialog d, String label) {
        for (Page.Action a : panel(d).page().actions()) {
            if (a.label().equals(label)) {
                a.run().run();
                return;
            }
        }
        throw new AssertionError("no button '" + label + "' on " + panel(d).page().headline());
    }

    @Test
    void theXAndEscBothLoadTheGameLikeLoadAnyway() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        for (String how : List.of("X", "Esc", "Load anyway")) {
            Popup.Opened o = Popup.open(wontStart(), null, PACK, null);
            if (how.equals("X")) pressX(o.dialog());
            else if (how.equals("Esc")) pressEsc(o.dialog());
            else press(o.dialog(), "Load anyway");
            assertFalse(o.dialog().isDisplayable(), how + " closes the window");
            assertEquals(Choice.CONTINUE, o.choice().get(), how + " loads the game");
        }
        Popup.Opened o = Popup.open(wontStart(), null, PACK, null);
        press(o.dialog(), "Quit");
        assertEquals(Choice.QUIT, o.choice().get(), "only the Quit button quits");
        assertFalse(o.dialog().isDisplayable());
    }

    @Test
    void theSameOnTheMemoryPage() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SetupCheck.Warning w = new SetupCheck.Warning("ignore_memory", "CE-08", LaunchIntercept.t("memory.sub", "4 GB", "8 GB"),
                LaunchIntercept.t("memory.title"), LaunchIntercept.t("memory.panel"),
                LaunchIntercept.t("memory.problem.estimate", 128),
                LaunchIntercept.t("memory.detail", 128, "4 GB"), LaunchIntercept.t("memory.fix", "8 GB"), null, true);
        Path folder = tmp.resolve("checkengine");
        for (String how : List.of("X", "Esc")) {
            Popup.Opened o = Popup.openSetting(w, null, folder);
            if (how.equals("X")) pressX(o.dialog());
            else pressEsc(o.dialog());
            assertFalse(o.dialog().isDisplayable(), how + " closes the window");
            assertEquals(Choice.CONTINUE, o.choice().get(), how + " loads the game");
            assertFalse(SetupCheck.ignored(folder, "ignore_memory"), how + " is not Don't ask again");
        }
    }

    /** On a side page Esc is Cancel (back to the main page); the X still closes the window and loads the game. */
    @Test
    void escOnASidePageGoesBackAndTheXStillLoads() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Message m = WindowPicturesTest.crashAgainMessage().withStripMine(() -> { }, 128, () -> false);
        Popup.Opened o = Popup.open(m, null, PACK, null);
        String main = panel(o.dialog()).page().headline();
        press(o.dialog(), LaunchIntercept.t("find_mod"));
        assertEquals(LaunchIntercept.t("find_mod"), panel(o.dialog()).page().headline());
        pressEsc(o.dialog());
        assertTrue(o.dialog().isDisplayable(), "Esc on a side page keeps the window");
        assertEquals(main, panel(o.dialog()).page().headline());
        press(o.dialog(), LaunchIntercept.t("find_mod"));
        pressX(o.dialog());
        assertFalse(o.dialog().isDisplayable());
        assertEquals(Choice.CONTINUE, o.choice().get(), "nothing was started, the game loads");
    }

    /** The one page whose only button is Quit: Esc and the X still don't quit. */
    @Test
    void escNeverQuitsEvenWhereQuitIsTheOnlyButton() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Message m = wontStart().withGoBack(List.of("Demo Realms last worked 29 Nov 12:00", "Demo Lib goes back to 2.1.0"),
                new GoBackOffer("Last worked 29 Nov 12:00", false, false, configs -> {
                    throw new RuntimeException(new java.io.IOException("demo-machines-2.0.jar is open in another program"));
                }));
        for (String how : List.of("X", "Esc")) {
            Popup.Opened o = Popup.open(m, null, PACK, null);
            Popup.goBackAction("Go back", true, m, o.choice(), o.frame()).run().run();
            assertEquals(List.of("Quit"), panel(o.dialog()).page().actions().stream().map(Page.Action::label).toList());
            if (how.equals("X")) pressX(o.dialog());
            else pressEsc(o.dialog());
            assertFalse(o.dialog().isDisplayable(), how + " closes the window");
            assertEquals(Choice.CONTINUE, o.choice().get(), how + " never quits");
        }
    }

    /** However long a window stands open is noted, so the startup report leaves it out. */
    @Test
    void theTimeAWindowIsOpenIsNoted() throws Exception {
        assertEquals(0, StartupTimes.windowOpenMs());
        assertEquals(Choice.CONTINUE, LaunchIntercept.whileOpen(() -> {
            Thread.sleep(120);
            return Choice.CONTINUE;
        }));
        long first = StartupTimes.windowOpenMs();
        assertTrue(first >= 100 && first < 5_000, "noted " + first + " ms");
        try {
            LaunchIntercept.whileOpen(() -> {
                Thread.sleep(60);
                throw new IllegalStateException("no screen");
            });
        } catch (IllegalStateException expected) {
            // a window that failed still used up its time
        }
        assertTrue(StartupTimes.windowOpenMs() >= first + 50, "a second window adds to the first");
    }
}
