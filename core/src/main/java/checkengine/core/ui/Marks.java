package checkengine.core.ui;

import checkengine.core.ui.kit.Kit;
import java.util.ArrayList;
import java.util.List;

/**
 * Mod names marked in screen text so they are drawn in blue (0.31). Only text built for a screen or the window carries
 * the marks ({@code ModNames.onScreen()}); the drawing turns them into colour, and every way text leaves Check Engine
 * (Copy for help, the help zip, the window's copy, a screen's plain text) goes through {@link #plain} first.
 * The marks are two private-use characters no font draws and no mod name contains.
 */
public final class Marks {
    public static final char START = '\uE000', END = '\uE001';

    private Marks() {}

    /** {@code name}, marked to be drawn as a mod name. */
    public static String name(String name) {
        return name == null || name.isEmpty() ? name : START + name + END;
    }

    public static boolean has(String s) {
        return s != null && (s.indexOf(START) >= 0 || s.indexOf(END) >= 0);
    }

    /** {@code s} without marks: what a person copies, saves or reads in a log. */
    public static String plain(String s) {
        return has(s) ? s.replace(String.valueOf(START), "").replace(String.valueOf(END), "") : s;
    }

    /** One piece of a marked text: its words, and whether they are a mod name. */
    public record Piece(String text, boolean name) {
    }

    /**
     * {@code s} in pieces. A text cut from a longer one may hold half a name: an end mark with no start before it makes
     * what comes before it a name, a start with no end runs to the end.
     */
    public static List<Piece> pieces(String s) {
        List<Piece> out = new ArrayList<>();
        if (s == null) return out;
        int firstStart = s.indexOf(START), firstEnd = s.indexOf(END);
        boolean inName = firstEnd >= 0 && (firstStart < 0 || firstEnd < firstStart);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != START && ch != END) { b.append(ch); continue; }
            if (b.length() > 0) out.add(new Piece(b.toString(), inName));
            b.setLength(0);
            inName = ch == START;
        }
        if (b.length() > 0) out.add(new Piece(b.toString(), inName));
        return out;
    }

    /** Parts as {@code Card.Para} takes them (String, colour...), with every marked name a part of its own in blue. */
    public static Object[] parts(Object... parts) {
        boolean any = false;
        for (int i = 0; i + 1 < parts.length; i += 2) if (parts[i] instanceof String s && has(s)) any = true;
        if (!any) return parts;
        List<Object> out = new ArrayList<>();
        for (int i = 0; i + 1 < parts.length; i += 2) {
            if (!(parts[i] instanceof String s) || !has(s)) { out.add(parts[i]); out.add(parts[i + 1]); continue; }
            for (Piece p : pieces(s)) { out.add(p.text()); out.add(p.name() ? Kit.NAME : parts[i + 1]); }
        }
        return out.toArray();
    }

    /** How a canvas draws one run of letters: text, x, y, colour. */
    public interface Draw {
        void text(String text, int x, int y, int rgb);
    }

    /** How wide a canvas draws letters with no marks in them. */
    public interface Width {
        int of(String text);
    }

    /** Draws {@code s} on one line, names in blue; returns false (nothing drawn) when it has no marks. */
    public static boolean draw(String s, int x, int y, int rgb, Draw draw, Width width) {
        if (!has(s)) return false;
        int cx = x;
        for (Piece p : pieces(s)) {
            draw.text(p.text(), cx, y, p.name() ? Kit.NAME : rgb);
            cx += width.of(p.text());
        }
        return true;
    }
}
