package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The pages 0.31.4 adds or changes: the same size as every other, short enough not to scroll, drawn to build/window-pictures. */
class RoundPagesTest {
    private static final Runnable NOTHING = () -> { };
    @TempDir
    Path tmp;

    private static Message round(boolean configs) {
        return new Message(Level.ROUND, List.of(LaunchIntercept.t("round", 3, 8)), List.of(), List.of(), List.of(), null)
                .withStripMine(null, 0, null, configs).withQuitFix(new LaunchIntercept.StopSearch(List::of));
    }

    private static Page start(boolean stillLocked) {
        Message m = WindowPicturesTest.crashAgainMessage().withStripMine(NOTHING, 128, () -> true);
        return Popup.stripMinePage(m, stillLocked, new AtomicReference<>(Choice.CONTINUE), null, NOTHING);
    }

    private Map<String, Page> pages() throws Exception {
        AtomicReference<Choice> c = new AtomicReference<>(Choice.CONTINUE);
        Map<String, Page> p = new LinkedHashMap<>();
        p.put("round", Popup.roundPage(round(false), c, null, NOTHING));
        p.put("round-configs", Popup.roundPage(round(true), c, null, NOTHING));
        p.put("round-stop", Popup.stopPage(round(false), c, null, NOTHING));
        p.put("round-stop-configs", Popup.stopPage(round(true), c, null, NOTHING));
        Path game = Files.createDirectories(tmp.resolve("OneDrive/Demo"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{}");
        p.put("onedrive-curseforge", Popup.settingPage(SetupCheck.folder(game, Map.of()), c, null, NOTHING));
        return p;
    }

    @Test
    void theyLookLikeTheOthers() throws Exception {
        Map<String, Page> all = pages();
        all.put("find-locked", start(true));
        for (var e : all.entrySet()) {
            Letters game = WindowPicturesTest.gameLetters(2), letters = game != null ? game : Letters.plain(2);
            Popup.CardPanel panel = new Popup.CardPanel(e.getValue(), true, letters, 2, NOTHING, NOTHING, NOTHING);
            Dimension d = panel.getPreferredSize();
            assertEquals(new Dimension(808, 464), d, e.getKey());
            BufferedImage img = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setClip(0, 0, d.width, d.height);
            panel.setSize(d);
            panel.paint(g);
            g.dispose();
            File dir = new File("build/window-pictures");
            dir.mkdirs();
            ImageIO.write(img, "png", new File(dir, "0314-" + e.getKey() + ".png"));
        }
    }

    @Test
    void theRoundPagesDontScrollAndHaveOnlyTheirTwoButtons() throws Exception {
        for (var e : pages().entrySet()) {
            Card.Laid laid = Card.layoutFull(WindowOverlapTest.measure(Letters.plain(1)), Popup.W, Popup.H, PageCard.spec(e.getValue()), 0);
            assertEquals(0, laid.body().maxScroll(), e.getKey());
            if (!e.getKey().equals("round")) continue;
            assertEquals(List.of("Stop", "Continue"), laid.bar().buttons().stream()
                    .sorted(java.util.Comparator.comparingInt(b -> b.box().x())).map(Kit.BarButton::label).toList());
        }
    }

    @Test
    void theWorldLineAndStillLockedComeFirst() {
        List<Page.Section> s = start(true).sections();
        assertEquals(LaunchIntercept.t("unlock.still"), s.get(0).lines().get(0).text());
        assertEquals(Page.Style.RED, s.get(0).lines().get(0).style());
        assertEquals(LaunchIntercept.t("find.world.1"), s.get(1).lines().get(0).text());
        assertFalse(start(false).sections().get(0).lines().get(0).text().equals(LaunchIntercept.t("unlock.still")));
    }
}
