package checkengine.core.crash;

import checkengine.core.scan.LaunchRecord;
import checkengine.core.scan.PackSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * A launch that stopped while loading and left no crash report (0.27): a mod's code patch could not be applied, the
 * game died about 15 seconds in, and nothing was written but the log. The answer comes from THAT launch's log, found
 * by its start time, never "the newest file". No fatal patch line in it = no answer.
 *
 * <p>The mod the log names is the one that broke, not the cause: it is never blamed and the player is never told to
 * remove it. A second mod is named only when a log line itself names both ("already redirected by ...").
 */
public final class NoReportStop {
    /** "[.../FATAL]: Mixin apply failed tridot.mixins.json:client.ItemStackMixin -> net.minecraft...ItemStack: ..." */
    private static final Pattern APPLY = Pattern.compile(
            "/FATAL\\][^\\n]*?Mixin apply failed ([A-Za-z0-9_.$-]+\\.json):(\\S+) -> ");
    /** "Critical injection failure: ... in grease-common.mixins.json:PlayerEntityMixin failed injection check" */
    private static final Pattern CRITICAL = Pattern.compile(
            "Critical injection failure: [^\\n]*? in ([A-Za-z0-9_.$-]+\\.json):(\\S+) failed injection check");
    /** "@Redirect conflict. Skipping a.mixins.json:X->... already redirected by b.mixins.json:Y->..." */
    private static final Pattern CONFLICT = Pattern.compile(
            "conflict\\. Skipping ([A-Za-z0-9_.$-]+\\.json):([^\\s>]+?)->[^\\n]*?"
                    + "(?:already redirected by|previously written by|merged by) ([A-Za-z0-9_.$-]+\\.json)");
    /** The time a log line begins with: "[14:16:32]" or "[11Dec2026 14:16:32.123]". */
    private static final Pattern LINE_TIME = Pattern.compile("^\\[(?:\\d{2}\\w{3}\\d{4} )?(\\d{2}):(\\d{2}):(\\d{2})");

    /**
     * A log may begin this long before Check Engine's own first moment in that launch (the loader starting up: about
     * 6 s in the real logs, up to 26 s on a cold start). 120 s leaves room for a slow disk; the
     * closest log wins, so a wrong pick needs two launches inside this window with the right log already gone.
     */
    static final Duration BEFORE = Duration.ofSeconds(120);
    /** ...and never after it by more than this (clock steps). */
    static final Duration AFTER = Duration.ofSeconds(5);

    /**
     * What the log says.
     *
     * @param log        the log it was read from, or null
     * @param patchFile  the patch file of the mod that broke ("lodestone.mixins.json")
     * @param modId      that mod's best-known id, from the file's name ("lodestone")
     * @param otherPatch the patch file a log line says got there first, or null: only then is it a clash of two
     * @param otherId    that mod's id, or null
     * @param line       the log line the answer comes from
     */
    public record Answer(Path log, String patchFile, String modId, String otherPatch, String otherId, String line) {
        /** Both mods are named by the log itself. */
        public boolean namesBoth() {
            return otherId != null;
        }

        Answer in(Path file) {
            return new Answer(file, patchFile, modId, otherPatch, otherId, line);
        }
    }

    private NoReportStop() {}

    /**
     * The same answer for the in-game Last crash tab: the mod that failed to load, the other mod when the log names
     * both, and when ("2026-12-11T14:16").
     */
    public record Shown(String mod, String other, String when, java.util.List<String> also) {}

    private static String shownKey;
    private static Shown shown;

