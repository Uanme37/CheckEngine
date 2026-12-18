package checkengine.core.ui.kit;

import java.util.ArrayList;
import java.util.List;

/**
 * The shared parts every Check Engine screen is built from: one look, drawn with filled boxes and plain text, no
 * texture files. The rules live here once:
 * <ul>
 *   <li>a card 404 wide and at most 270 tall (or the screen minus 4 on each side), copper stripe on top;</li>
 *   <li>header with a lamp or the lever glyph, title, coloured subtitle, two small grey lines, "?" top right;</li>
 *   <li>tabs in one row; when they don't fit, their side padding shrinks from 8 to 4;</li>
 *   <li>the body sits on the panel with single divider lines, wraps text without shadow, and scrolls when too tall;</li>
 *   <li>one button bar at the bottom: main actions left (copper only for a recommended one), the closing word right;
 *   when it doesn't fit, the buttons' side padding shrinks from 8 to 4 first, then a droppable button moves away;</li>
 *   <li>only the 17 colours below.</li>
 * </ul>
 * Nothing here knows about Minecraft: screens hand in a {@link Canvas}.
 */
public final class Kit {
    // The 17 colours.
    public static final int VOID = 0x0B0D12, RECESS = 0x171A22, FACE = 0x2B303B, RAISED = 0x3E4553, BEVEL = 0x5E6777,
            MUTED = 0xA9AFBC, TEXT = 0xF2F0E8, GREEN = 0x4FD06A, GREEN_D = 0x1F7A3A, AMBER = 0xF2B233,
            AMBER_D = 0x9A5F12, RED = 0xE8503F, RED_D = 0x8E211C, COPPER = 0xC4733D, PAPER = 0xDCCFA8,
            PAPER_D = 0x9C8B63,
            // UAN blue (0.30): only a mod's name inside a line, never anything you can click
            NAME = 0x3B82F6;
    public static final List<Integer> PALETTE = List.of(VOID, RECESS, FACE, RAISED, BEVEL, MUTED, TEXT, GREEN, GREEN_D,
            AMBER, AMBER_D, RED, RED_D, COPPER, PAPER, PAPER_D, NAME);

    /** Card width, side margin inside the card, gap between buttons, heights of a button, a tab and a text line. */
    public static final int CARD = 404, MARGIN = 10, GAP = 6, BUTTON_H = 20, SMALL_H = 14, TAB_H = 15, LINE = 10,
            ROW_H = 16, HEADER_H = 38;
    /** Tab side padding: tried in this order until the row fits. */
    private static final int[] TAB_PADS = {8, 7, 6, 5, 4};
    /** Bottom bar button side padding: tried in this order before a droppable button is left out (as the tabs). */
    static final int[] BUTTON_PADS = {8, 7, 6, 5, 4};

    /** Game lang keys of the two closing words. */
    public static final String CONTINUE = "checkengine.screen.continue", DONE = "checkengine.screen.done";

    private Kit() {
    }

    /** A box on the canvas. */
    public record Rect(int x, int y, int w, int h) {
        public boolean has(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }

        public int right() {
            return x + w;
        }

        public int bottom() {
            return y + h;
        }
    }

    public enum Icon { RED_LAMP, AMBER_LAMP, GREEN_LAMP, OFF_LAMP, LEVER, QUESTION }

    public enum Glyph { NONE, TICK, CROSS, BANG }

    /** "Continue" on a screen in front of the game, "Done" on a page opened from another Check Engine screen. */
    public static String closeKey(boolean inFrontOfTheGame) {
        return inFrontOfTheGame ? CONTINUE : DONE;
    }

    // ---- basic shapes ----

    static void rect(Canvas c, int x, int y, int w, int h, int rgb) {
        if (w > 0 && h > 0) c.fill(x, y, x + w, y + h, rgb);
    }

    static void outline(Canvas c, int x, int y, int w, int h, int rgb) {
        rect(c, x, y, w, 1, rgb);
        rect(c, x, y + h - 1, w, 1, rgb);
        rect(c, x, y, 1, h, rgb);
        rect(c, x + w - 1, y, 1, h, rgb);
    }

    /** A raised part: 1 px outline, 1 px bevel lit from the top left. */
    static void raised(Canvas c, int x, int y, int w, int h, int face, int light, int shade, int edge) {
        rect(c, x, y, w, h, face);
        outline(c, x, y, w, h, edge);
        rect(c, x + 1, y + 1, w - 2, 1, light);
        rect(c, x + 1, y + 1, 1, h - 2, light);
        rect(c, x + 1, y + h - 2, w - 2, 1, shade);
        rect(c, x + w - 2, y + 1, 1, h - 2, shade);
    }

