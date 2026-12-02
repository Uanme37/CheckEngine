package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.core.ui.kit.Kit.Rect;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A screen described as data: laid out by the kit's rules, with a box for everything that can be clicked. */
class CardTest {
    private static List<Block> fix(String mod) {
        return List.of(
                new Card.Lamp(Card.LampKind.WARNING, "Likely: ", Kit.AMBER, mod, Kit.TEXT),
                new Card.Gap(6),
                new Card.Para("It was updated right before this crash.", Kit.MUTED),
                new Card.Gap(1),
                new Card.Para("Go back to " + mod + " 2.1, the version that worked.", Kit.TEXT),
                new Card.Gap(4),
                new Card.Row("changes", "2 changes since it last worked", "1 new, 1 updated"),
                new Card.Gap(5),
                new Card.Lamp(Card.LampKind.OFF, "Maybe: ", Kit.MUTED, "Demo Gadgets", Kit.TEXT, ", new since it last worked.", Kit.MUTED));
    }

    private static Card.Spec crash(int open, List<Block> lines) {
        return new Card.Spec(
                new Card.Header(Kit.Icon.RED_LAMP, "CRASH HELP", "Your last game crashed", Kit.RED, "CE-11", "29 Nov 12:38"),
                List.of(new Card.Tab(new Kit.TabLabel("Fix"), fix("Demo Machines")),
                        new Card.Tab(new Kit.TabLabel("Crash lines"), lines)),
                open,
                new Card.Bar(List.of(new Card.Button("goback", "Go back"), new Card.Button("find", "Find the Bad Mod")), true,
                        List.of(new Card.Button("copy", "Copy for help"), new Card.Button("close", "Continue")), "copy"));
    }