    /**
     * {@link #lastLaunch} with the mods' names, for a screen. Read once per launch (a log can be tens of MB), again
     * once the scan ({@code jars}) is there to give the names.
     */
    public static synchronized Shown forTab(Path gameDir, Path checkEngineFolder, java.util.List<checkengine.core.model.ModJar> jars) {
        try {
            LaunchRecord.Launch previous = LaunchRecord.previous(checkEngineFolder);
            if (previous == null) return null;
            String key = checkEngineFolder.toAbsolutePath() + "|" + previous.started() + "|" + (jars != null);
            if (key.equals(shownKey)) return shown;
            Answer answer = lastLaunch(gameDir, checkEngineFolder);
            Shown out = null;
            if (answer != null) {
                Map<String, PackSnapshot.Entry> mods = new java.util.TreeMap<>();
                if (jars != null) {
                    for (checkengine.core.model.ModJar jar : jars) {
                        for (checkengine.core.model.ModInfo mod : jar.mods()) {
                            mods.putIfAbsent(mod.modId(), new PackSnapshot.Entry(mod.name(), mod.version(), jar.fileName()));
                        }
                    }
                }
                PackSnapshot now = new PackSnapshot(LocalDateTime.now().withNano(0).toString(), null, null, mods);
                Path modsFolder = gameDir.resolve("mods");
                String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(previous.started()), ZoneId.systemDefault())
                        .withSecond(0).withNano(0).toString();
                out = new Shown(modName(modsFolder, now, answer.patchFile(), answer.modId()),
                        answer.namesBoth() ? modName(modsFolder, now, answer.otherPatch(), answer.otherId()) : null, when,
                        answer.namesBoth() || jars == null ? java.util.List.of() : alsoChanging(modsFolder, now, answer.line()));
            }
            shownKey = key;
            shown = out;
            return out;
        } catch (RuntimeException e) {
            return null; // never the reason a screen doesn't open
        }
    }

    /**
     * The launch before this one, when it stopped while loading with no crash report and its log says why; else
     * null. Call after this launch is written down ({@link LaunchRecord#begin}).
     */
    public static Answer lastLaunch(Path gameDir, Path checkEngineFolder) {
        try {
            LaunchRecord.Launch previous = LaunchRecord.previous(checkEngineFolder);
            if (previous == null || previous.started() <= 0 || previous.gotIn()) return null;
            // a crash report from that launch: Crash Help's answer, not this one
            for (Path crash : CrashDoctor.crashFiles(gameDir)) {
                if (Files.getLastModifiedTime(crash).toMillis() >= previous.started()) return null;
            }
            Path log = logOf(gameDir, previous.started());
            if (log == null) return null;
            Answer answer = read(GameLog.read(log));
            return answer == null ? null : answer.in(log);
        } catch (IOException | RuntimeException e) {
            return null; // never the reason a game doesn't start
        }
    }

    /**
     * The log of the launch that began at {@code started}: the one whose first line is from just before that moment.
     * Null when no kept log fits (logs cleaned up, or the game keeps only a few per day).
     */
    public static Path logOf(Path gameDir, long started) {
        Path best = null;
        long bestGap = Long.MAX_VALUE;
        for (Path log : GameLog.recent(gameDir, 12)) {
            long gap = gap(firstLine(log), started);
            if (gap >= 0 && gap < bestGap) {
                best = log;
                bestGap = gap;
            }
        }
        return best;
    }

    /**
     * How long before {@code started} this log began, in milliseconds; -1 when it is not that launch's log. Logs
     * carry the time of day only, so the day is the launch's own (or the day before, across midnight).
     */
    static long gap(String firstLine, long started) {
        if (firstLine == null) return -1;
        Matcher m = LINE_TIME.matcher(firstLine);
        if (!m.find()) return -1;
        LocalDateTime launch = LocalDateTime.ofInstant(Instant.ofEpochMilli(started), ZoneId.systemDefault());
        LocalTime time = LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        LocalDateTime began = launch.toLocalDate().atTime(time);
        if (began.isAfter(launch.plus(AFTER))) began = began.minusDays(1);
        Duration gap = Duration.between(began, launch);
        // the log line has whole seconds only
        if (gap.compareTo(AFTER.negated()) < 0 || gap.compareTo(BEFORE) > 0) return -1;
        return Math.max(0, gap.toMillis());
    }

    private static String firstLine(Path log) {
        // the first line only: logs can be tens of MB, and a dozen of them are looked at
        try (java.io.InputStream raw = Files.newInputStream(log);
                java.io.InputStream in = log.getFileName().toString().endsWith(".gz") ? new java.util.zip.GZIPInputStream(raw) : raw;
                java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            return reader.readLine();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * What a whole log says about a failed code patch, or null when it has no fatal patch line. A mod's earlier
     * ERROR lines don't count: only "Mixin apply failed" at FATAL and "Critical injection failure" end the game.
     */
    public static Answer read(String log) {
        if (log == null) return null;
        String patch;
        String patchClass;
        String line;
        Matcher apply = APPLY.matcher(log);
        if (apply.find()) {
            patch = apply.group(1);
            patchClass = apply.group(2);
            line = lineAt(log, apply.start());
        } else {
            Matcher critical = CRITICAL.matcher(log);
            if (!critical.find()) return null;
            patch = critical.group(1);
            patchClass = critical.group(2);
            line = lineAt(log, critical.start());
        }
        String mod = CrashTranslator.modFromMixinRef(patch);
        String otherPatch = null;
        String other = null;
        Matcher conflict = CONFLICT.matcher(log);
        while (conflict.find()) {
            // the line must be about the patch that then failed, and name a different mod
            if (!conflict.group(1).equals(patch) || !conflict.group(2).equals(patchClass)) continue;
            String id = CrashTranslator.modFromMixinRef(conflict.group(3));
            if (id == null || id.equals(mod)) continue;
            otherPatch = conflict.group(3);
            other = id;
            break;
        }
        return new Answer(null, patch, mod, otherPatch, other, line.length() > 400 ? line.substring(0, 400) : line);
    }

    /**
     * The mods whose jars replace the same code (0.30, {@link ClashFinder}), by name; empty for any
     * other kind of stop. About a second and a half for a big modpack, and only after this kind of crash.
     */
    public static java.util.List<String> alsoChanging(Path modsFolder, PackSnapshot pack, String line) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String jar : ClashFinder.findOnce(modsFolder, line)) {
            String name = jar;
            if (pack != null) {
                for (PackSnapshot.Entry e : pack.mods().values()) {
                    if (jar.equals(e.file()) && e.name() != null && !e.name().isBlank()) {
                        name = e.name();
                        break;
                    }
                }
            }
            if (!out.contains(name)) out.add(name);
        }
        return java.util.List.copyOf(out);
    }

    private static String lineAt(String text, int at) {
        int from = text.lastIndexOf('\n', at) + 1;
        int to = text.indexOf('\n', at);
        return text.substring(from, to < 0 ? text.length() : to).strip();
    }

    /**
     * The name of the mod a patch file belongs to: the jar in the mods folder that holds the file, as the scan
     * named it; else the name the scan has for {@code idGuess}; else {@code idGuess} itself (the file's own name).
     */
    public static String modName(Path modsFolder, PackSnapshot pack, String patchFile, String idGuess) {
        Map<String, PackSnapshot.Entry> mods = pack == null ? Map.of() : pack.mods();
        String jar = jarHolding(modsFolder, patchFile);
        if (jar != null) {
            for (PackSnapshot.Entry e : mods.values()) {
                if (jar.equals(e.file()) && e.name() != null && !e.name().isBlank()) return e.name();
            }
        }
        PackSnapshot.Entry byId = idGuess == null ? null : mods.get(idGuess);
        if (byId != null && byId.name() != null && !byId.name().isBlank()) return byId.name();
        return idGuess != null ? checkengine.core.scan.ModNames.NONE.shown(idGuess) : patchFile;
    }

    /** The file name of the jar in {@code modsFolder} with {@code patchFile} at its top, or null. Reads names only. */
    static String jarHolding(Path modsFolder, String patchFile) {
        if (modsFolder == null || patchFile == null || !Files.isDirectory(modsFolder)) return null;
        try (Stream<Path> jars = Files.list(modsFolder)) {
            for (Path jar : jars.filter(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar")).toList()) {
                try (ZipFile zip = new ZipFile(jar.toFile())) {
                    if (zip.getEntry(patchFile) != null) return jar.getFileName().toString();
                } catch (IOException | RuntimeException ignored) {
                    // a broken jar is the scan's business
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // the file's own name is used instead
        }
        return null;
    }
}