    public static void divider(Canvas c, int x, int y, int w) {
        rect(c, x, y, w, 1, RECESS);
    }

    // ---- card and header ----

    /** 404, or the screen minus 4 pixels each side when the screen is narrower. */
    public static int cardWidth(int screenWidth) {
        return Math.min(CARD, screenWidth - 8);
    }

    /** Where a card of this height goes: centred, never closer than 4 pixels to the top edge. */
    public static Rect cardAt(int screenWidth, int screenHeight, int cardHeight) {
        int w = cardWidth(screenWidth);
        return new Rect((screenWidth - w) / 2, Math.max(4, (screenHeight - cardHeight) / 2), w, cardHeight);
    }

    /** A card is never taller than this many game pixels, however big the screen is. */
    public static final int CARD_MAX_H = 270;

    /**
     * The tallest a card may be on this screen: 270, or the screen minus 4 pixels each side when that is smaller.
     * Content that needs more keeps this height and scrolls in the body. The card is drawn in game pixels and so
     * follows the game's GUI scale; it has no scaling of its own.
     */
    public static int maxCardHeight(int screenHeight) {
        return Math.min(CARD_MAX_H, screenHeight - 8);
    }

    public static void card(Canvas c, Rect r) {
        c.part(Canvas.Part.CARD, r.x, r.y, r.w, r.h);
        rect(c, r.x, r.y, r.w, r.h, VOID);
        rect(c, r.x + 1, r.y + 1, r.w - 2, r.h - 2, FACE);
        rect(c, r.x + 1, r.y + 1, r.w - 2, 2, COPPER);
    }

    /** First and one-past-last x of the content inside a card. */
    public static int left(Rect card) {
        return card.x + MARGIN;
    }

    public static int contentWidth(Rect card) {
        return card.w - 2 * MARGIN;
    }

    /**
     * The header: icon, title, subtitle, and right of them up to two small grey lines that are left out when they
     * would run into the text. Returns the box of the "?" button (drawn here; {@code helpHot} = hovered or focused).
     */
    public static Rect header(Canvas c, Rect card, Icon icon, String title, String subtitle, int subtitleColour,
            String right1, String right2, boolean helpHot) {
        return header(c, card, icon, title, subtitle, subtitleColour, right1, right2, true, helpHot);
    }

    /** The same, for a page that has no "?" button of its own when {@code help} is false (a "?" page itself). */
    public static Rect header(Canvas c, Rect card, Icon icon, String title, String subtitle, int subtitleColour,
            String right1, String right2, boolean help, boolean helpHot) {
        int x = card.x, y = card.y;
        switch (icon) {
            case RED_LAMP -> lamp24(c, x + 10, y + 8, RED, RED_D, Glyph.BANG);
            case AMBER_LAMP -> lamp24(c, x + 10, y + 8, AMBER, AMBER_D, Glyph.BANG);
            case GREEN_LAMP -> lamp24(c, x + 10, y + 8, GREEN, GREEN_D, Glyph.TICK);
            case OFF_LAMP -> lamp24(c, x + 10, y + 8, 0, 0, Glyph.NONE);
            case QUESTION -> question24(c, x + 10, y + 8);
            default -> lever24(c, x + 10, y + 8);
        }
        Rect helpBox = helpBox(card);
        // the words stop short of the "?" (or the card's edge): a narrow screen cuts them with "..."
        int room = (help ? helpBox.x - 6 : card.x + card.w - 10) - (x + 42);
        title = fit(c, title, room);
        c.text(title, x + 42, y + 10, TEXT);
        int titleEnd = x + 42 + c.width(title), subEnd = x + 42;
        if (subtitle != null) {
            subtitle = fit(c, subtitle, room);
            c.text(subtitle, x + 42, y + 22, subtitleColour);
            subEnd += c.width(subtitle);
        }
        if (help) {
            c.part(Canvas.Part.BOX, helpBox.x, helpBox.y, helpBox.w, helpBox.h);
            raised(c, helpBox.x, helpBox.y, helpBox.w, helpBox.h, RAISED, BEVEL, FACE, helpHot ? TEXT : VOID);
            c.text("?", helpBox.x + 5, helpBox.y + 4, TEXT);
        }
        int r = card.x + card.w - (help ? 32 : 10);
        if (right1 != null && r - c.width(right1) >= titleEnd + 8) c.text(right1, r - c.width(right1), y + 10, BEVEL);
        if (right2 != null && r - c.width(right2) >= subEnd + 8) c.text(right2, r - c.width(right2), y + 22, BEVEL);
        return helpBox;
    }

