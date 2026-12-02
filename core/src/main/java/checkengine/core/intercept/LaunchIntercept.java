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
        /** Find the Bad Mod (or Config) finished: here's the one behind the crash. */
        FOUND,
        /** The search finished with a few that need each other, or a list to try. */
        NARROWED,
        /** The search couldn't finish. */
        GAVE_UP
    }

    public enum Choice { QUIT, CONTINUE, STRIP_MINE }

    /**
     * What the window says.
     *
     * @param problems one line per problem, the first is the biggest
     * @param details  extra lines under the first problem (what it stops)
     * @param changed  "+ Create Addon X 2.4.0" lines: what changed since the pack last worked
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
     */
    /**
     * Go back, as the window offers it.
     *
     * @param lastWorked   "Last worked: 28 Oct 10:00", or null
     * @param choice       both mods and configs changed: offer "Mods only" next to "Mods and configs"
     * @param configsFirst the pack maker's default (go_back_configs): "Mods and configs" first, else "Mods only"
     * @param run          does it (true = with the configs); throws when it couldn't
     */
    public record GoBackOffer(String lastWorked, boolean choice, boolean configsFirst,
                              java.util.function.Consumer<Boolean> run) {}

    public record Message(Level level, List<String> problems, List<String> details, List<String> changed,
                          List<String> fixes, Path report, Runnable stripMine, int stripMineMods,
                          java.util.function.BooleanSupplier stripMineLocked, Runnable quitFix,
                          List<String> goBack, GoBackOffer goBackRun, boolean stripMineConfigs, String changedSince,
                          CrashAnswer answer) {
        public Message(Level level, List<String> problems, List<String> details, List<String> changed,
                       List<String> fixes, Path report) {
            this(level, problems, details, changed, fixes, report, null, 0, null, null, List.of(), null, false, null, null);
        }

        /** With the crash answer line ("Likely: Demo Machines") over the problems. */
        Message withAnswer(CrashAnswer a) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, changedSince, a);
        }

        /** The fix without the search's name, when Misfire is switched off. */
        Message withFixes(LastCrash crash) {
            String fix = checkengine.core.crash.CrashTranslator.withoutMisfire(crash.main().fix());
            return new Message(level, problems, details, changed, fix == null ? List.of() : List.of(fix), report, stripMine,
                    stripMineMods, stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, changedSince, answer);
        }

        Message withStripMine(Runnable start, int mods, java.util.function.BooleanSupplier locked) {
            return withStripMine(start, mods, locked, false);
        }

        Message withStripMine(Runnable start, int mods, java.util.function.BooleanSupplier locked, boolean configs) {
            return new Message(level, problems, details, changed, fixes, report, start, mods, locked, quitFix, goBack,
                    goBackRun, configs, changedSince, answer);
        }

        Message withQuitFix(Runnable fix) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, fix, goBack, goBackRun, stripMineConfigs, changedSince, answer);
        }

        Message withGoBack(List<String> lines, GoBackOffer run) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, lines, run, stripMineConfigs, changedSince, answer);
        }

        Message withChangedSince(String when) {
            return new Message(level, problems, details, changed, fixes, report, stripMine, stripMineMods,
                    stripMineLocked, quitFix, goBack, goBackRun, stripMineConfigs, when, answer);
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
            return level == Level.WILL_FAIL ? t("headline.will_fail") : t("headline.likely_fail_again");
        }

        /** Plain text, for the log and for the simple fallback box. */
        public String toText() {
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

    /** The loader is going to refuse the pack: what's wrong, biggest problem first. */
    public static Message willFail(List<RootProblem> roots, Changes changes, Path report) {
        List<String> problems = new ArrayList<>();
        // a mod that was removed is called what its own jar called it, the same name as in the Changed list below
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.NONE.remembering(changes);
        // all of them: the window scrolls. A missing library by its name too: "Balm (balm) is missing"
        for (RootProblem r : roots) problems.add(names.title(r.title()));
        List<String> details = new ArrayList<>();
        RootProblem first = roots.get(0);
        int stopped = first.affected().size();
        if (stopped > 0) details.add(stopped == 1 ? t("cant_load.one") : t("cant_load.many", stopped));
        if (first.certainty() != null) details.add(t("how_sure", first.certainty()));
        List<String> fixes = roots.stream().filter(r -> r.fix() != null)
                .map(r -> names.with(r.title(), r.fix())).distinct().toList();
        return new Message(Level.WILL_FAIL, problems, details, changedLines(changes), fixes, report)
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
                main.fix() == null ? List.of() : List.of(main.fix()), report).withAnswer(answer);
    }

    /** A crash answer's first line: how sure, and the mod it points at (null when it names none). */
    public record CrashAnswer(checkengine.core.crash.CrashTranslator.Confidence confidence, String name) {
        /** How sure, in the window's language. */
        public String word() {
            return checkengine.core.text.Lang.get("confidence." + confidence.name().toLowerCase(java.util.Locale.ROOT));
        }

        /** "Likely: Demo Machines", or just "Not sure". */
        public String line() {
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
        if (done.gaveUp()) {
            List<String> notes = done.notes();
            List<String> details = new ArrayList<>();
            if (!notes.isEmpty()) details.add(notes.get(notes.size() - 1));
            return new Message(Level.GAVE_UP, List.of(t("result.gaveup.1")), details, List.of(), List.of(t("result.gaveup.2")), report);
        }
        if (done.configs()) return configResult(done, report, modsFolder);
        String found = done.found();
        List<String> problems = found != null ? List.of(t("result.causes", found))
                : done.suspects().stream().limit(10).map(f -> t("result.one_of", f)).toList();
        List<String> details = new ArrayList<>();
        if (!done.crash().isEmpty()) details.add(t("result.crash", StripMine.crashWithNames(done.crash(), modsFolder)));
        details.add((done.round() == 1 ? t("result.rounds.one") : t("result.rounds.many", done.round())) + " " + t("result.mods_back"));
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
        String what = others.isEmpty() ? found : others.size() == 1 ? t("result.and_one", found, list)
                : t("result.and_many", found, others.size(), list);
        List<String> fixes = List.of(t("result.mod.fix", what), t("result.mod.fix.or"));
        Message m = new Message(Level.FOUND, problems, details, List.of(), fixes, report);
        if (modsFolder == null) return m;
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
        if (!done.crash().isEmpty()) details.add(t("result.crash", done.crash()));
        details.add((done.round() == 1 ? t("result.rounds.one") : t("result.rounds.many", done.round())) + " " + t("result.configs_back"));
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
        return checkengine.core.scan.ModNames.of(out);
    }

    /** The mods of the latest launch, whether it worked or crashed. */
    static final String LAST_LAUNCH_FILE = "last-launch.properties";

    /**
     * Call once per launch with the mods the loader found. Remembers them, and if the last launch crashed and the
     * mods are exactly the same now, returns the "will probably fail again" warning (else null).
     */
    public static Message repeatCrash(Path gameDir, Path checkEngineFolder, PackSnapshot now) {
        // Misfire round: crashes are expected and the pack is half switched off on purpose. Start the helper that
        // sets up the next round once this game closes, and stay quiet.
        if (StripMine.running(checkEngineFolder) != null) {
            StripMineHelper.launch(gameDir, gameDir.resolve("mods"), checkEngineFolder);
            return null;
        }
        // Misfire just finished. Every mod is back on, so a crash-on-load pack crashes again before the title
        // screen: the answer has to come now. Shown once.
        StripMine.State done = StripMine.finished(checkEngineFolder);
        if (done != null && enabled(checkEngineFolder)) {
            try {
                Path report = checkEngineFolder.resolve("strip-mine-result.txt");
                Message m = stripMineResult(done, report, gameDir.resolve("mods"));
                Files.writeString(report, m.toText() + "\n\n" + String.join("\n", done.notes()) + "\n",
                        StandardCharsets.UTF_8);
                StripMine.clear(checkEngineFolder);
                return m;
            } catch (IOException ignored) {
                // shown on the title screen instead
            }
        }
        PackSnapshot previous = PackSnapshot.load(checkEngineFolder, LAST_LAUNCH_FILE);
        boolean previousStarted = reachedTitleScreen(checkEngineFolder);
        long previousLaunch = startedAt(checkEngineFolder);
        try {
            now.save(checkEngineFolder, LAST_LAUNCH_FILE);
        } catch (IOException ignored) {
            // next launch just can't compare
        }
        if (previous == null || !previous.mods().equals(now.mods())) return null;
        // The last launch got through startup and crashed later, while playing: startup itself works, so warning
        // "startup will fail again" would be a false alarm. Mechanic still explains that crash after loading.
        if (previousStarted) return null;
        LastCrash crash = CrashDoctor.peek(gameDir, checkEngineFolder);
        if (crash == null) return null;
        // The crash is from before the last launch: the player changed the mods after it, started the game and closed
        // it again without a crash (Quit in this window, or the launcher closed). That launch did not crash, so
        // "the last launch crashed and no mods changed since" would be wrong on both counts.
        if (!crashedInTheLastLaunch(crash.file(), previousLaunch)) return null;
        // A random timing crash usually doesn't happen twice: launching again is the fix, so don't warn against it.
        if (Finding.TIMING_CRASH.equals(crash.main().code())) return null;
        Path details;
        try {
            details = crash.save(checkEngineFolder);
        } catch (IOException e) {
            details = crash.file();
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
        PackSnapshot lastGood = PackSnapshot.load(checkEngineFolder);
        List<String> configs = checkengine.core.strip.ConfigStrip.suspects(gameDir, checkEngineFolder,
                lastGood == null ? null : lastGood.changesTo(now));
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

    /** When the last launch started: the time its mods were written down (0 when there is no record). */
    static long startedAt(Path checkEngineFolder) {
        try {
            Path started = checkEngineFolder.resolve(LAST_LAUNCH_FILE);
            return Files.isRegularFile(started) ? Files.getLastModifiedTime(started).toMillis() : 0;
        } catch (IOException e) {
            return 0;
        }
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
            for (Path saved : List.of(checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.TITLE),
                    checkEngineFolder.resolve(PackSnapshot.FILE),
                    checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.CRASHED),
                    checkEngineFolder.resolve(checkengine.core.scan.GoodLaunch.UNFINISHED),
                    checkengine.core.scan.GoodLaunch.pending(checkEngineFolder)
                            .resolve(PackSnapshot.FILE))) {
                if (Files.isRegularFile(saved)
                        && Files.getLastModifiedTime(saved).compareTo(Files.getLastModifiedTime(started)) >= 0) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    static List<String> changedLines(Changes changes) {
        List<String> out = new ArrayList<>();
        if (changes == null) return out;
        for (Changes.Change c : changes.changes()) {
            out.add(switch (c.type()) {
                case ADDED -> "+ " + c.name() + " " + c.to();
                case CONFIG -> "* " + c.to() + " " + c.name(); // "* changed config/demo.toml": the path says it is a config
                case REMOVED -> "- " + c.name() + " " + c.from();
                case UPDATED -> (c.downgrade() ? "↓ " : "~ ") + c.name() + " " + c.from() + " → " + c.to();
            });
        }
        return out;
    }

    /**
     * Whether the window is on (checkengine/settings.properties, launch_popup). Writes the file with the default
     * the first time, so players can find the switch.
     */
    public static boolean enabled(Path checkEngineFolder) {
        // During a Misfire round the pack is half switched off on purpose: its problems aren't the player's.
        if (StripMine.running(checkEngineFolder) != null) return false;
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
        return searchDone(message.level()) || checkengine.core.scan.Modules.load(gameDir)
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
    static Message withGoBack(Message m, Path gameDir) {
        if (gameDir == null || searchDone(m.level())) return m;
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
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e); // the window says so
            }
        }));
    }

    /** As {@link #ask(Message)}, with the pack's name and help link from {@code gameDir} (see PackInfo). */
    public static Choice ask(Message message, Path gameDir) {
        if (!windowAllowed()) return Choice.CONTINUE;
        try {
            checkengine.core.ui.ScreenHelp.misfire(checkengine.core.scan.Modules.load(gameDir)
                    .on(checkengine.core.scan.Modules.Part.MISFIRE));
            message = withGoBack(message, gameDir);
            Message shown = message;
            Choice c = whileOpen(() -> Popup.show(shown, logo(), checkengine.core.scan.PackInfo.load(gameDir), gameDir));
            if (c == Choice.STRIP_MINE && message.stripMine() != null) {
                message.stripMine().run(); // the helper sets up round 1 once the game has closed
                return Choice.QUIT;
            }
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
            checkengine.core.scan.StartupTimes.windowWasOpen((System.nanoTime() - opened) / 1_000_000);
        }
    }

    private static byte[] logo() {
        try (InputStream in = LaunchIntercept.class.getResourceAsStream("/checkengine_logo.png")) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }
}
