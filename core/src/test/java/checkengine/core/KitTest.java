package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import checkengine.core.ui.kit.Kit.Rect;
import checkengine.core.ui.kit.Kit.TabLabel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The parts kit's rules, checked on a canvas where every letter is 6 wide and a space 4, like the game's font on average. */
class KitTest {
    /** Remembers what was drawn. */
    static final class Paper implements Canvas {
        final List<String> texts = new ArrayList<>();
        final Set<Integer> colours = new HashSet<>();
        final List<int[]> textAt = new ArrayList<>();
        int[] clip;
        int clips, drawnOutsideClip;

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
            colours.add(rgb);
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
            texts.add(text);
            textAt.add(new int[] {x, y});
            colours.add(rgb);
        }

        @Override
        public int width(String text) {
            int w = 0;
            for (char ch : text.toCharArray()) w += ch == ' ' ? 4 : 6;
            return w;
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
            clip = new int[] {x0, y0, x1, y1};
            clips++;
        }

        @Override
        public void unclip() {
            clip = null;
        }
    }

    private static final List<TabLabel> HEALTH = List.of(new TabLabel("Health"), new TabLabel("Mods"),
            new TabLabel("Go back"), new TabLabel("Warnings", "1"), new TabLabel("Last crash"));

    @Test
    void exactlyTheSeventeenColours() {
        assertEquals(17, new HashSet<>(Kit.PALETTE).size());
        assertEquals(List.of(0x0B0D12, 0x171A22, 0x2B303B, 0x3E4553, 0x5E6777, 0xA9AFBC, 0xF2F0E8, 0x4FD06A, 0x1F7A3A,
                0xF2B233, 0x9A5F12, 0xE8503F, 0x8E211C, 0xC4733D, 0xDCCFA8, 0x9C8B63, 0x3B82F6), Kit.PALETTE);
    }

    @Test
    void everyPartDrawsOnlyPaletteColours() {
        Paper p = new Paper();
        Rect card = Kit.cardFor(427, 240, 60, 84);
        Kit.card(p, card);
        for (Kit.Icon icon : Kit.Icon.values()) Kit.header(p, card, icon, "TITLE", "sub", Kit.RED, "CE-11", "29 Nov", true);
        Kit.tabs(p, card, HEALTH, 0, 2);
        Kit.text(p, 10, 10, 100, "Likely: ", Kit.AMBER, "Demo Machines", Kit.TEXT);
        Kit.row(p, 10, 10, 200, "2 changes", "1 new", true);
        Kit.meter(p, 10, 10, 200, 42, 45, 60);
        Kit.lampWorked(p, 0, 0);
        Kit.lampCrashed(p, 0, 0);
        Kit.lampWarning(p, 0, 0);
        Kit.lampOff(p, 0, 0);
        Kit.lever(p, 0, 0, true, true);
        Kit.lever(p, 0, 0, false, false);
        Kit.smallButton(p, 300, 10, "Show again", true);
        Kit.Bar bar = Kit.bar(p, card, Kit.barY(card), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), "Copy for help");
        Kit.bar(p, card, bar, 1);
        Kit.Body body = Kit.body(Kit.bodyBox(card, 60), 500, 40);
        Kit.beginBody(p, body);
        Kit.endBody(p, body);
        assertTrue(Kit.PALETTE.containsAll(p.colours), p.colours.toString());
    }

    /** Every pixel drawn, last colour wins. */
    static final class Pixels implements Canvas {
        final java.util.Map<Long, Integer> at = new java.util.HashMap<>();

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) at.put(((long) x << 32) | (y & 0xFFFFFFFFL), rgb);
        }

        int get(int x, int y) {
            return at.getOrDefault(((long) x << 32) | (y & 0xFFFFFFFFL), -1);
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
        }

        @Override
        public int width(String text) {
            return text.length() * 6;
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
        }

        @Override
        public void unclip() {
        }
    }

    @Test
    void theRedXNeverTouchesTheLampsLightPixel() {
        // 2026-12-01: the X sat corner to corner with the light pixel at the top left and looked joined to it
        Pixels small = new Pixels();
        Kit.lampCrashed(small, 0, 0);
        assertEquals(Kit.TEXT, small.get(3, 3), "the light pixel");
        for (int[] d : new int[][] {{1, 0}, {0, 1}, {1, 1}}) assertEquals(Kit.RED, small.get(3 + d[0], 3 + d[1]));
        Pixels big = new Pixels();
        Kit.lamp24(big, 0, 0, Kit.RED, Kit.RED_D, Kit.Glyph.CROSS);
        for (int y = 7; y <= 9; y++) for (int x = 7; x <= 9; x++) {
            if (x <= 8 && y <= 8) assertEquals(Kit.TEXT, big.get(x, y), "the light pixels");
            else assertEquals(Kit.RED, big.get(x, y), "nothing next to the light pixels at " + x + "," + y);
        }
    }

    @Test
    void theCardIs404WideOrTheScreenMinusFourEachSide() {
        assertEquals(404, Kit.cardWidth(427));
        assertEquals(404, Kit.cardWidth(480));
        assertEquals(312, Kit.cardWidth(320));
        Rect card = Kit.cardFor(427, 240, 60, 84);
        assertEquals(new Rect(11, 31, 404, 177), card, "the CRASH HELP card of the mockup");
        assertEquals(new Rect(card.x() + 404 - 25, card.y() + 8, 15, 15), Kit.helpBox(card), "? sits top right");
    }

    @Test
    void tabsKeepTheirPaddingWhileTheyFitThenShrinkItToFour() {
        Paper p = new Paper();
        Kit.TabRow wide = Kit.tabRow(p, HEALTH, 10, 38, 384);
        assertEquals(8, wide.padding());
        assertTrue(wide.fits());
        assertEquals(5, wide.boxes().size());
        Kit.TabRow tight = Kit.tabRow(p, HEALTH, 10, 38, wide.width() - 1);
        assertEquals(7, tight.padding(), "one step is enough here");
        assertEquals(wide.width() - 10, tight.width());
        assertTrue(tight.fits());
        Kit.TabRow tighter = Kit.tabRow(p, HEALTH, 10, 38, wide.width() - 40);
        assertEquals(4, tighter.padding());
        assertTrue(tighter.fits());
        Kit.TabRow tooSmall = Kit.tabRow(p, HEALTH, 10, 38, wide.width() - 41);
        assertEquals(4, tooSmall.padding(), "never below four");
        assertFalse(tooSmall.fits());
        // boxes sit side by side, 2 apart
        for (int i = 1; i < wide.boxes().size(); i++) {
            assertEquals(wide.boxes().get(i - 1).right() + 2, wide.boxes().get(i).x());
        }
    }

    @Test
    void theBarPutsActionsLeftAndTheClosingWordFarRight() {
        Paper p = new Paper();
        Rect card = Kit.cardFor(427, 240, 60, 84);
        Kit.Bar bar = Kit.bar(p, card, Kit.barY(card), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), "Copy for help");
        assertNull(bar.dropped());
        assertTrue(bar.fits());
        assertEquals(List.of("Go back", "Find the Bad Mod", "Copy for help", "Continue"),
                bar.buttons().stream().map(Kit.BarButton::label).toList());
        assertEquals(Kit.left(card), bar.buttons().get(0).box().x());
        assertEquals(Kit.left(card) + Kit.contentWidth(card), bar.buttons().get(3).box().right());
        assertTrue(bar.buttons().get(0).recommended(), "copper: the recommended action");
        assertFalse(bar.buttons().get(1).recommended());
        assertFalse(bar.buttons().get(3).recommended());
    }

    @Test
    void copperOnlyWhenThereIsARecommendedAction() {
        Paper p = new Paper();
        Rect card = Kit.cardFor(427, 240, 60, 100);
        Kit.Bar health = Kit.bar(p, card, Kit.barY(card), List.of("Settings"), false, List.of("Continue"), null);
        assertTrue(health.buttons().stream().noneMatch(Kit.BarButton::recommended));
        Kit.bar(p, card, health, -1);
        assertFalse(p.colours.contains(Kit.COPPER), "no copper anywhere in a bar without a recommended action");
    }

    @Test
    void aBarThatIsTooLongDropsTheDroppableButtonOnly() {
        Paper p = new Paper();
        Rect narrow = Kit.cardFor(320, 240, 60, 84);
        Kit.Bar bar = Kit.bar(p, narrow, Kit.barY(narrow), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), "Copy for help");
        assertEquals("Copy for help", bar.dropped());
        assertEquals(List.of("Go back", "Find the Bad Mod", "Continue"), bar.buttons().stream().map(Kit.BarButton::label).toList());
        assertTrue(bar.fits());
        Kit.Bar stuck = Kit.bar(p, narrow, Kit.barY(narrow), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), null);
        assertNull(stuck.dropped());
        assertFalse(stuck.fits(), "nothing may be dropped: the screen is told it doesn't fit");
    }

    @Test
    void continueInFrontOfTheGameDoneOnAPageOpenedFromAnotherScreen() {
        assertEquals("checkengine.screen.continue", Kit.closeKey(true));
        assertEquals("checkengine.screen.done", Kit.closeKey(false));
    }

    @Test
    void textWrapsAtWordsKeepsColoursAndSaysWhereItEnds() {
        Paper p = new Paper();
        // "Likely:" 42 + space 4 + "Demo" 24 + space 4 + "Machines" 48 = 122
        assertEquals(10, Kit.text(p, 0, 0, 122, "Likely: ", Kit.AMBER, "Demo Machines", Kit.TEXT));
        assertEquals(List.of("Likely:", "Demo", "Machines"), p.texts);
        assertEquals(20, Kit.text(p, 0, 0, 121, "Likely: ", Kit.AMBER, "Demo Machines", Kit.TEXT), "one pixel short: second line");
        assertEquals(1, Kit.lines(p, 122, "Likely: Demo Machines", Kit.TEXT));
        assertEquals(3, Kit.lines(p, 50, "Likely: Demo Machines", Kit.TEXT));
        assertEquals(2, Kit.lines(p, 500, "one\ntwo", Kit.TEXT), "a line break in the sentence is kept");
        // a word wider than the line (a class name, a path) is cut where the line ends, so nothing runs off the card
        assertEquals(1, Kit.lines(p, 60, "abcdefghij", Kit.TEXT), "exactly as wide as the line");
        assertEquals(2, Kit.lines(p, 59, "abcdefghij", Kit.TEXT));
        assertEquals(5, Kit.lines(p, 60, "at demo.machines.Crusher.tick(Crusher.java)", Kit.TEXT), "'at', then 40 letters at 10 a line");
        Paper cut = new Paper();
        Kit.text(cut, 0, 0, 60, "demo.machines.Crusher", Kit.TEXT);
        assertEquals(List.of("demo.machi", "nes.Crushe", "r"), cut.texts);
        for (String part : cut.texts) assertTrue(cut.width(part) <= 60, part);
    }

    @Test
    void aRowLeavesItsSummaryOutWhenItDoesNotFit() {
        Paper p = new Paper();
        assertTrue(Kit.row(p, 0, 0, 384, "2 changes since it last worked", "1 new, 1 updated", false));
        assertFalse(Kit.row(p, 0, 0, 200, "2 changes since it last worked", "1 new, 1 updated", false));
        assertTrue(p.texts.contains(">"));
    }

    @Test
    void theBodyScrollsOnlyWhenItIsTallerThanItsRoom() {
        Rect fits = Kit.cardFor(427, 240, 60, 84);
        assertEquals(60 + 84 + Kit.BAR_SPACE, fits.h());
        Kit.Body still = Kit.body(Kit.bodyBox(fits, 60), 84, 50);
        assertFalse(still.scrolls());
        assertEquals(0, still.scroll(), "nothing to scroll: stays at the top");

        Rect tall = Kit.cardFor(427, 240, 60, 400);
        assertEquals(232, tall.h(), "the card stops 4 pixels from each edge");
        assertEquals(4, tall.y());
        Rect box = Kit.bodyBox(tall, 60);
        assertEquals(232 - 60 - Kit.BAR_SPACE, box.h());
        assertEquals(Kit.barY(tall) - 7, box.bottom(), "the body ends where the bar's space begins");
        Kit.Body body = Kit.body(box, 400, 9999);
        assertTrue(body.scrolls());
        assertEquals(400 - box.h(), body.maxScroll());
        assertEquals(body.maxScroll(), body.scroll(), "kept inside the content");
        assertEquals(0, Kit.body(box, 400, -30).scroll());
        assertEquals(box.y() - 25, Kit.body(box, 400, 25).top());
    }

    @Test
    void theCardIsNeverTallerThan270HoweverBigTheScreen() {
        assertEquals(270, Kit.maxCardHeight(342), "a 1280x685 window at GUI scale 2");
        assertEquals(270, Kit.maxCardHeight(540));
        assertEquals(270, Kit.maxCardHeight(1080), "GUI scale 1 on a 1080p screen");
        assertEquals(270, Kit.maxCardHeight(278), "exactly the screen that just holds it");
        assertEquals(269, Kit.maxCardHeight(277), "one pixel less: the screen minus 4 each side wins");
        assertEquals(232, Kit.maxCardHeight(240));
        // long content on a big screen: the card stops at 270, sits in the middle, and the body scrolls
        Rect card = Kit.cardFor(640, 342, 60, 900);
        assertEquals(new Rect((640 - 404) / 2, (342 - 270) / 2, 404, 270), card);
        Kit.Body body = Kit.body(Kit.bodyBox(card, 60), 900, 0);
        assertTrue(body.scrolls());
        assertEquals(270 - 60 - Kit.BAR_SPACE, body.box().h());
        assertEquals(900 - body.box().h(), body.maxScroll());
        // short content is not stretched to 270
        assertEquals(177, Kit.cardFor(640, 342, 60, 84).h());
        // content that just fits does not scroll, one pixel more does
        int room = 270 - 60 - Kit.BAR_SPACE;
        assertFalse(Kit.body(Kit.bodyBox(Kit.cardFor(640, 342, 60, room), 60), room, 0).scrolls());
        assertTrue(Kit.body(Kit.bodyBox(Kit.cardFor(640, 342, 60, room + 1), 60), room + 1, 0).scrolls());
    }

    @Test
    void theBodyIsClippedSoNothingSpillsOverHeaderOrBar() {
        Paper p = new Paper();
        Rect card = Kit.cardFor(427, 240, 60, 400);
        Kit.Body body = Kit.body(Kit.bodyBox(card, 60), 400, 100);
        Kit.beginBody(p, body);
        assertEquals(body.box().y(), p.clip[1]);
        assertEquals(body.box().bottom(), p.clip[3]);
        Kit.endBody(p, body);
        assertNull(p.clip);
        assertEquals(1, p.clips);
    }

    @Test
    void headerDropsTheSmallGreyLinesWhenTheyWouldRunIntoTheText() {
        Paper wide = new Paper();
        Kit.header(wide, Kit.cardFor(427, 240, 60, 84), Kit.Icon.RED_LAMP, "CRASH HELP", "Your last game crashed", Kit.RED,
                "CE-11", "29 Nov 12:38", false);
        assertTrue(wide.texts.containsAll(List.of("CRASH HELP", "Your last game crashed", "CE-11", "29 Nov 12:38", "?")));
        Paper narrow = new Paper();
        Kit.header(narrow, new Rect(0, 0, 240, 100), Kit.Icon.RED_LAMP, "CRASH HELP", "Your last game crashed", Kit.RED,
                "CE-11", "29 Nov 12:38", false);
        assertTrue(narrow.texts.contains("CE-11"));
        assertFalse(narrow.texts.contains("29 Nov 12:38"), "it would touch the subtitle");
        assertTrue(narrow.texts.contains("?"));
    }

    @Test
    void aBarThatIsTooLongShrinksItsButtonPaddingBeforeDroppingAnything() {
        Paper p = new Paper();
        // 340 wide: 312 of room; the four buttons need 334 at padding 8 and 310 at padding 5
        Rect card = Kit.cardFor(340, 240, 60, 84);
        Kit.Bar bar = Kit.bar(p, card, Kit.barY(card), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), "Copy for help");
        assertNull(bar.dropped(), "padding shrinks first");
        assertEquals(5, bar.padding());
        assertTrue(bar.fits());
        assertEquals(Kit.left(card) + Kit.contentWidth(card), bar.buttons().get(3).box().right());
        assertEquals(p.width("Go back") + 10, bar.buttons().get(0).box().w());
        // wide enough: the usual padding
        Rect wide = Kit.cardFor(427, 240, 60, 84);
        assertEquals(8, Kit.bar(p, wide, Kit.barY(wide), List.of("Go back", "Find the Bad Mod"), true,
                List.of("Copy for help", "Continue"), "Copy for help").padding());
    }

    @Test
    void aTipNeverRunsPastAnEdgeOfTheScreen() {
        Paper p = new Paper();
        List<String> tips = List.of("Opens the full report with every detail",
                "Switches half the mods off each launch until the bad one is found. Every mod is switched back after",
                "Copies a short crash summary to paste in a help channel. No player name or folders", "Closes the game");
        // from the smallest game window (305x203 seen at the smallest size) up
        int checked = 0;
        for (int w = 300; w <= 900; w += 13) {
            for (int h = 200; h <= 520; h += 37) {
                for (Rect anchor : List.of(new Rect(0, 0, 40, 20), new Rect(w - 40, 0, 40, 20), new Rect(0, h - 20, 40, 20),
                        new Rect(w - 40, h - 20, 40, 20), new Rect(w / 2 - 30, h / 2, 60, 20))) {
                    for (String text : tips) {
                        Kit.Tip t = Kit.tip(p, text, anchor, w, h);
                        Rect b = t.box();
                        assertTrue(b.x() >= 0 && b.right() <= w, "tip runs past the left or right edge at " + w + "x" + h);
                        assertTrue(b.y() >= 0 && b.bottom() <= h, "tip runs past the top or bottom edge at " + w + "x" + h);
                        assertTrue(b.w() <= Kit.TIP_W + 8);
                        // the wrapped text stays inside the plate
                        Paper drawn = new Paper();
                        Kit.tip(drawn, t);
                        for (int i = 0; i < drawn.texts.size(); i++) {
                            int[] at = drawn.textAt.get(i);
                            assertTrue(at[0] + drawn.width(drawn.texts.get(i)) <= b.right() - 4, "text leaves the tip: " + text);
                            assertTrue(at[1] + Kit.LINE <= b.bottom(), "text below the tip: " + text);
                        }
                        checked++;
                    }
                }
            }
        }
        assertTrue(checked > 500);
        // room above the button: the tip sits above it, not over it
        Rect button = new Rect(300, 200, 60, 20);
        assertTrue(Kit.tip(p, "Closes the game", button, 427, 240).box().bottom() <= button.y());
    }

    @Test
    void aWrappedTextNeverLeavesTheLastWordAloneOnALine() {
        String title = "2 zoom mods: CE Stand-in Zoom A and CE Stand-in Zoom B";
        // 300 wide: "... Zoom" fits on line 1 and "B" alone would not
        Paper p = new Paper();
        Kit.text(p, 0, 0, 300, title, Kit.TEXT, "\nStill there since 1 Dec 17:03.", Kit.MUTED);
        int zoom = p.texts.lastIndexOf("Zoom"), b = p.texts.indexOf("B");
        assertEquals(p.textAt.get(zoom)[1], p.textAt.get(b)[1], "B goes down with the word before it");
        assertEquals(10, p.textAt.get(b)[1]);
        // a last word of any length goes down with the word before it (2026-12-01: "load." alone in Settings)
        Paper l = new Paper();
        Kit.text(l, 0, 0, 70, "aa bbbbbb ccccc", Kit.TEXT);
        assertEquals(0, l.textAt.get(0)[1]);
        assertEquals(10, l.textAt.get(1)[1], "bbbbbb goes down with the last word");
        assertEquals(10, l.textAt.get(2)[1]);
        assertEquals(2, Kit.lines(l, 70, "aa bbbbbb ccccc", Kit.TEXT));
        // when the line above holds one word only, nothing can go down: the last word wraps alone
        Paper q = new Paper();
        Kit.text(q, 0, 0, 50, "aaaaaa bbb", Kit.TEXT);
        assertEquals(0, q.textAt.get(0)[1]);
        assertEquals(10, q.textAt.get(1)[1]);
        // the line count follows the same rule
        assertEquals(2, Kit.lines(p, 300, title, Kit.TEXT));
    }
}
