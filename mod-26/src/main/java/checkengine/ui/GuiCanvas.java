package checkengine.ui;

import checkengine.core.ui.kit.Canvas;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The parts kit drawing onto a game screen: filled boxes and text without shadow, in the game's own font. */
public final class GuiCanvas implements Canvas {
    private final GuiGraphicsExtractor g;
    private final Font font;

    public GuiCanvas(GuiGraphicsExtractor g, Font font) {
        this.g = g;
        this.font = font;
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int rgb) {
        g.fill(x0, y0, x1, y1, 0xFF000000 | rgb);
    }

    @Override
    public void text(String text, int x, int y, int rgb) {
        // a marked mod name: drawn in blue, the marks never as letters (0.31)
        if (checkengine.core.ui.Marks.draw(text, x, y, rgb, this::text, font::width)) return;
        g.text(font, text, x, y, 0xFF000000 | rgb, false);
    }

    @Override
    public int width(String text) {
        return font.width(checkengine.core.ui.Marks.plain(text));
    }

    @Override
    public void clip(int x0, int y0, int x1, int y1) {
        g.enableScissor(x0, y0, x1, y1);
    }

    @Override
    public void unclip() {
        g.disableScissor();
    }

    /** Measures with the game's font and draws nothing: for laying a screen out before it is drawn. */
    public static Canvas measuring(Font font) {
        return new Canvas() {
            @Override
            public void fill(int x0, int y0, int x1, int y1, int rgb) {
            }

            @Override
            public void text(String text, int x, int y, int rgb) {
            }

            @Override
            public int width(String text) {
                return font.width(checkengine.core.ui.Marks.plain(text));
            }

            @Override
            public void clip(int x0, int y0, int x1, int y1) {
            }

            @Override
            public void unclip() {
            }
        };
    }
}
