package checkengine;

import checkengine.core.PropertiesFile;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.model.Side;
import checkengine.core.scan.EarlyHandoff;
import checkengine.core.scan.Finding;
import checkengine.core.scan.PackFolder;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.RamAdvisor;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Scans the mods folder once at startup (in the background, while the game loads) and saves
 * checkengine/boot-report.txt. The client shows a warning screen from the result; servers log it.
 */
public final class BootCheck {
    private static CompletableFuture<Report> result;
    /** Worlds that still use a mod removed since the pack last worked (counted in the background). */
    private static CompletableFuture<java.util.List<checkengine.core.world.SafeRemove.WorldHit>> worlds;
    private static LastCrash lastCrash;

    private BootCheck() {}

    /** Folder for Check Engine's reports, next to mods/ and config/. */
    public static Path outputFolder() {
        return FMLPaths.GAMEDIR.get().resolve(CheckEngine.MOD_ID);
    }

    public static Path reportFile() {
        return outputFolder().resolve("boot-report.txt");
    }

    /** The previous game's crash, explained, if it hasn't been shown yet (Mechanic). */
    public static LastCrash lastCrash() {
        return lastCrash;
    }

    /**
     * The crash to show on screens: none when the modpack maker switched Mechanic off. {@link #lastCrash()} stays as it
     * is for recording (the modpack journal).
     */
    public static LastCrash crashToShow() {
        return on(checkengine.core.scan.Modules.Part.MECHANIC) ? lastCrash : null;
    }

    /**
     * The crash that opens Crash Help by itself and lights the title button: not one from an earlier game (older
     * than the launch before this one). That one is said once in the log and stays in the Last crash tab.
     */
    public static LastCrash crashToOpen() {
        LastCrash crash = crashToShow();
        return crash == null || crash.earlier() ? null : crash;
    }

