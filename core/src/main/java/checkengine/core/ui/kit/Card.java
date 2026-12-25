package checkengine.core.ui.kit;

import checkengine.core.ui.kit.Kit.Rect;
import java.util.ArrayList;
import java.util.List;

/**
 * A whole Check Engine screen described as data: header, tabs, a body made of blocks, and the one bottom bar. This
 * class lays it out by the kit's rules and draws it; a game screen only says what is on it and what each click does.
 * The same description can be drawn without the game, so screens can be pictured and tested.
 */
public final class Card {
    private Card() {
    }

    /** One piece of a body, top to bottom. */
    /** The id of a part that only has a hover tip (see {@link Laid#tips()}). */
    public static final String TIP = "tip:";

    public sealed interface Block permits Lamp, Para, Row, Heading, Divider, Gap, Lever, ListButton, Pair, Meter, Lamps, LampRow, Search, Table {
    }

    public enum LampKind { WARNING, WORKED, CRASHED, OFF }

    /** A small lamp with text after it; {@code parts} = String, colour, String, colour... */
    public record Lamp(LampKind lamp, Object... parts) implements Block {
    }

    /** Text across the body; {@code parts} = String, colour, String, colour... A line break in a String is kept. */
    public record Para(Object... parts) implements Block {
    }

    /** A row you can click, with ">" at its end; {@code summary} may be null. */
    public record Row(String id, String main, String summary, boolean keepSummary) implements Block {
        public Row(String id, String main, String summary) {
            this(id, main, summary, false);
        }

        /**
         * The same row, but its grey words are never left out: when they don't fit beside the main words they go on
         * a second line (for words the player must see, like "the original file, names not removed").
         */
        public Row keepingSummary() {
            return new Row(id, main, summary, true);
        }
    }

    /** A quiet label over a group. */
    public record Heading(String text) implements Block {
    }

    public record Divider() implements Block {
    }

    public record Gap(int pixels) implements Block {
    }

    /**
     * A switch: its name, a grey line saying what it does (may be null), and at the right end a lever with the word
     * for its position ("On" / "Off"). The lever and its word are the part you click.
     */
    public record Lever(String id, String title, String note, boolean on, String word) implements Block {
    }

    /** Room at the right end of a {@link Lever} row: the lever (22), a gap (4) and its word. */
    public static final int LEVER_SPACE = 46;

    /** One line with a text at the left and another at the right end ("Start time" ... "Last 0:42, usual 0:45"). */
    public record Pair(String left, int leftColour, String right, int rightColour) implements Block {
    }

    /** A bar in a slot with a marker: this start against the usual one. {@code marker} below 0 = no marker. */
    public record Meter(int value, int marker, int max) implements Block {
    }

    /**
     * A label and a strip of small lamps after it (the last launches, oldest first). {@code tips}: one hover tip per
     * lamp (when that start was, how long it took), or null.
     */
    public record Lamps(String label, List<LampKind> lamps, List<String> tips) implements Block {
        public Lamps(String label, List<LampKind> lamps) {
            this(label, lamps, null);
        }

        /** The last lamp is the newest start: it gets a frame when there is more than one (0.31.4). */
        public boolean newestMarked() {
            return lamps.size() > 1;
        }
    }

    /** A lamp with text that you can click, with ">" at its right end; {@code parts} as in {@link Para}. */
    public record LampRow(String id, LampKind lamp, Object... parts) implements Block {
    }

    /** A box to type in. Shows {@code hint} in grey while {@code text} is empty. Its id is what a click reports. */
    public record Search(String id, String text, String hint) implements Block {
    }

    /**
     * A list in columns: the name at the left (with a quiet note after it when there is room), the values in columns
     * that line up at their right edge. {@code headings} are the grey words over the value columns.
     */
    public record Table(List<String> headings, List<TableRow> rows) implements Block {
    }

    /** @param note a quiet word after the name ("New"), or null */
    public record TableRow(String name, String note, List<String> values) {
    }

    /** Text with a small button at the right end ("Show again"). */
    public record ListButton(String id, String text, String button) implements Block {
    }