    /** {@code text}, cut with "..." when it is wider than {@code room}. */
    public static String fit(Canvas c, String text, int room) {
        if (c.width(text) <= room) return text;
        String cut = text;
        while (cut.length() > 1 && c.width(cut.stripTrailing() + "...") > room) cut = cut.substring(0, cut.length() - 1);
        return cut.stripTrailing() + "...";
    }

    /** The "?" button: 15 by 15 in the top right corner. */
    public static Rect helpBox(Rect card) {
        return new Rect(card.x + card.w - 25, card.y + 8, 15, 15);
    }

    // ---- tabs ----

    /** A tab: its words and, when not null, the small amber number after them. */
    /** A tab's name and its count; the count is amber, or red when what it counts holds a problem (0.31). */
    public record TabLabel(String label, String badge, int badgeColor) {
        public TabLabel(String label) {
            this(label, null);
        }

        public TabLabel(String label, String badge) {
            this(label, badge, AMBER);
        }
    }

    /** How a row of tabs is laid out: the side padding that was needed, each tab's box, and whether it fits. */
    public record TabRow(int padding, List<Rect> boxes, int width, boolean fits) {
    }

    private static int tabWidth(Canvas c, TabLabel t, int pad) {
        return c.width(t.label) + 2 * pad + (t.badge == null ? 0 : c.width(t.badge) + 4);
    }

    /**
     * Lays the tabs out in one row starting at x, y. Side padding starts at 8 and shrinks to 4 until the row fits in
     * {@code room}. A screen with an optional tab (Last crash) leaves it out itself before calling this.
     */
    public static TabRow tabRow(Canvas c, List<TabLabel> tabs, int x, int y, int room) {
        int pad = TAB_PADS[0], total = 0;
        for (int p : TAB_PADS) {
            pad = p;
            total = 0;
            for (int i = 0; i < tabs.size(); i++) total += tabWidth(c, tabs.get(i), p) + (i > 0 ? 2 : 0);
            if (total <= room) break;
        }
        List<Rect> boxes = new ArrayList<>();
        int tx = x;
        for (TabLabel t : tabs) {
            int w = tabWidth(c, t, pad);
            boxes.add(new Rect(tx, y, w, TAB_H));
            tx += w + 2;
        }
        return new TabRow(pad, boxes, total, total <= room);
    }

    /** Draws the row under the header: the open tab opens into the panel, the others are dark. */
    public static TabRow tabs(Canvas c, Rect card, List<TabLabel> tabs, int open, int hot) {
        int x = left(card), y = card.y + HEADER_H, room = contentWidth(card);
        TabRow row = tabRow(c, tabs, x, y, room);
        rect(c, x, y + TAB_H - 1, room, 1, VOID);
        for (int i = 0; i < tabs.size(); i++) {
            Rect b = row.boxes.get(i);
            TabLabel t = tabs.get(i);
            c.part(Canvas.Part.BOX, b.x, b.y, b.w, TAB_H);
            rect(c, b.x, b.y, b.w, TAB_H, i == hot && i != open ? TEXT : VOID);
            if (i == open) {
                rect(c, b.x + 1, b.y + 1, b.w - 2, TAB_H - 1, FACE);
                rect(c, b.x + 1, b.y + 1, b.w - 2, 1, COPPER);
            } else {
                rect(c, b.x + 1, b.y + 1, b.w - 2, TAB_H - 2, RECESS);
            }
            c.text(t.label, b.x + row.padding, b.y + 4, i == open ? TEXT : MUTED);
            if (t.badge != null) c.text(t.badge, b.x + row.padding + c.width(t.label) + 4, b.y + 4, t.badgeColor);
        }
        return row;
    }

    // ---- text ----

