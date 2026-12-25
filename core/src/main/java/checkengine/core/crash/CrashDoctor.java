package checkengine.core.crash;

import checkengine.core.PropertiesFile;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Finding;
import checkengine.core.scan.Report;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * "Your last game crashed because X. Fix: Y." On startup, finds a crash report from the previous session (one
 * started before this launch, that hasn't been shown yet), explains it with {@link CrashTranslator}, and adds
 * what changed since the pack last worked. On the first launch with Check Engine, a crash from the last 24 hours (from
 * before it was installed) is explained too.
 */
public final class CrashDoctor {
    /** checkengine/crash-doctor.properties: when the last session started, and the last crash shown. */
    static final String STATE_FILE = "crash-doctor.properties";
    public static final String REPORT_FILE = "last-crash.txt";
    /** The game log of the crashed session, saved for the "Game log" button. */
    public static final String LOG_FILE = "crash-log.txt";
    /** How far back the first launch with Check Engine looks for a crash from before it was installed. */
    static final long BEFORE_INSTALL_WINDOW = 24L * 60 * 60 * 1000;
    /** The crashes where Check Engine only knows where it happened, not why. */
    /** Crashes where the mod in the stack trace is a bystander: something else failed first. */
    private static final java.util.Set<String> NOT_AT_FAULT = java.util.Set.of("knock-on-crash",
            Finding.MISSING_DEPENDENCY);

    /** Never "already removed": the game and its loader. */
    private static final java.util.Set<String> GAME = java.util.Set.of("minecraft", "neoforge", "forge", "fml", "fml_loader",
            "javafml", "java");

    /** Whether the blamed mod is still the same since the crash (for a crash from before Check Engine). */
    public enum Since { GONE, CHANGED, SAME, UNKNOWN }

    /**
     * The previous session's crash, explained.
     *
     * @param file      the crash report
     * @param when      when it happened, e.g. "2026-10-08 12:30"
     * @param explained what it says, translated
     * @param changes   what changed since the pack last worked, or null
     * @param keyLines  the crash's own key lines, word for word
     * @param culprit   the id of the mod it happened in, or null
     * @param culpritVersion that mod's version in the crash report's mod list, or null
     * @param beforeInstall whether it happened before Check Engine was installed (first launch with it)
     * @param earlier   whether it is older than the launch before this one: "an earlier game crashed", not "the
     *                  last game". Said once in the log and kept in the Last crash tab; never opens by itself
     */
    public record LastCrash(Path file, String when, CrashTranslator.Explanation explained, Changes changes,
                            List<CrashLines.KeyLine> keyLines, String culprit, String culpritVersion,
                            boolean beforeInstall, boolean earlier) {
        public LastCrash(Path file, String when, CrashTranslator.Explanation explained, Changes changes,
                         List<CrashLines.KeyLine> keyLines, String culprit, String culpritVersion,
                         boolean beforeInstall) {
            this(file, when, explained, changes, keyLines, culprit, culpritVersion, beforeInstall, false);
        }

        /** The most useful finding: what to show in one line. */
        public Finding main() {
            return explained.findings().get(0);
        }

        /** The mods this answer blames besides its headline: its suspects and the mod the crash happened in. */
        public List<String> blamed() {
            List<String> out = new java.util.ArrayList<>();
            for (CrashTranslator.Suspect s : explained.suspects()) out.add(s.id());
            if (culprit != null) out.add(culprit);
            return out;
        }

        /** {@link #main()} as a player reads it: mod names instead of the IDs it names. */
        public Finding main(checkengine.core.scan.ModNames names) {
            return names.show(main(), blamed());
        }

        /** The other findings (after the main one), with names. */
        public List<Finding> others(checkengine.core.scan.ModNames names) {
            List<Finding> all = explained.findings();
            return all.subList(1, all.size()).stream().map(f -> names.show(f, List.of())).toList();
        }

        /** "It happened inside X": the culprit's name when it has one. */
        public String culprit(checkengine.core.scan.ModNames names) {
            return culprit == null ? null : names.text(culprit, List.of(culprit), false);
        }

        /** Why {@code s} is suspected, as a player reads it: the other mods in the reason by name too. */
        public String reason(CrashTranslator.Suspect s, checkengine.core.scan.ModNames names) {
            List<String> ids = new java.util.ArrayList<>(blamed());
            ids.addAll(main().mods());
            return names.text(s.reason(), ids, false);
        }

        /** The same crash with what changed since the pack last worked (known once the pack scan is done). */
        public LastCrash withChanges(Changes changes) {
            return new LastCrash(file, when, explained, changes, keyLines, culprit, culpritVersion, beforeInstall,
                    earlier);
        }

        LastCrash asBeforeInstall() {
            return new LastCrash(file, when, explained, changes, keyLines, culprit, culpritVersion, true, earlier);
        }

        LastCrash asEarlier() {
            return new LastCrash(file, when, explained, changes, keyLines, culprit, culpritVersion, beforeInstall, true);
        }

        /**
         * For a "Missing mod: X" answer: X, when X is installed now (on its own or packed inside another jar). The
         * answer is out of date then, and gets one quiet line instead of a screen. Null when it still holds, when
         * it is another kind of answer, or when the scan isn't known.
         */
        public String missingModNowInstalled(Report report) {
            Finding f = main();
            String prefix = "Missing mod: ";
            if (report == null || report.jars().isEmpty() || !Finding.MISSING_DEPENDENCY.equals(f.code())
                    || !f.title().startsWith(prefix)) {
                return null;
            }
            String mod = f.title().substring(prefix.length()).strip();
            int space = mod.indexOf(' ');
            if (space > 0) mod = mod.substring(0, space); // "balm (3 mods need it)"
            if (mod.isEmpty()) return null;
            for (ModJar j : report.jars()) {
                if (j.kind() == ModJar.Kind.BROKEN) continue;
                for (ModInfo m : j.mods()) if (m.modId().equals(mod)) return mod;
                for (ModInfo m : j.nestedMods()) if (m.modId().equals(mod)) return mod;
            }
            return null;
        }

        /**
         * Whether Check Engine knows what caused it, not just where it happened. Always the same as the CLI's "How
         * sure: Sure" (2026-11-27: the screen said not sure for a Sure "Crash in Quark").
         */
        public boolean sure() {
            return explained.sure();
        }

        /** Sure, Likely, Maybe or Not sure: the same word the CLI prints. */
        public CrashTranslator.Confidence confidence() {
            return explained.confidence();
        }

        /** A Likely or Maybe answer: a lead the screens show with its own heading, not as the cause. */
        public boolean lead() {
            return confidence() == CrashTranslator.Confidence.LIKELY || confidence() == CrashTranslator.Confidence.MAYBE;
        }

        /**
         * The mod the answer points at, for the line "Likely: X": its first suspect, else the mod the crash happened
         * in. Null when the answer names no mod, or isn't sure.
         */
        public String headline() {
            if (confidence() == CrashTranslator.Confidence.NOT_SURE) return null;
            return explained.suspects().isEmpty() ? culprit : explained.suspects().get(0).id();
        }

        /**
         * Whether the mod the answer points at was added since the modpack last worked. Then the advice is to turn it
         * off, not "try updating it first": a mod that was just put in is the change to undo (0.31 Prism round).
         */
        public boolean headlineJustAdded() {
            String head = headline();
            if (head == null || beforeInstall() || changes == null) return false;
            for (Changes.Change c : changes.changes()) if (head.equals(c.id()) && c.type() == Changes.Type.ADDED) return true;
            return false;
        }

        /** The fix as shown for this crash: "turn it off" for a mod that was just added, else the answer's own. */
        public String fixShown(String fix) {
            return fixShown(fix, null);
        }

        /**
         * The same with the scan at hand (0.31.3): advice to remove a mod also says what goes with it, its blocks in a
         * world and the mods that need it, and a mod packed inside another jar is named by that jar.
         */
        public String fixShown(String fix, Report report) {
            if (fix == null) return null;
            String shown = fix;
            if (headlineJustAdded()) {
                long others = changes.changes().stream().filter(c -> c.type() == Changes.Type.ADDED && !c.id().equals(headline())).count();
                shown = CrashTranslator.forJustAdded(fix).replace(CrashTranslator.NEW_SINCE, CrashTranslator.NEW_SINCE + " ("
                        + checkengine.core.ui.UiText.date(changes.since()) + ")"
                        + (others == 0 ? "" : ", with " + others + (others == 1 ? " other" : " others")));
            }
            return shown + RemoveAdvice.lines(shown, headline(), report, !shown.equals(fix));
        }

        /**
         * The suspects a screen still has to list under the answer: not the headline mod, and not a mod the answer's
         * sentence already names (by ID or by name).
         */
        public List<CrashTranslator.Suspect> otherSuspects(checkengine.core.scan.ModNames names) {
            String head = headline();
            String said = main().title() + " | " + main(names).title();
            List<CrashTranslator.Suspect> out = new java.util.ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (CrashTranslator.Suspect s : explained.suspects()) {
                if (s.id().equals(head) || !seen.add(s.id())) continue;
                if (names(said, s.id()) || names(said, names.text(s.id(), List.of(s.id()), false))) continue;
                out.add(s);
            }
            return out;
        }

        private static boolean names(String sentence, String mod) {
            return mod != null && java.util.regex.Pattern.compile("(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(mod)
                    + "(?![A-Za-z0-9_])", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(sentence).find();
        }

        /**
         * The names of the mods this crash points at, as its own report's mod list writes them: for a mod that has
         * been removed since, so it is not shown by its ID. Empty when the report can't be read.
         */
        public java.util.Map<String, String> reportNames() {
            List<String> ids = new java.util.ArrayList<>(blamed());
            if (headline() != null) ids.add(headline());
            try {
                return CrashLines.namesInReport(read(file), ids);
            } catch (IOException | RuntimeException e) {
                return java.util.Map.of();
            }
        }

        /**
         * The mod the answer blames is no longer installed: true only when the scan is known and the mod was a real
         * mod in the crash report's own mod list (never Minecraft or the loader).
         */
        public boolean headlineGone(Report report) {
            String head = headline();
            if (head == null || report == null || report.jars().isEmpty() || GAME.contains(head)) return false;
            for (ModJar j : report.jars()) {
                if (j.kind() == ModJar.Kind.BROKEN) continue;
                for (ModInfo m : j.mods()) if (m.modId().equals(head)) return false;
                for (ModInfo m : j.nestedMods()) if (m.modId().equals(head)) return false;
            }
            return reportNames().containsKey(head);
        }

        /** For a crash from before Check Engine: is the mod it blamed gone, a different version, or the same? */
        public Since since(Report report) {
            if (culprit == null || report == null || report.jars().isEmpty()) return Since.UNKNOWN;
            String now = null;
            boolean found = false;
            for (ModJar j : report.jars()) {
                if (j.kind() == ModJar.Kind.BROKEN) continue;
                for (ModInfo m : j.mods()) {
                    if (m.modId().equals(culprit)) {
                        found = true;
                        now = m.version();
                    }
                }
            }
            if (!found) return Since.GONE;
            if (culpritVersion != null && now != null && !culpritVersion.equals(now)) return Since.CHANGED;
            return Since.SAME;
        }

        /** The toast instead of Mechanic when the mod it blamed is gone or changed: {title, text}, else null. */
        public String[] sinceToast(Since since, checkengine.core.scan.ModNames names) {
            // the mod may be gone from the modpack: then its name is the one the crash report's own mod list gives
            String mod = culprit(names.rememberingNames(reportNames()));
            return switch (since) {
                case GONE -> new String[] {"Check Engine: Looks fixed", mod + " crashed the game before. It's gone now."};
                case CHANGED -> new String[] {"Check Engine: Might be fixed",
                        mod + " crashed the game before. It's a new version now."};
                default -> null;
            };
        }

        /** Saves checkengine/last-crash.txt, for the screen's "Open details" button. */
        public Path save(Path checkEngineFolder) throws IOException {
            Files.createDirectories(checkEngineFolder);
            Path out = checkEngineFolder.resolve(REPORT_FILE);
            Files.writeString(out, checkengine.core.scan.HelpBundle.Redactor.forGame(checkEngineFolder.toAbsolutePath().getParent(), null)
                    .paths(toText()), StandardCharsets.UTF_8);
            return out;
        }

        /** The text for checkengine/last-crash.txt. */
        public String toText() {
            StringBuilder sb = new StringBuilder(beforeInstall
                    ? "Check Engine: before Check Engine was installed, the game crashed (" + when + ")\n"
                    : earlier ? "Check Engine: an earlier game crashed (" + when + ")\n"
                    : "Check Engine: your last game crashed (" + when + ")\n");
            sb.append("Crash report: ").append(file).append("\n\n");
            if (changes != null && !changes.isEmpty()) {
                sb.append("Changed since the modpack last worked (").append(changes.when()).append("):\n  ")
                        .append(changes.onScreen().replace("\n", "\n  ")).append("\n\n");
            }
            sb.append(explained.toText());
            return sb.toString();
        }
    }

    private CrashDoctor() {}

    /**
     * Call once per launch, as early as possible. Returns the previous session's unseen crash (or null), and records
     * that a new session started, so the next launch only looks at crashes from this one.
     */
    public static LastCrash checkAndStartSession(Path gameDir, Path checkEngineFolder) {
        Properties state = load(checkEngineFolder);
        LastCrash crash = null;
        String started = state.getProperty("session_started");
        try {
            if (started != null) {
                crash = find(gameDir, Long.parseLong(started), state.getProperty("last_shown"));
                if (crash != null && startedFineSince(checkEngineFolder, crash)) crash = null;
                // "The last game" is the launch before this one, taken from the launch record, which every launch
                // writes at its first moment. A report from before that launch began is still worth one mention,
                // as what it is: an earlier game. Times come from inside the record, never from a file's date.
                if (crash != null && olderThanTheLastLaunch(checkEngineFolder, crash)) crash = crash.asEarlier();
            } else {
                // First launch with Check Engine: the player may have installed it because the game just crashed.
                LastCrash before = find(gameDir, System.currentTimeMillis() - BEFORE_INSTALL_WINDOW, null);
                if (before != null && !startedFineSince(checkEngineFolder, before)) crash = before.asBeforeInstall();
            }
        } catch (RuntimeException e) {
            crash = null; // a crash we can't read is no reason to break startup
        }
        state.setProperty("session_started", Long.toString(System.currentTimeMillis()));
        if (crash != null) state.setProperty("last_shown", crash.file().getFileName().toString());
        save(checkEngineFolder, state);
        return crash;
    }

    /**
     * Whether this crash report was written before the launch before this one began. False when that launch isn't
     * known (first start with 0.27, or the early part didn't run): then it counts as the last game, as before.
     */
    static boolean olderThanTheLastLaunch(Path checkEngineFolder, LastCrash crash) {
        checkengine.core.scan.LaunchRecord.Launch previous = checkengine.core.scan.LaunchRecord.previous(checkEngineFolder);
        return previous != null && previous.started() > 0 && modified(crash.file()) < previous.started();
    }

    /**
     * The previous session's unseen crash without marking anything (for the pre-launch check, which runs before
     * {@link #checkAndStartSession}), or null.
     */
    public static LastCrash peek(Path gameDir, Path checkEngineFolder) {
        Properties state = load(checkEngineFolder);
        String started = state.getProperty("session_started");
        if (started == null) return null;
        try {
            LastCrash crash = find(gameDir, Long.parseLong(started), state.getProperty("last_shown"));
            return crash != null && startedFineSince(checkEngineFolder, crash) ? null : crash;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether the game reached the title screen and closed fine after this crash (the last good start is newer). Such
     * a crash doesn't open Crash Help at startup; it stays in the Last crash tab, said honestly, and the header and
     * the title button stay calm (2026-12-01).
     */
    public static boolean startedFineSince(Path checkEngineFolder, LastCrash crash) {
        long good = lastGoodStart(checkEngineFolder);
        return crash != null && good >= 0 && modified(crash.file()) < good;
    }

    /**
     * When the last launch that worked reached the title screen: the time stored in last-good-launch.properties (the
     * file's date only for older files without it, since a copy or restore changes the date); -1 when there is none.
     */
    public static long lastGoodStart(Path checkEngineFolder) {
        return checkengine.core.scan.PackSnapshot.startedAt(checkEngineFolder.resolve(checkengine.core.scan.PackSnapshot.FILE));
    }

    /** The newest crash report written since {@code sessionStart} that isn't {@code lastShown}, explained. */
    static LastCrash find(Path gameDir, long sessionStart, String lastShown) {
        Path newest = crashFiles(gameDir).stream().filter(p -> modified(p) >= sessionStart)
                .max(Comparator.comparingLong(CrashDoctor::modified)).orElse(null);
        if (newest == null || newest.getFileName().toString().equals(lastShown)) return null;
        return explain(gameDir, newest);
    }

    /**
     * Whether the newest crash report is newer than the last launch that started and closed normally: the engine light
     * stays red until a launch works again. Reads the crash files' dates and the start time stored in the last good
     * launch's file (small), so it's safe on the title screen.
     */
    public static boolean crashedSinceItWorked(Path gameDir, Path checkEngineFolder) {
        long good = lastGoodStart(checkEngineFolder);
        if (good < 0) return false;
        // A start that reached the title screen and was then stopped from outside left no crash report: it did not
        // crash, so a crash from before it is no longer "since it last worked" (0.28). It still isn't a start that
        // worked for anything else (Go back, the configs).
        good = Math.max(good, checkengine.core.scan.PackSnapshot.startedAt(
                checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.UNFINISHED)));
        Path newest = newestCrashFile(gameDir);
        return newest != null && modified(newest) > good;
    }

    /** When the newest crash report was written, or now when there is none. */
    public static long latestCrashTime(Path gameDir) {
        Path newest = newestCrashFile(gameDir);
        return newest == null ? System.currentTimeMillis() : modified(newest);
    }

    /**
     * The one "latest crash" of the modpack: the newest crash file on disk. The header of MODPACK HEALTH, its Last crash
     * tab and the title screen button all go by it (2026-12-01), so a crash another crash mod caught while the game
     * loaded, with the game carrying on, shows everywhere at once. Null when there is none.
     */
    public static Path newestCrashFile(Path gameDir) {
        return crashFiles(gameDir).stream().max(Comparator.comparingLong(CrashDoctor::modified)).orElse(null);
    }

    /**
     * The crash-reports folder's modified time (-1 when there is none): it changes when a report is written, so a
     * screen that watches for new crashes reads only this one date and looks inside only when it changed.
     */
    public static long crashFolderStamp(Path gameDir) {
        Path dir = gameDir.resolve("crash-reports");
        try {
            return Files.isDirectory(dir) ? Files.getLastModifiedTime(dir).toMillis() : -1;
        } catch (IOException e) {
            return -1;
        }
    }

    /**
     * As {@link #latest(Path)}, marked as an earlier game when it is older than the launch before this one, so the
     * Last crash tab says "An earlier game crashed" and not "Your last game crashed" (0.27).
     */
    public static LastCrash latest(Path gameDir, Path checkEngineFolder) {
        LastCrash crash = latest(gameDir);
        try {
            return crash != null && olderThanTheLastLaunch(checkEngineFolder, crash) ? crash.asEarlier() : crash;
        } catch (RuntimeException e) {
            return crash;
        }
    }

    /** {@link #newestCrashFile} explained, for the Last crash tab; null when there is none or it can't be read. */
    public static LastCrash latest(Path gameDir) {
        Path newest = newestCrashFile(gameDir);
        if (newest == null) return null;
        try {
            return explain(gameDir, newest);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The last crash Mechanic showed, explained again (the hub's Last crash tab), or null when there's none or its
     * report is gone. It stays the last one until a newer crash is shown.
     */
    public static LastCrash lastShown(Path gameDir, Path checkEngineFolder) {
        String name = load(checkEngineFolder).getProperty("last_shown");
        if (name == null) return null;
        Path file = name.startsWith("hs_err") ? gameDir.resolve(name) : gameDir.resolve("crash-reports").resolve(name);
        if (!Files.isRegularFile(file)) return null;
        try {
            return explain(gameDir, file);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * A crash file's text. Java writes its own crash logs in the system's encoding, so one letter outside English in a
     * folder name is no valid UTF-8: such a letter reads wrong, the rest still counts (0.31.3).
     */
    public static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static final java.util.regex.Pattern REPORT_TIME = java.util.regex.Pattern.compile(
            "(?m)^Time: (\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}):\\d{2}");

    private static LastCrash explain(Path gameDir, Path newest) {
        String text;
        try {
            text = read(newest);
        } catch (IOException e) {
            return null;
        }
        // The game log of the same session can name the mod that failed first (the report blames a knock-on).
        CrashTranslator.Explanation explained = NativeCrash.inModpack(CrashTranslator.withLog(CrashTranslator.translate(text),
                GameLog.forCrash(gameDir, newest)), gameDir.resolve("mods"));
        if (explained.findings().isEmpty()) return null;
        // the report's own time: a report copied in from elsewhere has today's file date (0.31.3)
        java.util.regex.Matcher time = REPORT_TIME.matcher(text);
        String when = time.find() ? time.group(1) : LocalDateTime.ofInstant(Instant.ofEpochMilli(modified(newest)),
                ZoneId.systemDefault()).withSecond(0).withNano(0).toString().replace('T', ' ');
        // The first suspect when a rule named one (it skips libraries and reads every frame style), else the stack.
        String culprit = explained.suspects().isEmpty() ? CrashLines.culprit(text) : explained.suspects().get(0).id();
        List<CrashLines.KeyLine> keys = CrashLines.pick(text);
        // A knock-on crash or a missing mod: the mod in the stack trace isn't the one at fault, so don't point at it.
        // The same when the game log shows another mod failed first: the stack is the knock-on, not the cause
        boolean logFirst = !explained.suspects().isEmpty()
                && CrashTranslator.FAILED_FIRST.equals(explained.suspects().get(0).reason());
        if (logFirst || NOT_AT_FAULT.contains(explained.findings().get(0).code())) {
            culprit = null;
            keys = CrashLines.unmarked(keys);
        }
        return new LastCrash(newest, when, explained, null, keys, culprit, CrashLines.versionInReport(text, culprit),
                false);
    }

    /**
     * Saves the game log of the session that crashed as checkengine/crash-log.txt (latest.log is already this
     * launch's log by the time Mechanic shows). Null when no log mentions the crash.
     */
    public static Path saveLog(Path gameDir, LastCrash crash, Path checkEngineFolder) throws IOException {
        return saveLog(gameDir, crash, checkEngineFolder, null);
    }

    /**
     * This copy is the file players paste to others, so it gets the same blanking as the help file: user folder,
     * player names, login tokens, server addresses and IP addresses. The game's own log is left as it is.
     *
     * @param player the player's name when the game knows it, or null; names the log writes are blanked as well
     */
    public static Path saveLog(Path gameDir, LastCrash crash, Path checkEngineFolder, String player)
            throws IOException {
        String log = GameLog.forCrash(gameDir, crash.file());
        if (log == null) return null;
        log = shareable(gameDir, log, player, crash.file());
        Files.createDirectories(checkEngineFolder);
        return Files.writeString(checkEngineFolder.resolve(LOG_FILE), log, StandardCharsets.UTF_8);
    }

    /**
     * A copy of a log or report as it may be shared: names removed the one shared way (user folder, player names,
     * logins, addresses, the modpack's folder name), with "Modpack: name version" as its first line when the modpack
     * has an info file of its own.
     */
    static String shareable(Path gameDir, String text, String player, Path... names) {
        String blanked = checkengine.core.scan.HelpBundle.Redactor.forGame(gameDir, player).learnFrom(names).apply(text);
        String modpack = checkengine.core.scan.ModpackId.line(gameDir);
        return modpack == null ? blanked : modpack + "\n\n" + blanked;
    }

    /** checkengine/crash-report-copy.txt: the crash report with names removed, for when no game log is left. */
    public static final String REPORT_COPY_FILE = "crash-report-copy.txt";

    /**
     * A copy of the crash report with the same blanking as the help file (user folder, player names, login tokens,
     * server and IP addresses). The report in crash-reports/ is left as it is.
     */
    public static Path saveReportCopy(LastCrash crash, Path checkEngineFolder, String player) throws IOException {
        String text = new String(Files.readAllBytes(crash.file()), StandardCharsets.UTF_8); // lenient: reports can hold odd bytes
        Path gameDir = checkEngineFolder.toAbsolutePath().getParent();
        text = shareable(gameDir, text, player, gameDir.resolve("logs").resolve("latest.log"));
        Files.createDirectories(checkEngineFolder);
        return Files.writeString(checkEngineFolder.resolve(REPORT_COPY_FILE), text, StandardCharsets.UTF_8);
    }

    /**
     * Every crash file of a pack: crash reports, and the hs_err_pid*.log Java writes in the game folder when the game
     * dies without one (a silent crash, "exit code -1073741819").
     */
    public static java.util.List<Path> crashFiles(Path gameDir) {
        java.util.List<Path> out = new java.util.ArrayList<>();
        Path dir = gameDir.resolve("crash-reports");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                files.filter(p -> p.getFileName().toString().endsWith(".txt")).forEach(out::add);
            } catch (IOException ignored) {
                // none from here
            }
        }
        try (Stream<Path> files = Files.list(gameDir)) {
            files.filter(p -> p.getFileName().toString().matches("hs_err_pid\\d+\\.log")).forEach(out::add);
        } catch (IOException ignored) {
            // none from here
        }
        return out;
    }

    public static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static Properties load(Path folder) {
        Properties p = new Properties();
        Path file = folder.resolve(STATE_FILE);
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException ignored) {
                // start fresh
            }
        }
        return p;
    }

    private static void save(Path folder, Properties p) {
        try {
            Files.createDirectories(folder);
            try (Writer out = Files.newBufferedWriter(folder.resolve(STATE_FILE), StandardCharsets.UTF_8)) {
                PropertiesFile.store(p, out, "Check Engine: Crash Help");
            }
        } catch (IOException ignored) {
            // worst case the same crash is explained twice
        }
    }
}