    /** @param help whether the header has the "?" button; a "?" page itself has none */
    public record Header(Kit.Icon icon, String title, String subtitle, int subtitleColour, String right1, String right2,
                         boolean help) {
        public Header(Kit.Icon icon, String title, String subtitle, int subtitleColour, String right1, String right2) {
            this(icon, title, subtitle, subtitleColour, right1, right2, true);
        }

        public Header withoutHelp() {
            return new Header(icon, title, subtitle, subtitleColour, right1, right2, false);
        }
    }

    public record Tab(Kit.TabLabel label, List<Block> body) {
    }

    public record Button(String id, String label) {
    }

    /**
     * @param left        the actions; the first is copper when {@code recommended}
     * @param right       ends with the closing word
     * @param droppableId the right-hand button that is left out when the bar is too long, or null
     */
    public record Bar(List<Button> left, boolean recommended, List<Button> right, String droppableId) {
    }

    /** A screen. With one tab whose label is null there is no tab row, just a line under the header. */
    public record Spec(Header header, List<Tab> tabs, int open, Bar bar) {
        public boolean hasTabRow() {
            return tabs.size() > 1 || tabs.get(0).label() != null;
        }
    }

    /** Something that can be clicked: "help", "tab:2", a row's or list button's id, a bar button's id. */
    public record Hit(String id, Rect box, Rect within, String says) {
    }

    /** A screen laid out for one screen size and scroll position. */
    /** @param ink every line of text and every lamp as drawn, as far as it shows (for hover tips to keep clear of) */
    /** @param tips parts with a hover tip that are not clickable (a start's lamp): {@code says} is the tip */
    public record Laid(Spec spec, Rect card, Kit.Body body, Kit.Bar bar, List<Hit> hits, String dropped, List<Rect> ink,
                       List<Hit> tips) {
        public Hit hit(String id) {
            return hits.stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
        }

        /**
         * What a hover tip must keep clear of: every clickable part but this one, as far as it shows (scrolled body),
         * and every line of text and lamp outside this one (2026-12-01: plain text lines count too).
         */
        public List<Rect> othersThan(Hit hit) {
            List<Rect> out = new java.util.ArrayList<>(buttonsOtherThan(hit));
            out.addAll(textOutside(hit));
            return out;
        }

        /** Every line of text and lamp that isn't inside this part. */
        public List<Rect> textOutside(Hit hit) {
            List<Rect> out = new java.util.ArrayList<>();
            Rect own = hit.box();
            for (Rect r : ink) {
                boolean inside = r.x() >= own.x() && r.right() <= own.right() && r.y() >= own.y() && r.bottom() <= own.bottom();
                if (!inside) out.add(r);
            }
            return out;
        }

        /** Every clickable part but this one, as far as it shows. */
        public List<Rect> buttonsOtherThan(Hit hit) {
            List<Rect> out = new java.util.ArrayList<>();
            for (Hit h : hits) {
                if (h == hit) continue;
                Rect b = h.box();
                if (h.within() != null) {
                    Rect w = h.within();
                    int x0 = Math.max(b.x(), w.x()), y0 = Math.max(b.y(), w.y());
                    int x1 = Math.min(b.right(), w.right()), y1 = Math.min(b.bottom(), w.bottom());
                    if (x1 <= x0 || y1 <= y0) continue; // scrolled out of sight
                    b = new Rect(x0, y0, x1 - x0, y1 - y0);
                }
                out.add(b);
            }
            return out;
        }
    }

    /** The hover tip of {@code hit}: by {@link Kit#tip(Canvas, String, Rect, Rect, List, List)} inside {@code area}. */
    public static Kit.Tip tip(Canvas c, String text, Laid laid, Hit hit, Rect area) {
        // a start's box: the tip sits right on the box hovered, even over text (0.31 round)
        if (laid.tips().contains(hit)) return Kit.onBox(c, text, hit.box(), area);
        return Kit.tip(c, text, hit.box(), area, laid.buttonsOtherThan(hit), laid.textOutside(hit));
    }

