package checkengine.core.ui.kit;

import checkengine.core.ui.kit.Kit.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * The overlap check: lays a screen out and "draws" it onto a canvas that only writes down where each part went, then
 * lists every pair of parts that run into each other. Text may not touch other text, a lamp, or a box it is not inside;
 * lamps and boxes may not touch each other; nothing may stick out of the card. Only what shows counts: a part scrolled
 * out of the body is clipped away first.
 */
public final class Overlaps {
    private Overlaps() {
    }

    private record Item(String what, Canvas.Part kind, Rect box) {
        boolean isText() {
            return kind == null;
        }
    }

    /** Records parts and text boxes; measures text with {@code real}. Text boxes are {@code textHeight} tall. */
    private static final class Recorder implements Canvas {
        private final Canvas real;
        private final int textHeight;
        private final List<Item> items = new ArrayList<>();
        private Rect clip;

        Recorder(Canvas real, int textHeight) {
            this.real = real;
            this.textHeight = textHeight;
        }

        private void add(String what, Canvas.Part kind, Rect box) {
            Rect shown = clip == null ? box : intersect(box, clip);
            if (shown != null) items.add(new Item(what, kind, shown));
        }

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
            int w = real.width(text);
            // a trailing space or an empty string takes no room
            if (w > 0 && !text.isBlank()) add("text \"" + text + "\"", null, new Rect(x, y, w, textHeight));
        }

        @Override
        public int width(String text) {
            return real.width(text);
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
            clip = new Rect(x0, y0, x1 - x0, y1 - y0);
        }

        @Override
        public void unclip() {
            clip = null;
        }

        @Override
        public void part(Canvas.Part kind, int x, int y, int w, int h) {
            add(kind.name().toLowerCase(java.util.Locale.ROOT), kind, new Rect(x, y, w, h));
        }
    }

    private static Rect intersect(Rect a, Rect b) {
        int x0 = Math.max(a.x(), b.x()), y0 = Math.max(a.y(), b.y());
        int x1 = Math.min(a.right(), b.right()), y1 = Math.min(a.bottom(), b.bottom());
        return x1 > x0 && y1 > y0 ? new Rect(x0, y0, x1 - x0, y1 - y0) : null;
    }

    private static boolean inside(Rect in, Rect out) {
        return in.x() >= out.x() && in.y() >= out.y() && in.right() <= out.right() && in.bottom() <= out.bottom();
    }

    private static String at(Item i) {
        Rect r = i.box();
        return i.what() + " at " + r.x() + "," + r.y() + " " + r.w() + "x" + r.h();
    }

    /** The collisions on one drawing, as "a overlaps b" lines. */
    private static List<String> collisions(List<Item> items) {
        List<String> out = new ArrayList<>();
        Rect card = items.stream().filter(i -> i.kind() == Canvas.Part.CARD).map(Item::box).findFirst().orElse(null);
        List<Item> parts = items.stream().filter(i -> i.kind() != Canvas.Part.CARD).toList();
        for (int a = 0; a < parts.size(); a++) {
            Item p = parts.get(a);
            if (card != null && !inside(p.box(), card)) out.add(at(p) + " sticks out of the card");
            for (int b = a + 1; b < parts.size(); b++) {
                Item q = parts.get(b);
                if (intersect(p.box(), q.box()) == null) continue;
                // text sitting wholly inside a box (a button's label, a row's words) is where it belongs
                if (p.isText() && q.kind() == Canvas.Part.BOX && inside(p.box(), q.box())) continue;
                if (q.isText() && p.kind() == Canvas.Part.BOX && inside(q.box(), p.box())) continue;
                out.add(at(p) + " overlaps " + at(q));
            }
        }
        return out;
    }

    /**
     * Checks a screen at every size, every tab, scrolled to the top and to the bottom.
     *
     * @param measure    measures text as the screen does (the game's font, or the window's)
     * @param textHeight how tall a line of letters is, descenders included
     * @param build      the screen for a tab: (tab, dropped bar button or null)
     * @param tabs       how many tabs it has
     * @param sizes      screen sizes in kit pixels, {width, height}
     * @return one line per collision, starting with the size, tab and scroll it was found at
     */
    public static List<String> check(Canvas measure, int textHeight, BiFunction<Integer, String, Card.Spec> build, int tabs,
                                     int[][] sizes) {
        List<String> out = new ArrayList<>();
        for (int[] size : sizes) {
            for (int tab = 0; tab < tabs; tab++) {
                Card.Spec spec = build.apply(tab, null);
                Card.Laid laid = Card.layout(measure, size[0], size[1], spec, 0);
                if (laid.dropped() != null) laid = Card.layout(measure, size[0], size[1], build.apply(tab, laid.dropped()), 0);
                Card.Spec shown = laid.spec();
                for (int scroll : new int[] {0, laid.body().maxScroll()}) {
                    Card.Laid at = Card.layout(measure, size[0], size[1], shown, scroll);
                    Recorder r = new Recorder(measure, textHeight);
                    Card.draw(r, at, null);
                    String where = size[0] + "x" + size[1] + (tabs > 1 ? " tab " + (tab + 1) : "") + (scroll > 0 ? " scrolled" : "");
                    for (String c : collisions(r.items)) {
                        String line = where + ": " + c;
                        if (!out.contains(line)) out.add(line);
                    }
                    if (laid.body().maxScroll() == 0) break;
                }
            }
        }
        return out;
    }
}
