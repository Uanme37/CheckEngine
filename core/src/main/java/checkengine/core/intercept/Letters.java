package checkengine.core.intercept;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How the window draws a line of text. Sizes are in kit pixels: a text line is 8 kit pixels high, as in the game, and
 * one kit pixel is {@code scale} screen pixels.
 *
 * <p>The window uses the game's own letters, read from the Minecraft files on the player's PC ({@link GameLetters}).
 * When those can't be found it uses ordinary system letters, sized so capitals are as tall as the game's
 * ({@link Plain}). No font is packed into Check Engine.
 */
interface Letters {
    /** Width of {@code text} in kit pixels, rounded up. */
    int width(String text);

    /** Draws {@code text} with the top of its 8-pixel line at kit pixel ({@code x}, {@code y}). */
    void draw(Graphics2D g, String text, int x, int y, int rgb, int scale);

    /** Width of one character in kit pixels, for letters that mix with these. */
    default double charWidth(int codePoint) {
        return width(new String(Character.toChars(codePoint)));
    }

    /**
     * Marks drawn by hand on the game font's grid: rows from the top of a capital (7 rows), '#' = a pixel. The width of
     * a row is the mark's ink; one empty column follows, as after every letter of the game.
     */
    Map<Integer, String[]> DRAWN = Map.of(
            (int) '↓', new String[] {"..#..", "..#..", "..#..", "..#..", "#.#.#", ".###.", "..#.."},
            (int) '→', new String[] {".....", "..#..", "...#.", "#####", "...#.", "..#..", "....."},
            (int) '•', new String[] {"...", "...", "###", "###", "###", "...", "..."},
            (int) '*', new String[] {".....", "..#..", "#.#.#", ".###.", "#.#.#", "..#..", "....."});

    /**
     * Marks that are always the hand-drawn ones, whatever the letters have themselves: a font's own "*" is a tiny
     * raised star, and as a list mark it has to stand as tall as + and ~.
     */
    Set<Integer> ALWAYS_DRAWN = Set.of((int) '*');

    /** A hand-drawn mark's width with its empty column; 0 when nobody drew this character. */
    static int drawnWidth(int codePoint) {
        String[] p = DRAWN.get(codePoint);
        return p == null ? 0 : p[0].length() + 1;
    }

    /** Draws a hand-drawn mark with the top of its line at kit pixel ({@code x}, {@code y}); the colour is already set. */
    static void drawMark(Graphics2D g, int codePoint, int x, int y, int scale) {
        String[] p = DRAWN.get(codePoint);
        if (p == null) return;
        for (int row = 0; row < p.length; row++) {
            for (int col = 0; col < p[row].length(); col++) {
                if (p[row].charAt(col) == '#') g.fillRect((x + col) * scale, (y + row) * scale, scale, scale);
            }
        }
    }

    /** Ordinary system letters for this scale: capitals 7 kit pixels tall, like the game's. */
    static Plain plain(int scale) {
        return new Plain(scale);
    }

    /**
     * The fallback when the game's letters can't be read: the PC's ordinary sans-serif letters, smoothed, sized so a
     * capital stands 7 kit pixels tall on the same baseline as the game's. They are not pixel letters and their widths
     * differ from the game's, so pages are laid out with whichever letters are in use.
     */
    final class Plain implements Letters {
        private final Font font;
        private final int scale;
        private final FontMetrics metrics;

        Plain(int scale) {
            this.scale = scale;
            FontRenderContext frc = new FontRenderContext(null, true, true);
            // find the size whose capital H is 7 kit pixels tall: fonts differ in how much of their size a capital takes
            float size = 7f * scale / 0.72f;
            Font f = new Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(size);
            double cap = f.createGlyphVector(frc, "H").getVisualBounds().getHeight();
            if (cap > 0) f = f.deriveFont((float) (size * 7.0 * scale / cap));
            this.font = f;
            Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
            hints(g);
            this.metrics = g.getFontMetrics(font);
            g.dispose();
        }

        private static void hints(Graphics2D g) {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }

        /** The font these letters use ("Dialog" on most PCs), for the log line. */
        String fontName() {
            return font.getFontName() + " " + Math.round(font.getSize2D());
        }

        /** True when the system font draws this character itself (and it isn't one of the always hand-drawn marks). */
        boolean has(int codePoint) {
            return !ALWAYS_DRAWN.contains(codePoint) && font.canDisplay(codePoint);
        }

        @Override
        public int width(String text) {
            int w = 0;
            for (String run : runs(text)) {
                if (has(run.codePointAt(0))) w += (metrics.stringWidth(run) + scale - 1) / scale;
                else w += run.codePoints().map(this::markWidth).sum();
            }
            return w;
        }

        /** A hand-drawn mark's width; a character neither the font nor we have is a "?". */
        private int markWidth(int cp) {
            int w = drawnWidth(cp);
            return w > 0 ? w : (metrics.stringWidth("?") + scale - 1) / scale;
        }

        @Override
        public void draw(Graphics2D g, String text, int x, int y, int rgb, int scale) {
            hints(g);
            g.setColor(new Color(rgb & 0xFFFFFF));
            for (String run : runs(text)) {
                if (has(run.codePointAt(0))) {
                    g.setFont(font);
                    // capitals stand 7 kit pixels tall on a baseline one kit pixel above the line's foot, as in the game
                    g.drawString(run, x * scale, (y + 7) * scale);
                    x += (metrics.stringWidth(run) + scale - 1) / scale;
                    continue;
                }
                for (int cp : run.codePoints().toArray()) {
                    if (drawnWidth(cp) > 0) {
                        drawMark(g, cp, x, y, scale);
                    } else {
                        g.setFont(font);
                        g.drawString("?", x * scale, (y + 7) * scale);
                    }
                    x += markWidth(cp);
                }
            }
        }

        /** {@code text} cut where it switches between characters the font draws and ones it doesn't. */
        private List<String> runs(String text) {
            List<String> out = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i), next = i + Character.charCount(cp);
                if (next < text.length() && has(cp) != has(text.codePointAt(next))) {
                    out.add(text.substring(start, next));
                    start = next;
                }
                i = next;
            }
            if (start < text.length()) out.add(text.substring(start));
            return out;
        }
    }
}