    /**
     * Word-wrapped text in several colours, no shadow: String, colour, String, colour... A word wider than the line is
     * cut at the line's end. Returns the y under the last line, so the next part can go there.
     */
    public static int text(Canvas c, int x, int y, int maxWidth, Object... parts) {
        parts = checkengine.core.ui.Marks.parts(parts); // marked mod names: parts of their own, in blue (0.31)
        int cx = x, space = c.width("a a") - 2 * c.width("a");
        for (int i = 0; i + 1 < parts.length; i += 2) {
            String s = (String) parts[i];
            int colour = (Integer) parts[i + 1], p = 0;
            while (p < s.length()) {
                if (s.charAt(p) == '\n') { cx = x; y += LINE; p++; continue; }
                if (s.charAt(p) == ' ') { if (cx > x) cx += space; p++; continue; }
                int e = p;
                while (e < s.length() && s.charAt(e) != ' ' && s.charAt(e) != '\n') e++;
                String word = s.substring(p, e);
                int w = c.width(word);
                if (cx > x && cx + w > x + maxWidth) { cx = x; y += LINE; }
                else if (cx > x && aloneLast(c, s, e, i + 2 >= parts.length || ((String) parts[i + 2]).startsWith("\n"), cx + w, x + maxWidth, w, maxWidth, space)) {
                    // the last word would sit alone on a line (2026-12-01: any length): this word goes down with it
                    cx = x;
                    y += LINE;
                }
                // a word wider than the whole line (a class name, a file path): cut it where the line ends
                while (w > maxWidth && word.length() > 1) {
                    int n = word.length() - 1;
                    while (n > 1 && c.width(word.substring(0, n)) > maxWidth) n--;
                    c.text(word.substring(0, n), cx, y, colour);
                    word = word.substring(n);
                    w = c.width(word);
                    cx = x;
                    y += LINE;
                }
                c.text(word, cx, y, colour);
                cx += w;
                p = e;
            }
        }
        return y + LINE;
    }

    /**
     * Whether the word after the one ending at {@code e} is the text's last (before a line break or the end) and would
     * wrap alone, while both fit together on a new line. Any length (2026-12-01).
     */
    private static boolean aloneLast(Canvas c, String s, int e, boolean lastPart, int after, int lineEnd, int w,
                                     int maxWidth, int space) {
        int p = e;
        while (p < s.length() && s.charAt(p) == ' ') p++;
        if (p == e || p >= s.length() || s.charAt(p) == '\n') return false;
        int q = p;
        while (q < s.length() && s.charAt(q) != ' ' && s.charAt(q) != '\n') q++;
        String next = s.substring(p, q);
        int r = q;
        while (r < s.length() && s.charAt(r) == ' ') r++;
        boolean last = r < s.length() ? s.charAt(r) == '\n' : lastPart;
        if (!last) return false;
        int nw = c.width(next);
        return after + space + nw > lineEnd && w + space + nw <= maxWidth;
    }

    /** How many lines {@link #text} needs. */
    public static int lines(Canvas c, int maxWidth, Object... parts) {
        return text(Canvas.measuring(c), 0, 0, maxWidth, parts) / LINE;
    }

    // ---- hover tips ----

    /** Widest a hover tip gets before it wraps, and how long the mouse rests on a button before its tip shows. */
    public static final int TIP_W = 200, TIP_DELAY_MS = 500;

    /** A hover tip laid out: its box on the screen and its text. */
    public record Tip(Rect box, String text) {
    }

    /**
     * Where the tip for the button at {@code anchor} goes: centred above it, below it when there's no room above, and
     * never past an edge of the screen (it wraps to fit a narrow screen).
     */
    public static Tip tip(Canvas c, String text, Rect anchor, int screenWidth, int screenHeight) {
        return tip(c, text, anchor, new Rect(0, 0, screenWidth, screenHeight));
    }

    /** The same inside {@code area} (the window before loading is only as big as its card). */
    public static Tip tip(Canvas c, String text, Rect anchor, Rect area) {
        return tip(c, text, anchor, area, List.of());
    }

    /** The same with the other buttons known ({@code others}); a tip may cover them, so only its own button counts. */
    public static Tip tip(Canvas c, String text, Rect anchor, Rect area, List<Rect> others) {
        return tip(c, text, anchor, area, others, List.of());
    }

    /**
     * The one rule for where a hover tip goes (2026-12-01, second version): the closest spot above or below the
     * button that covers no line of text ({@code words}); it may cover other buttons or rows ({@code buttons}): moving
     * the mouse away clears it. Above wins a tie. Only when no spot anywhere is clear of text: plain above the button
     * (below it when there's no room above). A tip never covers its own button.
     */
    public static Tip tip(Canvas c, String text, Rect anchor, Rect area, List<Rect> buttons, List<Rect> words) {
        Tip t = near(c, text, anchor, area, words);
        return t != null ? t : plain(c, text, anchor, area);
    }

    private static int[] tipSize(Canvas c, String text, Rect area) {
        int room = Math.max(8, Math.min(TIP_W, area.w() - 16));
        int textW = Math.min(room, c.width(text));
        return new int[] {textW + 8, lines(c, textW, text, TEXT) * LINE + 6};
    }

    private static boolean clear(Rect box, Rect anchor, List<Rect> others) {
        if (overlaps(box, anchor)) return false;
        for (Rect o : others) if (overlaps(box, o)) return false;
        return true;
    }