    private static int top(Spec spec) {
        return spec.hasTabRow() ? Kit.HEADER_H + Kit.TAB_H + 7 : Kit.HEADER_H + 6;
    }

    /** Draws the blocks (or only measures, on a measuring canvas) and returns the y under them. */
    private static int blocks(Canvas c, List<Block> blocks, int x, int y, int w, Rect within, List<Hit> hits, String hot) {
        for (Block b : blocks) {
            if (b instanceof Lamp l) {
                y = lampLine(c, l.lamp(), x, y, w - 20, l.parts());
            } else if (b instanceof Para p) {
                y = Kit.text(c, x, y, w, p.parts());
            } else if (b instanceof Row r) {
                boolean fits = r.summary() == null || x + 6 + c.width(r.main()) + 8 + c.width(r.summary()) <= x + w - 18;
                int h = Kit.ROW_H;
                if (r.keepSummary() && !fits) {
                    // two lines: the main words, the grey ones under them
                    h = Kit.ROW_H + Kit.LINE;
                    boolean isHot = r.id().equals(hot);
                    c.part(Canvas.Part.BOX, x, y, w, h);
                    Kit.rect(c, x, y, w, h, Kit.RECESS);
                    Kit.outline(c, x, y, w, h, isHot ? Kit.TEXT : Kit.VOID);
                    c.text(">", x + w - 10, y + 4, isHot ? Kit.TEXT : Kit.MUTED);
                    c.text(r.main(), x + 6, y + 4, Kit.TEXT);
                    c.text(r.summary(), x + 6, y + 4 + Kit.LINE, Kit.MUTED);
                } else {
                    Kit.row(c, x, y, w, r.main(), r.summary(), r.id().equals(hot));
                }
                if (hits != null) hits.add(new Hit(r.id(), new Rect(x, y, w, h), within,
                        r.keepSummary() && r.summary() != null ? r.main() + ", " + r.summary() : r.main()));
                y += h;
            } else if (b instanceof Heading h) {
                c.text(h.text(), x, y, Kit.MUTED);
                y += Kit.LINE;
            } else if (b instanceof Divider) {
                Kit.divider(c, x, y, w);
                y += 1;
            } else if (b instanceof Gap g) {
                y += g.pixels();
            } else if (b instanceof Lever s) {
                Rect box = new Rect(x + w - LEVER_SPACE, y, LEVER_SPACE, Kit.LEVER_H);
                Kit.lever(c, box.x(), y, s.on(), s.id().equals(hot));
                c.text(s.word(), box.x() + Kit.LEVER_W + 4, y + 2, s.on() ? Kit.GREEN : Kit.MUTED);
                if (hits != null) hits.add(new Hit(s.id(), box, within, s.title() + ": " + s.word()));
                int end = Kit.text(c, x, y + 2, w - LEVER_SPACE - 8, s.title(), Kit.TEXT);
                if (s.note() != null) end = Kit.text(c, x, end + 1, w - LEVER_SPACE - 8, s.note(), Kit.MUTED);
                y = Math.max(y + Kit.LEVER_H + 2, end);
            } else if (b instanceof Pair p) {
                int right = c.width(p.right());
                boolean oneLine = c.width(p.left()) + 8 + right <= w;
                c.text(p.left(), x, y, p.leftColour());
                if (!oneLine) y += Kit.LINE;
                c.text(p.right(), oneLine ? x + w - right : x, y, p.rightColour());
                y += Kit.LINE;
            } else if (b instanceof Meter m) {
                Kit.meter(c, x, y, w, m.value(), m.marker(), m.max());
                y += 10;
            } else if (b instanceof Lamps l) {
                c.text(l.label(), x, y + 3, Kit.MUTED);
                int lx = x + c.width(l.label()) + 8;
                // no room after the label: the lamps go under it
                if (lx + l.lamps().size() * 16 - 2 > x + w) {
                    y += 13;
                    lx = x;
                }
                for (int i = 0; i < l.lamps().size(); i++) {
                    lamp(c, l.lamps().get(i), lx, y);
                    if (l.newestMarked() && i == l.lamps().size() - 1) Kit.outline(c, lx - 1, y - 1, 16, 16, Kit.TEXT);
                    if (hits != null && l.tips() != null && i < l.tips().size()) {
                        hits.add(new Hit(TIP + i, new Rect(lx, y, 14, 14), within, l.tips().get(i)));
                    }
                    lx += 16;
                }
                y += 14;
            } else if (b instanceof LampRow r) {
                int end = lampLine(c, r.lamp(), x, y, w - 20 - 14, r.parts());
                boolean isHot = r.id().equals(hot);
                c.text(">", x + w - 10, y + 3, isHot ? Kit.TEXT : Kit.MUTED);
                if (isHot) Kit.outline(c, x, y - 1, w, end - y + 2, Kit.TEXT);
                if (hits != null) hits.add(new Hit(r.id(), new Rect(x, y, w, end - y), within, says(r.parts())));
                y = end;
            } else if (b instanceof Table t) {
                // each column as wide as its widest value (or its heading), 12 apart, the last one at the right end
                int cols = t.headings().size();
                int[] width = new int[cols];
                for (int i = 0; i < cols; i++) width[i] = c.width(t.headings().get(i));
                for (TableRow r : t.rows()) {
                    for (int i = 0; i < cols && i < r.values().size(); i++) width[i] = Math.max(width[i], c.width(r.values().get(i)));
                }
                int[] right = new int[cols];
                int edge = x + w;
                for (int i = cols - 1; i >= 0; i--) {
                    right[i] = edge;
                    edge -= width[i] + 12;
                }
                int nameRoom = edge - x;
                for (int i = 0; i < cols; i++) c.text(t.headings().get(i), right[i] - c.width(t.headings().get(i)), y, Kit.MUTED);
                y += Kit.LINE + 1;
                for (TableRow r : t.rows()) {
                    // only the rows that show are drawn: a list can be hundreds long
                    if (within == null || (y + Kit.LINE > within.y() && y < within.bottom())) {
                        String name = r.name();
                        if (c.width(name) > nameRoom) {
                            while (name.length() > 1 && c.width(name + "...") > nameRoom) name = name.substring(0, name.length() - 1);
                            name = name + "...";
                        }
                        c.text(name, x, y, Kit.TEXT);
                        int after = x + c.width(name) + 8;
                        if (r.note() != null && after + c.width(r.note()) <= x + nameRoom) c.text(r.note(), after, y, Kit.MUTED);
                        for (int i = 0; i < cols && i < r.values().size(); i++) {
                            c.text(r.values().get(i), right[i] - c.width(r.values().get(i)), y, Kit.MUTED);
                        }
                    }
                    y += Kit.LINE;
                }
            } else if (b instanceof Search s) {
                boolean isHot = s.id().equals(hot);
                c.part(Canvas.Part.BOX, x, y, w, Kit.ROW_H);
                Kit.rect(c, x, y, w, Kit.ROW_H, Kit.RECESS);
                Kit.outline(c, x, y, w, Kit.ROW_H, isHot ? Kit.TEXT : Kit.VOID);
                if (s.text().isEmpty()) {
                    c.text(s.hint(), x + 6, y + 4, Kit.MUTED);
                } else {
                    // a long text shows its end, where the typing happens
                    String shown = s.text() + "_";
                    while (shown.length() > 2 && c.width(shown) > w - 12) shown = shown.substring(1);
                    c.text(shown, x + 6, y + 4, Kit.TEXT);
                }
                if (hits != null) hits.add(new Hit(s.id(), new Rect(x, y, w, Kit.ROW_H), within, s.hint()));
                y += Kit.ROW_H;
            } else if (b instanceof ListButton lb) {
                Rect box = Kit.smallButton(c, x + w, y, lb.button(), lb.id().equals(hot));
                if (hits != null) hits.add(new Hit(lb.id(), box, within, lb.button()));
                y = Math.max(y + Kit.SMALL_H + 2, Kit.text(c, x, y + 3, w - box.w() - 8, lb.text(), Kit.MUTED) + 2);
            }
        }
        return y;
    }

