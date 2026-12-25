package checkengine.core.intercept;

import checkengine.core.PropertiesFile;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Finding;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.RootProblem;
import checkengine.core.strip.StripMine;
import checkengine.core.strip.StripMineHelper;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Pre-Launch Failure Intercept: "Your modpack is broken? Find out in seconds, not after Minecraft finishes loading."
 * Decides what to tell the player before the loading screen, and shows it in a small window (see {@link Popup}).
 */
public final class LaunchIntercept {
    static final String SETTINGS_FILE = "settings.properties";

    public enum Level {
        /** The loader's own rules say the pack can't start. */
        WILL_FAIL,
        /** The last launch crashed and no mods changed since: it will very likely crash the same way. */
        MAY_FAIL,
        /** The last launch stopped while loading and left no crash report; its log names the mod that failed to load. */
        STOPPED,
        /** The last starts all failed and nothing above explains it: Go back is offered (0.30). */
        SAFE_START,
        /** Find the Bad Mod (or Config) finished: here's the one behind the crash. */
        FOUND,
        /** The search finished with a few that need each other, or a list to try. */
        NARROWED,
        /** The search couldn't finish. */
        GAVE_UP,
        /** A search is running and its last round crashed before the title screen: go on or stop (0.31.4). */
        ROUND
    }

    public enum Choice { QUIT, CONTINUE, STRIP_MINE }

    /**
     * What the window says.
     *
     * @param problems one line per problem, the first is the biggest
     * @param details  extra lines under the first problem (what it stops)
     * @param changed  "New: Create Addon X 2.4.0" lines: what changed since the pack last worked
     * @param fixes    what to do, one per problem (same order), duplicates removed
     * @param report    the full report "Show full error" opens, or null
     * @param stripMine starts a Misfire search for this crash (the window then offers it), or null
     * @param stripMineMods how many mods a search would go through, for the window's explanation
     * @param stripMineLocked whether CurseForge has the pack locked right now (checked again on Start), or null
     * @param quitFix   applies the fix when the player quits ("QUIT AND FIX IT"), or null for a plain Quit
     * @param goBack    what "Go back to when it worked" would do: the summary first, then one line per change; maybe
     *                  empty
     * @param goBackRun does it (the game then quits), or null
     * @param stripMineConfigs Misfire would search the changed config files, not the mods
     * @param changedSince when the pack last worked ("29 Oct 18:00"), or null
     * @param missing      help with finding each mod that isn't installed, or empty
     */
    /**
     * Go back, as the window offers it.
     *
     * @param lastWorked   "Last worked: 28 Oct 10:00", or null
     * @param choice       both mods and configs changed: offer "Mods only" next to "Mods and configs"
     * @param configsFirst the pack maker's default (go_back_configs): "Mods and configs" first, else "Mods only"
     * @param run          does it (true = with the configs); throws when it couldn't
     * @param mods         mods go off or change: then there is always a line about worlds (0.31.2)
     * @param worlds       worlds saved since the modpack last worked: Go back warns about them, or empty
     */
    public record GoBackOffer(String lastWorked, boolean choice, boolean configsFirst,
                              java.util.function.Consumer<Boolean> run, List<String> worlds, boolean mods) {
        public GoBackOffer(String lastWorked, boolean choice, boolean configsFirst, java.util.function.Consumer<Boolean> run) {
            this(lastWorked, choice, configsFirst, run, List.of(), false);
        }
    }