    /**
     * The closest spot to the button that is clear of {@code others}: gaps of 3, 5, 7... pixels, above before below at
     * the same gap, and at each place centred, then lined up with the button's left or right edge; null if none is.
     */
    private static Tip near(Canvas c, String text, Rect anchor, Rect area, List<Rect> others) {
        int[] size = tipSize(c, text, area);
        int w = size[0], h = size[1];
        int minX = area.x() + 4, maxX = area.right() - 4 - w, minY = area.y() + 4, maxY = area.bottom() - 4 - h;
        int[] xs = {anchor.x() + anchor.w() / 2 - w / 2, anchor.x(), anchor.right() - w};
        for (int gap = 3; ; gap += 2) {
            int above = anchor.y() - h - gap, below = anchor.bottom() + gap;
            boolean any = false;
            for (int y : new int[] {above, below}) {
                if (y < minY || y > maxY) continue;
                any = true;
                for (int x0 : xs) {
                    Rect box = new Rect(Math.max(minX, Math.min(x0, maxX)), y, w, h);
                    if (clear(box, anchor, others)) return new Tip(box, text);
                }
            }
            if (!any && above < minY && below > maxY) return null;
        }
    }

    /**
     * A tip right on a small box (a start's box on the Health tab): centred just above it, below it when there's no
     * room above; it may cover text, since the eye is on the box. Button tips keep the rule of {@link #tip}.
     */
    public static Tip onBox(Canvas c, String text, Rect box, Rect area) {
        return plain(c, text, box, area);
    }

    private static Tip plain(Canvas c, String text, Rect anchor, Rect area) {
        int[] size = tipSize(c, text, area);
        int w = size[0], h = size[1];
        int minX = area.x() + 4, maxX = area.right() - 4 - w, minY = area.y() + 4, maxY = area.bottom() - 4 - h;
        int x = Math.max(minX, Math.min(anchor.x() + anchor.w() / 2 - w / 2, maxX));
        int y = anchor.y() - h - 3;
        if (y < minY) y = anchor.bottom() + 3;
        y = Math.max(minY, Math.min(y, maxY));
        return new Tip(new Rect(x, y, w, h), text);
    }

    /** Whether two boxes share at least one pixel. */
    public static boolean overlaps(Rect a, Rect b) {
        return a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }

    /** Draws a tip: a dark plate with a thin outline, the text wrapped inside. */
    public static void tip(Canvas c, Tip t) {
        Rect b = t.box();
        rect(c, b.x(), b.y(), b.w(), b.h(), VOID);
        outline(c, b.x(), b.y(), b.w(), b.h(), BEVEL);
        text(c, b.x() + 4, b.y() + 3, b.w() - 8, t.text(), TEXT);
    }

    // ---- rows, lamps, levers ----

    /** A row you can click: a dark strip with a ">" at its right end. Text goes at x + 6, y + 4. */
    public static void row(Canvas c, int x, int y, int w, boolean hot) {
        c.part(Canvas.Part.BOX, x, y, w, ROW_H);
        rect(c, x, y, w, ROW_H, RECESS);
        outline(c, x, y, w, ROW_H, hot ? TEXT : VOID);
        c.text(">", x + w - 10, y + 4, hot ? TEXT : MUTED);
    }

    /**
     * A clickable row with a main text and a quieter summary after it; the summary is left out when it doesn't fit.
     * Returns whether the summary was drawn.
     */
    public static boolean row(Canvas c, int x, int y, int w, String main, String summary, boolean hot) {
        row(c, x, y, w, hot);
        c.text(main, x + 6, y + 4, TEXT);
        int after = x + 6 + c.width(main) + 8;
        boolean fits = summary != null && after + c.width(summary) <= x + w - 18;
        if (fits) c.text(summary, after, y + 4, MUTED);
        return fits;
    }

    /** A plain bar in a slot, e.g. this launch's start time against the usual one (the marker). 10 high. */
    public static void meter(Canvas c, int x, int y, int w, int value, int marker, int max) {
        c.part(Canvas.Part.LAMP, x, y, w, 10);
        rect(c, x, y, w, 10, RECESS);
        outline(c, x, y, w, 10, VOID);
        int room = w - 2;
        rect(c, x + 1, y + 1, Math.max(0, Math.min(room, room * value / Math.max(1, max))), 8, BEVEL);
        if (marker >= 0) rect(c, x + 1 + Math.max(0, Math.min(room - 2, room * marker / Math.max(1, max))), y + 1, 2, 8, TEXT);
    }

