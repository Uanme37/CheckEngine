package checkengine.core.intercept;

import checkengine.core.intercept.Page.Action;
import checkengine.core.intercept.Page.Kind;
import checkengine.core.intercept.Page.Line;
import checkengine.core.intercept.Page.Section;
import checkengine.core.intercept.Page.Tone;
import checkengine.core.ui.Answer;
import checkengine.core.ui.UiText;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A page of the window before loading as a card of the parts kit: the same look as the game's screens. Every page
 * says what is on it once ({@link Page}); this lays that out by the kit's rules: the header with a lamp, the panels
 * as groups in one body that scrolls, one bottom bar.
 *
 * <p>Buttons: the first coloured action is the one to press (copper, left), other actions are plain buttons beside
 * it, what closes the window or page is at the right, and what opens something is a row with "&gt;" in the body.
 */
final class PageCard {
    private PageCard() {}

    /** The id a click reports for {@code page.actions().get(i)}. */
    static String id(int i) {
        return "action:" + i;
    }

    /** The index behind an id from {@link #id}, or -1 for any other part ("help"). */
    static int index(String id) {
        return id != null && id.startsWith("action:") ? Integer.parseInt(id.substring(7)) : -1;
    }

    static int colour(Tone tone) {
        return switch (tone) {
            case RED -> Kit.RED;
            case AMBER -> Kit.AMBER;
            case GREEN -> Kit.GREEN;
            default -> Kit.MUTED;
        };
    }

    /** A lamp line with the lines that belong to it under its words (one line each, in their own colour). */
    private static Card.Lamp withLines(Card.Lamp lamp, List<Line> lines) {
        List<Object> parts = new ArrayList<>(List.of(lamp.parts()));
        for (Line l : lines) {
            Object[] own = parts(l, l.style() == Page.Style.DIM ? Kit.MUTED : Kit.TEXT);
            own[0] = "\n" + own[0];
            parts.addAll(List.of(own));
        }
        return new Card.Lamp(lamp.lamp(), parts.toArray());
    }

    /** A line's words in colour {@code c}; a "• " line about a mod gets the mod's name in its own colour (0.30). */
    private static Object[] parts(Line l, int c) {
        return l.text().startsWith("• ") ? checkengine.core.ui.ModLine.parts("• ", l.text().substring(2), c, Kit.NAME)
                : new Object[] {l.text(), c};
    }

    /** A page with the "?" at the top right. */
    static Card.Spec spec(Page page) {
        return spec(page, true);
    }

    /** @param help whether the header has the "?" (a "?" page itself has none) */
    static Card.Spec spec(Page page, boolean help) {
        Kit.Icon icon = switch (page.tone()) {
            case RED -> Kit.Icon.RED_LAMP;
            case AMBER -> Kit.Icon.AMBER_LAMP;
            case GREEN -> Kit.Icon.GREEN_LAMP;
            default -> Kit.Icon.QUESTION;
        };
        // the line under the title: the page's own, else what its code means ("Repeat crash")
        String sub = page.subline() != null ? page.subline() : page.codeLabel() == null ? null : UiText.sentence(page.codeLabel());
        Card.Header header = new Card.Header(icon, page.headline().toUpperCase(Locale.ROOT), sub, colour(page.tone()), page.code(),
                page.note() == null ? null : page.note().toLowerCase(Locale.ROOT));
        if (!help) header = header.withoutHelp();

        List<Block> body = new ArrayList<>();
        boolean first = true;
        for (Section s : page.sections()) {
            if (!body.isEmpty()) body.add(new Card.Gap(4));
            // capitals are for page titles only: a panel's name is written as a sentence
            if (s.title() != null) body.add(new Card.Heading(UiText.sentence(s.title())));
            for (int i = 0; i < s.lines().size(); i++) {
                Line l = s.lines().get(i);
                List<Line> rest = s.lines().subList(i + 1, s.lines().size());
                if (l.style() == Page.Style.ANSWER) {
                    if (l.text().equals(l.name())) { // no word for how sure (0.31.4)
                        body.add(withLines(new Card.Lamp(Card.LampKind.CRASHED, l.name(), Kit.TEXT), rest));
                        break;
                    }
                    // the same line as Crash Help: how sure in its colour, then the mod; the lines under it are its own
                    String word = l.name() == null ? l.text() : l.text().substring(0, l.text().length() - l.name().length() - 2);
                    body.add(withLines((Card.Lamp) Answer.lamp(l.confidence(), word, l.name()), rest));
                    break;
                }
                int c = l.style() == Page.Style.DIM ? Kit.MUTED : l.style() == Page.Style.RED ? Kit.RED : Kit.TEXT;
                // the first line of the first panel is the answer: it gets the page's lamp, and the rest of the panel
                // lines up with its words
                if (first && i == 0 && page.tone() != Tone.BLUE && page.tone() != Tone.GREY) {
                    body.add(withLines(new Card.Lamp(page.tone() == Tone.RED ? Card.LampKind.CRASHED
                            : page.tone() == Tone.GREEN ? Card.LampKind.WORKED : Card.LampKind.WARNING, l.text(), c), rest));
                    break;
                } else {
                    body.add(new Card.Para(parts(l, c)));
                }
            }
            first = false;
        }
        // the buttons
        List<Card.Button> left = new ArrayList<>(), right = new ArrayList<>();
        List<Integer> rows = new ArrayList<>();
        boolean copper = false;
        for (int i = 0; i < page.actions().size(); i++) {
            Action a = page.actions().get(i);
            if (a.kind() == Kind.CLOSES) {
                right.add(new Card.Button(id(i), a.label()));
            } else if (!copper && left.isEmpty() && a.tone() != Tone.GREY) {
                left.add(new Card.Button(id(i), a.label()));
                copper = true;
            } else if (a.kind() == Kind.OPENS) {
                rows.add(i);
            } else {
                left.add(new Card.Button(id(i), a.label()));
            }
        }
        if (!rows.isEmpty()) {
            body.add(new Card.Gap(5));
            for (int n = 0; n < rows.size(); n++) {
                if (n > 0) body.add(new Card.Gap(2));
                body.add(new Card.Row(id(rows.get(n)), page.actions().get(rows.get(n)).label(), null));
            }
        }
        if (page.help() != null) {
            body.add(new Card.Gap(4));
            body.add(new Card.Para(page.help(), Kit.MUTED));
        }
        return new Card.Spec(header, List.of(new Card.Tab(null, body)), 0, new Card.Bar(left, copper, right, null));
    }
}
