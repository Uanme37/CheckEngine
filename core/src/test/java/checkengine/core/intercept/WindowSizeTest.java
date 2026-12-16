package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.PackInfo;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.awt.Dimension;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Every page of the window before loading is the same size, with its buttons in the same place (0.30). */
class WindowSizeTest {
    private static final Runnable NOTHING = () -> { };

    private static Page main(Message m) {
        return Popup.mainPage(m, new PackInfo("Demo Realms", null), new AtomicReference<>(Choice.CONTINUE), null, NOTHING, NOTHING);
    }

    private static Page setting(String code, String label, String text) {
        return Popup.settingPage(new SetupCheck.Warning("x", code, LaunchIntercept.t(label, "2.1 GB"), LaunchIntercept.t(text + ".title"),
                LaunchIntercept.t((text.startsWith("folder") ? "folder" : text) + ".panel"), LaunchIntercept.t(text + ".problem", "2.1 GB"),
                LaunchIntercept.t(text + ".detail"), LaunchIntercept.t(text + ".fix"), null, false), new AtomicReference<>(Choice.CONTINUE), null, NOTHING);
    }

    /** Every page of the overlap test, and the windows that one doesn't have: CE-09 for a settings file, CE-11 to CE-14. */
    static Map<String, Page> all() {
        Map<String, Page> p = new LinkedHashMap<>(WindowOverlapTest.pages());
        p.put("settings file", main(new Message(Level.MAY_FAIL, List.of("Broken settings file: demo-common.toml"),
                List.of(LaunchIntercept.t("repeat.when", "29 Nov 12:00")), List.of(),
                List.of(LaunchIntercept.t("config.copy", "config/demo-common.toml", "28 Nov", "demo-common.toml"),
                        LaunchIntercept.t("config.rename_instead.note", "Demo Machines")), Path.of("report.txt"))
                .withQuitFix(new LaunchIntercept.QuitFixes(NOTHING, LaunchIntercept.t("config.rename_instead"), NOTHING))));
        p.put("stopped while loading", main(LaunchIntercept.stoppedLoading("Demo Machines", null, 1_764_500_000_000L, null,
                Path.of("report.txt"), true).withStripMine(NOTHING, 128, () -> false)));
        p.put("failed starts", main(new Message(Level.SAFE_START, List.of(LaunchIntercept.t("safe_start.failed", 2, "29 Nov 12:00")),
                List.of(), List.of("+ Demo Pipes 3.2"), List.of(LaunchIntercept.t("safe_start.fix")), null)
                .withGoBack(List.of("Demo Pipes is switched off"), new LaunchIntercept.GoBackOffer("Last worked 29 Nov 12:00", true, false, b -> { }))));
        p.put("program files", setting("CE-13", "label.CE-13", "folder.program_files"));
        p.put("onedrive", setting("CE-13", "label.CE-13", "folder.onedrive"));
        p.put("disk", setting("CE-14", "disk.sub", "disk"));
        return p;
    }

    private static Dimension size(Page page, int screenW, int screenH) {
        int scale = Popup.scaleFor(screenW, screenH);
        return new Popup.CardPanel(page, true, Letters.plain(scale), scale, () -> { }, () -> { }, () -> { }).getPreferredSize();
    }

    @Test
    void everyPageIsOneSizeOnEveryScreen() {
        Map<String, Dimension> sizes = Map.of("1280x720", new Dimension(808, 464), "1366x768", new Dimension(808, 464),
                "1920x1080", new Dimension(1212, 696), "2560x1440", new Dimension(1212, 696),
                "3840x2160", new Dimension(1212, 696));
        sizes.forEach((screen, want) -> {
            int w = Integer.parseInt(screen.split("x")[0]), h = Integer.parseInt(screen.split("x")[1]);
            all().forEach((name, page) -> assertEquals(want, size(page, w, h), name + " on " + screen));
            assertTrue(want.width <= w * 0.9 && want.height <= h * 0.8, "room around it on " + screen);
        });
    }

    @Test
    void theButtonsAreAtTheBottomInTheSameOrder() {
        for (Map.Entry<String, Page> e : all().entrySet()) {
            Card.Laid laid = Card.layoutFull(WindowOverlapTest.measure(Letters.plain(1)), Popup.W, Popup.H, PageCard.spec(e.getValue()), 0);
            assertEquals(232, laid.card().h(), e.getKey());
            List<Kit.BarButton> bar = laid.bar().buttons();
            assertTrue(!bar.isEmpty(), e.getKey());
            for (Kit.BarButton b : bar) assertEquals(Kit.barY(laid.card()), b.box().y(), e.getKey() + ": " + b.label());
            // the one that leaves the page is always at the right edge; Quit is always the last
            Kit.BarButton last = bar.stream().max(java.util.Comparator.comparingInt(b -> b.box().right())).orElseThrow();
            assertEquals(laid.card().right() - Kit.MARGIN, last.box().right(), e.getKey());
            List<String> inOrder = bar.stream().sorted(java.util.Comparator.comparingInt(b -> b.box().x())).map(Kit.BarButton::label)
                    .collect(Collectors.toList());
            int quit = inOrder.indexOf(Popup.t("quit")), load = inOrder.indexOf(Popup.t("load_anyway"));
            if (quit >= 0) assertEquals(inOrder.size() - 1, quit, e.getKey() + ": " + inOrder);
            if (load >= 0 && quit >= 0) assertEquals(quit - 1, load, e.getKey() + ": " + inOrder);
        }
    }

    @Test
    void aLongPageScrollsAndAShortOneDoesNot() {
        Map<String, Page> pages = all();
        Card.Laid longPage = Card.layoutFull(WindowOverlapTest.measure(Letters.plain(1)), Popup.W, Popup.H, PageCard.spec(pages.get("go back")), 0);
        Card.Laid shortPage = Card.layoutFull(WindowOverlapTest.measure(Letters.plain(1)), Popup.W, Popup.H, PageCard.spec(pages.get("java version")), 0);
        assertTrue(longPage.body().maxScroll() > 0);
        assertEquals(0, shortPage.body().maxScroll());
    }
}