    public record Message(Level level, List<String> problems, List<String> details, List<String> changed,
                          List<String> fixes, Path report, Runnable stripMine, int stripMineMods,
                          java.util.function.BooleanSupplier stripMineLocked, Runnable quitFix,
                          List<String> goBack, GoBackOffer goBackRun, boolean stripMineConfigs, String changedSince,
                          CrashAnswer answer, List<checkengine.core.scan.MissingMod> missing) {
        public Message(Level level, List<String> problems, List<String> details, List<String> changed,
                       List<String> fixes, Path report) {
            this(level, problems, details, changed, fixes, report, null, 0, null, null, List.of(), null, false, null, null, List.of());
        }

        /** With the crash answer line ("Likely: Demo Machines") over the problems. */
        Message withAnswer(CrashAnswer a) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, changedSince, a, missing);
        }

        /** The fix without the search's name, when Misfire is switched off. */
        Message withFixes(LastCrash crash) {
            String fix = checkengine.core.crash.CrashTranslator.withoutMisfire(crash.fixShown(crash.main().fix()));
            return new Message(level, problems, details, changed, fix == null ? List.of() : List.of(fix), report, stripMine,
                    stripMineMods, stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, changedSince, answer, missing);
        }

        Message withStripMine(Runnable start, int mods, java.util.function.BooleanSupplier locked) {
            return withStripMine(start, mods, locked, false);
        }

        Message withStripMine(Runnable start, int mods, java.util.function.BooleanSupplier locked, boolean configs) {
            return new Message(level, problems, details, changed, fixes, report, start, mods, locked, quitFix, goBack,
                    goBackRun, configs, changedSince, answer, missing);
        }

        Message withQuitFix(Runnable fix) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, fix, goBack, goBackRun, stripMineConfigs, changedSince, answer, missing);
        }

        Message withGoBack(List<String> lines, GoBackOffer run) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, lines, run, stripMineConfigs, changedSince, answer, missing);
        }

        Message withChangedSince(String when) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, when, answer, missing);
        }

        /** With help for finding the mods that aren't installed. */
        Message withMissing(List<checkengine.core.scan.MissingMod> mods) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, changedSince, answer, mods);
        }

        /** True if CurseForge has the pack locked, so Misfire can't start yet. */
        public boolean isStripMineLocked() {
            return stripMineLocked != null && stripMineLocked.getAsBoolean();
        }

        /** About how many launches a Misfire search takes. */
        public int stripMineRounds() {
            return stripMineMods <= 1 ? 1 : 32 - Integer.numberOfLeadingZeros(stripMineMods - 1);
        }

        public String headline() {
            if (level == Level.GAVE_UP) return t("result.gaveup.title");
            if (level == Level.NARROWED) return t("result.stuck.title");
            if (level == Level.FOUND) return stripMineConfigs ? t("result.config.title") : t("result.mod.title");
            if (level == Level.STOPPED) return t("headline.stopped_loading");
            if (level == Level.SAFE_START) return t("headline.safe_start");
            if (level == Level.ROUND) return stripMineConfigs ? t("find_config") : t("find_mod");
            return level == Level.WILL_FAIL ? t("headline.will_fail") : t("headline.likely_fail_again");
        }

        /** Plain text, for the log and for the simple fallback box. */
        /** The window's words for the log: mod names plain, never marked (0.31). */
        public String toText() {
            return checkengine.core.ui.Marks.plain(text());
        }

        private String text() {
            StringBuilder sb = new StringBuilder(headline()).append('\n');
            if (answer != null) sb.append(answer.line()).append('\n');
            problems.forEach(p -> sb.append(p).append('\n'));
            details.forEach(d -> sb.append("  ").append(d).append('\n'));
            if (!changed.isEmpty()) {
                sb.append(t("changed")).append(":\n");
                changed.forEach(c -> sb.append("  ").append(c).append('\n'));
            }
            fixes.forEach(f -> sb.append(t("fix")).append(": ").append(f).append('\n'));
            return sb.toString().strip();
        }
    }

    private LaunchIntercept() {}

    /**
     * A "Quit and fix it" with a second way beside it (0.30: put the kept copy back, or only rename the broken file).
     * Running it does the first; the window adds a row for the second.
     */
    public record QuitFixes(Runnable first, String secondLabel, Runnable second) implements Runnable {
        @Override
        public void run() {
            first.run();
        }
    }

    /** The loader is going to refuse the pack: what's wrong, biggest problem first. */
    public static Message willFail(List<RootProblem> roots, Changes changes, Path report) {
        List<String> problems = new ArrayList<>();
        // a mod that was removed is called what its own jar called it, the same name as in the Changed list below
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.NONE.remembering(changes).onScreen(); // blue
        // all of them: the window scrolls. A missing library by its name too: "Balm (balm) is missing"
        for (RootProblem r : roots) problems.add(names.title(r.title()));
        List<String> details = new ArrayList<>();
        RootProblem first = roots.get(0);
        int stopped = first.affected().size();
        if (stopped > 0) details.add(stopped == 1 ? t("cant_load.one") : t("cant_load.many", stopped));
        if (first.certainty() != null) details.add(t("how_sure", first.certainty()));
        List<String> fixes = roots.stream().filter(r -> r.fix() != null)
                .map(r -> names.with(r.title(), r.fix())).distinct().toList();
        List<checkengine.core.scan.MissingMod> missing = roots.stream().map(RootProblem::missing)
                .filter(java.util.Objects::nonNull).toList();
        // the jar that was added and isn't it: the one line that saves a second failed launch
        missing.stream().map(checkengine.core.scan.MissingMod::wrongJarLine).filter(java.util.Objects::nonNull).forEach(details::add);
        return new Message(Level.WILL_FAIL, problems, details, changedLines(changes), fixes, report).withMissing(missing)
                .withChangedSince(changes == null ? null : checkengine.core.ui.UiText.date(changes.since()));
    }

    /** The last launch crashed and the mods are the same as then. */
    public static Message mayFail(LastCrash crash, Path report) {
        return mayFail(crash, report, checkengine.core.scan.ModNames.NONE);
    }

    /** The same, with the mods' names. */
    public static Message mayFail(LastCrash crash, Path report, checkengine.core.scan.ModNames names) {
        Finding main = crash.main(names);
        List<String> details = List.of(t("repeat.when",
                checkengine.core.ui.UiText.date(crash.when())));
        // as on Crash Help: "Likely: Demo Machines" on its own line, the answer's own sentence under it
        String head = crash.headline();
        CrashAnswer answer = new CrashAnswer(crash.confidence(), head == null ? null : names.text(head, List.of(head), false));
        return new Message(Level.MAY_FAIL, List.of(checkengine.core.ui.Answer.sentence(main.title(), answer.name())), details, List.of(),
                main.fix() == null ? List.of() : List.of(crash.fixShown(main.fix())), report).withAnswer(answer);
    }

    /**
     * The last launch stopped while loading and left no crash report (0.27). {@code mod} is the one that failed to
     * load: the one that broke, not the cause, so it is never blamed and never "remove it". {@code other} only when
     * the log itself names both. What changed since the last start that worked is listed as a fact; when nothing
     * changed, the next step is the search. No "Sure" in front: the log is sure it failed to load, but right above
     * "The cause is not known" the word reads as blame (0.31.4).
     */
    static Message stoppedLoading(String mod, String other, long when, Changes changes, Path report, boolean search) {
        String date = checkengine.core.ui.UiText.date(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(when),
                java.time.ZoneId.systemDefault()).withSecond(0).withNano(0).toString());
        List<String> changed = changedLines(changes);
        List<String> fixes = !changed.isEmpty() ? List.of()
                : List.of(t(search ? "stop.nothing_changed" : "stop.nothing_changed_no_search"));
        Message m = new Message(Level.STOPPED,
                List.of(stopText(mod, other)),
                List.of(t("stop.when", date)), changed, fixes, report)
                .withAnswer(stopAnswer(mod));
        return changes == null || changed.isEmpty() ? m : m.withChangedSince(checkengine.core.ui.UiText.date(changes.since()));
    }

    /** "Demo Lib failed to load": what the log says, without a word for how sure (0.31.4). */
    public static CrashAnswer stopAnswer(String mod) {
        return new CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence.SURE, t("stop.label", mod), false);
    }

    /** The sentence under it: the cause is not known; both mods only when the log names both. */
    public static String stopText(String mod, String other) {
        return other == null ? t("stop.one", mod) : t("stop.both", mod, other);
    }

    /**
     * "Likely: Demo Tooltips also changes the same code." The other side of a clash, read from the jars (0.30). One
     * line for all of them: none is picked, and none is called the cause. Null when there is none.
     */
    public static String alsoText(List<String> also) {
        if (also == null || also.isEmpty()) return null;
        String text = also.size() == 1 ? t("stop.also.one", also.get(0))
                : t("stop.also.many", String.join(", ", also));
        return new CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence.LIKELY, text).line();
    }

    /**
     * The last launch stopped while loading with no crash report, no exit note and no fatal line in its log (0.28).
     * Nothing is known but that, so nothing is blamed and no search is offered: what changed since the last start
     * that worked is listed as a fact. Never "it froze first": loading keeps the game busy on purpose.
     */
    static Message stoppedSuddenly(checkengine.core.crash.StoppedSuddenly.Stop stop, Changes changes) {
        List<String> details = new ArrayList<>(suddenLines(stop));
        Message m = new Message(Level.STOPPED, List.of(suddenText(stop)), details, changedLines(changes), List.of(), null);
        return changes == null || m.changed().isEmpty() ? m : m.withChangedSince(checkengine.core.ui.UiText.date(changes.since()));
    }

    /** "My World was played after the modpack last worked." For the warning on both Go back pages. */
    public static String worldsPlayed(List<String> worlds) {
        return worlds.size() == 1 ? t("goback.worlds.one", worlds.get(0))
                : t("goback.worlds.many", worlds.get(0), worlds.size() - 1);
    }

    /** "Maybe: it froze first". Never a stronger word than Maybe. */
    public static CrashAnswer suddenAnswer() {
        return new CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence.MAYBE, t("sudden.froze"));
    }

    /** Where it had got to and when, as one sentence. */
    public static String suddenText(checkengine.core.crash.StoppedSuddenly.Stop stop) {
        String date = suddenWhen(stop);
        return switch (stop.where()) {
            case checkengine.core.scan.LaunchRecord.WORLD -> t("sudden.world", date);
            case checkengine.core.scan.LaunchRecord.SAVING -> t("sudden.saving", date);
            case checkengine.core.scan.LaunchRecord.TITLE -> t("sudden.title_screen", date);
            case checkengine.core.scan.LaunchRecord.JOINING -> t("sudden.joining", date);
            default -> t("sudden.loading", date);
        };
    }

    /** The lines under it: since when it didn't respond (only with "it froze first"), and always the way out. */
    public static List<String> suddenLines(checkengine.core.crash.StoppedSuddenly.Stop stop) {
        List<String> out = new ArrayList<>();
        if (stop.frozeFirst()) out.add(t("sudden.unresponsive", stop.frozenMinutes()));
        out.add(t("sudden.self"));
        return out;
    }

    /**
     * When it stopped, said the same in the window and in Launch History (0.31): "around 10 Dec 20:52 (started 20:41)"
     * from that launch's last still-alive time (written about once a minute, hence "around"); without one only
     * "(started 10 Dec 20:41)", so the start is never read as the stop.
     */
    public static String suddenWhen(checkengine.core.crash.StoppedSuddenly.Stop stop) {
        String started = checkengine.core.ui.UiText.date(stop.when());
        String around = stop.stoppedAround();
        if (around == null) return t("sudden.when.started", started);
        // the start's day only when it differs from the stop's
        String start = around.substring(0, 10).equals(stop.when().substring(0, 10)) ? stop.when().substring(11, 16) : started;
        return t("sudden.when.around", checkengine.core.ui.UiText.date(around), start);
    }

    /** "Stopped suddenly around 10 Dec 20:52 (started 20:41), in a world": the launch history row. */
    public static String suddenRow(checkengine.core.crash.StoppedSuddenly.Stop stop) {
        String where = switch (stop.where()) {
            case checkengine.core.scan.LaunchRecord.WORLD -> t("sudden.where.world");
            case checkengine.core.scan.LaunchRecord.SAVING -> t("sudden.where.saving");
            case checkengine.core.scan.LaunchRecord.TITLE -> t("sudden.where.title");
            case checkengine.core.scan.LaunchRecord.JOINING -> t("sudden.where.joining");
            default -> t("sudden.where.loading");
        };
        String row = t("sudden.row", suddenWhen(stop), where);
        // a join that never got in is often closed on purpose, e.g. on "Timed out" (0.31)
        return checkengine.core.scan.LaunchRecord.JOINING.equals(stop.where()) ? t("sudden.row.self", row) : row;
    }

    /** The launch before this one stopped suddenly while loading: said in the window, since this one may not get in. */
    private static Message stoppedSuddenlyWhileLoading(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        checkengine.core.crash.StoppedSuddenly.Stop stop = checkengine.core.crash.StoppedSuddenly.lastLaunch(gameDir, checkEngineFolder);
        if (stop == null || !stop.whileLoading()) return null;
        return stoppedSuddenly(stop, changedSince(PackSnapshot.load(checkEngineFolder), now, gameDir.resolve("mods")));
    }

    /** Mods the loader always lists that are never jars in the mods folder. */
    private static final java.util.Set<String> LOADER_OWN = java.util.Set.of("minecraft", "forge", "neoforge");

    /**
     * What changed since the modpack last worked. {@code lastGood} was written in game from Check Engine's own read of
     * the jars; {@code now} is the loader's list. The two read a mod differently (the loader lists Minecraft and
     * itself, skips a Fabric jar, and gives "0.0NONE" where a jar's version is filled in from its manifest), so
     * comparing them shows changes that never happened. So the jars are read again the same way as then, and the
     * loader's list only adds what it has from outside the mods folder. A mod packed inside another jar is not one of
     * those: it came with that jar (0.31.4). Null when there is nothing to compare with.
     */
    static Changes changedSince(PackSnapshot lastGood, PackSnapshot now, Path modsFolder) {
        if (lastGood == null) return null;
        PackSnapshot scan;
        java.util.Set<String> packedInside = new java.util.HashSet<>();
        try {
            List<checkengine.core.model.ModJar> jars = Files.isDirectory(modsFolder) ? StripMine.jarsNow(modsFolder) : null;
            scan = jars == null ? null : StripMine.scanNow(jars, lastGood);
            if (jars != null) jars.forEach(j -> j.nestedMods().forEach(m -> packedInside.add(m.modId())));
        } catch (IOException | RuntimeException e) {
            scan = null;
        }
        if (scan == null) return lastGood.changesTo(now);
        java.util.Map<String, PackSnapshot.Entry> mods = new java.util.TreeMap<>(scan.mods());
        now.mods().forEach((id, e) -> {
            if (mods.containsKey(id) || LOADER_OWN.contains(id) || packedInside.contains(id)) return;
            // a jar in the mods folder that the scan read under another name is already counted
            if (e.file() != null && Files.exists(modsFolder.resolve(e.file()))) return;
            mods.put(id, e);
        });
        return lastGood.changesTo(new PackSnapshot(scan.time(), scan.minecraft(), scan.loader(), mods));
    }

    /** Where the answer for a stop with no crash report is kept, for "Show full error". */
    static final String STOP_FILE = "no-report-stop.txt";

    /** The launch before this one stopped while loading with no crash report, and its log says which mod broke. */
    private static Message stoppedWithNoReport(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        checkengine.core.crash.NoReportStop.Answer stop = checkengine.core.crash.NoReportStop.lastLaunch(gameDir, checkEngineFolder);
        checkengine.core.scan.LaunchRecord.Launch launch = checkengine.core.scan.LaunchRecord.previous(checkEngineFolder);
        if (stop == null || launch == null) return null;
        Path mods = gameDir.resolve("mods");
        String mod = checkengine.core.crash.NoReportStop.modName(mods, now, stop.patchFile(), stop.modId());
        String other = stop.namesBoth()
                ? checkengine.core.crash.NoReportStop.modName(mods, now, stop.otherPatch(), stop.otherId()) : null;
        PackSnapshot lastGood = PackSnapshot.load(checkEngineFolder);
        boolean search = checkengine.core.scan.Modules.load(gameDir).on(checkengine.core.scan.Modules.Part.MISFIRE);
        Path report = checkEngineFolder.resolve(STOP_FILE);
        Message m = stoppedLoading(mod, other, launch.started(), changedSince(lastGood, now, mods), report, search);
        String also = other != null ? null : alsoText(checkengine.core.crash.NoReportStop.alsoChanging(mods, now, stop.line()));
        if (also != null) {
            List<String> details = new ArrayList<>(m.details());
            details.add(0, also);
            m = new Message(m.level(), m.problems(), details, m.changed(), m.fixes(), m.report()).withAnswer(m.answer())
                    .withChangedSince(m.changedSince());
        }
        try {
            Files.writeString(report, noFolders(gameDir, m.toText() + "\n\nFrom the log of that launch (" + stop.log().getFileName() + "):\n"
                    + stop.line() + "\n"), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            m = new Message(m.level(), m.problems(), m.details(), m.changed(), m.fixes(), null).withAnswer(m.answer())
                    .withChangedSince(m.changedSince());
        }
        if (!search) return m;
        int modCount = 0;
        try (java.util.stream.Stream<Path> jars = Files.list(mods)) {
            modCount = (int) jars.map(p -> p.getFileName().toString().toLowerCase())
                    .filter(n -> n.endsWith(".jar") && !n.startsWith("checkengine")).count();
        } catch (IOException ignored) {
            // the explanation just leaves the numbers out
        }
        // what the search is looking for, in its own words: what the log said, not the sentence about the cause
        String title = t("stop.label", mod);
        return m.withStripMine(() -> {
            try {
                StripMine.start(mods, checkEngineFolder, title, true, false);
                StripMine.markAfterStop(checkEngineFolder);
                StripMineHelper.launch(gameDir, mods, checkEngineFolder);
            } catch (IOException ignored) {
                // fewer than 2 mods, or the folder can't be written: nothing to search
            }
        }, modCount, () -> StripMine.lockedByCurseForge(gameDir));
    }

    /**
     * A crash answer's first line: how sure, and the mod it points at (null when it names none).
     *
     * @param says whether the line says how sure; false: only the name (0.31.4)
     */
    public record CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence confidence, String name, boolean says) {
        public CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence confidence, String name) {
            this(confidence, name, true);
        }

        /** How sure, in the window's language. */
        public String word() {
            return checkengine.core.text.Lang.get("confidence." + confidence.name().toLowerCase(java.util.Locale.ROOT));
        }

        /** "Likely: Demo Machines", or just "Not sure". */
        public String line() {
            if (!says) return name;
            return name == null || confidence == checkengine.core.crash.CrashTranslator.Confidence.NOT_SURE ? word() : word() + ": " + name;
        }
    }

    /**
     * Which letters the last window used and why ("the game's own letters (...)" or "system letters (...): ..."), for
     * one log line; null when no window was shown.
     */
    public static String windowLetters() {
        return Popup.lettersNote;
    }

    /** A sentence of the window, from the text file. */
    static String t(String key, Object... args) {
        return checkengine.core.text.Lang.get("window." + key, args);
    }

    /** Whether a finished search is what this says. */
    static boolean searchDone(Level l) {
        return l == Level.FOUND || l == Level.NARROWED || l == Level.GAVE_UP;
    }

    static Message stripMineResult(StripMine.State done, Path report) {
        return stripMineResult(done, report, null);
    }

    /** As above; with the mods folder, "Quit and fix it" switches the bad mod off (and what can't run without it). */
    static Message stripMineResult(StripMine.State done, Path report, Path modsFolder) {
        return stripMineResult(done, report, modsFolder, false);
    }

    /** {@code afterStop}: the search began after a stop with no crash report, so nothing here says "the crash". */
    static Message stripMineResult(StripMine.State done, Path report, Path modsFolder, boolean afterStop) {
        if (done.gaveUp()) {
            List<String> notes = done.notes();
            List<String> details = new ArrayList<>();
            if (!notes.isEmpty()) details.add(notes.get(notes.size() - 1));
            if (!done.disabled().isEmpty()) details.add(t("result.still_off", String.join(", ", done.disabled())));
            return new Message(Level.GAVE_UP, List.of(t("result.gaveup.1")), details, List.of(), List.of(t("result.gaveup.2")), report);
        }
        if (done.configs()) return configResult(done, report, modsFolder);
        String found = done.found();
        // the mod's name, not its file's (the file is named where it is switched off)
        String foundName = found == null ? null : StripMine.modName(modsFolder, found);
        List<String> problems = found != null ? List.of(t(afterStop ? "result.stops" : "result.causes", foundName))
                : done.suspects().stream().limit(10).map(f -> t("result.one_of", f)).toList();
        List<String> details = new ArrayList<>();
        if (!done.crash().isEmpty()) {
            details.add(t(afterStop ? "result.stop" : "result.crash", StripMine.crashWithNames(done.crash(), modsFolder)));
        }
        details.add((done.round() == 1 ? t("result.rounds.one") : t("result.rounds.many", done.round())) + " "
                + (done.disabled().isEmpty() ? t("result.mods_back") : t("result.still_off", String.join(", ", done.disabled()))));
        if (found == null) {
            return new Message(Level.NARROWED, problems, details, List.of(), List.of(t("result.stuck.fix")), report);
        }
        List<String> off = List.of(found);
        if (modsFolder != null) {
            try {
                off = StripMine.switchOffPlan(modsFolder, found);
            } catch (IOException ignored) {
                // just the jar itself
            }
        }
        List<String> others = off.subList(1, off.size());
        String list = String.join(", ", others.stream().limit(4).toList()) + (others.size() > 4 ? ", ..." : "");
        String what = others.isEmpty() ? foundName : others.size() == 1 ? t("result.and_one", foundName, list)
                : t("result.and_many", foundName, others.size(), list);
        List<String> fixes = List.of(t("result.mod.fix", what), t("result.mod.fix.or"));
        Message m = new Message(Level.FOUND, problems, details, List.of(), fixes, report);
        // where Check Engine may not switch mods off, the found mod is only named (0.31)
        if (modsFolder == null || !checkengine.core.scan.Launcher.jarsAllowed()) return m;
        List<String> toSwitch = off;
        return m.withQuitFix(() -> {
            List<String> locked = StripMine.switchOff(modsFolder, toSwitch);
            if (locked.isEmpty()) return;
            // NeoForge 26.1 holds the jars open until the game exits: rename those on the way out.
            Runtime.getRuntime().addShutdownHook(new Thread(() -> StripMine.switchOff(modsFolder, locked)));
        });
    }

    /** What a search over config files found: "Quit and fix it" puts back that file's last working version. */
    private static Message configResult(StripMine.State done, Path report, Path modsFolder) {
        String found = done.found();
        List<String> details = new ArrayList<>();
        if (!done.crash().isEmpty()) details.add(t("result.crash", StripMine.crashWithNames(done.crash(), modsFolder)));
        details.add((done.round() == 1 ? t("result.rounds.one") : t("result.rounds.many", done.round())) + " " + t("result.configs_back"));
        String edits = checkengine.core.strip.ConfigStrip.editsKeptIn(done);
        if (edits != null) details.add(t("result.edits_kept", edits));
        if (found == null) {
            return new Message(Level.NARROWED, done.suspects().stream().limit(10).map(f -> t("result.one_of", f)).toList(),
                    details, List.of(), List.of(t("result.config.stuck.fix")), report).withStripMine(null, 0, null, true);
        }
        Message m = new Message(Level.FOUND, List.of(t("result.causes", found)), details, List.of(), List.of(
                t("result.config.fix", found), t("result.config.fix.or")), report).withStripMine(null, 0, null, true);
        if (modsFolder == null) return m;
        return m.withQuitFix(() -> {
            try {
                checkengine.core.scan.ConfigCheckpoint.restoreOne(modsFolder.getParent(),
                        modsFolder.getParent().resolve("checkengine"), found);
            } catch (IOException ignored) {
                // the file stays as it is; the result says which one it is
            }
        });
    }

    /** The mods' names as the loader found them, for the answer line. */
    private static checkengine.core.scan.ModNames names(PackSnapshot now) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        now.mods().forEach((id, e) -> {
            if (e.name() != null && !e.name().isBlank()) out.put(id, e.name());
        });
        return checkengine.core.scan.ModNames.of(out).onScreen(); // the window's text: names in blue (0.31)
    }

    /** The mods of the latest launch, whether it worked or crashed. */
    static final String LAST_LAUNCH_FILE = "last-launch.properties";

    /**
     * Call once per launch with the mods the loader found. Remembers them, and if the last launch crashed and the
     * mods are exactly the same now, returns the "will probably fail again" warning (else null).
     */
    public static Message repeatCrash(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        // how the launch before this one ended (0.30). Before a search has its say: a crash can be followed straight by
        // a round, and only one launch back is on record (0.31.4). A round itself is marked, and is never written down.
        checkengine.core.scan.StartLog.settle(gameDir, checkEngineFolder);
        // Misfire round: crashes are expected and the pack is half switched off on purpose. Start the helper that
        // sets up the next round once this game closes, and stay quiet.
        if (StripMine.running(checkEngineFolder) != null || StripMine.finished(checkEngineFolder) != null) {
            // the search ends its launches on purpose: none of them "stopped suddenly"
            try {
                System.setProperty(checkengine.core.crash.StoppedSuddenly.QUIET, "true");
            } catch (RuntimeException ignored) {
                // then the search's own state is asked again later
            }
        }
        if (StripMine.running(checkEngineFolder) != null) {
            checkengine.core.scan.LaunchRecord.searchRound(checkEngineFolder);
            StripMineHelper.launch(gameDir, gameDir.resolve("mods"), checkEngineFolder);
            return StripMine.crashedEarly(checkEngineFolder) ? round(gameDir, checkEngineFolder) : null;
        }
        // Misfire just finished. Every mod is back on, so a crash-on-load pack crashes again before the title
        // screen: the answer has to come now. Shown once.
        StripMine.State done = StripMine.finished(checkEngineFolder);
        if (done != null && enabled(checkEngineFolder)) {
            try {
                Path report = checkEngineFolder.resolve("strip-mine-result.txt");
                Message m = stripMineResult(done, report, gameDir.resolve("mods"), StripMine.afterStop(checkEngineFolder));
                Files.writeString(report, m.toText() + "\n\n" + String.join("\n", done.notes()) + "\n",
                        StandardCharsets.UTF_8);
                StripMine.clear(checkEngineFolder);
                return m;
            } catch (IOException ignored) {
                // shown on the title screen instead
            }
        }
        // a sudden stop gets its history row here, also when the mods changed since or this start fails too
        checkengine.core.crash.StoppedSuddenly.lastLaunch(gameDir, checkEngineFolder);
        Message repeat = repeat(gameDir, checkEngineFolder, now);
        return repeat != null ? repeat : safeStart(gameDir, checkEngineFolder, now);
    }

    /** A report file without the user folder and the name of the modpack's folder (0.31.4). */
    public static String noFolders(Path gameDir, String text) {
        return checkengine.core.scan.HelpBundle.Redactor.forGame(gameDir, null).paths(text);
    }

    /**
     * "Round 3 of 9. The last round crashed while loading." (0.31.4) Rounds that crash before the title screen never
     * get to its Stop, so it is asked here. How many rounds there are is worked out from the suspects left.
     */
    private static Message round(Path gameDir, Path checkEngineFolder) {
        StripMine.State s = StripMine.running(checkEngineFolder);
        int of = Math.max(s.round(), s.round() + s.roundsLeft() - 1);
        return new Message(Level.ROUND, List.of(t("round", s.round(), of)), List.of(), List.of(), List.of(), null)
                .withStripMine(null, 0, null, s.configs())
                .withQuitFix(new StopSearch(() -> stopSearch(gameDir, checkEngineFolder)));
    }

    /** The window's Stop: does it and gives the lines to say after it. */
    public record StopSearch(java.util.function.Supplier<List<String>> stop) implements Runnable {
        @Override
        public void run() {
            stop.get();
        }
    }

    /** Stops the search the way the title screen does; what it says after, first the result. */
    private static List<String> stopSearch(Path gameDir, Path checkEngineFolder) {
        try {
            StripMine.State stopped = StripMine.stop(gameDir.resolve("mods"), checkEngineFolder);
            List<String> said = new ArrayList<>();
            if (stopped != null && !stopped.disabled().isEmpty()) said.add(t("result.still_off", String.join(", ", stopped.disabled())));
            else said.add(t(stopped != null && stopped.configs() ? "round.stopped.configs" : "result.mods_back"));
            String edits = checkengine.core.strip.ConfigStrip.editsKeptIn(stopped);
            if (edits != null) said.add(t("result.edits_kept", edits));
            StripMine.clear(checkEngineFolder);
            return said;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e); // the window says so
        }
    }

    /**
     * Safe Start (0.30): the last {@link checkengine.core.scan.StartLog#OFFER_AFTER} starts or more failed before the
     * title screen, and no other answer is there (the mods changed in between, or it was a crash that usually doesn't
     * come twice). Offers Go back and names nobody. Null when nothing changed since it last worked: nothing to go back to.
     */
    static Message safeStart(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        try {
            List<checkengine.core.scan.StartLog.Entry> failed = checkengine.core.scan.StartLog.failedInARow(checkEngineFolder);
            if (failed.size() < checkengine.core.scan.StartLog.OFFER_AFTER) return null;
            if (checkengine.core.strip.GoBack.plan(gameDir, checkEngineFolder).isEmpty()) return null;
            Changes changes = changedSince(PackSnapshot.load(checkEngineFolder), now, gameDir.resolve("mods"));
            Message m = new Message(Level.SAFE_START,
                    List.of(t("safe_start.failed", failed.size(),
                            checkengine.core.ui.UiText.date(checkengine.core.scan.StartLog.when(failed.get(failed.size() - 1))))),
                    List.of(), changedLines(changes), List.of(t("safe_start.fix")), null);
            return changes == null ? m : m.withChangedSince(checkengine.core.ui.UiText.date(changes.since()));
        } catch (IOException | RuntimeException e) {
            return null; // never the reason a game doesn't start
        }
    }

    /** As below; and when its fix points at what changed, the changes are listed in the window itself (0.30). */
    private static Message repeat(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        Message m = repeat0(gameDir, checkEngineFolder, now);
        try {
            if (m == null || m.fixes().stream().noneMatch(f -> f.contains(CHANGED_TAB))) return m;
            return sayChanges(m, changedSince(PackSnapshot.load(checkEngineFolder), now, gameDir.resolve("mods")));
        } catch (RuntimeException e) {
            return m;
        }
    }

    /** What an answer says about the list of changes; the window has no tabs, so it must not be sent to one. */
    static final String CHANGED_TAB = checkengine.core.crash.CrashTranslator.CHANGED_WHERE;

    /**
     * The same message with "Changed since it last worked" listed in it and the fix pointing there. With nothing
     * changed (or no start that worked to compare with) the sentence about changes is left out: there is no list.
     */
    static Message sayChanges(Message m, Changes changes) {
        List<String> lines = changedLines(changes);
        List<String> fixes = m.fixes().stream().map(f -> lines.isEmpty() ? checkengine.core.crash.CrashTranslator.withoutChanges(f)
                : f.replace(CHANGED_TAB, t("changed.here"))).toList();
        return new Message(m.level(), m.problems(), m.details(), lines.isEmpty() ? m.changed() : lines, fixes, m.report(),
                m.stripMine(), m.stripMineMods(), m.stripMineLocked(), m.quitFix(), m.goBack(), m.goBackRun(),
                m.stripMineConfigs(), lines.isEmpty() ? m.changedSince() : checkengine.core.ui.UiText.date(changes.since()),
                m.answer(), m.missing());
    }

    /** The last launch failed and the mods are the same now: what is known about it. */
    private static Message repeat0(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        PackSnapshot previous = PackSnapshot.load(checkEngineFolder, LAST_LAUNCH_FILE);
        boolean previousStarted = reachedTitleScreen(checkEngineFolder);
        long previousLaunch = startedAt(checkEngineFolder);
        LaunchSetup setupBefore = LaunchSetup.load(checkEngineFolder), setup = LaunchSetup.now();
        try {
            setup.save(checkEngineFolder);
            // the start time goes inside the file: one clock for every launch (0.27)
            now.save(checkEngineFolder, LAST_LAUNCH_FILE, checkengine.core.scan.LaunchRecord.begin(checkEngineFolder));
        } catch (IOException ignored) {
            // next launch just can't compare
        }
        if (previous == null || !previous.mods().equals(now.mods())) return null;
        // The last launch got through startup and crashed later, while playing: startup itself works, so warning
        // "startup will fail again" would be a false alarm. Mechanic still explains that crash after loading.
        if (previousStarted) return null;
        LastCrash crash = CrashDoctor.peek(gameDir, checkEngineFolder);
        // The crash is from before the last launch: the player changed the mods after it, started the game and closed
        // it again without a crash (Quit in this window, or the launcher closed). That launch did not crash, so
        // "the last launch crashed and no mods changed since" would be wrong on both counts.
        // No crash report from the last launch: it may have stopped while loading with only its log to say why
        // (0.27). That log is read; when it has no fatal patch line, nothing is said.
        if (crash == null || !crashedInTheLastLaunch(crash.file(), previousLaunch)) {
            Message stop = stoppedWithNoReport(gameDir, checkEngineFolder, now);
            // 0.28: no fatal line either. Said every time; a launch the player closed left its exit note and is quiet.
            return stop != null ? stop : stoppedSuddenlyWhileLoading(gameDir, checkEngineFolder, now);
        }
        // A random timing crash usually doesn't happen twice: launching again is the fix, so don't warn against it.
        if (Finding.TIMING_CRASH.equals(crash.main().code())) return null;
        // more memory, another Java or a repaired settings file: something was done about it, so let it try (0.31.3)
        if (setupBefore != null && !setup.sameAs(setupBefore)) return null;
        if (LaunchSetup.settingsChanged(gameDir, Math.max(CrashDoctor.modified(crash.file()),
                checkengine.core.scan.LaunchRecord.previousEnded(checkEngineFolder)),
                java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime())) return null;
        PackSnapshot lastGood = PackSnapshot.load(checkEngineFolder);
        Changes sinceGood = changedSince(lastGood, now, gameDir.resolve("mods"));
        if (sinceGood != null) crash = crash.withChanges(sinceGood); // a new mod is turned off, not updated: as on Crash Help
        Path details;
        try {
            details = crash.save(checkEngineFolder);
        } catch (IOException e) {
            details = crash.file();
        }
        // One settings file couldn't be read and the crash names it (0.30): only that file is renamed, before the game
        // closes, and the mod makes a new one at the next start.
        checkengine.core.crash.BrokenConfig.Found broken = checkengine.core.crash.BrokenConfig.find(gameDir, crash.file());
        if (broken != null) {
            // the copy kept at the last start that worked comes first: a rename alone loses the player's settings
            String owner = names(now).shown(broken.mod());
            String kept = checkengine.core.crash.BrokenConfig.goodCopyDate(broken, checkEngineFolder);
            List<String> lines = new ArrayList<>(List.of(kept != null
                    ? t("config.copy", broken.path(), checkengine.core.ui.UiText.date(kept), broken.name())
                    : t("config.rename", broken.path(), broken.name(), owner)));
            if (kept != null) lines.add(t("config.rename_instead.note", owner));
            String copy = checkengine.core.crash.BrokenConfig.dovetailCopy(broken);
            if (copy != null) lines.add(t("config.dovetail", checkengine.core.ui.UiText.date(copy)));
            Message m = mayFail(crash, details, names(now));
            Runnable rename = () -> {
                try {
                    checkengine.core.crash.BrokenConfig.rename(broken);
                } catch (IOException e) {
                    checkengine.core.ui.Problem.record(checkEngineFolder, "rename a broken config (window)", e);
                }
            };
            Runnable putBack = () -> {
                try {
                    checkengine.core.crash.BrokenConfig.putBack(broken, checkEngineFolder);
                } catch (IOException e) {
                    checkengine.core.ui.Problem.record(checkEngineFolder, "put a kept config back (window)", e);
                }
            };
            return new Message(m.level(), m.problems(), m.details(), m.changed(), lines, m.report()).withAnswer(m.answer())
                    .withQuitFix(kept != null ? new QuitFixes(putBack, t("config.rename_instead"), rename) : rename);
        }
        // The modpack maker switched the search off: say what happened, offer no search.
        if (!checkengine.core.scan.Modules.load(gameDir)
                .on(checkengine.core.scan.Modules.Part.MISFIRE)) {
            return mayFail(crash, details, names(now)).withFixes(crash);
        }
        // A pack that crashes while loading never reaches Mechanic: offer Misfire right here.
        Path mods = gameDir.resolve("mods");
        String title = crash.main().title();
        boolean startup = StripMine.isStartupCrash(crash.explained().description());
        int modCount = 0;
        try (java.util.stream.Stream<Path> jars = Files.list(mods)) {
            modCount = (int) jars.map(p -> p.getFileName().toString().toLowerCase())
                    .filter(n -> n.endsWith(".jar") && !n.startsWith("checkengine")).count();
        } catch (IOException ignored) {
            // the explanation just leaves the numbers out
        }
        // No mod changed since the pack last worked, but several configs did: search those instead.
        List<String> configs = checkengine.core.strip.ConfigStrip.suspects(gameDir, checkEngineFolder, sinceGood);
        if (lastGood != null && !configs.isEmpty()) {
            return mayFail(crash, details, names(now)).withStripMine(() -> {
                try {
                    checkengine.core.strip.ConfigStrip.start(gameDir, checkEngineFolder, configs, title,
                            startup, false);
                    StripMineHelper.launch(gameDir, mods, checkEngineFolder);
                } catch (IOException ignored) {
                    // nothing to search
                }
            }, configs.size(), () -> false, true);
        }
        return mayFail(crash, details, names(now)).withStripMine(() -> {
            try {
                StripMine.start(mods, checkEngineFolder, title, startup, false);
                StripMineHelper.launch(gameDir, mods, checkEngineFolder);
            } catch (IOException ignored) {
                // fewer than 2 mods, or the folder can't be written: nothing to search
            }
        }, modCount, () -> StripMine.lockedByCurseForge(gameDir));
    }

    /**
     * Whether the latest launch got to the title screen (or server ready): the mod saves the pack's state then (see
     * GoodLaunch: as the last good launch, or set aside when that session crashed later), so it's newer than the
     * record this check wrote when that launch started.
     */
    static boolean reachedTitleScreen(Path checkEngineFolder) {
        return reachedTitle(checkEngineFolder);
    }

    /**
     * When the last launch started: the time stored in its record; for records from before 0.27, the file's date
     * (0 when there is no record).
     */
    static long startedAt(Path checkEngineFolder) {
        return Math.max(0, PackSnapshot.startedAt(checkEngineFolder.resolve(LAST_LAUNCH_FILE)));
    }

    /** Whether this crash report was written by the last launch, not by one before it. Unknown counts as yes. */
    static boolean crashedInTheLastLaunch(Path crashFile, long lastLaunchStarted) {
        if (crashFile == null || lastLaunchStarted <= 0) return true;
        try {
            return Files.getLastModifiedTime(crashFile).toMillis() >= lastLaunchStarted;
        } catch (IOException e) {
            return true;
        }
    }

    private static boolean reachedTitle(Path checkEngineFolder) {
        try {
            Path started = checkEngineFolder.resolve(LAST_LAUNCH_FILE);
            if (!Files.isRegularFile(started)) return false;
            // the times stored inside the files; the file dates only for files from before 0.27
            long launch = PackSnapshot.startedAt(started);
            if (checkengine.core.scan.GoodLaunch.titleAt(checkEngineFolder) >= launch) return true;
            for (Path saved : List.of(checkEngineFolder.resolve(PackSnapshot.FILE),
                    checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.CRASHED),
                    checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.UNFINISHED),
                    checkengine.core.scan.GoodLaunch.pending(checkEngineFolder)
                            .resolve(PackSnapshot.FILE))) {
                if (Files.isRegularFile(saved) && PackSnapshot.startedAt(saved) >= launch) return true;
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static List<String> changedLines(Changes changes) {
        List<String> out = new ArrayList<>();
        if (changes == null) return out;
        for (Changes.Change c : changes.changes()) {
            out.add(switch (c.type()) {
                case ADDED -> t("change.new", c.name(), c.to());
                case CONFIG -> Character.toUpperCase(c.to().charAt(0)) + c.to().substring(1) + ": " + c.name(); // "Changed: config/demo.toml"
                case REMOVED -> t("change.removed", c.name(), c.from());
                case UPDATED -> t(c.downgrade() ? "change.older" : "change.updated", c.name(), c.from(), c.to());
            });
        }
        return out;
    }

    /**
     * Whether the window is on (checkengine/settings.properties, launch_popup). Writes the file with the default
     * the first time, so players can find the switch.
     */
    public static boolean enabled(Path checkEngineFolder) {
        return enabled(checkEngineFolder, null);
    }

    /** The same for this message: during a search only the search's own question opens (0.31.4). */
    public static boolean enabled(Path checkEngineFolder, Message message) {
        // During a Misfire round the pack is half switched off on purpose: its problems aren't the player's.
        if (StripMine.running(checkEngineFolder) != null && (message == null || message.level() != Level.ROUND)) return false;
        Path file = checkEngineFolder.resolve(SETTINGS_FILE);
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException e) {
                return true;
            }
        } else {
            p.setProperty("launch_popup", "true");
            try {
                Files.createDirectories(checkEngineFolder);
                try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    PropertiesFile.store(p, out, "Check Engine settings. launch_popup: show a window before the loading screen when the"
                            + " modpack won't start (true/false)");
                }
            } catch (IOException ignored) {
                // still on
            }
        }
        return !"false".equalsIgnoreCase(p.getProperty("launch_popup", "true").strip());
    }

    /** The launch_popup switch as saved (for the settings page: writes nothing, and a Misfire round doesn't count). */
    public static boolean popupOn(Path checkEngineFolder) {
        return !"false".equalsIgnoreCase(SetupCheck.settings(checkEngineFolder).getProperty("launch_popup", "true").strip());
    }

    /** The settings page's switch: saves launch_popup, keeping the file's other settings. */
    public static void setPopup(Path checkEngineFolder, boolean on) throws IOException {
        SetupCheck.save(checkEngineFolder, "launch_popup", Boolean.toString(on));
    }

    /**
     * Whether a window before the game may open here. Not on macOS until someone has tested it: AWT before the game's
     * own window can hang there, and the loader's error screen and the log still say what's wrong.
     */
    static boolean windowAllowed() {
        return !System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }

    /**
     * Whether the early check shows this message: with ignition off only a finished search's answer, which nothing
     * else would show (it's already been cleared).
     */
    public static boolean shows(Message message, Path gameDir) {
        return searchDone(message.level()) || message.level() == Level.ROUND || checkengine.core.scan.Modules.load(gameDir)
                .on(checkengine.core.scan.Modules.Part.IGNITION);
    }

    /** Shows the window and waits for the player. Anything that goes wrong means CONTINUE: never block a launch. */
    public static Choice ask(Message message) {
        return ask(message, null);
    }

    /**
     * Offers "Go back to when it worked" when anything changed since the pack last worked: new mods off, old versions
     * and removed mods back, configs back, in one click. Not for Misfire's own result (it already names the mod).
     */
    /**
     * The message as this launcher allows it (0.31): where Check Engine may not switch mods on or off, the fixes that
     * do (Go back, Find the Bad Mod over mods) are left out and one line says so. A search over configs stays.
     */
    static Message forLauncher(Message m) {
        String locked = checkengine.core.scan.Launcher.lockedLine();
        if (locked == null) return m;
        boolean strip = m.stripMine() != null && !m.stripMineConfigs(), goBack = m.goBackRun() != null || m.goBack() != null && !m.goBack().isEmpty();
        // the sentences that point at those fixes are said another way, whether or not a button was there
        java.util.function.UnaryOperator<List<String>> words = l -> l == null ? null
                : l.stream().map(checkengine.core.ui.HiddenFixes::reword).toList();
        List<String> fixes = new ArrayList<>(words.apply(m.fixes()));
        if ((strip || goBack) && !fixes.contains(locked)) fixes.add(locked);
        if (!strip && !goBack && fixes.equals(m.fixes()) && words.apply(m.problems()).equals(m.problems())
                && words.apply(m.details()).equals(m.details())) return m;
        return new Message(m.level(), words.apply(m.problems()), words.apply(m.details()), m.changed(), fixes, m.report(),
                strip ? null : m.stripMine(), strip ? 0 : m.stripMineMods(), strip ? null : m.stripMineLocked(), m.quitFix(),
                List.of(), null, m.stripMineConfigs(), m.changedSince(), m.answer(), m.missing());
    }

    static Message withGoBack(Message m, Path gameDir) {
        if (gameDir == null || searchDone(m.level()) || m.level() == Level.ROUND) return m;
        Path folder = gameDir.resolve("checkengine");
        checkengine.core.strip.GoBack.Plan plan;
        try {
            plan = checkengine.core.strip.GoBack.plan(gameDir, folder);
        } catch (IOException | RuntimeException e) {
            return m;
        }
        if (plan.isEmpty()) return m;
        List<String> lines = new ArrayList<>();
        lines.add(plan.summary());
        lines.addAll(plan.lines());
        if (plan.note() != null) lines.add(plan.note());
        return m.withGoBack(lines, new GoBackOffer(plan.lastWorked(), plan.hasMods() && !plan.configs().isEmpty(),
                checkengine.core.scan.PackInfo.goBackConfigsByDefault(gameDir), configs -> {
            try {
                // the game hasn't loaded anything yet: configs go back now; locked jars at the next start
                checkengine.core.strip.GoBack.apply(gameDir, folder, plan, configs, false);
                quitBy = "Go back";
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e); // the window says so
            }
        }, plan.hasMods() ? checkengine.core.scan.WorldsSince.lastGood(gameDir, folder) : List.of(), plan.hasMods()));
    }

    /** As {@link #ask(Message)}, with the pack's name and help link from {@code gameDir} (see PackInfo). */
    public static Choice ask(Message message, Path gameDir) {
        if (!windowAllowed()) return Choice.CONTINUE;
        try {
            checkengine.core.ui.ScreenHelp.misfire(checkengine.core.scan.Modules.load(gameDir)
                    .on(checkengine.core.scan.Modules.Part.MISFIRE));
            message = forLauncher(withGoBack(message, gameDir));
            Message shown = message;
            Choice c = whileOpen(() -> Popup.show(shown, logo(), checkengine.core.scan.PackInfo.load(gameDir), gameDir));
            if (c == Choice.STRIP_MINE && message.stripMine() != null) {
                message.stripMine().run(); // the helper sets up round 1 once the game has closed
                quitBy = "Find the Bad Mod";
                return Choice.QUIT;
            }
            if (c == Choice.QUIT && message.level() == Level.ROUND) quitBy = "Stop the search"; // its window has no Quit
            return c;
        } catch (Throwable t) {
            try {
                Message plain = message;
                return whileOpen(() -> Popup.simple(plain));
            } catch (Throwable ignored) {
                return Choice.CONTINUE;
            }
        }
    }

    /** Shows a settings window (memory, Java). Anything that goes wrong means CONTINUE. */
    public static Choice askSetting(SetupCheck.Warning warning, Path checkEngineFolder) {
        if (!windowAllowed()) return Choice.CONTINUE;
        try {
            return whileOpen(() -> Popup.showSetting(warning, logo(), checkEngineFolder));
        } catch (Throwable t) {
            return Choice.CONTINUE;
        }
    }

    /**
     * Runs a window and notes how long it stood open, so the startup report and the usual start time leave that
     * wait out: it is the player reading, not the game starting.
     */
    static <T> T whileOpen(java.util.concurrent.Callable<T> window) throws Exception {
        long opened = System.nanoTime();
        try {
            return window.call();
        } finally {
            long open = (System.nanoTime() - opened) / 1_000_000;
            noteWindow(open);
            checkengine.core.scan.StartupTimes.windowWasOpen(open);
        }
    }

    private static volatile String quitBy = "Quit";

    /** For the log when the game closes before loading: which button closed it (Quit, Go back, Find the Bad Mod). */
    public static String quitLine() {
        return "the player chose " + quitBy + " before loading";
    }

    private static long windowOpenMillis = -1;

    /** A window stood open this long (added up until {@link #windowLine()} says it). */
    static synchronized void noteWindow(long millis) {
        windowOpenMillis = Math.max(0, windowOpenMillis) + Math.max(0, millis);
    }

    /**
     * For the log, once: how long the window before loading stood open, e.g. "the window before loading stood open
     * for 14 s". Null when no window was shown since the last call.
     */
    public static synchronized String windowLine() {
        if (windowOpenMillis < 0) return null;
        long seconds = Math.round(windowOpenMillis / 1000.0);
        windowOpenMillis = -1;
        return "the window before loading stood open for " + seconds + " s";
    }

    private static byte[] logo() {
        try (InputStream in = LaunchIntercept.class.getResourceAsStream("/checkengine_logo.png")) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }
}
