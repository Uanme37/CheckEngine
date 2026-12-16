package checkengine.core.ui;

import java.util.List;

/**
 * A line about one mod ("Switch off: Mouse Tweaks", "Put back Mouse Tweaks (MouseTweaks-2.26.1.jar)") as parts for
 * a card ({@code String, colour, String, colour...}), with the mod's name in its own colour so it stands out
 * (0.30). A line it doesn't know, or a config file line, comes back in one colour.
 */
public final class ModLine {
    /** Before the name, and what may follow it: null = the name runs to the end of the line. */
    private static final List<String[]> SHAPES = List.of(
            new String[] {"Switch off: ", null},
            new String[] {"Switch back on: ", null},
            new String[] {"Switched off: ", null},
            new String[] {"Switched back on: ", null},
            new String[] {"Switches off at the next start: ", null},
            new String[] {"Not changed: ", null},
            new String[] {"Turn off ", null},
            new String[] {"Switch ", " back to the version that worked ("},
            // a config line is "Put back config/x.toml" with no " (": only a mod line has its jar after the name
            new String[] {"Put back ", " ("});

    private ModLine() {}

    /** {@code line} in {@code text}, its mod name in {@code name}; {@code lead} (e.g. "- ") goes in front, plain. */
    public static Object[] parts(String lead, String line, int text, int name) {
        for (String[] s : SHAPES) {
            if (!line.startsWith(s[0])) continue;
            int from = s[0].length();
            int to = s[1] == null ? line.length() : line.indexOf(s[1], from);
            if (to <= from) continue;
            String after = line.substring(to);
            return after.isEmpty()
                    ? new Object[] {lead + s[0], text, line.substring(from, to), name}
                    : new Object[] {lead + s[0], text, line.substring(from, to), name, after, text};
        }
        return new Object[] {lead + line, text};
    }
}