    private static final String[] TICK7 = {"......#", ".....##", "#...##.", "##.##..", ".###...", "..#....", "......."};
    private static final String[] BANG7 = {"..##...", "..##...", "..##...", "..##...", ".......", "..##...", "..##..."};
    private static final String[] CROSS7 = {"##...##", ".##.##.", "..###..", "..###..", ".##.##.", "##...##", "......."};
    private static final String[] TICK5 = {"....#", "...##", "#.##.", "###..", ".#..."};
    private static final String[] CROSS5 = {"#...#", ".#.#.", "..#..", ".#.#.", "#...#"};
    private static final String[] BANG5 = {"..#..", "..#..", "..#..", ".....", "..#.."};

    private static void pattern(Canvas c, int x, int y, String[] p, int rgb) {
        for (int j = 0; j < p.length; j++) {
            for (int i = 0; i < p[j].length(); i++) if (p[j].charAt(i) == '#') rect(c, x + i, y + j, 1, 1, rgb);
        }
    }

    private static String[] glyph(Glyph g, boolean large) {
        return switch (g) {
            case TICK -> large ? TICK7 : TICK5;
            case CROSS -> large ? CROSS7 : CROSS5;
            case BANG -> large ? BANG7 : BANG5;
            default -> null;
        };
    }

    /** The big header lamp, 24 by 24. {@code lit} = 0 for a lamp that is off. */
    public static void lamp24(Canvas c, int x, int y, int lit, int shade, Glyph glyph) {
        c.part(Canvas.Part.LAMP, x, y, 24, 24);
        raised(c, x, y, 24, 24, RAISED, BEVEL, FACE, VOID);
        rect(c, x + 2, y + 2, 20, 1, BEVEL);
        rect(c, x + 2, y + 2, 1, 20, BEVEL);
        rect(c, x + 4, y + 4, 16, 16, VOID);
        rect(c, x + 5, y + 5, 14, 14, lit == 0 ? RECESS : lit);
        outline(c, x + 5, y + 5, 14, 14, lit == 0 ? FACE : shade);
        rect(c, x + 7, y + 7, 2, 2, lit == 0 ? BEVEL : TEXT);
        String[] p = glyph(glyph, true);
        // the X goes one pixel down and right, so it does not touch the light pixel (2026-12-01)
        int g = glyph == Glyph.CROSS ? 10 : 9;
        if (p != null) pattern(c, x + g, y + g, p, lit == 0 ? BEVEL : lit == RED ? TEXT : VOID);
    }

    private static final String[] QUESTION10 = {
        "..####..",
        ".######.",
        "##....##",
        "......##",
        ".....##.",
        "....##..",
        "...##...",
        "........",
        "...##...",
        "...##...",
    };

    /** The header glyph of a "?" page: a question mark in the same 24 by 24 socket. */
    public static void question24(Canvas c, int x, int y) {
        c.part(Canvas.Part.LAMP, x, y, 24, 24);
        raised(c, x, y, 24, 24, RAISED, BEVEL, FACE, VOID);
        rect(c, x + 2, y + 2, 20, 1, BEVEL);
        rect(c, x + 2, y + 2, 1, 20, BEVEL);
        rect(c, x + 4, y + 4, 16, 16, VOID);
        rect(c, x + 5, y + 5, 14, 14, RECESS);
        pattern(c, x + 8, y + 7, QUESTION10, TEXT);
    }

    /** The header glyph of SETTINGS: a lever in the same 24 by 24 socket. */
    public static void lever24(Canvas c, int x, int y) {
        c.part(Canvas.Part.LAMP, x, y, 24, 24);
        raised(c, x, y, 24, 24, RAISED, BEVEL, FACE, VOID);
        rect(c, x + 2, y + 2, 20, 1, BEVEL);
        rect(c, x + 2, y + 2, 1, 20, BEVEL);
        rect(c, x + 4, y + 9, 16, 7, VOID);
        rect(c, x + 5, y + 10, 14, 5, RECESS);
        rect(c, x + 5, y + 10, 7, 5, GREEN_D);
        raised(c, x + 12, y + 5, 7, 15, MUTED, TEXT, BEVEL, VOID);
    }

    /** A small lamp, 14 by 14. {@code lit} = 0 for off. */
    public static void lamp14(Canvas c, int x, int y, int lit, int shade, Glyph glyph) {
        c.part(Canvas.Part.LAMP, x, y, 14, 14);
        raised(c, x, y, 14, 14, RAISED, BEVEL, FACE, VOID);
        rect(c, x + 2, y + 2, 10, 10, VOID);
        rect(c, x + 3, y + 3, 8, 8, lit == 0 ? RECESS : lit);
        rect(c, x + 3, y + 3, 1, 1, lit == 0 ? BEVEL : TEXT);
        String[] p = glyph(glyph, false);
        // the X goes one pixel down and right, so it does not touch the light pixel (2026-12-01)
        int g = glyph == Glyph.CROSS ? 5 : 4;
        if (p != null) pattern(c, x + g, y + g, p, lit == AMBER || lit == GREEN ? shade : TEXT);
    }

