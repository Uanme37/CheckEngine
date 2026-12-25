package checkengine.core.scan;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.NoReportStop;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * How each start ended, one short line per launch in checkengine/start-log.txt (the last {@link #KEEP}). Written once,
 * at the next start, when it is known. Two things read it: how many starts in a row failed (Safe Start), and the
 * lamps of the last starts in Modpack Health, where a launch that crashed is a red X.
 */
public final class StartLog {
    static final String FILE = "start-log.txt";
    static final int KEEP = 30;
    /** This many failed starts in a row and Go back is offered, whatever changed in between. */
    public static final int OFFER_AFTER = 2;

    /** How one launch ended. */
    public enum End {
        /** Got in and left no crash behind. */
        WORKED,
        /** Crashed, or a mod failed to load, before the title screen. */
        FAILED,
        /** Stopped before the title screen with nothing that says why: it can have been closed from outside. */
        STOPPED,
        /** Got in and crashed later. */
        CRASHED,
        /** Closed by itself before the title screen: Quit in the window, or the loading window's X. */
        CLOSED
    }

    /** One launch: when it began and how it ended. */
    public record Entry(long started, End end) {
        /** It never got in, and nobody closed it the normal way. */
        boolean failedStart() {
            return end == End.FAILED || end == End.STOPPED;
        }
    }

    /** What one lamp of the launch row says. */
    public enum Lamp { WORKED, SLOWER, CRASHED }

    private StartLog() {}

    /**
     * Writes down how the launch before this one ended. Call once this launch is on record
     * ({@link LaunchRecord#begin}); a second call changes nothing.
     */
    public static void settle(Path gameDir, Path checkEngineFolder) {
        try {
            LaunchRecord.Launch previous = LaunchRecord.previous(checkEngineFolder);
            if (previous == null || previous.started() <= 0) return;
            if (LaunchRecord.previousWasSearchRound(checkEngineFolder)) return; // it crashes on purpose
            List<Entry> all = load(checkEngineFolder);
            if (all.stream().anyMatch(e -> e.started() == previous.started())) return;
            all.add(new Entry(previous.started(), ended(gameDir, checkEngineFolder, previous)));
            StringBuilder sb = new StringBuilder();
            for (Entry e : all.subList(Math.max(0, all.size() - KEEP), all.size())) {
                sb.append(e.started()).append('|').append(e.end()).append('\n');
            }
            Files.createDirectories(checkEngineFolder);
            Files.writeString(checkEngineFolder.resolve(FILE), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            // never the reason a game doesn't start: this launch is just not counted
        }
    }

    private static End ended(Path gameDir, Path checkEngineFolder, LaunchRecord.Launch launch) throws IOException {
        boolean crash = false;
        for (Path f : CrashDoctor.crashFiles(gameDir)) {
            if (Files.getLastModifiedTime(f).toMillis() >= launch.started()) crash = true;
        }
        if (launch.gotIn()) return crash ? End.CRASHED : End.WORKED;
        if (crash) return End.FAILED;
        // a mod that failed to load ends the game with an exit note and no report: its log says so
        if (NoReportStop.lastLaunch(gameDir, checkEngineFolder) != null) return End.FAILED;
        return LaunchRecord.previousStillThere(checkEngineFolder) // still closing: not a stop
                || LaunchRecord.previousEnded(checkEngineFolder) >= launch.started() ? End.CLOSED : End.STOPPED;
    }

    /** The launches on record, oldest first. */
    public static List<Entry> load(Path checkEngineFolder) {
        List<Entry> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(checkEngineFolder.resolve(FILE), StandardCharsets.UTF_8)) {
                String[] p = line.strip().split("\\|");
                try {
                    out.add(new Entry(Long.parseLong(p[0]), End.valueOf(p[1])));
                } catch (RuntimeException ignored) {
                    // a line that can't be read is left out
                }
            }
        } catch (IOException | RuntimeException e) {
            // none on record
        }
        return out;
    }

    /**
     * The failed starts since the last one that got in, oldest first. A launch closed before the title screen is
     * neither: it doesn't count and doesn't start the count over.
     */
    public static List<Entry> failedInARow(Path checkEngineFolder) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : load(checkEngineFolder)) {
            if (e.end() == End.WORKED || e.end() == End.CRASHED) out.clear();
            else if (e.failedStart()) out.add(e);
        }
        return out;
    }

    /** "2026-12-10T20:41" */
    public static String when(Entry e) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(e.started()), ZoneId.systemDefault()).withSecond(0).withNano(0).toString();
    }

    /**
     * The last {@code max} starts as lamps, oldest first: the launches of the start-time history, and the ones that
     * crashed. A launch that got in and crashed later is in both, and is one red lamp. A stop nobody can explain is
     * not a crash and gets no lamp: it has its own row.
     */
    public static List<Lamp> lamps(Path checkEngineFolder, List<LaunchHistory.Launch> history, int max) {
        return boxes(checkEngineFolder, history, max).stream().map(Box::lamp).toList();
    }

    /**
     * One start as a box on the Health tab: its lamp, when it began, how long it took to the title (-1 when it
     * never got there). For the hover tip (0.31).
     */
    public record Box(Lamp lamp, long at, long ms) {
        /** "15 Dec 19:17, started in 1:37", "15 Dec 18:58, failed before the title" */
        public String tip() {
            String when = at < 100_000 ? "Start" // an old entry without a readable time
                    : java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
                            .format(LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()));
            if (ms < 0) return when + ", failed before the title";
            String took = String.format("%d:%02d", ms / 60_000, (ms % 60_000) / 1000);
            return switch (lamp) {
                case WORKED -> when + ", started in " + took;
                case SLOWER -> when + ", started in " + took + ", slower than usual";
                case CRASHED -> when + ", started in " + took + ", crashed later";
            };
        }
    }

    /**
     * What Health's header says while a crash is newer than the last good start: this start is fine, and what happened
     * before it (0.31.4; it said "Crashed" above green ticks). Counted in the row of starts; where that row doesn't
     * show it all, only the day of the last crash.
     *
     * @param last when the newest crash report was written
     */
    public static String crashedLine(List<Box> boxes, long last) {
        int i = boxes.size() - 1;
        while (i >= 0 && boxes.get(i).lamp() != Lamp.CRASHED) i--;
        int newest = i, count = 0;
        for (; i >= 0 && boxes.get(i).lamp() == Lamp.CRASHED; i--) count++;
        boolean all = i >= 0; // a good start is in front of them: none is missing
        String day = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)
                .format(LocalDateTime.ofInstant(Instant.ofEpochMilli(last), ZoneId.systemDefault()));
        if (newest < 0 || !all) return checkengine.core.text.Lang.get("health.crashed.last", day);
        return count == 1 ? checkengine.core.text.Lang.get("health.crashed.one", day)
                : count == 2 ? checkengine.core.text.Lang.get("health.crashed.two", day)
                : checkengine.core.text.Lang.get("health.crashed.many", count, day);
    }

    /** As {@link #lamps}, with when each start began and how long it took. */
    public static List<Box> boxes(Path checkEngineFolder, List<LaunchHistory.Launch> history, int max) {
        long usual = LaunchHistory.usual(history);
        TreeMap<Long, Box> byTime = new TreeMap<>();
        java.util.Set<Long> known = new java.util.HashSet<>(); // those that say themselves when they began (0.31.4)
        for (int i = 0; i < history.size(); i++) {
            long at = millis(history.get(i).when()), key = history.get(i).started();
            if (at < 0) at = i; // an old entry without a readable time keeps its place in front
            if (key > 0 && !byTime.containsKey(key)) known.add(key);
            else key = at;
            while (byTime.containsKey(key)) key++;
            long ms = history.get(i).ms();
            byTime.put(key, new Box(LaunchHistory.clearlySlower(ms, usual) ? Lamp.SLOWER : Lamp.WORKED, at, ms));
        }
        LaunchRecord.Launch current = LaunchRecord.current(checkEngineFolder);
        List<Entry> log = load(checkEngineFolder);
        TreeMap<Long, Box> failed = new TreeMap<>();
        for (int i = 0; i < log.size(); i++) {
            Entry e = log.get(i);
            if (e.end() == End.FAILED) failed.put(e.started(), new Box(Lamp.CRASHED, e.started(), -1));
            if (e.end() != End.CRASHED) continue;
            if (known.contains(e.started())) {
                byTime.computeIfPresent(e.started(), (k, b) -> new Box(Lamp.CRASHED, b.at(), b.ms()));
                continue;
            }
            // an older one's is the first after it began and before the next launch began: the history only had minutes
            long next = i + 1 < log.size() ? log.get(i + 1).started() : current == null ? Long.MAX_VALUE : current.started();
            Long own = byTime.ceilingKey(e.started() - e.started() % 60_000);
            while (own != null && known.contains(own)) own = byTime.higherKey(own);
            if (own != null && own <= next) byTime.put(own, new Box(Lamp.CRASHED, byTime.get(own).at(), byTime.get(own).ms()));
            else failed.put(e.started(), new Box(Lamp.CRASHED, e.started(), -1));
        }
        failed.forEach((at, box) -> {
            while (byTime.containsKey(at)) at++;
            byTime.put(at, box);
        });
        List<Box> all = new ArrayList<>(byTime.values());
        return all.subList(Math.max(0, all.size() - max), all.size());
    }

    private static long millis(String when) {
        try {
            return LocalDateTime.parse(when).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
