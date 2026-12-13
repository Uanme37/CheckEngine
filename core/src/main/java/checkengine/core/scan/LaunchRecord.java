package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Every launch, written down from its first moment (the check before loading), with the step it got to. One clock:
 * the start time is taken once per game and stored inside the file, so a copied or restored folder can't move it.
 * The launch before this one is kept too: that is where "the last game" begins for Crash Help.
 */
public final class LaunchRecord {
    public static final String FILE = "launch-record.properties";
    /** Steps a launch can reach. */
    public static final String LOADING = "loading";
    public static final String TITLE = "title";
    /** Got into a world without ever showing the title screen: the launcher joined a world or server directly. */
    public static final String WORLD = "world";

    /** Shared by every part of Check Engine in this game (they don't share classes): when this launch began. */
    static final String PROPERTY = "checkengine.launch.started";

    /** One launch: when it began and the step it reached. */
    public record Launch(long started, String step) {
        /** Startup worked: the title screen showed, or the launcher's direct join got into a world. */
        public boolean gotIn() {
            return TITLE.equals(step) || WORLD.equals(step);
        }

        public boolean reachedTitle() {
            return TITLE.equals(step);
        }
    }

    private LaunchRecord() {}

    /**
     * Call first thing at every start, from whichever part runs first. Safe to call again in the same game: the
     * second call changes nothing. Returns when this launch began.
     */
    public static long begin(Path checkEngineFolder) {
        long started;
        synchronized (LaunchRecord.class) {
            String set = System.getProperty(PROPERTY);
            long parsed = -1;
            try {
                if (set != null) parsed = Long.parseLong(set.strip());
            } catch (RuntimeException e) {
                parsed = -1;
            }
            if (parsed <= 0) {
                parsed = System.currentTimeMillis();
                try {
                    System.setProperty(PROPERTY, Long.toString(parsed));
                } catch (RuntimeException ignored) {
                    // then each part writes its own time: still a start time, just not one shared
                }
            }
            started = parsed;
        }
        return begin(checkEngineFolder, started);
    }

    /** As {@link #begin(Path)} for a launch that began at {@code started}. */
    public static long begin(Path checkEngineFolder, long started) {
        try {
            Properties old = load(checkEngineFolder);
            String current = old.getProperty("started");
            if (Long.toString(started).equals(current)) return started; // this launch is already written down
            Properties p = new Properties();
            if (current != null) {
                p.setProperty("previous_started", current);
                p.setProperty("previous_step", old.getProperty("step", LOADING));
            }
            p.setProperty("started", Long.toString(started));
            p.setProperty("step", LOADING);
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // never the reason a game doesn't start: the next launch just knows less
        }
        return started;
    }

    /** This launch got to {@code step}. Does nothing when no launch is written down. */
    public static void reached(Path checkEngineFolder, String step) {
        try {
            Properties p = load(checkEngineFolder);
            if (p.getProperty("started") == null || step.equals(p.getProperty("step"))) return;
            p.setProperty("step", step);
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // the title-reached file still says it
        }
    }

    /** This launch, or null when none is written down. */
    public static Launch current(Path checkEngineFolder) {
        return read(load(checkEngineFolder), "started", "step");
    }

    /** The launch before this one, or null when it isn't known (first start with this version). */
    public static Launch previous(Path checkEngineFolder) {
        return read(load(checkEngineFolder), "previous_started", "previous_step");
    }

    private static Launch read(Properties p, String startKey, String stepKey) {
        try {
            String started = p.getProperty(startKey);
            return started == null ? null : new Launch(Long.parseLong(started.strip()), p.getProperty(stepKey, LOADING));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Properties load(Path checkEngineFolder) {
        Properties p = new Properties();
        Path file = checkEngineFolder.resolve(FILE);
        if (!Files.isRegularFile(file)) return p;
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return new Properties();
        }
        return p;
    }

    private static void save(Path checkEngineFolder, Properties p) throws IOException {
        Files.createDirectories(checkEngineFolder);
        try (Writer out = Files.newBufferedWriter(checkEngineFolder.resolve(FILE), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: this launch and the one before it (times in milliseconds)");
        }
    }
}