    public static void lampWorked(Canvas c, int x, int y) {
        lamp14(c, x, y, GREEN, GREEN_D, Glyph.TICK);
    }

    public static void lampCrashed(Canvas c, int x, int y) {
        lamp14(c, x, y, RED, RED_D, Glyph.CROSS);
    }

    public static void lampWarning(Canvas c, int x, int y) {
        lamp14(c, x, y, AMBER, AMBER_D, Glyph.BANG);
    }

    public static void lampOff(Canvas c, int x, int y) {
        lamp14(c, x, y, 0, 0, Glyph.NONE);
    }

    /** Width of a lever with its word: the lever is 22 wide, then 4, then the word. */
    public static final int LEVER_W = 22, LEVER_H = 12;

    /** A lever, handle right and green when on. The caller writes On / Off next to it. */
    public static void lever(Canvas c, int x, int y, boolean on, boolean hot) {
        c.part(Canvas.Part.LAMP, x, y, LEVER_W, LEVER_H);
        rect(c, x, y, LEVER_W, LEVER_H, RECESS);
        outline(c, x, y, LEVER_W, LEVER_H, hot ? TEXT : VOID);
        if (on) rect(c, x + 1, y + 1, 20, 10, GREEN_D);
        raised(c, on ? x + 13 : x + 1, y + 1, 8, 10, MUTED, TEXT, BEVEL, VOID);
    }

    // ---- buttons ----

    public static int buttonWidth(Canvas c, String label) {
        return buttonWidth(c, label, BUTTON_PADS[0]);
    }

    /** A button with {@code pad} pixels each side of its words. */
    public static int buttonWidth(Canvas c, String label, int pad) {
        return c.width(label) + 2 * pad;
    }

    /** A button, 20 high. Copper with dark text when it is the recommended action. */
    public static void button(Canvas c, Rect r, String label, boolean recommended, boolean hot) {
        c.part(Canvas.Part.BOX, r.x, r.y, r.w, r.h);
        if (recommended) raised(c, r.x, r.y, r.w, r.h, COPPER, PAPER, AMBER_D, hot ? TEXT : VOID);
        else if (hot) raised(c, r.x, r.y, r.w, r.h, BEVEL, MUTED, RAISED, TEXT);
        else raised(c, r.x, r.y, r.w, r.h, RAISED, BEVEL, FACE, VOID);
        c.text(label, r.x + (r.w - c.width(label)) / 2, r.y + (r.h - 8) / 2, recommended ? VOID : TEXT);
    }

    /** A small button inside a list ("Show again"), 14 high, its right edge at {@code right}. Returns its box. */
    public static Rect smallButton(Canvas c, int right, int y, String label, boolean hot) {
        Rect r = new Rect(right - c.width(label) - 12, y, c.width(label) + 12, SMALL_H);
        button(c, r, label, false, hot);
        return r;
    }

    /** One button of the bottom bar. */
    public record BarButton(String label, Rect box, boolean recommended) {
    }

    /** The bottom bar laid out: its buttons left to right, and the label that had to be left out (or null). */
    public record Bar(List<BarButton> buttons, String dropped, boolean fits, int padding) {
        public Bar(List<BarButton> buttons, String dropped, boolean fits) {
            this(buttons, dropped, fits, BUTTON_PADS[0]);
        }
    }

