package checkengine.core.intercept;

import checkengine.core.ui.kit.Canvas;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;

/**
 * The parts kit drawn into a Java window (the window before the game loads): the same cards as in the game. One kit
 * pixel is {@code scale} screen pixels, always a whole number, so every pixel stays sharp.
 */
final class AwtCanvas implements Canvas {
    private final Graphics2D g;
    private final Letters letters;
    private final int scale;
    private final Shape noClip;

    AwtCanvas(Graphics2D g, Letters letters, int scale) {
        this.g = g;
        this.letters = letters;
        this.scale = scale;
        this.noClip = g.getClip();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int rgb) {
        if (x1 <= x0 || y1 <= y0) return;
        g.setColor(new Color(rgb & 0xFFFFFF));
        g.fillRect(x0 * scale, y0 * scale, (x1 - x0) * scale, (y1 - y0) * scale);
    }

    @Override
    public void text(String text, int x, int y, int rgb) {
        // a marked mod name: drawn in blue, the marks never as letters (0.31)
        if (checkengine.core.ui.Marks.draw(text, x, y, rgb, this::text, letters::width)) return;
        letters.draw(g, text, x, y, rgb, scale);
    }

    @Override
    public int width(String text) {
        return letters.width(checkengine.core.ui.Marks.plain(text));
    }

    @Override
    public void clip(int x0, int y0, int x1, int y1) {
        g.setClip(noClip);
        g.clipRect(x0 * scale, y0 * scale, Math.max(0, x1 - x0) * scale, Math.max(0, y1 - y0) * scale);
    }

    @Override
    public void unclip() {
        g.setClip(noClip);
    }
}
