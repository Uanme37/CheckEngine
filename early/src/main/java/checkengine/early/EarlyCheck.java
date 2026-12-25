package checkengine.early;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.intercept.SetupCheck;
import checkengine.core.model.Side;
import checkengine.core.scan.EarlyHandoff;
import checkengine.core.scan.Finding;
import checkengine.core.scan.IssueText;
import checkengine.core.scan.LoadBlockers;
import checkengine.core.scan.PackFolder;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.Report;
import checkengine.core.scan.RootProblem;
import checkengine.core.strip.StripMine;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs once NeoForge has found every mod, just before it checks their dependencies. If that check is going to fail,
 * Check Engine's plain-English explanation goes on NeoForge's error screen, above NeoForge's own messages.
 * It also starts the full pack scan in the background, which the in-game mod picks up later.
 */
public class EarlyCheck implements IDependencyLocator {
    static final Logger LOGGER = LoggerFactory.getLogger("Check Engine");
    static final String REPORT_FILE = "early-report.txt";

    @Override
    public int getPriority() {
        return -100; // after NeoForge's jar-in-jar locator (0), so mods packed inside other mods are counted
    }

    @Override
    public void scanMods(List<IModFile> mods, IDiscoveryPipeline pipeline) {
        try {
            // Did the last session that reached the title screen really work (no crash after)? Settle that before
            // anything compares against the last good launch.
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("early check")) {
                // The first moment of this launch (0.27): written down, and its end will be too, whatever happens next
                checkengine.core.scan.LaunchRecord.begin(FMLPaths.GAMEDIR.get().resolve("checkengine"));
                // which launcher runs this game decides which fixes may switch mods (0.31); a development game keeps them all
                checkengine.core.scan.Launcher.decide(FMLPaths.GAMEDIR.get(), !net.neoforged.fml.loading.FMLLoader.isProduction());
                // whether this modpack has Check Pack.bat: no sentence names it when it doesn't (0.31)
                checkengine.core.ui.CheckPackBat.decide(FMLPaths.GAMEDIR.get());
                checkengine.core.scan.GoodLaunch.hookSessionEnd(FMLPaths.GAMEDIR.get().resolve("checkengine"));
                // the still-alive stamp (0.28): own thread, one small file every 60 s
                checkengine.core.scan.AliveStamp.start(FMLPaths.GAMEDIR.get().resolve("checkengine"));
                checkengine.core.scan.GoodLaunch.settle(FMLPaths.GAMEDIR.get(),
                        FMLPaths.GAMEDIR.get().resolve("checkengine"));
                startPackScan();
            }
            List<LoadBlockers.Blocker> rules;
            LaunchIntercept.Message repeat;
            Path folder = FMLPaths.GAMEDIR.get().resolve("checkengine");
            // the game isn't running yet: the window takes the player's language from the game's settings file
            checkengine.core.text.Lang.use(checkengine.core.text.Lang.languageFromOptions(FMLPaths.GAMEDIR.get()));
            Path report = folder.resolve(REPORT_FILE);
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("early check")) {
                rules = DependencyRules.check(mods, () -> {
                    Report scan = waitForScan();
                    return scan == null ? null : scan.jars();
                });
                repeat = LaunchIntercept.repeatCrash(FMLPaths.GAMEDIR.get(), folder, snapshot(mods));
            }
            // a search whose last round crashed before the title screen: go on or stop, before the loader has its say (0.31.4)
            if (repeat != null && repeat.level() == LaunchIntercept.Level.ROUND) {
                intercept(repeat, folder);
                repeat = null;
            }
            if (rules.isEmpty()) {
                // only what was checked (0.27): the loader's own requirement rules, not the mods' code
                LOGGER.info("Check Engine: {} mod files, requirements checked: no mod is missing and no version is refused", mods.size());
                Files.deleteIfExists(report);
                if (repeat != null) intercept(repeat, folder); // the last launch crashed and nothing changed: it will again
                else settings(folder, 21);
                return;
            }
            // The pack is failing anyway, so wait for the full scan: it shows why a mod looks missing (a Fabric
            // build, a broken download...), and its warnings go under the problems as clues.
            Report scan = waitForScan();
            List<RootProblem> problems = LoadBlockers.analyze(rules, DependencyRules.coreMods(mods),
                    scan == null ? List.of() : scan.jars(), FMLPaths.MODSDIR.get());
            if (scan != null && scan.changes() != null) problems = scan.changes().annotate(problems);
            List<Finding> roots = problems.stream().map(RootProblem::toFinding).toList();
            LOGGER.error("Check Engine: {} root problem(s) will stop this modpack from loading. Details: {}",
                    roots.size(), report);
            if (StripMine.running(folder) != null) {
                // A Misfire round: mods are off on purpose, so advice about them would only mislead.
                pipeline.addIssue(ModLoadingIssue.error("{0}", IssueText.findRound()));
                save(report, roots);
                return;
            }
            roots.forEach(f -> LOGGER.error("  {}", f.title()));
            // Ignition off: the loader's own error screen only, nothing from Check Engine on it
            if (!checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get()).on(checkengine.core.scan.Modules.Part.IGNITION)) {
                save(report, roots);
                return;
            }
            // "{0}" isn't in NeoForge's language file, so the screen shows the argument as is.
            for (String text : IssueText.problems(problems, scan == null ? null : scan.changes())) pipeline.addIssue(ModLoadingIssue.error("{0}", text));
            var pack = checkengine.core.scan.PackInfo.load(FMLPaths.GAMEDIR.get());
            for (Finding f : pack.visible(IssueText.clues(scan, problems))) {
                pipeline.addIssue(ModLoadingIssue.warning("{0}", IssueText.clue(f)));
            }
            save(report, roots);
            intercept(LaunchIntercept.willFail(problems, scan == null ? null : scan.changes(), report), folder);
        } catch (Throwable t) {
            // Never be the reason a pack doesn't start.
            LOGGER.error("Check Engine: early check failed", t);
        }
    }

    /**
     * Pre-Launch Failure Intercept: on a player's game, show the Check Engine window now, before the loading screen.
     * Quit closes the game right away instead of waiting for the whole pack to load just to see the error.
     */
    /** One line saying which letters the window used and why (the game's own, or system letters). */
    private static void logLetters() {
        String letters = LaunchIntercept.windowLetters();
        if (letters != null) LOGGER.info("Check Engine: window letters: {}", letters);
    }

    private static void intercept(LaunchIntercept.Message message, Path folder) {
        if (message == null || FMLLoader.getDist() != Dist.CLIENT || !LaunchIntercept.enabled(folder, message)) return;
        if (!LaunchIntercept.shows(message, FMLPaths.GAMEDIR.get())) return;
        LOGGER.warn("Check Engine: {}", message.toText().replace('\n', ' '));
        LaunchIntercept.Choice choice = LaunchIntercept.ask(message, FMLPaths.GAMEDIR.get());
        logLetters();
        String stoodOpen = LaunchIntercept.windowLine();
        if (stoodOpen != null) LOGGER.info("Check Engine: {}", stoodOpen);
        if (choice == LaunchIntercept.Choice.QUIT) {
            LOGGER.info("Check Engine: {}", LaunchIntercept.quitLine());
            System.exit(0);
        }
    }

    /** Launcher settings that will hurt this pack (too little memory, a much newer Java): a blue window. */
    private static void settings(Path folder, int expectedJava) {
        if (FMLLoader.getDist() != Dist.CLIENT || !LaunchIntercept.enabled(folder)) return;
        if (!checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get()).on(checkengine.core.scan.Modules.Part.IGNITION)) return;
        SetupCheck.Warning w = SetupCheck.first(FMLPaths.GAMEDIR.get(), folder, expectedJava);
        if (w == null) return;
        // Quiet mode: the pack maker switched the memory and Java windows off
        if (checkengine.core.scan.PackInfo.load(FMLPaths.GAMEDIR.get()).hidesScreen("settings")) {
            LOGGER.warn("Check Engine (not shown, quiet mode): {}", w.toText());
            return;
        }
        LOGGER.warn("Check Engine: {}", w.toText());
        LaunchIntercept.Choice choice = LaunchIntercept.askSetting(w, folder);
        logLetters();
        String stoodOpen = LaunchIntercept.windowLine();
        if (stoodOpen != null) LOGGER.info("Check Engine: {}", stoodOpen);
        if (choice == LaunchIntercept.Choice.QUIT) {
            LOGGER.info("Check Engine: {}", LaunchIntercept.quitLine());
            System.exit(0);
        }
    }

    /** The mods NeoForge found, for "did anything change since the last launch?". */
    private static PackSnapshot snapshot(List<IModFile> mods) {
        Map<String, PackSnapshot.Entry> out = new TreeMap<>();
        for (IModFile file : mods) {
            for (IModInfo m : file.getModInfos()) {
                out.put(m.getModId(), new PackSnapshot.Entry(m.getDisplayName(), m.getVersion().toString(),
                        file.getFileName()));
            }
        }
        return new PackSnapshot(LocalDateTime.now().withNano(0).toString(), null, null, out);
    }

    private static Report waitForScan() {
        try {
            return EarlyHandoff.scan().get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            return null;
        }
    }

    private static void save(Path report, List<Finding> blockers) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("Check Engine: why this modpack didn't start (" + LocalDateTime.now().withNano(0) + ")");
        for (Finding f : blockers) {
            lines.add("");
            lines.add("PROBLEM: " + f.title());
            lines.add(f.detail());
            lines.add("FIX: " + f.fix());
        }
        Files.createDirectories(report.getParent());
        Files.writeString(report, LaunchIntercept.noFolders(report.toAbsolutePath().getParent().getParent(),
                String.join("\n", lines) + "\n"), StandardCharsets.UTF_8);
    }

    /** The same scan the in-game popup and Check Pack.bat use, started now so it's ready by the title screen. */
    private static void startPackScan() {
        EarlyHandoff.offer(CompletableFuture.supplyAsync(() -> {
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.background("mods folder scan")) {
                Side side = FMLLoader.getDist() == Dist.CLIENT ? Side.CLIENT : Side.SERVER;
                Path game = FMLPaths.GAMEDIR.get();
                ScanOptions found = PackFolder.locate(game, side).options();
                ScanOptions options = new ScanOptions(side, FMLLoader.versionInfo().mcVersion(),
                        FMLLoader.versionInfo().neoForgeVersion(), found.clientOnlyFiles(),
                        ScanOptions.Loader.NEOFORGE);
                return PackScanner.scan(FMLPaths.MODSDIR.get(), options);
            } catch (IOException | RuntimeException e) {
                LOGGER.error("Check Engine: modpack scan failed", e);
                return null;
            }
        }));
        EarlyHandoff.scan().thenAccept(EarlyCheck::sayReady);
    }

    /** One line in the log after mods changed: Go back is ready (0.30). Not on the loading screen: it faded too fast to read. */
    private static void sayReady(Report scan) {
        try {
            if (scan == null || FMLLoader.getDist() != Dist.CLIENT) return;
            Path game = FMLPaths.GAMEDIR.get(), folder = game.resolve("checkengine");
            if (StripMine.running(folder) != null || !checkengine.core.scan.Modules.load(game).on(checkengine.core.scan.Modules.Part.IGNITION)) return;
            String line = checkengine.core.strip.GoBack.readyLine(game, folder, scan.changes());
            if (line == null) return;
            LOGGER.info("Check Engine: {}", line);
        } catch (Throwable t) {
            LOGGER.warn("Check Engine: couldn't say whether Go back is ready", t);
        }
    }
}
