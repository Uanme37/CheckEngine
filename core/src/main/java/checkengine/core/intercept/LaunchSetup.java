package checkengine.core.intercept;

import checkengine.core.PropertiesFile;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * The memory and Java of a launch, kept for the next one (0.31.3): a player who gave the game more memory after a crash,
 * picked another Java or repaired a settings file did something about it, so "it will likely fail again" isn't true.
 */
record LaunchSetup(long heapMb, String java) {
    static final String FILE = "last-launch-setup.properties";
    /** The same setting can come out a few MB apart. */
    private static final long SAME_MB = 64;
    /** The folders a player repairs by hand. */
    private static final List<String> SETTINGS = List.of("config", "defaultconfigs", "kubejs");
    /** A crashing game can still write settings for a moment after its report. */
    private static final long CLOSING = 10_000;

    static LaunchSetup now() {
        return new LaunchSetup(Runtime.getRuntime().maxMemory() / (1024 * 1024),
                Runtime.version() + " " + System.getProperty("java.vendor", ""));
    }

    void save(Path checkEngineFolder) throws IOException {
        Properties p = new Properties();
        p.setProperty("heap_mb", Long.toString(heapMb));
        p.setProperty("java", java);
        Files.createDirectories(checkEngineFolder);
        try (Writer out = Files.newBufferedWriter(checkEngineFolder.resolve(FILE), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: the memory and Java of the last launch");
        }
    }

    /** The last launch's, or null when it isn't on record. */
    static LaunchSetup load(Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(FILE);
        if (!Files.isRegularFile(file)) return null;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
            return new LaunchSetup(Long.parseLong(p.getProperty("heap_mb", "").strip()), p.getProperty("java", ""));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    boolean sameAs(LaunchSetup other) {
        return Math.abs(heapMb - other.heapMb) <= SAME_MB && java.strip().equals(other.java.strip());
    }

    /**
     * Whether a settings file was edited, added or taken away between {@code ended} and {@code started}: after the last
     * launch was over and before this one began, so neither game wrote it.
     */
    static boolean settingsChanged(Path gameDir, long ended, long started) {
        for (String folder : SETTINGS) {
            Path dir = gameDir.resolve(folder);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> files = Files.walk(dir)) {
                if (files.anyMatch(p -> {
                    try {
                        long at = Files.getLastModifiedTime(p).toMillis();
                        return at > ended + CLOSING && at < started;
                    } catch (IOException e) {
                        return false;
                    }
                })) return true;
            } catch (IOException | RuntimeException e) {
                // can't tell: as if nothing changed
            }
        }
        return false;
    }
}