    /** WORLDS STILL USE REMOVED MODS as the game shows it: a row right above the bar. */
    private static Card.Spec worlds(int count) {
        List<Block> body = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            body.add(new Card.Lamp(Card.LampKind.CRASHED, "World: New World (" + i + ")", Kit.TEXT));
            body.add(new Card.Para("Demo Vents: 6 blocks, mostly dormant demo ochrum, dormant demo scoria", Kit.MUTED));
            body.add(new Card.Gap(4));
        }
        body.add(new Card.Divider());
        body.add(new Card.Para("Opening a world without the mod removes these for good, with what's inside them.", Kit.TEXT));
        body.add(new Card.Gap(4));
        body.add(new Card.Row("putback", "Switch them back on and quit", null, true));
        return new Card.Spec(new Card.Header(Kit.Icon.RED_LAMP, "WORLDS STILL USE REMOVED MODS",
                count + " worlds have things from mods that are gone", Kit.RED, null, null),
                List.of(new Card.Tab(null, body)), 0,
                new Card.Bar(List.of(new Card.Button("backup", "Back up worlds")), true,
                        List.of(new Card.Button("close", "Continue")), null));
    }

    /** BACK UP YOUR WORLDS FIRST? as the game shows it: the worlds played last right above the bar. */
    private static Card.Spec backup() {
        List<Block> body = new java.util.ArrayList<>();
        body.add(new Card.Lamp(Card.LampKind.WARNING, "Demo Machines: 1.0.0 -> 0.9.0", Kit.TEXT));
        body.add(new Card.Gap(4));
        body.add(new Card.Para("Worlds saved with the newer version can lose blocks and items from it, or not open.", Kit.TEXT,
                "\nA backup is a copy in your world list. Nothing else changes.", Kit.MUTED));
        body.add(new Card.Gap(4));
        body.add(new Card.Heading("Worlds played last"));
        for (String w : List.of("New World (3)", "New World (2)", "New World (1)")) body.add(new Card.Para(w, Kit.TEXT));
        return new Card.Spec(new Card.Header(Kit.Icon.AMBER_LAMP, "BACK UP YOUR WORLDS FIRST?", "A mod went back a version",
                Kit.AMBER, null, null), List.of(new Card.Tab(null, body)), 0,
                new Card.Bar(List.of(new Card.Button("backup", "Back up these worlds")), true,
                        List.of(new Card.Button("close", "Continue")), null));
    }

    /** Whether a tip of this size fits at {@code gap} pixels above (or below) the button, clear of every text line. */
    private static boolean roomAt(Rect tip, Rect a, Rect area, List<Rect> words, int gap, boolean above) {
        int w = tip.w(), h = tip.h();
        int minX = area.x() + 4, maxX = area.right() - 4 - w, minY = area.y() + 4, maxY = area.bottom() - 4 - h;
        int y = above ? a.y() - h - gap : a.bottom() + gap;
        if (y < minY || y > maxY) return false;
        for (int x0 : new int[] {a.x() + a.w() / 2 - w / 2, a.x(), a.right() - w}) {
            Rect box = new Rect(Math.max(minX, Math.min(x0, maxX)), y, w, h);
            if (!Kit.overlaps(box, a) && words.stream().noneMatch(o -> Kit.overlaps(box, o))) return true;
        }
        return false;
    }

    @Test
    void aHoverTipTakesTheClosestSpotClearOfText() {
        // 2026-12-01 (second rule): the closest spot above or below the button; it may cover other buttons or rows
        // (moving the mouse away clears it), never a line of text unless no spot anywhere is clear of text; above wins
        // a tie. Replaces 'never another button or row; text only when there is no room beside the button'.
        KitTest.Paper p = new KitTest.Paper();
        String tip = "Copies your worlds first, so nothing is lost if the change goes wrong.";
        int checked = 0, clear = 0, overButtons = 0, overTextNoRoom = 0;
        java.util.List<String> fails = new java.util.ArrayList<>();
        for (Card.Spec spec : List.of(worlds(1), worlds(3), crash(0, List.of()), backup())) {
            for (int w = 320; w <= 900; w += 29) {
                for (int h = 240; h <= 520; h += 31) {
                    Card.Laid laid = Card.layout(p, w, h, spec, 0);
                    int bar = laid.hits().size() - laid.bar().buttons().size();
                    for (int i = bar; i < laid.hits().size(); i++) {
                        Card.Hit hit = laid.hits().get(i);
                        Rect a = hit.box();
                        for (Rect area : List.of(new Rect(0, 0, w, h), laid.card())) { // the game's screen, the window
                            Rect b = Card.tip(p, tip, laid, hit, area).box();
                            String where = " at " + w + "x" + h + (area.equals(laid.card()) ? " (window)" : "");
                            checked++;
                            if (!(b.x() >= area.x() && b.right() <= area.right() && b.y() >= area.y() && b.bottom() <= area.bottom())) {
                                fails.add(hit.id() + " tip leaves its area" + where);
                            }
                            if (Kit.overlaps(b, a)) fails.add(hit.id() + " covers itself" + where);
                            List<Rect> words = laid.textOutside(hit);
                            boolean coversText = words.stream().anyMatch(o -> Kit.overlaps(b, o));
                            int far = Math.max(area.h(), 1);
                            if (coversText) {
                                boolean anyRoom = false;
                                for (int g = 3; g <= far && !anyRoom; g += 2) {
                                    anyRoom = roomAt(b, a, area, words, g, true) || roomAt(b, a, area, words, g, false);
                                }
                                if (anyRoom) fails.add(hit.id() + " tip covers text though a spot clear of text was there" + where);
                                else overTextNoRoom++;
                                continue;
                            }
                            boolean above = b.bottom() <= a.y();
                            boolean below = b.y() >= a.bottom();
                            if (!above && !below) { fails.add(hit.id() + " tip is neither above nor below" + where); continue; }
                            int gap = above ? a.y() - b.bottom() : b.y() - a.bottom();
                            for (int g = 3; g < gap; g += 2) {
                                if (roomAt(b, a, area, words, g, true) || roomAt(b, a, area, words, g, false)) {
                                    fails.add(hit.id() + " tip is " + gap + " px away though " + g + " px was clear" + where);
                                    break;
                                }
                            }
                            if (below && roomAt(b, a, area, words, gap, true)) fails.add(hit.id() + " tip below though above was clear at the same gap" + where);
                            clear++;
                            if (laid.buttonsOtherThan(hit).stream().anyMatch(o -> Kit.overlaps(b, o))) overButtons++;
                        }
                    }
                }
            }
        }
        assertTrue(checked > 300);
        System.out.println("hover tips: " + checked + " checked: " + clear + " clear of text at the closest spot ("
                + overButtons + " of them over another button or row), " + overTextNoRoom + " over text with no spot clear of text");
        assertTrue(fails.isEmpty(), fails.size() + " of " + checked + ": " + fails.subList(0, Math.min(8, fails.size())));
    }

    @Test
    void theBackupTipNoLongerCoversTheWorldNames() {
        // The build 12 picture: the tip of "Back up these worlds" hid "New World (2)". Game window about 1045 x 756,
        // GUI scale 2 and 3; the tip covers no text there (other buttons may be covered: 2026-12-01, second rule).
        KitTest.Paper p = new KitTest.Paper();
        String tip = "Copies your worlds first, so nothing is lost if the change goes wrong.";
        for (int[] size : new int[][] {{522, 378}, {348, 252}}) {
            Card.Laid laid = Card.layout(p, size[0], size[1], backup(), 0);
            Card.Hit hit = laid.hit("backup");
            Rect b = Card.tip(p, tip, laid, hit, new Rect(0, 0, size[0], size[1])).box();
            for (Rect o : laid.textOutside(hit)) {
                assertFalse(Kit.overlaps(b, o), "covers " + o + " at " + size[0] + "x" + size[1] + ", tip " + b);
            }
        }
    }

    private static List<String> ids(Card.Laid laid) {
        return laid.hits().stream().map(Card.Hit::id).toList();
    }

    @Test
    void theCrashScreenComesOutAsTheApprovedMockup() {
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, crash(0, List.of()), 0); // lamp lines keep a 2 px gap under the lamp
        assertEquals(new Rect(11, 28, 404, 183), laid.card());
        assertFalse(laid.body().scrolls());
        assertNull(laid.dropped());
        assertEquals(List.of("help", "tab:0", "tab:1", "changes", "goback", "find", "copy", "close"), ids(laid));
        Rect row = laid.hit("changes").box();
        assertEquals(new Rect(21, 31 + 60 + 13 + 6 + 10 + 1 + 10 + 4, 384, 16), row, "the changes row");
        assertEquals(laid.body().box(), laid.hit("changes").within(), "a body part is only clickable inside the body");
        assertNull(laid.hit("goback").within());
        Card.draw(p, laid, "changes");
        assertTrue(Kit.PALETTE.containsAll(p.colours));
        assertTrue(p.texts.containsAll(List.of("CRASH HELP", "Fix", "Crash lines", "Go back", "Continue", ">", "?")));
    }

    @Test
    void onTheMinimumScreenCopyForHelpLeavesTheBarAndTheScreenIsTold() {
        Card.Laid laid = Card.layout(new KitTest.Paper(), 320, 240, crash(0, List.of()), 0);
        assertEquals("copy", laid.dropped());
        assertEquals(List.of("help", "tab:0", "tab:1", "changes", "goback", "find", "close"), ids(laid));
        assertEquals(312, laid.card().w());
    }

    @Test
    void aLongTabScrollsAndItsRowsAreClippedToTheBody() {
        List<Block> lines = new ArrayList<>();
        for (int i = 0; i < 40; i++) lines.add(new Card.Para("at demo.machines.Crusher.tick(Crusher.java:" + i + ")", Kit.MUTED));
        lines.add(new Card.Row("report", "Open the crash report", null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid top = Card.layout(p, 640, 342, crash(1, lines), 0);
        assertEquals(270, top.card().h(), "never taller than 270");
        assertTrue(top.body().scrolls());
        Rect far = top.hit("report").box();
        assertTrue(far.y() > top.body().box().bottom(), "the row is below the visible part");
        Card.Laid end = Card.layout(p, 640, 342, crash(1, lines), 99999);
        assertEquals(end.body().maxScroll(), end.body().scroll());
        Rect near = end.hit("report").box();
        assertTrue(near.bottom() <= end.body().box().bottom() && near.y() >= end.body().box().y(), "scrolled to the end it shows");
        // header, tabs and bar do not move
        assertEquals(top.hit("tab:1").box(), end.hit("tab:1").box());
        assertEquals(top.hit("close").box(), end.hit("close").box());
        assertEquals(top.hit("help").box(), end.hit("help").box());
    }

    @Test
    void aPageWithoutTabsGetsALineUnderTheHeaderAndStartsHigher() {
        Card.Spec page = new Card.Spec(new Card.Header(Kit.Icon.LEVER, "SETTINGS", "What Check Engine shows you", Kit.MUTED, null, null),
                List.of(new Card.Tab(null, List.of(new Card.Heading("Hidden warnings"),
                        new Card.ListButton("show:0", "Demo Gadgets and Demo Machines both add a Crusher", "Show again")))),
                0, new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Done")), null));
        assertFalse(page.hasTabRow());
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, page, 0);
        assertEquals(List.of("help", "show:0", "close"), ids(laid));
        assertEquals(laid.card().y() + Kit.HEADER_H + 6, laid.body().box().y());
        assertNotNull(laid.hit("show:0").within());
        Card.draw(p, laid, null);
        assertFalse(p.colours.contains(Kit.COPPER) && laid.bar().buttons().stream().anyMatch(Kit.BarButton::recommended));
        assertTrue(p.texts.containsAll(List.of("SETTINGS", "Hidden warnings", "Show again", "Done")));
    }

    @Test
    void aQuestionPageHasItsOwnIconAndNoQuestionButton() {
        Card.Spec page = new Card.Spec(new Card.Header(Kit.Icon.QUESTION, "CRASH HELP: WHAT IS THIS?", "Your game is fine", Kit.MUTED, null, null)
                .withoutHelp(), List.of(new Card.Tab(null, List.of(new Card.Para("Check Engine read the crash report.", Kit.TEXT)))),
                0, new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Done")), null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, page, 0);
        assertEquals(List.of("close"), ids(laid));
        Card.draw(p, laid, null);
        assertFalse(p.texts.contains("?"), "no ? button on a ? page");
        assertTrue(Kit.PALETTE.containsAll(p.colours));
    }

    @Test
    void aLeverRowHasItsWordsLeftAndTheLeverWithOnOrOffAtTheRightEnd() {
        Card.Spec page = new Card.Spec(new Card.Header(Kit.Icon.LEVER, "SETTINGS", "What Check Engine shows you", Kit.MUTED, null, null),
                List.of(new Card.Tab(null, List.of(
                        new Card.Lever("quiet", "Only show problems", "No warnings screen at startup. Crashes still show.", false, "Off"),
                        new Card.Gap(4),
                        new Card.Lever("window", "Window before loading", null, true, "On")))),
                0, new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Done")), null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, page, 0);
        assertEquals(List.of("help", "quiet", "window", "close"), ids(laid));
        Rect lever = laid.hit("quiet").box();
        assertEquals(laid.body().box().right(), lever.right(), "the lever sits at the right end");
        assertEquals(Card.LEVER_SPACE, lever.w());
        assertEquals("Only show problems: Off", laid.hit("quiet").says());
        assertTrue(laid.hit("window").box().y() > lever.bottom() + 8, "a row with a grey line is two lines high");
        Card.draw(p, laid, "quiet");
        assertTrue(p.texts.containsAll(List.of("Off", "On")), p.texts.toString());
        assertTrue(Kit.PALETTE.containsAll(p.colours));
    }

    @Test
    void theHealthTabIsBuiltFromAPairAMeterLaunchLampsAndRowsYouCanClick() {
        List<Block> health = List.of(
                new Card.Pair("Start time", Kit.MUTED, "Last 0:42, usual 0:45", Kit.TEXT),
                new Card.Gap(2),
                new Card.Meter(42, 45, 60),
                new Card.Gap(4),
                new Card.Lamps("Last 10 launches", List.of(Card.LampKind.WORKED, Card.LampKind.WARNING, Card.LampKind.WORKED)),
                new Card.Gap(4),
                new Card.LampRow("warning:0", Card.LampKind.WARNING, "Demo Gadgets and Demo Machines both add a Crusher", Kit.TEXT,
                        "\nStill there since 27 Nov.", Kit.MUTED),
                new Card.Gap(4),
                new Card.Search("search", "", "Search mods..."));
        Card.Spec spec = new Card.Spec(new Card.Header(Kit.Icon.GREEN_LAMP, "MODPACK HEALTH", "Started fine, 1 warning", Kit.GREEN,
                "Demo Realms", "128 mods"), List.of(new Card.Tab(new Kit.TabLabel("Health"), health),
                new Card.Tab(new Kit.TabLabel("Warnings", "1"), List.of())), 0,
                new Card.Bar(List.of(new Card.Button("settings", "Settings")), false, List.of(new Card.Button("close", "Continue")), null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, spec, 0);
        assertEquals(List.of("help", "tab:0", "tab:1", "warning:0", "search", "settings", "close"), ids(laid));
        Rect row = laid.hit("warning:0").box();
        assertEquals(laid.body().box().w(), row.w(), "the whole line is the click target");
        assertTrue(row.h() >= 2 * Kit.LINE, "two lines of text");
        assertEquals("Demo Gadgets and Demo Machines both add a Crusher Still there since 27 Nov.", laid.hit("warning:0").says());
        assertEquals(Kit.ROW_H, laid.hit("search").box().h());
        assertFalse(laid.body().scrolls());
        Card.draw(p, laid, "warning:0");
        assertTrue(Kit.PALETTE.containsAll(p.colours));
        assertTrue(p.texts.containsAll(List.of("Start time", "Last 0:42, usual 0:45", "Last 10 launches", "Search mods...")), p.texts.toString());
        // on the narrowest screen the two start-time texts still fit one line, and typed text shows with its caret
        Card.Spec typed = new Card.Spec(spec.header(), List.of(new Card.Tab(null, List.of(new Card.Search("search", "crush", "Search mods...")))),
                0, spec.bar());
        KitTest.Paper q = new KitTest.Paper();
        Card.draw(q, Card.layout(q, 320, 240, typed, 0), null);
        assertTrue(q.texts.contains("crush_"), q.texts.toString());
    }

    @Test
    void theTabRowStaysWhereItIsWhenAnotherTabIsShorterOrTaller() {
        List<Block> lines = new ArrayList<>();
        for (int i = 0; i < 40; i++) lines.add(new Card.Para("at demo.machines.Crusher.tick(Crusher.java:" + i + ")", Kit.MUTED));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid fix = Card.layout(p, 427, 300, crash(0, lines), 0);
        // the long tab would be centred higher: it keeps the top it is given as long as it fits
        Card.Laid centred = Card.layout(p, 427, 300, crash(1, lines), 0);
        assertTrue(centred.card().y() < fix.card().y());
        Card.Laid kept = Card.layout(p, 427, 300, crash(1, lines), 0, fix.card().y());
        assertTrue(kept.card().bottom() <= 300 - 4, "it still fits the screen");
        assertEquals(Math.min(fix.card().y(), 300 - 4 - kept.card().h()), kept.card().y());
        // and going back to the short tab from the long one keeps that tab row too
        Card.Laid back = Card.layout(p, 427, 300, crash(0, lines), 0, kept.card().y());
        assertEquals(kept.hit("tab:0").box(), back.hit("tab:0").box());
    }

    @Test
    void aTableLinesItsValuesUpAtTheRightEdgeOfEachColumn() {
        Card.Table table = new Card.Table(List.of("blocks + items", "size"), List.of(
                new Card.TableRow("Demo Machines", "New", List.of("1204", "12.4 MB")),
                new Card.TableRow("Demo Gadgets with a very long name that cannot fit beside its numbers at all", null, List.of("7", "<0.1 MB")),
                new Card.TableRow("Steve Tools", null, List.of("38", "0.8 MB"))));
        Card.Spec spec = new Card.Spec(new Card.Header(Kit.Icon.GREEN_LAMP, "MODPACK HEALTH", "Started fine", Kit.GREEN, null, null),
                List.of(new Card.Tab(new Kit.TabLabel("Mods"), List.of(table))), 0,
                new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Continue")), null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 320, 240, spec, 0);
        Card.draw(p, laid, null);
        int right = laid.body().box().right();
        // every size ends at the right edge of the body; every count ends at one and the same x left of the sizes
        java.util.Set<Integer> sizeEnds = new java.util.HashSet<>(), countEnds = new java.util.HashSet<>();
        for (int i = 0; i < p.texts.size(); i++) {
            String s = p.texts.get(i);
            int end = p.textAt.get(i)[0] + p.width(s);
            if (s.endsWith(" MB") || s.equals("size")) sizeEnds.add(end);
            if (s.equals("1204") || s.equals("7") || s.equals("38") || s.equals("blocks + items")) countEnds.add(end);
        }
        assertEquals(java.util.Set.of(right), sizeEnds);
        assertEquals(1, countEnds.size(), countEnds.toString());
        assertTrue(countEnds.iterator().next() < right - p.width("12.4 MB"));
        assertTrue(p.texts.contains("Demo Machines") && p.texts.contains("New"), p.texts.toString());
        assertTrue(p.texts.stream().anyMatch(s -> s.startsWith("Demo Gadgets") && s.endsWith("...")), "a long name is cut, not run into the numbers");
        assertTrue(Kit.PALETTE.containsAll(p.colours));
    }

    @Test
    void aRowThatMustKeepItsGreyWordsPutsThemOnASecondLineWhenItIsNarrow() {
        Card.Row keep = new Card.Row("report", "Open the crash report", "the original file, names not removed").keepingSummary();
        Card.Row plain = new Card.Row("log", "Open the game log from that session", "a copy, names removed");
        Card.Spec spec = new Card.Spec(new Card.Header(Kit.Icon.RED_LAMP, "CRASH HELP", "Your last game crashed", Kit.RED, null, null),
                List.of(new Card.Tab(null, List.of(keep, new Card.Gap(2), plain))), 0,
                new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Continue")), null));
        KitTest.Paper wide = new KitTest.Paper();
        Card.Laid w = Card.layout(wide, 427, 240, spec, 0);
        Card.draw(wide, w, null);
        assertEquals(Kit.ROW_H, w.hit("report").box().h(), "room for both: one line");
        assertTrue(wide.texts.contains("the original file, names not removed"));
        KitTest.Paper narrow = new KitTest.Paper();
        Card.Laid n = Card.layout(narrow, 320, 240, spec, 0);
        Card.draw(narrow, n, null);
        assertEquals(Kit.ROW_H + Kit.LINE, n.hit("report").box().h(), "too narrow: the grey words go under the main ones");
        assertTrue(narrow.texts.contains("the original file, names not removed"), "and are still shown");
        assertEquals(Kit.ROW_H, n.hit("log").box().h(), "an ordinary row stays one line");
        assertEquals("Open the crash report, the original file, names not removed", n.hit("report").says());
        assertTrue(Kit.PALETTE.containsAll(narrow.colours));
    }

    @Test
    void theWordsOnAHitAreWhatTheNarratorReads() {
        Card.Laid laid = Card.layout(new KitTest.Paper(), 427, 240, crash(0, List.of()), 0);
        assertEquals("2 changes since it last worked", laid.hit("changes").says());
        assertEquals("Find the Bad Mod", laid.hit("find").says());
        assertEquals("Crash lines", laid.hit("tab:1").says());
    }
}
