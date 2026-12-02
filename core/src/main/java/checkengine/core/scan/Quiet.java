package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * What the player chose to stop seeing, kept in the checkengine folder:
 * <ul>
 *   <li>"Got it": each warning is remembered on its own, so a new warning shows only itself, not the old ones too.</li>
 *   <li>"Only tell me when it breaks": no warnings at all; problems that stop the game and crashes still show.</li>
 * </ul>
 * The pack maker's own quiet mode is {@link PackInfo}.
 */
public final class Quiet {
    /** 0.25.1 and older: one English title per line. Read once, never written again. */
    static final String SEEN = "seen-warnings.txt";
    /** One key per line; the "too little memory" warning adds a tab and the MB missing when it was hidden. */
    static final String HIDDEN = "hidden-warnings.txt";
    /** A hidden "too little memory" warning comes back when this many more MB are missing than when it was hidden. */
    static final long SHORTFALL_GREW_MB = 1024;
    static final String PLAYER = "player.properties";
    private static final String ONLY_WHEN_IT_BREAKS = "only_when_it_breaks";
    private static final String TITLE_BUTTON = "title_button";

    private Quiet() {}

    /**
     * The findings to show this launch: not the ones the player said "Got it" to, and only problems when they turned
     * warnings off. A remembered warning that's gone is forgotten, so if it comes back it shows again.
     */
    public static List<Finding> toShow(Path folder, List<Finding> findings) {
        Map<String, Long> hidden = hidden(folder, findings);
        Set<String> now = new LinkedHashSet<>();
        findings.forEach(f -> now.add(f.key()));
        boolean changed = hidden.keySet().retainAll(now);
        // too little memory: hidden while the shortfall is what it was or smaller; back when 1 GB or more is added to it
        for (Finding f : findings) {
            Long then = hidden.get(f.key());
            if (then != null && f.shortfallMb() != null && f.shortfallMb() - then >= SHORTFALL_GREW_MB) {
                hidden.remove(f.key());
                changed = true;
            }
        }
        if (changed) write(folder, hidden);
        boolean onlyProblems = onlyWhenItBreaks(folder);
        List<Finding> out = new ArrayList<>();
        for (Finding f : findings) {
            if (hidden.containsKey(f.key())) continue;
            if (onlyProblems && f.severity() != Finding.Severity.ERROR) continue;
            out.add(f);
        }
        return out;
    }

    /** "Got it": these stop showing until they're gone and come back. */
    public static void gotIt(Path folder, List<Finding> findings) {
        Map<String, Long> hidden = hidden(folder, findings);
        findings.forEach(f -> hidden.put(f.key(), f.shortfallMb()));
        write(folder, hidden);
    }

    /**
     * The keys the player hid ({@link Finding#key}: kind of warning plus mod ID, never a sentence). The first time,
     * what 0.25.1 and older saved is taken over: they wrote one English title per line, and each of today's findings
     * knows the title those versions gave it. The old file is left as it is.
     *
     * <p>A line is the key, and for the "too little memory" warning a tab and the MB that were missing when it was
     * hidden. The value is null for every other warning.
     */
    private static Map<String, Long> hidden(Path folder, List<Finding> findings) {
        Path file = folder.resolve(HIDDEN);
        Map<String, Long> out = new LinkedHashMap<>();
        if (Files.isRegularFile(file)) {
            try {
                for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (l.isBlank()) continue;
                    int tab = l.indexOf('\t');
                    Long mb = null;
                    if (tab > 0) {
                        try {
                            mb = Long.parseLong(l.substring(tab + 1).strip());
                        } catch (NumberFormatException e) {
                            // no number: hidden as any other warning
                        }
                    }
                    out.put((tab > 0 ? l.substring(0, tab) : l).strip(), mb);
                }
            } catch (IOException e) {
                // unreadable: nothing hidden this launch
            }
            return out;
        }
        Set<String> oldTitles = seen(folder);
        if (oldTitles.isEmpty()) return out;
        for (Finding f : findings) if (oldTitles.contains(Wording.now(f.oldTitle()))) out.put(f.key(), f.shortfallMb());
        write(folder, out);
        return out;
    }

    /**
     * The keys the player hid with Don't show again, oldest first, for the Hidden warnings list on SETTINGS.
     * {@code findings} are this launch's findings (needed once, to take over what 0.25.1 saved).
     */
    public static List<String> hiddenKeys(Path folder, List<Finding> findings) {
        return new ArrayList<>(hidden(folder, findings).keySet());
    }

    /** "Show again": one hidden warning shows again from the next launch on. */
    public static void showAgain(Path folder, List<Finding> findings, String key) {
        Map<String, Long> hidden = hidden(folder, findings);
        // (a hidden warning is stored with no number, so "was it there" can't be read off what remove gives back)
        if (hidden.containsKey(key)) {
            hidden.remove(key);
            write(folder, hidden);
        }
    }

    /** "Show all again": nothing is hidden any more. */
    public static void showAllAgain(Path folder, List<Finding> findings) {
        Map<String, Long> hidden = hidden(folder, findings);
        if (!hidden.isEmpty()) {
            hidden.clear();
            write(folder, hidden);
        }
    }

    /** Whether the player turned warnings off ("Only tell me when it breaks"). */
    public static boolean onlyWhenItBreaks(Path folder) {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(folder.resolve(PLAYER), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException e) {
            return false;
        }
        return Boolean.parseBoolean(p.getProperty(ONLY_WHEN_IT_BREAKS, "false").strip());
    }

    /** Whether Check Engine's title screen button shows: the player's choice, else the pack maker's default. */
    public static boolean titleButton(Path folder, Path gameDir) {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(folder.resolve(PLAYER), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException e) {
            // no choice made yet
        }
        String v = p.getProperty(TITLE_BUTTON);
        return v == null ? PackInfo.titleButtonByDefault(gameDir) : Boolean.parseBoolean(v.strip());
    }

    public static void setTitleButton(Path folder, boolean shown) throws IOException {
        set(folder, TITLE_BUTTON, Boolean.toString(shown));
    }

    public static void setOnlyWhenItBreaks(Path folder, boolean on) throws IOException {
        set(folder, ONLY_WHEN_IT_BREAKS, Boolean.toString(on));
    }

    private static void set(Path folder, String key, String value) throws IOException {
        Properties p = new Properties();
        Path file = folder.resolve(PLAYER);
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            }
        }
        p.setProperty(key, value);
        Files.createDirectories(folder);
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: this player's choices. only_when_it_breaks=true hides warnings; "
                    + "title_button=false hides the title screen button; problems that stop the game and crashes still "
                    + "show.");
        }
    }

    private static Set<String> seen(Path folder) {
        try {
            Set<String> out = new LinkedHashSet<>();
            for (String l : Files.readAllLines(folder.resolve(SEEN), StandardCharsets.UTF_8)) {
                if (!l.isBlank()) out.add(Wording.now(l.strip())); // older versions' words
            }
            return out;
        } catch (IOException e) {
            return new LinkedHashSet<>();
        }
    }

    private static void write(Path folder, Map<String, Long> hidden) {
        try {
            Files.createDirectories(folder);
            List<String> lines = new ArrayList<>();
            hidden.forEach((key, mb) -> lines.add(mb == null ? key : key + "\t" + mb));
            Files.write(folder.resolve(HIDDEN), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            // not remembered: the warning shows again next launch, nothing worse
        }
    }
}