    /** Whether this part of Check Engine is on (the modpack maker's switches). */
    public static boolean on(checkengine.core.scan.Modules.Part part) {
        return checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get()).on(part);
    }

    /**
     * The log line for the crash found at startup. With the scan ({@code report}, or null when it isn't known), an
     * answer that says a mod is missing while that mod is installed gets one quiet line instead of "Install X".
     */
    private static void logLastCrash(Report report) {
        LastCrash crash = lastCrash;
        if (crash == null) return;
        try {
            String installed = crash.missingModNowInstalled(report);
            if (installed != null) {
                CheckEngine.LOGGER.info("Check Engine: a game crashed ({}) because {} was missing. Fixed since: {} is installed",
                        crash.when(), installed, installed);
                return;
            }
            Finding f = crash.main();
            // older than the launch before this one: said as what it is, and it never opens by itself
            CheckEngine.LOGGER.warn("Check Engine: " + (crash.earlier() ? "an earlier game" : "the last game")
                    + " crashed ({}): {} (how sure: {}). Fix: {}", crash.when(),
                    f.title(), crash.confidence().word(), checkengine.core.ui.CheckPackBat.reword(f.fix())); // no Check Pack.bat in this modpack: not named (0.31)
        } catch (RuntimeException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't write the last crash to the log", e);
        }
    }

    static void start() {
        // Never be the reason a pack doesn't start: anything unexpected is logged and loading goes on.
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("mod start checks")) {
            startChecks();
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: startup check failed, carrying on without it", t);
        }
    }

    private static void startChecks() {
        checkengine.core.scan.PackInfo.writeExample(FMLPaths.GAMEDIR.get());
        checkengine.core.ui.ScreenHelp.misfire(on(checkengine.core.scan.Modules.Part.MISFIRE));
        // Dev runs have no early plugin: settle whether the last session worked here (a no-op when it already ran).
        // configs an in-game Go back left for this start (normally done earlier, by the early plugin)
        checkengine.core.strip.GoBack.applyPendingConfigs(FMLPaths.GAMEDIR.get(), outputFolder());
        // Dev runs have no early plugin: this launch is written down here (changes nothing when it already was)
        checkengine.core.scan.LaunchRecord.begin(outputFolder());
        checkengine.core.scan.GoodLaunch.hookSessionEnd(outputFolder());
        // the still-alive stamp (0.28): own thread, one small file every 60 s
        checkengine.core.scan.AliveStamp.start(outputFolder());
        checkengine.core.scan.GoodLaunch.settle(FMLPaths.GAMEDIR.get(), outputFolder());
        // The game stopped suddenly (0.28): looked at once per start, in the background (it may read a log), so its
        // launch history row is there whether or not MODPACK HEALTH is opened in this game
        if (on(checkengine.core.scan.Modules.Part.MECHANIC)) {
            java.nio.file.Path game = FMLPaths.GAMEDIR.get(), ce = outputFolder();
            CompletableFuture.runAsync(() -> checkengine.core.crash.StoppedSuddenly.forTab(game, ce));
        }
        // Go back's plan reads every jar: worked out now, in the background, so screens never wait for it
        checkengine.core.strip.GoBackPlans.refresh(FMLPaths.GAMEDIR.get(), outputFolder());
        // A world rescue ran last session: the world loaded, so turn the remove-erroring setting off again.
        String rescued = checkengine.core.crash.WorldRescue.finish(outputFolder());
        if (rescued != null) CheckEngine.LOGGER.info("Check Engine: {}", rescued);
        lastCrash = CrashDoctor.checkAndStartSession(FMLPaths.GAMEDIR.get(), outputFolder());
        // A "Missing mod: X" answer waits for the scan below: X may be installed by now (0.27)
        boolean missingAnswer = lastCrash != null && Finding.MISSING_DEPENDENCY.equals(lastCrash.main().code());
        if (lastCrash != null && !missingAnswer) logLastCrash(null);
        // The early plugin already started the scan before mods loaded; dev runs don't have it, so scan here.
        CompletableFuture<Report> early = EarlyHandoff.scan();
        result = early != null ? early.thenApply(BootCheck::save) : CompletableFuture.supplyAsync(BootCheck::run);
        if (missingAnswer) {
            result.handle((r, e) -> {
                logLastCrash(r);
                return null;
            });
        }
        // A mod removed since the pack last worked: count what of it the worlds still have, while the game loads.
        // During a search too: a world opened in a round loses what the switched-off mods have in it (0.31.1).
        if (!on(checkengine.core.scan.Modules.Part.SCRAPYARD)) return; // no warning coming: don't read the worlds
        worlds = result.thenApplyAsync(r -> {
            if (r == null) {
                return java.util.List.<checkengine.core.world.SafeRemove.WorldHit>of();
            }
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.background("counting world blocks")) {
                var removed = checkengine.core.world.SafeRemove.removed(r.changes());
                var hits = checkengine.core.world.SafeRemove.check(FMLPaths.GAMEDIR.get(), removed);
                if (!hits.isEmpty()) {
                    CheckEngine.LOGGER.warn("Check Engine: worlds still use removed mods:\n{}",
                            checkengine.core.world.SafeRemove.toText(hits));
                }
                return hits;
            }
        });
    }

    /** Worlds that still use a removed mod; empty if none, or the count isn't done after a few seconds. */
    public static java.util.List<checkengine.core.world.SafeRemove.WorldHit> worldsUsingRemovedMods() {
        if (worlds == null) return java.util.List.of();
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("waiting for the world count")) {
            return worlds.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    /** The finished report, or null if the scan failed or isn't done after a few seconds. */
    public static Report get() {
        if (result == null) return null;
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("waiting for the scan")) {
            return result.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            return null;
        }
    }

    /** The report if the scan is done, else null. Never waits: for what's drawn on the game's thread. */
    public static Report ready() {
        try {
            return result == null ? null : result.getNow(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Runs {@code then} with the report once the scan is done: right away if it is, else off the game's thread. */
    public static void whenReady(java.util.function.Consumer<Report> then) {
        if (result == null) return;
        result.thenAccept(r -> {
            try {
                if (r != null) then.accept(r);
            } catch (Throwable t) {
                CheckEngine.LOGGER.warn("Check Engine: couldn't finish a step after the scan", t);
            }
        });
    }

    /** Problems and warnings (not notes): what's worth interrupting the player for. */
    public static List<Finding> worthShowing(Report report) {
        return report.findings().stream().filter(f -> f.severity() != Finding.Severity.INFO).toList();
    }

    /**
     * The game reached the title screen (or the server started). Saves the memory use and a fingerprint of the mods
     * (checkengine/last-good-launch.properties), so if the pack breaks later Check Engine can say what changed.
     */
    public static void launchSucceeded() {
        try {
            recordGoodLaunch();
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't record the launch", t);
        }
    }

    /** True when this launch got into a world without the title screen ever showing. */
    private static volatile boolean titleSkipped;

    /**
     * The launcher joined a world or server directly and the player is in: counts like the title screen (0.27).
     * Only becomes the last start that worked if the game then closes normally with no crash (settled next start).
     */
    public static void launchSucceededInWorld() {
        titleSkipped = true;
        launchSucceeded();
    }

    private static void recordGoodLaunch() {
        checkengine.core.strip.StripMine.titleSeen(outputFolder());
        recordMemory();
        // The scan is usually done long before the title screen; if not, the rest waits for it off the game's thread
        whenReady(BootCheck::recordGoodLaunch);
    }

    private static void recordGoodLaunch(Report report) {
        // During a Misfire search half the pack is switched off on purpose: that's not "the modpack that worked".
        if (checkengine.core.strip.StripMine.running(outputFolder()) != null) return;
        try {
            // Startup worked, whatever happens later (the pre-launch check reads this)
            if (titleSkipped) checkengine.core.scan.GoodLaunch.reachedWorld(outputFolder());
            else checkengine.core.scan.GoodLaunch.reachedTitle(outputFolder());
            // What changed since the last launch that worked goes in the pack journal first.
            checkengine.core.scan.PackJournal.record(outputFolder(), report.changes(),
                    lastCrash() == null);
        } catch (IOException | RuntimeException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't write the modpack journal", e);
        }
        // The mods, their jars (kept as links, so Go back can put old versions back) and the configs. Only counts as
        // the last good launch if this session doesn't crash (settled next start). Also on a launch that explains a
        // crash (0.31): the next start decides, see GoodLaunch.settle (the same mods as a crash in a world need two
        // clean starts in a world first). Reading new jars takes a moment, so not on the game's thread.
        {
            PackSnapshot snapshot = PackSnapshot.of(report.jars(), report.options());
            Thread save = new Thread(() -> {
                try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.background("saving what worked")) {
                    String note = checkengine.core.scan.GoodLaunch.save(outputFolder().getParent(),
                            outputFolder(), snapshot);
                    if (note != null) CheckEngine.LOGGER.info("Check Engine: {}", note);
                } catch (IOException | RuntimeException e) {
                    CheckEngine.LOGGER.warn("Check Engine: couldn't save the last good launch", e);
                }
                checkengine.core.scan.CostClock.save(outputFolder());
            }, "Check Engine good launch");
            save.setDaemon(true);
            save.start();
        }
        // The log noise of a launch that worked is normal for this pack: the log checks only name what's new.
        // Reading the log takes a moment in big packs, so not on the game's thread.
        Thread t = new Thread(() -> {
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.background("reading the log")) {
                checkengine.core.scan.LogBaseline.save(outputFolder(), outputFolder().getParent());
            } catch (IOException | RuntimeException e) {
                CheckEngine.LOGGER.warn("Check Engine: couldn't save the log baseline", e);
            }
        }, "Check Engine log baseline");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Saves how much memory the game really uses once loading is done (checkengine/ram.properties), so the
     * checker can recommend a real number next time. Called once, when the title screen or server is ready.
     */
    public static void recordMemory() {
        List<String> args = java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments();
        if (!RamAdvisor.usesZgc(args)) {
            measureMemory(args);
            return;
        }
        // ZGC: the clean-up holds up only the thread that asks for it, for seconds: not the game's
        Thread t = new Thread(() -> measureMemory(args), "Check Engine memory");
        t.setDaemon(true);
        t.start();
    }

    private static void measureMemory(List<String> args) {
        try (checkengine.core.scan.CostClock cost = RamAdvisor.usesZgc(args) ? checkengine.core.scan.CostClock.background("memory clean-up") : checkengine.core.scan.CostClock.holding("memory clean-up")) {
            Runtime rt = Runtime.getRuntime();
            System.gc(); // count what's really kept, not garbage waiting to be cleaned
            long used = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
            long max = rt.maxMemory() / (1024 * 1024);
            java.util.Properties p = new java.util.Properties();
            p.setProperty("used_after_load_mb", Long.toString(used));
            p.setProperty("max_mb", Long.toString(max));
            p.setProperty("mods", Integer.toString(RamAdvisor.jarCount(FMLPaths.MODSDIR.get())));
            p.setProperty("measured", java.time.LocalDateTime.now().withNano(0).toString());
            if (!RamAdvisor.explicitGcWorks(args)) p.setProperty("explicit_gc", "false");
            Files.createDirectories(outputFolder());
            try (var out = Files.newBufferedWriter(outputFolder().resolve(RamAdvisor.MEASURED_FILE),
                    StandardCharsets.UTF_8)) {
                PropertiesFile.store(p, out, "Check Engine: memory used right after loading");
            }
            CheckEngine.LOGGER.info("Check Engine: using {} MB of {} MB after loading", used, max);
        } catch (IOException | RuntimeException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't save memory use", e);
        }
    }

    private static Report run() {
        try {
            Side side = FMLEnvironment.getDist().isClient() ? Side.CLIENT : Side.SERVER;
            // Picks up CurseForge's client-only tags when the game runs from a CurseForge instance.
            ScanOptions found = PackFolder.locate(FMLPaths.GAMEDIR.get(), side).options();
            ScanOptions options = new ScanOptions(side, FMLLoader.getCurrent().getVersionInfo().mcVersion(),
                    FMLLoader.getCurrent().getVersionInfo().neoForgeVersion(), found.clientOnlyFiles(), ScanOptions.Loader.NEOFORGE);
            return save(PackScanner.scan(FMLPaths.MODSDIR.get(), options));
        } catch (IOException | RuntimeException e) {
            CheckEngine.LOGGER.error("Check Engine: boot check failed", e);
            return null;
        }
    }

    /** Writes checkengine/boot-report.txt and logs the problems. */
    private static Report save(Report scanned) {
        if (scanned == null) return null;
        Report report = checkengine.core.scan.GoodLaunch.withTrouble(scanned, outputFolder());
        try {
            Files.createDirectories(outputFolder());
            var modules = checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get());
            var aside = checkengine.core.scan.StepAside.active(FMLPaths.GAMEDIR.get(), report);
            Files.writeString(reportFile(), checkengine.core.intercept.LaunchIntercept.noFolders(FMLPaths.GAMEDIR.get(), modules.reportBlock(aside) + report.toText()), StandardCharsets.UTF_8);
            aside.forEach(a -> CheckEngine.LOGGER.info("Check Engine: stepping aside for {}", a));
            if (!modules.unknownKeys().isEmpty()) {
                CheckEngine.LOGGER.warn("Check Engine: not understood in config/{}, check the spelling: {}",
                        checkengine.core.scan.PackInfo.FILE, modules.unknownKeys());
            }
            List<Finding> shown = worthShowing(report);
            if (shown.isEmpty()) {
                CheckEngine.LOGGER.info("Check Engine: no problems found in {} jars", report.jars().size());
            } else {
                CheckEngine.LOGGER.warn("Check Engine: {}. Details: {}", Report.summary(shown), reportFile());
                for (Finding f : shown) CheckEngine.LOGGER.warn("  [{}] {}", f.severity(), f.title());
            }
        } catch (IOException | RuntimeException e) {
            CheckEngine.LOGGER.error("Check Engine: couldn't save the boot report", e);
        }
        return report;
    }
}
