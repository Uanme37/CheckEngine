package checkengine.core.scan;

import checkengine.core.crash.CrashDoctor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * When a launch counts as "it worked". Reaching the title screen isn't enough: a world can still crash later. So the
 * title screen saves the pack's state into checkengine/pending-good-launch/, and the next start moves it to the real
 * last-good place only when that session left no crash report and no hs_err file, and closed normally (the shutdown
 * hook wrote session-end.txt). Otherwise it's set aside, and the last launch that really worked stays the one to compare
 * against and go back to, with its kept jars.
 */
public final class GoodLaunch {
    /** Where the title screen saves; checked and moved at the next start. */
    public static final String PENDING = "pending-good-launch";
    /** The mods of a launch that reached the title screen but crashed later (kept to know it got that far). */
    public static final String CRASHED = "crashed-launch.properties";

    /**
     * The mods of a launch that reached the title screen but never closed normally: killed (Task Manager, the
     * launcher's Kill), frozen, or the PC lost power. Nobody knows if it worked, so it never becomes the last good one.
     */
    public static final String UNFINISHED = "unfinished-launch.properties";

    /** Written the moment the title screen shows: this launch got through startup, whatever happens after. */
    public static final String TITLE = "title-reached.txt";

    /** Written as the game closes: configs changed before then were changed while the pack worked. */
    public static final String SESSION_END = "session-end.txt";

    /**
     * The exit notes with the start each one belongs to ("start|end", newest last, 0.30). session-end.txt alone
     * doesn't say whose it is: a game that closes slowly writes it after the next start.
     */
    static final String EXIT_NOTES = "exit-notes.txt";
    private static final int NOTES_KEPT = 8;

    /**
     * Written when a Check Engine action changes the modpack on disk (mods or configs): Go back, Put it back, Switch
     * them back on, Fix it, Find the Bad Mod, Rescue world. Holds the time. A title screen saved before that time is
     * not the modpack on disk any more, so it never becomes "last worked" (2026-12-01).
     */
    public static final String CHANGED = "changed-on-disk.txt";

    /**
     * Clean starts in a world counted after a crash in a world, while the mods are still the ones that crashed (0.31):
     * "&lt;newest crash file's time&gt;|&lt;count&gt;". A new crash starts the count again.
     */
    static final String CLEAN_AFTER_CRASH = "clean-after-crash.txt";

    /**
     * How many starts with the same mods as a crash in a world must get into a world and close normally, with no crash,
     * before such a start counts as "last worked" (0.31: no red that never goes away).
     */
    public static final int CLEAN_STARTS_NEEDED = 2;

    /**
     * CHANGED_ON_DISK: a Check Engine action changed the modpack after the title screen saved it. HELD (0.31): it closed
     * normally, but it had the same mods as a crash in a world and not enough clean starts in a world followed yet.
     */
    public enum Result { NOTHING, WORKED, CRASHED, UNFINISHED, CHANGED_ON_DISK, HELD }

    private GoodLaunch() {}

    /** The folder the title screen saves into this launch. */
    public static Path pending(Path checkEngineFolder) {
        return checkEngineFolder.resolve(PENDING);
    }

    /** Called on the title screen (or when the server is ready), every time: marks that startup worked. */
    public static void reachedTitle(Path checkEngineFolder) throws IOException {
        Files.createDirectories(checkEngineFolder);
        // the time itself, not the file's date: a copied or restored folder keeps it (one clock, 0.27)
        Files.writeString(checkEngineFolder.resolve(TITLE), Long.toString(System.currentTimeMillis()));
        LaunchRecord.reached(checkEngineFolder, LaunchRecord.TITLE);
    }

    /**
     * A launch that skipped the title screen (the launcher joined a world or server directly) and got into the world:
     * startup worked just the same (0.27). Whether it becomes the last start that worked is settled at the next
     * start, as for the title screen: only when the game closed normally and left no crash report.
     */
    public static void reachedWorld(Path checkEngineFolder) throws IOException {
        Files.createDirectories(checkEngineFolder);
        Files.writeString(checkEngineFolder.resolve(TITLE), Long.toString(System.currentTimeMillis()));
        LaunchRecord.reached(checkEngineFolder, LaunchRecord.WORLD);
    }

