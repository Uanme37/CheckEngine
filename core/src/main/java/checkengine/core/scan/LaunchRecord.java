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
    /** Only as "where it is now" (0.28): the world is being saved while it closes. */
    public static final String SAVING = "saving";
    /**
     * Only as "where it is now" (0.31): a join to a world or server had been going on for a few seconds and had not
     * got in yet ("Connecting", "Timed out"). Loading was over by then. Written off the game's thread, see WorldSteps.
     */
    public static final String JOINING = "joining";
    /** Set once this launch got into a world (0.31): kept through leaving it again. */
    static final String IN_WORLD = "in_world";

    /** Set for a launch that is a round of Find the Bad Mod or the settings search (0.31.4). */
    static final String SEARCH = "search_round";

    /** Shared by every part of Check Engine in this game (they don't share classes): when this launch began. */
    static final String PROPERTY = "checkengine.launch.started";

    /**
     * One launch: when it began, the step its startup reached, and where it was when last written down.
     *
     * @param step how far startup got: loading, title, or world for a launcher's direct join. Never goes back.
     * @param now  where the game is right now (0.28): loading, title, world or saving. Follows the player in and out
     *             of worlds; a launch written by an older version has only {@code step}, and then this is the same.
     */
    public record Launch(long started, String step, String now) {
        public Launch(long started, String step) {
            this(started, step, step);
        }

        /**
         * Startup worked: the title screen showed, or the launcher's direct join got into a world, or loading was over
         * and a join was going on (0.31: a direct join that never got in had still loaded).
         */
        public boolean gotIn() {
            return TITLE.equals(step) || WORLD.equals(step) || JOINING.equals(now);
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

    /** When this game began, or -1 when no part of Check Engine has written it down yet. */
    static long thisGame() {
        try {
            String set = System.getProperty(PROPERTY);
            return set == null ? -1 : Long.parseLong(set.strip());
        } catch (RuntimeException e) {
            return -1;
        }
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
                p.setProperty("previous_now", old.getProperty("now", old.getProperty("step", LOADING)));
                if (old.getProperty(IN_WORLD) != null) p.setProperty("previous_" + IN_WORLD, "true");
                if (old.getProperty(SEARCH) != null) p.setProperty("previous_" + SEARCH, "true");
                // what that launch left behind, kept here because this launch overwrites both files (0.28)
                long was = Long.parseLong(current.strip());
                long ended = GoodLaunch.endOf(checkEngineFolder, was);
                if (ended >= was) p.setProperty("previous_ended", Long.toString(ended));
                AliveStamp.Stamp stamp = AliveStamp.read(checkEngineFolder);
                if (stamp != null && stamp.launchStarted() == was) {
                    p.setProperty("previous_alive", Long.toString(stamp.at()));
                    if (stamp.answered() > 0) {
                        p.setProperty("previous_answered", Long.toString(stamp.answered()));
                        p.setProperty("previous_missed", Integer.toString(stamp.missed()));
                    }
                }
            }
            p.setProperty("started", Long.toString(started));
            p.setProperty("step", LOADING);
            p.setProperty("now", LOADING);
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // never the reason a game doesn't start: the next launch just knows less
        }
        return started;
    }

    /** This launch got to {@code step}. Does nothing when no launch is written down. */
    public static synchronized void reached(Path checkEngineFolder, String step) {
        try {
            Properties p = load(checkEngineFolder);
            if (p.getProperty("started") == null) return;
            if (step.equals(p.getProperty("step")) && step.equals(p.getProperty("now"))) return;
            p.setProperty("step", step);
            p.setProperty("now", step);
            if (WORLD.equals(step)) p.setProperty(IN_WORLD, "true");
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // the title-reached file still says it
        }
    }

    /**
     * Where the game is right now: {@link #TITLE}, {@link #WORLD} or {@link #SAVING}. The step startup reached is not
     * touched. Does nothing when no launch is written down, and writes nothing when it is already so.
     */
    public static synchronized void now(Path checkEngineFolder, String where) {
        try {
            Properties p = load(checkEngineFolder);
            if (p.getProperty("started") == null || where.equals(p.getProperty("now"))) return;
            p.setProperty("now", where);
            if (WORLD.equals(where)) p.setProperty(IN_WORLD, "true"); // same write, nothing extra
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // the next launch just knows less about where this one was
        }
    }

    /**
     * When the launch before this one closed by itself (its exit note: Quit, the X button, Alt+F4, and a crash that
     * wrote a report too), or -1 when it left none: it was stopped from outside, or it died. Looked up again every
     * time: a game that closes slowly writes its note after this start is on record (0.30).
     */
    public static long previousEnded(Path checkEngineFolder) {
        long known = previousTime(checkEngineFolder, "previous_ended");
        Launch before = known >= 0 ? null : previous(checkEngineFolder);
        if (before == null) return known;
        Launch now = current(checkEngineFolder);
        // while this very game runs, a note that doesn't say whose it is can only be from the one before
        return now != null && now.started() == thisGame() ? GoodLaunch.endOf(checkEngineFolder, before.started())
                : GoodLaunch.ownEnd(checkEngineFolder, before.started());
    }

    /** Whether the launch before this one is still running or closing: too early to say how it ended (0.30). */
    public static boolean previousStillThere(Path checkEngineFolder) {
        Launch before = previous(checkEngineFolder);
        return before != null && RunningGame.stillThere(checkEngineFolder, before.started());
    }

    /**
     * Whether the launch before this one got into a world at some point (0.31). False when that isn't known (a record
     * written before 0.31).
     */
    public static boolean previousWasInWorld(Path checkEngineFolder) {
        return load(checkEngineFolder).getProperty("previous_" + IN_WORLD) != null;
    }

    /** This launch is a round of a search: how it ends says nothing about the modpack as the player has it (0.31.4). */
    public static synchronized void searchRound(Path checkEngineFolder) {
        try {
            Properties p = load(checkEngineFolder);
            if (p.getProperty("started") == null || p.getProperty(SEARCH) != null) return;
            p.setProperty(SEARCH, "true");
            save(checkEngineFolder, p);
        } catch (IOException | RuntimeException ignored) {
            // then this round is written down like any other launch
        }
    }

    /** Whether the launch before this one was a round of a search. */
    static boolean previousWasSearchRound(Path checkEngineFolder) {
        return load(checkEngineFolder).getProperty("previous_" + SEARCH) != null;
    }

    /** The last "still alive" stamp of the launch before this one, or -1 when it wrote none (under 60 s, or 0.27). */
    public static long previousAlive(Path checkEngineFolder) {
        return previousTime(checkEngineFolder, "previous_alive");
    }

    /** When that launch's main thread last answered the still-alive thread, or -1 when it was never asked there. */
    public static long previousAnswered(Path checkEngineFolder) {
        return previousTime(checkEngineFolder, "previous_answered");
    }

    /** How many checks in a row its main thread had missed at the last stamp; -1 when it was never asked. */
    public static long previousMissed(Path checkEngineFolder) {
        return previousTime(checkEngineFolder, "previous_missed");
    }

    /** When the game was running: this launch and the one before it, as far as that is known. */
    record Ran(long from, long until, long previousFrom, long previousUntil) {
        boolean during(long millis) {
            return from > 0 && millis >= from && millis <= until
                    || previousFrom > 0 && millis >= previousFrom && millis <= previousUntil;
        }
    }

    /** A launch that left no exit note ran at least until its last sign of life. */
    static Ran ran(Path checkEngineFolder) {
        Launch now = current(checkEngineFolder), before = previous(checkEngineFolder);
        long from = now == null ? -1 : now.started(), until = -1;
        if (now != null) {
            AliveStamp.Stamp stamp = AliveStamp.read(checkEngineFolder);
            boolean thisGame = Long.toString(from).equals(System.getProperty(PROPERTY));
            until = thisGame ? Long.MAX_VALUE : Math.max(GoodLaunch.endOf(checkEngineFolder, from),
                    stamp != null && stamp.launchStarted() == from ? stamp.at() : -1);
        }
        return new Ran(from, until, before == null ? -1 : before.started(),
                Math.max(previousEnded(checkEngineFolder), previousAlive(checkEngineFolder)));
    }

    private static long previousTime(Path checkEngineFolder, String key) {
        try {
            String at = load(checkEngineFolder).getProperty(key);
            return at == null ? -1 : Long.parseLong(at.strip());
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** This launch, or null when none is written down. */
    public static Launch current(Path checkEngineFolder) {
        return read(load(checkEngineFolder), "started", "step", "now");
    }

    /** The launch before this one, or null when it isn't known (first start with this version). */
    public static Launch previous(Path checkEngineFolder) {
        return read(load(checkEngineFolder), "previous_started", "previous_step", "previous_now");
    }

    private static Launch read(Properties p, String startKey, String stepKey, String nowKey) {
        try {
            String started = p.getProperty(startKey);
            String step = p.getProperty(stepKey, LOADING);
            return started == null ? null : new Launch(Long.parseLong(started.strip()), step, p.getProperty(nowKey, step));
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
