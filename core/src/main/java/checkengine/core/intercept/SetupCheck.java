package checkengine.core.intercept;

import checkengine.core.PropertiesFile;
import checkengine.core.json.Json;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.RamAdvisor;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Launcher settings that will hurt this pack: far too little memory, or a Java much newer than this Minecraft was made
 * for. Nothing is broken in the pack itself, so these are blue "settings" windows, shown before the load only when the
 * problem is big, with "Don't ask again".
 */
public final class SetupCheck {
    /**
     * One settings window.
     *
     * @param codeLabel  the line under the title: what the code means, or for memory the two numbers
     * @param key        the setting that turns this warning off ("ignore_memory")
     * @param quitFirst  true when Quit is the main button (the launch will probably fail), false for Continue
     */
    public record Warning(String key, String code, String codeLabel, String headline, String panel, String problem,
                          String detail, String fix, String fixNote, boolean quitFirst) {
        public String toText() {
            return headline + ": " + codeLabel + ". " + problem + " " + detail + " Fix: " + fix + (fixNote == null ? "" : " " + fixNote);
        }
    }

    private SetupCheck() {}

    /** The first settings problem worth a window, or null. Skips the ones the player turned off. */
    public static Warning first(Path gameDir, Path checkEngineFolder, int expectedJava) {
        Warning w = memory(gameDir, Runtime.getRuntime().maxMemory() / (1024 * 1024));
        if (w != null && !ignored(checkEngineFolder, w.key())) return w;
        w = java(Runtime.version().feature(), expectedJava, gameDir);
        if (w != null && !ignored(checkEngineFolder, w.key())) return w;
        w = disk(freeMb(gameDir));
        if (w != null && !ignored(checkEngineFolder, w.key())) return w;
        w = folder(gameDir, System.getenv());
        if (w != null && !ignored(checkEngineFolder, w.key())) return w;
        return null;
    }

    /** Under this much free space on the modpack's disk the window shows (0.30). */
    static final long LOW_DISK_MB = 2048;

