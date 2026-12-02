package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.GoBackOffer;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.PackInfo;
import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Overlaps;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * No part of any window page runs into another: text on text, text on a lamp, text half over a button, or anything
 * past the card's edge. The window is laid out on 427 x 240 kit pixels at every screen size (1280 x 720, 1920 x 1080
 * and 2560 x 1440 only change how big a kit pixel is), and on 320 x 240 as the smallest a card must fit.
 */
class WindowOverlapTest {
    /** Kit-pixel sizes: the smallest, and the window's own (which is what every screen size draws). */
    static final int[][] SIZES = {{320, 240}, {427, 240}};
    private static final Runnable NOTHING = () -> { };
    private static final AtomicReference<Choice> CHOICE = new AtomicReference<>(Choice.CONTINUE);

    /** Measures text as the window does with these letters, one kit pixel at a time. */
    static Canvas measure(Letters letters) {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        return new AwtCanvas(img.createGraphics(), letters, 1);
    }

    /** Every page, measured with one set of letters: the overlaps found, each with the letters' and the page's name. */
    private static List<String> overlaps(String which, Letters letters) {
        Canvas measure = measure(letters);
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, Page> e : pages().entrySet()) {
            Page page = e.getValue();
            // letters are 9 kit pixels tall with the descenders
            for (String c : Overlaps.check(measure, 9, (tab, dropped) -> PageCard.spec(page), 1, SIZES)) {
                found.add(which + ": " + e.getKey() + ", " + c);
            }
        }
        return found;
    }

    private static Message failing(Level level, String problem, String... details) {
        return new Message(level, List.of(problem), List.of(details), List.of(), List.of(
                "Install Demo Lib 2.0 or newer (for NeoForge 1.21.1)."), Path.of("report.txt"));
    }

    /** Every page the window can show, with made-up data. */
    static Map<String, Page> pages() {
        PackInfo pack = new PackInfo("Demo Realms", null);
        Map<String, Page> pages = new LinkedHashMap<>();
        pages.put("won't start", WindowPicturesTest.wontStart());
        pages.put("will likely crash again", WindowPicturesTest.crashAgain());
        pages.put("not enough memory", WindowPicturesTest.lowMemory());
        SetupCheck.Warning java = new SetupCheck.Warning("ignore_java", "CE-07", LaunchIntercept.t("label.CE-07"),
                LaunchIntercept.t("java.title", 25), LaunchIntercept.t("java.panel"), LaunchIntercept.t("java.problem", 21, 25),
                LaunchIntercept.t("java.detail"), LaunchIntercept.t("java.fix", LaunchIntercept.t("steps.curseforge.java") + " > Java 21."),
                null, false);
        pages.put("java version", Popup.settingPage(java, CHOICE, null, NOTHING));
        Message changed = new Message(Level.WILL_FAIL, List.of("Demo Machines needs Demo Lib, which isn't in the modpack"),
                List.of("3 mods can't load without it."), List.of("↓ Demo Lib 2.1.0 → 2.0.4", "~ Demo Gadgets 1.0 → 1.1", "+ Demo Pipes 3.2"),
                List.of("Install Demo Lib 2.0 or newer.", "Or remove Demo Machines."), Path.of("report.txt"))
                .withChangedSince("29 Nov 12:00")
                .withGoBack(List.of("Demo Realms last worked 29 Nov 12:00", "Demo Lib goes back to 2.1.0", "Demo Pipes is switched off",
                        "Can't keep your edit to demo-machines.toml"), new GoBackOffer("Last worked 29 Nov 12:00", true, false, b -> { }));
        pages.put("won't start, changed and fixes", Popup.mainPage(changed, pack, CHOICE, null, NOTHING, NOTHING));
        Message locked = WindowPicturesTest.crashAgainMessage().withStripMine(NOTHING, 128, () -> true);
        pages.put("find the bad mod", Popup.stripMinePage(locked, false, CHOICE, null, NOTHING));
        pages.put("find the bad mod, still locked", Popup.stripMinePage(locked, true, CHOICE, null, NOTHING));
        Message configs = WindowPicturesTest.crashAgainMessage().withStripMine(NOTHING, 12, () -> false, true);
        pages.put("find the bad config", Popup.findConfigPage(configs, CHOICE, null, NOTHING));
        pages.put("go back", Popup.goBackPage(changed, CHOICE, null, NOTHING));
        pages.put("couldn't go back", Popup.goBackFailedPage(new RuntimeException(new java.io.IOException(
                "demo-machines-2.0.jar is open in another program")), NOTHING));
        pages.put("bad mod found", Popup.mainPage(failing(Level.FOUND, LaunchIntercept.t("result.causes", "Demo Machines"),
                LaunchIntercept.t("result.rounds.many", 7), LaunchIntercept.t("result.mods_back")), pack, CHOICE, null, NOTHING, NOTHING));
        pages.put("one of these", Popup.mainPage(failing(Level.NARROWED, LaunchIntercept.t("result.one_of", "Demo Machines, Demo Lib"),
                LaunchIntercept.t("result.stuck.fix")), pack, CHOICE, null, NOTHING, NOTHING));
        pages.put("couldn't finish the search", Popup.mainPage(failing(Level.GAVE_UP, LaunchIntercept.t("result.gaveup.1"),
                LaunchIntercept.t("result.gaveup.2")), pack, CHOICE, null, NOTHING, NOTHING));
        pages.put("what is this", Popup.helpPage(WindowPicturesTest.wontStart(), pack, null, NOTHING));
        pages.put("copied for help", Popup.copiedPage(Popup.copyText(WindowPicturesTest.wontStart()), NOTHING));
        return pages;
    }

    /** With the fallback: ordinary system letters, whose widths differ from the game's. */
    @Test
    void noPartOfAnyWindowPageRunsIntoAnotherWithSystemLetters() {
        List<String> found = overlaps("system letters", Letters.plain(1));
        assertTrue(found.isEmpty(), found.size() + " overlaps:\n" + String.join("\n", found));
    }

    /** With the game's own letters, read from a Minecraft file on this PC (skipped where there is none). */
    @Test
    void noPartOfAnyWindowPageRunsIntoAnotherWithTheGamesLetters() {
        Letters game = WindowPicturesTest.gameLetters(1);
        org.junit.jupiter.api.Assumptions.assumeTrue(game != null, "no Minecraft file with the game's letters on this PC");
        List<String> found = overlaps("the game's letters", game);
        assertTrue(found.isEmpty(), found.size() + " overlaps:\n" + String.join("\n", found));
    }
}
