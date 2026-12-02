package checkengine.core.ui.kit;

/**
 * What the parts kit draws on. In the game it is the screen; in tests and picture tools it is a plain pixel grid. Colours
 * are 0xRRGGBB. Text is drawn without a shadow, top-left at x, y, 8 pixels high.
 */
public interface Canvas {
    /** A filled box from x0, y0 up to but not including x1, y1. */
    void fill(int x0, int y0, int x1, int y1, int rgb);

    void text(String text, int x, int y, int rgb);

    /** How wide {@link #text} draws this, in pixels. */
    int width(String text);

    /** What a drawn part is, for the overlap check: a card, a lamp or other solid picture, or a box text sits in. */
    enum Part { CARD, LAMP, BOX }

    /** Tells the canvas where a part was just drawn. Only the overlap check listens; drawing ignores it. */
    default void part(Part kind, int x, int y, int w, int h) {
    }

    /** From now on only this box is drawn into (for a body that scrolls). */
    void clip(int x0, int y0, int x1, int y1);

    void unclip();

    /** A canvas that measures like {@code real} but draws nothing: lay a part out once to learn its size. */
    static Canvas measuring(Canvas real) {
        return new Canvas() {
            @Override
            public void fill(int x0, int y0, int x1, int y1, int rgb) {
            }

            @Override
            public void text(String text, int x, int y, int rgb) {
            }

            @Override
            public int width(String text) {
                return real.width(text);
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