    /**
     * Lays out the one bottom bar. {@code left} are the actions, the first one copper when {@code recommended};
     * {@code right} ends with the closing word. When the bar is too long for the card, {@code droppable} (one of the
     * right-hand labels, e.g. Copy for help) is left out; the screen then offers it somewhere else. Before that, the
     * buttons' side padding shrinks from 8 to 4 (as the tabs do); a button is left out only when it still doesn't fit.
     */
    public static Bar bar(Canvas c, Rect card, int y, List<String> left, boolean recommended, List<String> right,
            String droppable) {
        int room = contentWidth(card);
        List<String> rightNow = new ArrayList<>(right);
        String dropped = null;
        int pad = BUTTON_PADS[0];
        for (int p : BUTTON_PADS) {
            pad = p;
            if (barWidth(c, left, rightNow, p) <= room) break;
        }
        if (barWidth(c, left, rightNow, pad) > room && droppable != null && rightNow.remove(droppable)) {
            dropped = droppable;
            // without it the bar may fit with more padding again
            for (int p : BUTTON_PADS) {
                pad = p;
                if (barWidth(c, left, rightNow, p) <= room) break;
            }
        }
        List<BarButton> out = new ArrayList<>();
        int x = left(card);
        for (int i = 0; i < left.size(); i++) {
            int w = buttonWidth(c, left.get(i), pad);
            out.add(new BarButton(left.get(i), new Rect(x, y, w, BUTTON_H), recommended && i == 0));
            x += w + GAP;
        }
        int rx = left(card) + room;
        List<BarButton> rightBoxes = new ArrayList<>();
        for (int i = rightNow.size() - 1; i >= 0; i--) {
            int w = buttonWidth(c, rightNow.get(i), pad);
            rx -= w;
            rightBoxes.add(0, new BarButton(rightNow.get(i), new Rect(rx, y, w, BUTTON_H), false));
            rx -= GAP;
        }
        out.addAll(rightBoxes);
        return new Bar(out, dropped, barWidth(c, left, rightNow, pad) <= room, pad);
    }

    private static int barWidth(Canvas c, List<String> left, List<String> right, int pad) {
        int w = 0, n = left.size() + right.size();
        for (String s : left) w += buttonWidth(c, s, pad);
        for (String s : right) w += buttonWidth(c, s, pad);
        return w + Math.max(0, n - 1) * GAP;
    }

    /** Draws a laid-out bar with the divider line above it; {@code hot} is the hovered or focused button, or -1. */
    public static void bar(Canvas c, Rect card, Bar bar, int hot) {
        if (bar.buttons.isEmpty()) return;
        int y = bar.buttons.get(0).box.y;
        divider(c, left(card), y - 5, contentWidth(card));
        for (int i = 0; i < bar.buttons.size(); i++) {
            BarButton b = bar.buttons.get(i);
            button(c, b.box, b.label, b.recommended, i == hot);
        }
    }

    /** Height a card needs below its body for the bar: divider, gap, buttons, bottom margin. */
    public static final int BAR_SPACE = 7 + BUTTON_H + 6;

    // ---- a body that scrolls ----

    /**
     * The body of a card: everything between the header (and tabs) and the bar. When the content is taller than the
     * room, the header, tabs and bar stay where they are and the body scrolls.
     *
     * @param box     where the body is on screen
     * @param content how tall the content is
     * @param scroll  how far it is scrolled, already kept inside 0..{@link #maxScroll}
     */
    public record Body(Rect box, int content, int scroll) {
        public int maxScroll() {
            return Math.max(0, content - box.h);
        }

        public boolean scrolls() {
            return content > box.h;
        }

        /** The y to start drawing the content at. */
        public int top() {
            return box.y - scroll;
        }
    }

    /** The body for a card whose content is {@code content} tall, scrolled by {@code wanted} (clamped). */
    public static Body body(Rect box, int content, int wanted) {
        int max = Math.max(0, content - box.h);
        return new Body(box, content, Math.max(0, Math.min(max, wanted)));
    }

    /** Call before drawing the content of a body, and {@link #endBody} after: nothing spills over header or bar. */
    public static void beginBody(Canvas c, Body body) {
        c.clip(body.box.x, body.box.y, body.box.right(), body.box.bottom());
    }

    /** Ends the body and, when it scrolls, draws the thin scroll mark at its right edge. */
    public static void endBody(Canvas c, Body body) {
        c.unclip();
        if (!body.scrolls()) return;
        int track = body.box.h, thumb = Math.max(8, track * body.box.h / body.content);
        int at = body.maxScroll() == 0 ? 0 : (track - thumb) * body.scroll / body.maxScroll();
        rect(c, body.box.right() + 3, body.box.y, 2, track, RECESS);
        rect(c, body.box.right() + 3, body.box.y + at, 2, thumb, MUTED);
    }

    /**
     * Sizes a card: {@code top} is the height of the header (and tabs), {@code content} the body's height. The card is
     * as tall as it needs, up to the screen; then the body gets what is left and scrolls.
     */
    public static Rect cardFor(int screenWidth, int screenHeight, int top, int content) {
        return cardAt(screenWidth, screenHeight, Math.min(maxCardHeight(screenHeight), top + content + BAR_SPACE));
    }

    /** The body box of a card sized by {@link #cardFor}. */
    public static Rect bodyBox(Rect card, int top) {
        return new Rect(left(card), card.y + top, contentWidth(card), card.h - top - BAR_SPACE);
    }

    /** The y of the bar's buttons in a card. */
    public static int barY(Rect card) {
        return card.bottom() - 6 - BUTTON_H;
    }
}
