package checkengine.core.model;

/**
 * Text a mod wrote about itself, made safe to stand in Check Engine's own sentences (0.31.4): one line, no colour codes,
 * no invisible or direction-changing characters, and not longer than a name is. Without it a mod's name could draw a
 * "Fix:" line of its own on a crash screen.
 */
public final class Clean {
    public static final int NAME = 60, VERSION = 100, TEXT = 200;

    private Clean() {}

    public static String line(String text, int max) {
        if (text == null) return null;
        boolean plain = text.length() <= max;
        for (int i = 0; plain && i < text.length(); i++) plain = text.charAt(i) >= 32 && text.charAt(i) < 127;
        if (plain) return text;
        String s = text.length() > 4000 ? text.substring(0, 4000) : text;
        // colour codes, then line ends and other control characters, then what can't be seen and Check Engine's own marks
        s = s.replaceAll("\u00A7.?", "").replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\s]+", " ").replaceAll("[\\p{Cf}\\p{Co}]", "").strip();
        if (s.length() <= max) return s;
        int cut = Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max;
        return s.substring(0, cut).strip() + (max == VERSION ? "" : "...");
    }
}
