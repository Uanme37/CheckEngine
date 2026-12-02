package checkengine.core.scan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The "Fixed!" toast: problems and warnings from the last launch (checkengine/last-problems.txt) that this launch
 * doesn't have anymore. Compares titles, so a fixed missing mod reads "Fixed: Missing mod: Architectury API".
 */
public final class FixedProblems {
    /** One line per problem: its key, a tab, the title to show when it is gone. */
    public static final String FILE = "last-warnings.txt";
    /** 0.25.1 and older: one English title per line. Read when the new file isn't there yet, never written again. */
    public static final String LEGACY_FILE = "last-problems.txt";
    /**
     * Warnings about a change since the pack last worked: they go away by themselves on the next good launch,
     * so their going away isn't a fix (a mod that went back a version is still back a version).
     */
    private static final Set<String> SELF_CLEARING = Set.of(Changes.CODE, Changes.DOWNGRADE_CODE, SettingsReset.CODE);

    private FixedProblems() {}

    /** What the last launch had and this one doesn't; then saves this launch's list for next time. */
    public static List<String> update(Path checkEngineFolder, List<Finding> worthShowing) {
        // key -> title to show; matching is on the key (kind of problem plus mod ID), never on the sentence
        java.util.Map<String, String> now = new java.util.LinkedHashMap<>();
        Set<String> oldTitles = new LinkedHashSet<>();
        for (Finding f : worthShowing) {
            if (SELF_CLEARING.contains(f.code())) continue;
            now.putIfAbsent(f.key(), Wording.now(f.title()));
            oldTitles.add(Wording.now(f.oldTitle()));
        }
        List<String> fixed = new ArrayList<>();
        Path file = checkEngineFolder.resolve(FILE), legacy = checkEngineFolder.resolve(LEGACY_FILE);
        try {
            if (Files.isRegularFile(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    int tab = line.indexOf('\t');
                    if (tab <= 0) continue;
                    if (!now.containsKey(line.substring(0, tab))) fixed.add(line.substring(tab + 1).strip());
                }
            } else if (Files.isRegularFile(legacy)) {
                // saved by 0.25.1 or older: English titles only. Compared with the title those versions gave each finding.
                for (String line : Files.readAllLines(legacy, StandardCharsets.UTF_8)) {
                    String old = Wording.now(line.strip());
                    if (!old.isBlank() && !oldTitles.contains(old)) fixed.add(old);
                }
            }
            Files.createDirectories(checkEngineFolder);
            List<String> lines = new ArrayList<>();
            now.forEach((key, title) -> lines.add(key + "\t" + title.replace('\t', ' ').replace('\n', ' ')));
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        return fixed;
    }
}
