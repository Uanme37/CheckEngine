package checkengine.core.text;

import checkengine.core.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The text reader for everything that runs without the game: crash answers, warnings, the window before loading and
 * the command line. Sentences live in {@code /checkengine/text/<language>.json} inside the jar, one key per sentence.
 * Game screens read these sentences through this class too, so no sentence is written down twice.
 *
 * <p>English is always loaded. Another language only replaces the keys it has; a missing key falls back to English,
 * and a key nobody has comes back as the key itself so it is easy to spot.
 */
public final class Lang {
    public static final String ENGLISH = "en_us";
    private static final String FOLDER = "/checkengine/text/";

    private static final Map<String, String> EN = load(ENGLISH);
    /** The game screens' text file, copied into every jar: a core sentence written "@key" is that sentence of the game's. */
    private static final Map<String, String> GAME_EN = load("game/" + ENGLISH);
    private static volatile Map<String, String> current = EN;
    private static volatile Map<String, String> game = GAME_EN;
    private static volatile String code = ENGLISH;

    private Lang() {
    }

    /** The sentence for {@code key}; each {@code %s} takes the next argument, {@code %2$s} a numbered one, {@code %%} is a percent sign. */
    public static String get(String key, Object... args) {
        String s = current.get(key);
        if (s == null) s = EN.get(key);
        if (s == null) s = game.get(key);
        if (s == null) s = GAME_EN.get(key);
        if (s == null) return key;
        // the same sentence as a game screen: written once, in the game's file
        if (s.startsWith("@")) {
            String ref = s.substring(1);
            s = game.get(ref);
            if (s == null) s = GAME_EN.get(ref);
            if (s == null) return ref;
        }
        // no Check Pack.bat in this modpack: no sentence sends the player to it (0.31; unchanged outside a game)
        return checkengine.core.ui.CheckPackBat.reword(args.length == 0 && s.indexOf('%') < 0 ? s : fill(s, args));
    }

    /** True when English has this key. */
    public static boolean has(String key) {
        return EN.containsKey(key);
    }

    /** Switches language, e.g. "de_de". Unknown or unreadable languages leave English in place. */
    public static void use(String language) {
        String want = clean(language);
        if (want.equals(code)) return;
        Map<String, String> next = want.equals(ENGLISH) ? EN : load(want);
        current = next.isEmpty() ? EN : next;
        Map<String, String> nextGame = want.equals(ENGLISH) ? GAME_EN : load("game/" + want);
        game = nextGame.isEmpty() ? GAME_EN : nextGame;
        code = want;
    }

    public static String language() {
        return code;
    }

    /** The language the player picked in the game, read from options.txt ("lang:de_de"); English when unknown. */
    public static String languageFromOptions(Path gameDir) {
        if (gameDir == null) return ENGLISH;
        try {
            Path options = gameDir.resolve("options.txt");
            if (!Files.isRegularFile(options)) return ENGLISH;
            for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
                if (line.startsWith("lang:")) return clean(line.substring(5));
            }
        } catch (IOException | RuntimeException e) {
            // unreadable settings: English
        }
        return ENGLISH;
    }

    /** Every English key and sentence, in file order (for tests and tools). */
    public static Map<String, String> english() {
        return java.util.Collections.unmodifiableMap(EN);
    }

    static String clean(String language) {
        if (language == null) return ENGLISH;
        String s = language.strip().replace("\"", "").toLowerCase(Locale.ROOT);
        return s.matches("[a-z0-9_]{2,16}") ? s : ENGLISH;
    }

    static String fill(String s, Object[] args) {
        StringBuilder out = new StringBuilder(s.length() + 16);
        int next = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '%' || i + 1 >= s.length()) { out.append(c); continue; }
            char n = s.charAt(i + 1);
            if (n == '%') { out.append('%'); i++; continue; }
            if (n == 's') { out.append(next < args.length ? String.valueOf(args[next]) : "%s"); next++; i++; continue; }
            int j = i + 1;
            while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
            if (j > i + 1 && j + 1 < s.length() && s.charAt(j) == '$' && s.charAt(j + 1) == 's') {
                int at = Integer.parseInt(s.substring(i + 1, j)) - 1;
                out.append(at >= 0 && at < args.length ? String.valueOf(args[at]) : s.substring(i, j + 2));
                i = j + 1;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static Map<String, String> load(String language) {
        Map<String, String> out = new LinkedHashMap<>();
        try (InputStream in = Lang.class.getResourceAsStream(FOLDER + language + ".json")) {
            if (in == null) return out;
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (Map.Entry<String, Object> e : Json.parseObject(text).entrySet()) {
                if (e.getValue() instanceof String s) out.put(e.getKey(), s);
            }
        } catch (IOException | RuntimeException e) {
            out.clear();
        }
        return out;
    }
}