    /** Height of the small lamp, and the room under it before the next block. */
    static final int LAMP = 14, LAMP_GAP = 2;

    /**
     * The one rule for a line with a small lamp, on every screen: the lamp at the left, the words 20 to the right of it
     * (wrapped lines line up with the first line's words, never under the lamp), and the line at least as tall as the
     * lamp plus a gap. Returns the y under it.
     */
    private static int lampLine(Canvas c, LampKind kind, int x, int y, int textWidth, Object... parts) {
        lamp(c, kind, x, y);
        return Math.max(y + LAMP + LAMP_GAP, Kit.text(c, x + 20, y + 3, textWidth, parts));
    }

    private static void lamp(Canvas c, LampKind kind, int x, int y) {
        switch (kind) {
            case WARNING -> Kit.lampWarning(c, x, y);
            case WORKED -> Kit.lampWorked(c, x, y);
            case CRASHED -> Kit.lampCrashed(c, x, y);
            default -> Kit.lampOff(c, x, y);
        }
    }

    /** The words of {@code parts} (String, colour, String, colour...) in one piece, for the narrator. */
    private static String says(Object[] parts) {
        StringBuilder sb = new StringBuilder();
        for (Object o : parts) if (o instanceof String s) sb.append(checkengine.core.ui.Marks.plain(s).replace('\n', ' '));
        return sb.toString();
    }