    /**
     * When the title screen was last reached: the time stored in the file; for files from before 0.27 (a date and
     * time in words), the file's date. -1 when there is no such file.
     */
    public static long titleAt(Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(TITLE);
        if (!Files.isRegularFile(file)) return -1;
        try {
            return Long.parseLong(Files.readString(file).strip());
        } catch (IOException | RuntimeException e) {
            return modified(file);
        }
    }

    /** Set once per game, whichever part of Check Engine asks first (they don't share classes). */
    private static final String HOOKED = "checkengine.session.hooked";

    /**
     * Call at the very start of every launch: when the game closes, {@link #sessionEnded} writes the time. Set from
     * the first moment (0.27), so a launch that never reaches the title screen leaves its end time too.
     */
    public static void hookSessionEnd(Path checkEngineFolder) {
        try {
            synchronized (GoodLaunch.class) {
                if (System.getProperty(HOOKED) != null) return;
                System.setProperty(HOOKED, "true");
            }
            long started = LaunchRecord.thisGame();
            if (started > 0) RunningGame.hold(checkEngineFolder, started);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> sessionEnded(checkEngineFolder),
                    "Check Engine session end"));
        } catch (RuntimeException ignored) {
            // then only the configs from the title screen count
        }
    }

    /** Called as the game closes (a shutdown hook set on the title screen): when this session ended. */
    public static void sessionEnded(Path checkEngineFolder) {
        long end = System.currentTimeMillis();
        try {
            noteExit(checkEngineFolder, LaunchRecord.thisGame(), end);
        } catch (IOException | RuntimeException ignored) {
            // the plain time below still says it
        }
        try {
            Files.writeString(checkEngineFolder.resolve(SESSION_END), Long.toString(end));
        } catch (IOException | RuntimeException ignored) {
            // then only the configs from the title screen count
        }
    }

    /**
     * Called on the title screen (or when the server is ready), not on a launch that shows a crash: saves the configs,
     * keeps the jars (KeptJars) and the mods' list into the pending folder. The list goes last, so a save cut short
     * by the game closing never counts. Reads every new jar once, so run it off the game's thread. Returns the note
     * when old versions can't be kept here, or null.
     */
    public static String save(Path gameDir, Path checkEngineFolder, PackSnapshot snapshot) throws IOException {
        try {
            return saveNow(gameDir, checkEngineFolder, snapshot);
        } catch (IOException | RuntimeException e) {
            failed(checkEngineFolder, e);
            throw e;
        }
    }

    private static String saveNow(Path gameDir, Path checkEngineFolder, PackSnapshot snapshot) throws IOException {
        long title = System.currentTimeMillis();
        Path pending = pending(checkEngineFolder);
        settleLate(gameDir, checkEngineFolder);
        clear(pending);
        ConfigCheckpoint.save(gameDir, checkEngineFolder, pending);
        String note = KeptJars.keep(gameDir.resolve("mods"), checkEngineFolder, pending);
        // a Go back on record, and the mods (or, when it only put configs back, those configs) are no longer as it left them: noted with this save, used when it counts
        if (checkengine.core.strip.GoBack.movedOn(gameDir, checkEngineFolder)) {
            Files.writeString(pending.resolve(checkengine.core.strip.GoBack.MOVED_ON), "The mods changed after Go back.\n");
        }
        snapshot.save(pending, PackSnapshot.FILE, title); // the time inside the file is what counts
        // Dated when the title screen showed too, not when saving ended: a crash while the jars were read still counts
        Files.setLastModifiedTime(pending.resolve(PackSnapshot.FILE), java.nio.file.attribute.FileTime.fromMillis(title));
        return note;
    }

    /**
     * Called first thing at every start (early plugin, mod, CLI): settles what the last session's title screen saved.
     * Safe to call more than once: the second call finds nothing.
     */
    public static Result settle(Path gameDir, Path checkEngineFolder) {
        boolean movedOn = Files.isRegularFile(pending(checkEngineFolder).resolve(checkengine.core.strip.GoBack.MOVED_ON));
        Result result = settleLaunch(gameDir, checkEngineFolder);
        if (result == Result.WORKED) forgetTrouble(checkEngineFolder);
        // an old Go back record that no longer fits the modpack is set aside (renamed), so Put it back is not offered
        checkengine.core.strip.GoBack.tidy(gameDir, checkEngineFolder, result == Result.WORKED && movedOn);
        return result;
    }

    /**
     * The game before this one was still closing when this one started, so its title screen's save was left alone.
     * Settled now, before this game's own save takes its place: by now its exit note is there, or never comes.
     */
    private static void settleLate(Path gameDir, Path checkEngineFolder) {
        Path snapshot = pending(checkEngineFolder).resolve(PackSnapshot.FILE);
        long started = LaunchRecord.thisGame();
        if (started <= 0 || !Files.isRegularFile(snapshot) || PackSnapshot.startedAt(snapshot) >= started) return;
        settle(gameDir, checkEngineFolder);
    }

    /**
     * From when a crash report belongs to the launch saved at {@code saved}: that save. A launch that joined a world
     * without a title screen saves once the player is in, and the world may have crashed just before: from its start.
     */
    private static long crashesFrom(Path checkEngineFolder, long saved) {
        for (LaunchRecord.Launch launch : new LaunchRecord.Launch[] {LaunchRecord.current(checkEngineFolder),
                LaunchRecord.previous(checkEngineFolder)}) {
            if (launch == null || launch.started() <= 0 || launch.started() > saved) continue;
            return LaunchRecord.WORLD.equals(launch.step()) ? launch.started() : saved;
        }
        return saved;
    }

    private static Result settleLaunch(Path gameDir, Path checkEngineFolder) {
        Path pending = pending(checkEngineFolder);
        Path snapshot = pending.resolve(PackSnapshot.FILE);
        long changed = changedAt(checkEngineFolder);
        if (!Files.isRegularFile(snapshot)) {
            forgetChange(checkEngineFolder);
            return Result.NOTHING;
        }
        try {
            long saved = PackSnapshot.startedAt(snapshot);
            if (changed < saved && endAfter(checkEngineFolder, saved) < saved && stillClosing(checkEngineFolder, saved)) {
                return Result.NOTHING; // that game is still closing: settled later, see settleLate
            }
            forgetChange(checkEngineFolder);
            if (changed >= saved) { // Check Engine changed the modpack after this title screen: not what worked
                clear(pending);
                return Result.CHANGED_ON_DISK;
            }
            // An older Check Engine was put back for a while: it left this save where it was and wrote its own, newer
            // last start that worked. That one stays (0.31.4).
            if (saved < PackSnapshot.writtenByOlder(checkEngineFolder)) {
                clear(pending);
                return Result.NOTHING;
            }
            long from = crashesFrom(checkEngineFolder, saved);
            boolean crashed = CrashDoctor.crashFiles(gameDir).stream().anyMatch(f -> modified(f) >= from);
            if (crashed) {
                Files.move(snapshot, checkEngineFolder.resolve(CRASHED), StandardCopyOption.REPLACE_EXISTING);
                clear(pending);
                return Result.CRASHED;
            }
            long end = endAfter(checkEngineFolder, saved);
            if (end < saved) { // no normal close after the title screen: killed, so not known to have worked
                Files.move(snapshot, checkEngineFolder.resolve(UNFINISHED), StandardCopyOption.REPLACE_EXISTING);
                clear(pending);
                return Result.UNFINISHED;
            }
            if (heldBack(gameDir, checkEngineFolder, snapshot)) {
                clear(pending);
                return Result.HELD;
            }
            LaunchRecord.Launch launch = LaunchRecord.previous(checkEngineFolder);
            // from the first moment of that launch: mods write their configs long before the title screen
            ConfigCheckpoint.countRewrites(gameDir, checkEngineFolder,
                    launch != null && launch.started() > 0 && launch.started() <= saved ? launch.started() : saved, end);
            ConfigCheckpoint.promote(pending, checkEngineFolder);
            // what mods and the player changed in game while it worked counts too
            ConfigCheckpoint.refresh(gameDir, checkEngineFolder, saved, end);
            KeptJars.promote(pending, checkEngineFolder);
            Files.move(snapshot, checkEngineFolder.resolve(PackSnapshot.FILE), StandardCopyOption.REPLACE_EXISTING);
            WorldsSince.goodEnded(checkEngineFolder, end);
            clear(pending);
            return Result.WORKED;
        } catch (IOException | RuntimeException e) {
            failed(checkEngineFolder, e);
            return Result.NOTHING; // tried again next start
        }
    }

    /** The code of the warning that "last worked" can't be saved. */
    public static final String CODE = "last-worked-not-saved";

    /**
     * How many starts couldn't save "last worked" since it was last saved ("start of the newest|count|file it was stuck on", 0.31.4).
     * Without it every start failed the same way and nobody knew, while everything since then counted as changed.
     */
    static final String TROUBLE = "last-worked-trouble.txt";

    /** Notes that this start couldn't save "last worked": once per start, however often it is tried. */
    static void failed(Path checkEngineFolder, Exception e) {
        long launch = LaunchRecord.thisGame();
        if (launch <= 0) return; // the command line tool, not a start
        String[] before = trouble0(checkEngineFolder);
        if (before != null && before[0].equals(Long.toString(launch))) return;
        String file = "";
        if (e instanceof java.nio.file.FileSystemException f && f.getFile() != null) {
            try { // only a file in Check Engine's own folder, and only from there on: never the player's folders
                Path folder = checkEngineFolder.toAbsolutePath().normalize(), stuck = Path.of(f.getFile()).toAbsolutePath().normalize();
                if (stuck.startsWith(folder) && !stuck.equals(folder)) {
                    file = "checkengine/" + folder.relativize(stuck).toString().replace('\\', '/');
                }
            } catch (RuntimeException ignored) {
                // then no file is named
            }
        }
        try {
            Files.createDirectories(checkEngineFolder);
            Files.writeString(checkEngineFolder.resolve(TROUBLE), launch + "|" + (before == null ? 1 : Integer.parseInt(before[1]) + 1) + "|" + file);
        } catch (IOException | RuntimeException ignored) {
            // nothing can be written here at all: the log has the reason
        }
    }

    /** What {@link #TROUBLE} holds, or null when there is none or it can't be read. */
    private static String[] trouble0(Path checkEngineFolder) {
        try {
            String[] p = Files.readString(checkEngineFolder.resolve(TROUBLE)).strip().split("\\|", 3);
            return p.length == 3 && Integer.parseInt(p[1]) > 0 ? p : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void forgetTrouble(Path checkEngineFolder) {
        try {
            Files.deleteIfExists(checkEngineFolder.resolve(TROUBLE)); // our own note
        } catch (IOException | RuntimeException ignored) {
            // read again next start
        }
    }

    /** The warning that "last worked" couldn't be saved at two starts or more since it was last saved, or null. */
    public static Finding trouble(Path checkEngineFolder) {
        String[] t = trouble0(checkEngineFolder);
        if (t == null || Integer.parseInt(t[1]) < 2) return null;
        PackSnapshot last = PackSnapshot.load(checkEngineFolder);
        String detail = checkengine.core.text.Lang.get("lastworked.detail", t[1]) + "\n" + (last == null ? checkengine.core.text.Lang.get("lastworked.none")
                : checkengine.core.text.Lang.get("lastworked.since", checkengine.core.ui.UiText.date(last.time())))
                + (t[2].isEmpty() ? "" : "\n" + checkengine.core.text.Lang.get("lastworked.file", t[2]));
        return new Finding(Finding.Severity.WARNING, CODE, checkengine.core.text.Lang.get("lastworked.title"), detail,
                checkengine.core.text.Lang.get("lastworked.fix"), java.util.List.of());
    }

    /** The report with {@link #trouble} in it, after the problems and before the other warnings; the same one when there is none. */
    public static Report withTrouble(Report report, Path checkEngineFolder) {
        Finding f = report == null ? null : trouble(checkEngineFolder);
        if (f == null) return report;
        java.util.List<Finding> all = new java.util.ArrayList<>(report.findings());
        int at = 0;
        while (at < all.size() && all.get(at).severity() == Finding.Severity.ERROR) at++;
        all.add(at, f);
        return new Report(report.modsFolder(), report.options(), report.jars(), java.util.List.copyOf(all), report.roots(), report.changes());
    }

    /**
     * Whether a start that closed normally must still wait before it counts as "last worked" (0.31). Only when a crash in
     * a world came after the last start that worked (crashed-launch.properties is newer) and this start had exactly the
     * same mods (name, version and file of every mod): then the crash will likely come back. Such a start counts once
     * {@link #CLEAN_STARTS_NEEDED} of them got into a world and closed normally with no crash; a start that never got
     * into a world adds nothing. Every other start (the mods changed since the crash, e.g. Go back; or the crash came
     * while loading) counts at once, as any start does.
     */
    static boolean heldBack(Path gameDir, Path checkEngineFolder, Path snapshot) throws IOException {
        Path crashedFile = checkEngineFolder.resolve(CRASHED);
        long crashedAt = PackSnapshot.startedAt(crashedFile);
        long good = PackSnapshot.startedAt(checkEngineFolder.resolve(PackSnapshot.FILE));
        Path count = checkEngineFolder.resolve(CLEAN_AFTER_CRASH);
        if (crashedAt < 0 || crashedAt <= good) return false; // no crash in a world since it last worked
        PackSnapshot crashed = PackSnapshot.load(checkEngineFolder, CRASHED);
        PackSnapshot now = PackSnapshot.load(snapshot.getParent(), snapshot.getFileName().toString());
        if (crashed == null || now == null || !crashed.mods().equals(now.mods())) {
            Files.deleteIfExists(count);
            return false; // the mods changed since that crash: this start is what worked
        }
        Path newest = CrashDoctor.newestCrashFile(gameDir);
        String key = Long.toString(newest == null ? crashedAt : modified(newest));
        int clean = 0;
        try {
            String[] p = Files.readString(count).strip().split("\\|");
            if (p.length == 2 && p[0].equals(key)) clean = Integer.parseInt(p[1]);
        } catch (IOException | RuntimeException e) {
            clean = 0; // none counted yet
        }
        if (LaunchRecord.previousWasInWorld(checkEngineFolder)) clean++;
        if (clean >= CLEAN_STARTS_NEEDED) {
            Files.deleteIfExists(count);
            return false;
        }
        Files.writeString(count, key + "|" + clean);
        return true;
    }

    /** One exit note: when that game began and when it closed. */
    private record ExitNote(long started, long end) {}

    private static java.util.List<ExitNote> exitNotes(Path checkEngineFolder) {
        java.util.List<ExitNote> out = new java.util.ArrayList<>();
        try {
            for (String line : Files.readAllLines(checkEngineFolder.resolve(EXIT_NOTES))) {
                String[] p = line.strip().split("\\|");
                try {
                    out.add(new ExitNote(Long.parseLong(p[0]), Long.parseLong(p[1])));
                } catch (RuntimeException ignored) {
                    // a line that can't be read is left out
                }
            }
        } catch (IOException | RuntimeException e) {
            // none yet, or from before 0.30
        }
        return out;
    }

    static void noteExit(Path checkEngineFolder, long started, long end) throws IOException {
        if (started <= 0) return;
        java.util.List<ExitNote> all = exitNotes(checkEngineFolder);
        all.add(new ExitNote(started, end));
        StringBuilder sb = new StringBuilder();
        for (ExitNote n : all.subList(Math.max(0, all.size() - NOTES_KEPT), all.size())) {
            sb.append(n.started()).append('|').append(n.end()).append('\n');
        }
        Files.writeString(checkEngineFolder.resolve(EXIT_NOTES), sb.toString());
    }

    /** When the game that began at {@code started} closed, by a note that says it is that game's; else -1. */
    static long ownEnd(Path checkEngineFolder, long started) {
        long end = -1;
        for (ExitNote n : exitNotes(checkEngineFolder)) if (n.started() == started) end = n.end();
        return end;
    }

    /** The plain exit time when no note says whose it is (written by an older version), else -1. */
    private static long unownedEnd(Path checkEngineFolder) {
        long end = sessionEnd(checkEngineFolder);
        return exitNotes(checkEngineFolder).stream().anyMatch(n -> n.end() == end) ? -1 : end;
    }

    /** When the game that began at {@code started} closed, or -1 when it left no exit note. */
    static long endOf(Path checkEngineFolder, long started) {
        long own = ownEnd(checkEngineFolder, started);
        if (own >= 0) return own;
        long end = unownedEnd(checkEngineFolder);
        return end >= started ? end : -1;
    }

    /** When the game whose title screen saved at {@code saved} closed, or an earlier time (or -1) when that isn't known. */
    private static long endAfter(Path checkEngineFolder, long saved) {
        ExitNote its = null;
        for (ExitNote n : exitNotes(checkEngineFolder)) {
            if (n.started() <= saved && (its == null || n.started() > its.started())) its = n;
        }
        return Math.max(its == null ? -1 : its.end(), unownedEnd(checkEngineFolder));
    }

    /** Whether the game whose title screen saved at {@code saved} is an earlier one that is still there. */
    private static boolean stillClosing(Path checkEngineFolder, long saved) {
        LaunchRecord.Launch before = LaunchRecord.previous(checkEngineFolder);
        return before != null && before.started() <= saved && RunningGame.stillThere(checkEngineFolder, before.started());
    }

    static long sessionEnd(Path checkEngineFolder) {
        try {
            return Long.parseLong(Files.readString(checkEngineFolder.resolve(SESSION_END)).strip());
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /**
     * Drops what this session's title screen saved (Go back ran in game: the pack this session started with is
     * no longer the one on disk, so it must not become the last good one at the next start).
     */
    public static void discardPending(Path checkEngineFolder) throws IOException {
        changedOnDisk(checkEngineFolder);
    }

    /**
     * Every Check Engine action that changes the modpack on disk calls this first. The title screen's save may still
     * be running in the background, so the time is written too: the next start drops any save from before it.
     */
    public static void changedOnDisk(Path checkEngineFolder) {
        try {
            Files.createDirectories(checkEngineFolder);
            Files.writeString(checkEngineFolder.resolve(CHANGED), Long.toString(System.currentTimeMillis()));
            clear(pending(checkEngineFolder));
        } catch (IOException | RuntimeException ignored) {
            // the time file is what counts; a pending folder left here is dropped by the next start
        }
    }

    /**
     * Whether a Check Engine action (Go back, Put it back, Rescue world...) changed the modpack on disk at or after
     * {@code sinceMillis}, the start of this game: then what this start found about the mods is no longer true.
     */
    public static boolean changedSince(Path checkEngineFolder, long sinceMillis) {
        long at = changedAt(checkEngineFolder);
        return at >= 0 && at >= sinceMillis;
    }

    private static long changedAt(Path checkEngineFolder) {
        try {
            return Long.parseLong(Files.readString(checkEngineFolder.resolve(CHANGED)).strip());
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    private static void forgetChange(Path checkEngineFolder) {
        try {
            Files.deleteIfExists(checkEngineFolder.resolve(CHANGED));
        } catch (IOException ignored) {
            // read again next start, harmless
        }
    }

    /** Empties the pending folder: only Check Engine's own files (copies and links), never the player's. */
    static void clear(Path pending) throws IOException {
        if (!Files.exists(pending)) return;
        try (Stream<Path> s = Files.walk(pending)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) {
                if (Files.isRegularFile(p) && !p.toFile().canWrite()) deleteReadOnly(p);
                else Files.deleteIfExists(p);
            }
        }
    }

    /**
     * Windows won't delete a read-only file, and one such file used to keep every later start from counting (0.31.2).
     * The mark comes off Check Engine's own file first. A kept jar can be a second name for the player's jar in mods/,
     * and the two share the mark: there it is put back on.
     */
    private static void deleteReadOnly(Path p) throws IOException {
        Path jar = null;
        for (Path up = p.toAbsolutePath().getParent(); up != null; up = up.getParent()) {
            if (!up.endsWith("checkengine") || up.getParent() == null) continue;
            Path its = up.getParent().resolve("mods").resolve(p.getFileName().toString());
            if (Files.isRegularFile(its) && Files.isSameFile(its, p)) jar = its;
            break;
        }
        p.toFile().setWritable(true);
        try {
            Files.deleteIfExists(p);
        } finally {
            if (jar != null) jar.toFile().setReadOnly();
        }
    }

    /** Whether a game of this modpack is running now (the command line tool asks before it changes anything). */
    public static boolean gameRunning(Path checkEngineFolder) {
        return RunningGame.anyThere(checkEngineFolder);
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