    /** Free space on the disk the modpack is on, in MB; -1 when it can't be read. */
    static long freeMb(Path gameDir) {
        try {
            return Files.getFileStore(gameDir.toAbsolutePath()).getUsableSpace() / (1024 * 1024);
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /** The disk is almost full: a save that stops halfway is how worlds and settings files break. */
    static Warning disk(long freeMb) {
        if (freeMb < 0 || freeMb >= LOW_DISK_MB) return null;
        String free = freeMb < 1024 ? freeMb + " MB" : gb(freeMb);
        return new Warning("ignore_disk", "CE-14", t("disk.sub", free), t("disk.title"), t("disk.panel"),
                t("disk.problem", free), t("disk.detail"), t("disk.fix"), null, false);
    }

    /**
     * The modpack sits in a folder that gets in the game's way (0.30): inside OneDrive (it copies files while the
     * game writes them) or inside Program Files (Windows protects it). No path is shown or saved, only which of the
     * two it is: a path holds the player's user name.
     *
     * @param env the environment variables (OneDrive, ProgramFiles...), for folders that were renamed or moved
     */
    static Warning folder(Path gameDir, Map<String, String> env) {
        Path game = gameDir.toAbsolutePath().normalize();
        boolean oneDrive = false, programFiles = false;
        for (Path part : game) {
            String n = part.toString().toLowerCase(Locale.ROOT);
            if (n.equals("onedrive") || n.startsWith("onedrive - ")) oneDrive = true;
            if (n.equals("program files") || n.equals("program files (x86)")) programFiles = true;
        }
        for (Map.Entry<String, String> e : env.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.ROOT), v = e.getValue();
            if (v == null || v.isBlank()) continue;
            boolean inside;
            try {
                inside = game.startsWith(Path.of(v).toAbsolutePath().normalize());
            } catch (RuntimeException ex) {
                continue;
            }
            if (inside && k.startsWith("onedrive")) oneDrive = true;
            if (inside && (k.equals("programfiles") || k.equals("programfiles(x86)") || k.equals("programw6432"))) programFiles = true;
        }
        if (programFiles) {
            return new Warning("ignore_folder_program_files", "CE-13", t("label.CE-13"), t("folder.program_files.title"),
                    t("folder.panel"), t("folder.program_files.problem"), t("folder.program_files.detail"),
                    t("folder.program_files.fix"), null, false);
        }
        if (oneDrive) {
            return new Warning("ignore_folder_onedrive", "CE-13", t("label.CE-13"), t("folder.onedrive.title"),
                    t("folder.panel"), t("folder.onedrive.problem"), t("folder.onedrive.detail"), t("folder.onedrive.fix"),
                    moveSteps(gameDir), false);
        }
        return null;
    }

    /** How to move a modpack in its launcher: dragged away by hand, the launcher loses it (0.31.4). */
    private static String moveSteps(Path gameDir) {
        return t(checkengine.core.scan.Launcher.prismLike(gameDir) ? "steps.prism.folder"
                : Files.isRegularFile(gameDir.resolve("minecraftinstance.json")) ? "steps.curseforge.folder" : "steps.other.folder");
    }

    /**
     * Far too little memory for this pack: under 60% of what it needs, and at least 1.5 GB short.
     *
     * <p>What it needs: the author's number is the floor (the modpack maker's own setting, else the number the author
     * gave CurseForge). Check Engine never names a number below it as what the modpack should have. When Check
     * Engine's own measurement of the last launch is higher, that higher number is used and the page says both, and
     * which is whose. Without an author's number: the measurement, else an estimate from the mod count.
     */
    static Warning memory(Path gameDir, long maxHeapMb) {
        RamAdvisor.Facts facts = RamAdvisor.facts(gameDir, gameDir.resolve("mods"));
        // Whose number: the pack maker's own setting, the pack author's in CurseForge, then Check Engine's measurement
        // of the last launch, then an estimate from the mod count.
        PackInfo info = PackInfo.load(gameDir);
        long authors = info.recommendedMb() > 0 ? info.recommendedMb() : curseForgeRecommendedMb(gameDir);
        long measuredNeed = facts.measuredMb() > 0 ? RamAdvisor.recommendedMb(facts) : 0;
        // The author's number is the floor. A higher measurement raises it (a 290-mod pack "recommending" 4 GB
        // crashed), and then the page shows both numbers.
        boolean measuredHigher = authors > 0 && measuredNeed > authors;
        long need = authors > 0 ? Math.max(authors, measuredNeed) : RamAdvisor.recommendedMb(facts);
        // Less than 2 GB on top of what loading alone used leaves no room for a world: that's an out-of-memory crash.
        boolean noRoom = facts.measuredMb() > 0 && maxHeapMb < facts.measuredMb() + 2048;
        if (maxHeapMb <= 0) return null;
        if (playsFine(gameDir, maxHeapMb)) return null;
        if (!noRoom && (maxHeapMb >= need * 60 / 100 || need - maxHeapMb < 1536)) return null;
        // The recommendation is what plays best, not a must: not every PC has that much. The least that should load
        // is about 60% of it, so that's what the fix asks for first.
        long pc = facts.systemMb();
        long spare = pc > 0 ? Math.max(maxHeapMb, (pc - 3072) / 1024 * 1024) : Long.MAX_VALUE;
        // ...and never less than what loading used plus room for a world, when that was measured
        long floor = Math.max(need * 60 / 100, facts.measuredMb() > 0 ? facts.measuredMb() + 2048 : 0);
        long least = Math.min((floor + 1023) / 1024 * 1024, spare);
        PackInfo pack = PackInfo.load(gameDir);
        String name = pack.name() != null ? pack.name() : t("the_modpack");
        String headName = pack.headlineName();
        // "even about 4 GB helps" to a game that already has 4 GB is no help: the smaller number is only named when
        // it is more than the game has now (and less than the full amount)
        String fix = least >= need || gb(least).equals(gb(maxHeapMb)) || least <= maxHeapMb
                ? t("memory.fix", gb(need)) : t("memory.fix.more", gb(least), gb(need));
        long pcGb = Math.round(pc / 1024.0);
        String note = launcherSteps(gameDir, "memory", null) + (pc <= 0 ? "" : spare >= need
                ? "\n" + t("memory.pc_fine", pcGb, gb(need))
                : "\n" + t("memory.pc_short", pcGb, gb(spare)));
        // under the title: the two real numbers, not "low memory" a second time
        return new Warning("ignore_memory", "CE-08", t("memory.sub", gb(maxHeapMb), gb(need)),
                headName != null ? t("memory.title.named", headName) : t("memory.title"), t("memory.panel"),
                // the two numbers are under the title; this line only says whose number it is
                measuredHigher ? t("memory.problem.both", name, gb(authors), gb(measuredNeed))
                        : authors > 0 ? t("memory.problem.recommends", name, gb(authors))
                        : facts.measuredMb() > 0 ? t("memory.problem.measured") : t("memory.problem.estimate", facts.modCount()),
                t("memory.detail", facts.modCount(), gb(maxHeapMb)), fix, note, true);
    }

    /**
     * Whether the last session that worked ran on this same memory, with about this many mods, and nothing crashed
     * since (0.31.3): then the estimate is wrong for this modpack, and the window would come before every start.
     */
    private static boolean playsFine(Path gameDir, long maxHeapMb) {
        Path folder = gameDir.resolve("checkengine");
        long good = checkengine.core.crash.CrashDoctor.lastGoodStart(folder);
        RamAdvisor.Reading r = RamAdvisor.reading(gameDir);
        return good > 0 && r != null && Math.abs(r.maxMb() - maxHeapMb) <= 64 && Math.abs(r.at() - good) < 10 * 60_000
                && !r.otherModpack(RamAdvisor.jarCount(gameDir.resolve("mods")))
                && !checkengine.core.crash.CrashDoctor.crashedSinceItWorked(gameDir, folder);
    }

    /** A sentence of the window, from the text file. */
    private static String t(String key, Object... args) {
        return LaunchIntercept.t(key, args);
    }

    /**
     * A Java much newer than this Minecraft was made for (5+ versions): most mods are fine, some older ones crash.
     * Too old a Java never gets this far (the game can't start at all), so that case is Crash Help's.
     */
    static Warning java(int running, int expected, Path gameDir) {
        if (expected <= 0 || running < expected + 5) return null;
        return new Warning("ignore_java", "CE-07", t("label.CE-07"), t("java.title", running), t("java.panel"),
                t("java.problem", expected, running), t("java.detail"),
                t("java.fix", launcherSteps(gameDir, "java", "Java " + expected)), null, false);
    }

    /** How to change memory or Java in the launcher this modpack runs in ({@code value} may be null: just where). */
    private static String launcherSteps(Path gameDir, String what, String value) {
        boolean memory = what.equals("memory");
        String to = value == null ? "." : " > " + value + ".";
        // Prism first: a modpack brought over from CurseForge keeps CurseForge's file in its game folder (0.31.3)
        if (checkengine.core.scan.Launcher.prismLike(gameDir)) {
            return t(memory ? "steps.prism.memory" : "steps.prism.java") + to;
        }
        if (Files.isRegularFile(gameDir.resolve("minecraftinstance.json"))) {
            return t(memory ? "steps.curseforge.memory" : "steps.curseforge.java") + to;
        }
        if (value == null) return memory ? t("steps.other.memory") : t("steps.other.java");
        return memory ? t("steps.other.memory_to", value) : t("steps.other.java_to", value);
    }

    /**
     * The modpack author's recommended memory in MB, as CurseForge keeps it for an installed modpack:
     * {@code manifest.minecraft.recommendedRam} in minecraftinstance.json, and {@code minecraft.recommendedRam} in the
     * modpack's own manifest.json beside it. (A profile someone built themselves has neither: CurseForge only writes
     * the number when the modpack is exported.) 0 when there is none.
     */
    static long curseForgeRecommendedMb(Path gameDir) {
        long mb = 0;
        Map<String, Object> instance = json(gameDir.resolve("minecraftinstance.json"));
        if (instance != null) {
            mb = number(at(instance, "manifest", "minecraft", "recommendedRam"));
            if (mb <= 0) mb = number(instance.get("recommendedRam")); // never seen in a real file; read by older versions
        }
        if (mb <= 0) {
            Map<String, Object> manifest = json(gameDir.resolve("manifest.json"));
            if (manifest != null) mb = number(at(manifest, "minecraft", "recommendedRam"));
        }
        return Math.max(0, mb);
    }

    private static Map<String, Object> json(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            return Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The value at a path of keys, or null when a step is missing or isn't an object. */
    private static Object at(Map<String, Object> o, String... keys) {
        Object v = o;
        for (String k : keys) {
            if (!(v instanceof Map<?, ?> m)) return null;
            v = m.get(k);
        }
        return v;
    }

    private static long number(Object v) {
        return v instanceof Number n ? n.longValue() : 0;
    }

    static String gb(long mb) {
        double g = mb / 1024.0;
        return (Math.abs(g - Math.round(g)) < 0.05 ? String.valueOf(Math.round(g))
                : String.format(Locale.ROOT, "%.1f", g)) + " GB";
    }

    // ---- "Don't ask again", in checkengine/settings.properties ----

    static boolean ignored(Path checkEngineFolder, String key) {
        return "true".equalsIgnoreCase(settings(checkEngineFolder).getProperty(key, "false").strip());
    }

    public static void ignore(Path checkEngineFolder, String key) {
        try {
            save(checkEngineFolder, key, "true");
        } catch (IOException ignored) {
            // asked again next time
        }
    }

    /** One setting saved in checkengine/settings.properties, the others kept. */
    static void save(Path checkEngineFolder, String key, String value) throws IOException {
        Properties p = settings(checkEngineFolder);
        p.setProperty(key, value);
        Files.createDirectories(checkEngineFolder);
        try (Writer out = Files.newBufferedWriter(checkEngineFolder.resolve(LaunchIntercept.SETTINGS_FILE),
                StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine settings. launch_popup: show a window before the loading screen when the"
                    + " modpack won't start (true/false). ignore_memory / ignore_java: don't warn about those.");
        }
    }

    static Properties settings(Path checkEngineFolder) {
        Properties p = new Properties();
        Path file = checkEngineFolder.resolve(LaunchIntercept.SETTINGS_FILE);
        if (!Files.isRegularFile(file)) return p;
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException ignored) {
            // defaults
        }
        return p;
    }

    /** For tests: just the lines a window would show. */
    static List<String> lines(Warning w) {
        return List.of(w.headline(), w.problem(), w.detail(), w.fix());
    }
}