    /** Works out where everything goes on a screen of this size, with the body scrolled by {@code scroll}. */
    public static Laid layout(Canvas c, int screenWidth, int screenHeight, Spec spec, int scroll) {
        return layout(c, screenWidth, screenHeight, spec, scroll, -1);
    }

    /**
     * The same, with the card's top edge kept at {@code keepTop} when that is 0 or more: a screen with tabs passes
     * the top of the tab it opened with, so the tab row stays under the mouse when another tab is shorter or taller.
     * A card too tall to start there moves up just enough to fit.
     */
    public static Laid layout(Canvas c, int screenWidth, int screenHeight, Spec spec, int scroll, int keepTop) {
        return layout(c, screenWidth, screenHeight, spec, scroll, keepTop, false);
    }

    /**
     * The same card at its full height however little is on it, for the window before loading (0.30): every page is
     * one size and the buttons stay in the same place. Longer pages scroll as always.
     */
    public static Laid layoutFull(Canvas c, int screenWidth, int screenHeight, Spec spec, int scroll) {
        return layout(c, screenWidth, screenHeight, spec, scroll, -1, true);
    }

    private static Laid layout(Canvas c, int screenWidth, int screenHeight, Spec spec, int scroll, int keepTop, boolean full) {
        Canvas m = Canvas.measuring(c);
        int top = top(spec), width = Kit.cardWidth(screenWidth) - 2 * Kit.MARGIN;
        List<Block> blocks = spec.tabs().get(spec.open()).body();
        int content = blocks(m, blocks, 0, 0, width, null, null, null) + 6;
        Rect card = Kit.cardFor(screenWidth, screenHeight, top, full ? screenHeight : content);
        if (keepTop >= 0) {
            card = new Rect(card.x(), Math.max(4, Math.min(keepTop, screenHeight - 4 - card.h())), card.w(), card.h());
        }
        Kit.Body body = Kit.body(Kit.bodyBox(card, top), content, scroll);
        List<Hit> hits = new ArrayList<>();
        if (spec.header().help()) hits.add(new Hit("help", Kit.helpBox(card), null, "?"));
        if (spec.hasTabRow()) {
            List<Kit.TabLabel> labels = spec.tabs().stream().map(Tab::label).toList();
            Kit.TabRow row = Kit.tabRow(m, labels, Kit.left(card), card.y() + Kit.HEADER_H, Kit.contentWidth(card));
            for (int i = 0; i < labels.size(); i++) hits.add(new Hit("tab:" + i, row.boxes().get(i), null, labels.get(i).label()));
        }
        blocks(m, blocks, body.box().x(), body.top(), body.box().w(), body.box(), hits, null);
        // hover tips only, never clickable: kept apart so the clickable parts stay in step with the screen's buttons
        List<Hit> tips = new ArrayList<>(hits.stream().filter(h -> h.id().startsWith(TIP)).toList());
        hits.removeAll(tips);
        Bar bs = spec.bar();
        String droppable = bs.droppableId() == null ? null : bs.right().stream().filter(b -> b.id().equals(bs.droppableId()))
                .map(Button::label).findFirst().orElse(null);
        Kit.Bar bar = Kit.bar(m, card, Kit.barY(card), bs.left().stream().map(Button::label).toList(), bs.recommended(),
                bs.right().stream().map(Button::label).toList(), droppable);
        List<Button> all = new ArrayList<>(bs.left());
        all.addAll(bs.right());
        for (Kit.BarButton b : bar.buttons()) {
            String id = all.stream().filter(x -> x.label().equals(b.label())).map(Button::id).findFirst().orElse(b.label());
            hits.add(new Hit(id, b.box(), null, b.label()));
        }
        Laid laid = new Laid(spec, card, body, bar, hits, bar.dropped() == null ? null : bs.droppableId(), new ArrayList<>(), tips);
        draw(new Inking(c, laid.ink()), laid, null);
        return laid;
    }

