package checkengine.core.crash;

import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.MainThreadCheck;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * "The game stopped suddenly" (0.28): the launch before this one ended with no crash report, no Java crash file and
 * no exit note, and its log has no fatal line. All that is known is where it had got to and when, so that is all
 * that is said.
 *
 * <p>The order: a crash file from that launch (a report or an hs_err file) is Crash Help's answer; an exit note means
 * the game closed itself (Quit, the X button, Alt+F4), so nothing is said; a fatal patch line in the log of a launch
 * that never got in is 0.27's answer ({@link NoReportStop}) and stays exactly that. Only what is left is this.
 *
 * <p>"It froze first" is said only when the game's main thread had stopped answering Check Engine's still-alive
 * thread, at least {@link checkengine.core.scan.MainThreadCheck#FROZE_AFTER} checks in a row, while that thread kept
 * going; never above Maybe, and never while loading or while a world was closing, where the main thread is busy on
 * purpose. A quiet log proves nothing, and a stamp that stops proves nothing either (a frozen PC stops it too).
 */
public final class StoppedSuddenly {
    static final String HISTORY = "stop-history.txt";
    static final int KEEP = 5;
    /** Set by the window before loading while Find the Bad Mod runs: its launches are ended on purpose. */
    public static final String QUIET = "checkengine.stop.quiet";

    /**
     * @param started    when that launch began
     * @param where      {@link LaunchRecord#LOADING}, TITLE, JOINING, WORLD or SAVING: where it was when last written down
     * @param frozenMs   how long the main thread had not answered at the last sign of life; 0 when it did answer, or
     *                   when that isn't known
     * @param alive      that launch's last still-alive time (written about once a minute), so about when it stopped;
     *                   0 when there is none from that launch (0.31)
     */
    public record Stop(long started, String where, long frozenMs, long alive) {
        public Stop(long started, String where, long frozenMs) {
            this(started, where, frozenMs, 0);
        }

        /** About when it stopped, "2026-12-10T20:52"; null when not known. */
        public String stoppedAround() {
            return alive > 0 && alive >= started ? minute(alive) : null;
        }

        /** The main thread had stopped answering before the end: it may have frozen first. */
        public boolean frozeFirst() {
            return frozenMs > 0;
        }

        public boolean whileLoading() {
            return LaunchRecord.LOADING.equals(where);
        }

        /** "2026-12-10T20:41" */
        public String when() {
            return minute(started);
        }

        /** Whole minutes the game had not responded before its last sign of life, at least 2 when {@link #frozeFirst}. */
        public long frozenMinutes() {
            return Math.max(2, frozenMs / 60_000);
        }
    }

    private StoppedSuddenly() {}

    static String minute(long at) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()).withSecond(0).withNano(0).toString();
    }

    private static String shownKey;
    private static Stop shown;

    /** {@link #lastLaunch} for a screen: read once per launch (a log can be tens of MB). */
    public static synchronized Stop forTab(Path gameDir, Path checkEngineFolder) {
        try {
            LaunchRecord.Launch previous = LaunchRecord.previous(checkEngineFolder);
            if (previous == null) return null;
            String key = checkEngineFolder.toAbsolutePath() + "|" + previous.started();
            if (key.equals(shownKey)) return shown;
            if (LaunchRecord.previousStillThere(checkEngineFolder)) return null; // asked again when the screen opens
            Stop out = lastLaunch(gameDir, checkEngineFolder);
            shownKey = key;
            shown = out;
            return out;
        } catch (RuntimeException e) {
            return null; // never the reason a screen doesn't open
        }
    }

    /**
     * The launch before this one, when it stopped suddenly; else null. Call after this launch is written down
     * ({@link LaunchRecord#begin}). The stop is added to the history the first time it is found.
     */
    public static Stop lastLaunch(Path gameDir, Path checkEngineFolder) {
        try {
            LaunchRecord.Launch previous = LaunchRecord.previous(checkEngineFolder);
            if (previous == null || previous.started() <= 0) return null;
            // Find the Bad Mod ends its launches on purpose
            if (System.getProperty(QUIET) != null) return null;
            if (checkengine.core.strip.StripMine.running(checkEngineFolder) != null) return null;
            // 1 + 2. a crash report or a Java crash file from that launch: Crash Help's answer (a crash writes the
            // exit note too, so this comes first)
            for (Path crash : CrashDoctor.crashFiles(gameDir)) {
                if (Files.getLastModifiedTime(crash).toMillis() >= previous.started()) return null;
            }
            // 3. it closed itself, or it is still closing. The lock is asked first: it goes after the note is written
            if (LaunchRecord.previousStillThere(checkEngineFolder)) return null;
            if (LaunchRecord.previousEnded(checkEngineFolder) >= previous.started()) return null;
            // 0.27: its log says which mod failed to load
            if (NoReportStop.lastLaunch(gameDir, checkEngineFolder) != null) return null;
            long alive = LaunchRecord.previousAlive(checkEngineFolder);
            Stop stop = new Stop(previous.started(), previous.now(), frozen(checkEngineFolder, previous.now()),
                    alive >= previous.started() ? alive : 0);
            remember(checkEngineFolder, stop);
            return stop;
        } catch (IOException | RuntimeException e) {
            return null; // never the reason a game doesn't start
        }
    }

    /** How long the main thread had not answered when that launch was last alive; 0 when that is no freeze. */
    private static long frozen(Path checkEngineFolder, String where) {
        // busy on purpose there: a join and a closing save count nothing as missed, and loading is never asked
        if (LaunchRecord.LOADING.equals(where) || LaunchRecord.SAVING.equals(where)
                || LaunchRecord.JOINING.equals(where)) return 0;
        if (LaunchRecord.previousMissed(checkEngineFolder) < MainThreadCheck.FROZE_AFTER) return 0;
        long answered = LaunchRecord.previousAnswered(checkEngineFolder);
        long alive = LaunchRecord.previousAlive(checkEngineFolder);
        return answered > 0 && alive > answered ? alive - answered : 0;
    }

    // ---- the history row: the last few stops, newest last ----

    /** The stops on record, oldest first, at most {@link #KEEP}. */
    public static List<Stop> history(Path checkEngineFolder) {
        List<Stop> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(checkEngineFolder.resolve(HISTORY), StandardCharsets.UTF_8)) {
                String[] p = line.strip().split("\\|");
                if (p.length < 3) continue;
                try {
                    out.add(new Stop(Long.parseLong(p[0]), p[1], Long.parseLong(p[2]), p.length > 3 ? Long.parseLong(p[3]) : 0));
                } catch (RuntimeException ignored) {
                    // a line that can't be read is left out
                }
            }
        } catch (IOException | RuntimeException e) {
            // none on record
        }
        return out;
    }

    private static void remember(Path checkEngineFolder, Stop stop) {
        try {
            List<Stop> all = history(checkEngineFolder);
            if (all.stream().anyMatch(s -> s.started() == stop.started())) return;
            all.add(stop);
            StringBuilder sb = new StringBuilder();
            for (Stop s : all.subList(Math.max(0, all.size() - KEEP), all.size())) {
                sb.append(s.started()).append('|').append(s.where()).append('|').append(s.frozenMs()).append('|').append(s.alive()).append('\n');
            }
            Files.writeString(checkEngineFolder.resolve(HISTORY), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            // the answer still shows; only the history row is missing
        }
    }
}
