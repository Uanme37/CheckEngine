package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.PackInfo;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * A picture of the Changed list with every list mark in it (- * + ~ and the down arrow), at 1280 x 720 and
 * 1920 x 1080, in build/window-pictures: the hand-drawn "*" is looked at next to the other marks.
 */
class StarPictureTest {
    @Test
    void theChangedListWithEveryMarkIsDrawnForALook() throws Exception {
        Message m = new Message(Level.WILL_FAIL, List.of("Demo Lib (demolib) is missing"), List.of("1 mod can't load without it."),
                List.of("- Demo Lib 2.1.0", "* changed config/demo-client.toml", "+ Demo Pipes 3.2", "~ Demo Gadgets 1.0 → 1.1",
                        "↓ Demo Tools 2.0 → 1.4"),
                List.of("Install Demo Lib (2.0 or newer), or remove Demo Machines."), Path.of("report.txt"))
                .withChangedSince("27 Nov 20:25");
        Page page = Popup.mainPage(m, new PackInfo(null, null), new AtomicReference<>(Choice.CONTINUE), null, () -> { }, () -> { });
        File dir = new File("build/window-pictures");
        dir.mkdirs();
        for (int[] sc : new int[][] {{1280, 720}, {1920, 1080}}) {
            int scale = Popup.scaleFor(sc[0], sc[1]);
          for (String which : new String[] {"game", "system"}) {
            Letters letters = which.equals("game") ? WindowPicturesTest.gameLetters(scale) : Letters.plain(scale);
            if (letters == null) continue; // no Minecraft file with the game's letters on this PC
            Popup.CardPanel panel = new Popup.CardPanel(page, true, letters, scale, () -> { }, () -> { }, () -> { });
            int w = panel.getPreferredSize().width, h = panel.getPreferredSize().height;
            BufferedImage win = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = win.createGraphics();
            g.setClip(0, 0, w, h);
            panel.setSize(w, h);
            panel.paint(g);
            g.dispose();
            File out = new File(dir, "5-list-marks-" + which + "-letters-" + sc[0] + "x" + sc[1] + ".png");
            ImageIO.write(win, "png", out);
            assertTrue(out.length() > 0, "picture written: " + out);
          }
        }
    }
}