    /** Draws nothing; notes where each line of text and each lamp lands, inside the clip at the time. */
    private static final class Inking implements Canvas {
        private final Canvas real;
        private final List<Rect> ink;
        private Rect clip;

        Inking(Canvas real, List<Rect> ink) {
            this.real = real;
            this.ink = ink;
        }

        private void note(int x, int y, int w, int h) {
            int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
            if (clip != null) {
                x0 = Math.max(x0, clip.x());
                y0 = Math.max(y0, clip.y());
                x1 = Math.min(x1, clip.right());
                y1 = Math.min(y1, clip.bottom());
            }
            if (x1 > x0 && y1 > y0) ink.add(new Rect(x0, y0, x1 - x0, y1 - y0));
        }

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
            if (text != null && !text.isBlank()) note(x, y, real.width(text), 9);
        }

        @Override
        public int width(String text) {
            return real.width(text);
        }

        @Override
        public void part(Part kind, int x, int y, int w, int h) {
            if (kind == Part.LAMP) note(x, y, w, h);
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
            clip = new Rect(x0, y0, x1 - x0, y1 - y0);
        }

        @Override
        public void unclip() {
            clip = null;
        }
    }

    /** Draws a laid-out screen. {@code hot} is the id of the part under the mouse or with the keyboard focus, or null. */
    public static void draw(Canvas c, Laid laid, String hot) {
        Spec spec = laid.spec();
        Header h = spec.header();
        Kit.card(c, laid.card());
        Kit.header(c, laid.card(), h.icon(), h.title(), h.subtitle(), h.subtitleColour(), h.right1(), h.right2(), h.help(), "help".equals(hot));
        if (spec.hasTabRow()) {
            int hotTab = hot != null && hot.startsWith("tab:") ? Integer.parseInt(hot.substring(4)) : -1;
            Kit.tabs(c, laid.card(), spec.tabs().stream().map(Tab::label).toList(), spec.open(), hotTab);
        } else {
            Kit.divider(c, Kit.left(laid.card()), laid.card().y() + Kit.HEADER_H, Kit.contentWidth(laid.card()));
        }
        Kit.beginBody(c, laid.body());
        blocks(c, spec.tabs().get(spec.open()).body(), laid.body().box().x(), laid.body().top(), laid.body().box().w(),
                laid.body().box(), null, hot);
        Kit.endBody(c, laid.body());
        int hotButton = -1;
        for (int i = 0; i < laid.bar().buttons().size(); i++) {
            Hit hit = laid.hits().get(laid.hits().size() - laid.bar().buttons().size() + i);
            if (hit.id().equals(hot)) hotButton = i;
        }
        Kit.bar(c, laid.card(), laid.bar(), hotButton);
    }
}
