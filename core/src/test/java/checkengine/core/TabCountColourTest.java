package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import checkengine.core.ui.kit.Kit.TabLabel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 0.31: the Warnings tab's count is red when a problem is among them (it stayed amber next to a red lamp). */
class TabCountColourTest {
    /** What colour each piece of text was drawn in. */
    private static final class Paper implements Canvas {
        final Map<String, Integer> colourOf = new HashMap<>();

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
            colourOf.put(text, rgb);
        }

        @Override
        public int width(String text) {
            return 6 * text.length();
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
        }

        @Override
        public void unclip() {
        }
    }

    private static int countColour(TabLabel warnings) {
        Paper p = new Paper();
        Kit.tabs(p, new Kit.Rect(0, 0, 427, 240), List.of(new TabLabel("Health"), warnings), 0, -1);
        return p.colourOf.get(warnings.badge());
    }

    @Test
    void onlyWarningsKeepAnAmberCount() {
        assertEquals(Kit.AMBER, countColour(new TabLabel("Warnings", "1")));
    }

    @Test
    void aProblemAmongThemMakesTheCountRed() {
        assertEquals(Kit.RED, countColour(new TabLabel("Warnings", "2", Kit.RED)));
    }
}
