package checkengine.early;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.intercept.SetupCheck;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.EarlyHandoff;
import checkengine.core.scan.Finding;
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
import java.util.function.Consumer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.ModDirTransformerDiscoverer;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.locating.IDependencyLocator;
import net.minecraftforge.forgespi.locating.IModFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs once Forge has found every mod, just before it checks their dependencies. If Check Engine thinks that check
 * will fail, it shows its warning window and the player decides: quit and fix it, or load anyway. Check Engine never
 * stops loading by itself on Forge: if it's wrong, the modpack still starts; if it's right, Forge's own check stops
 * the game. It also starts the full modpack scan for the in-game mod.
 */
public class EarlyCheck implements IDependencyLocator {
    static final Logger LOGGER = LoggerFactory.getLogger("Check Engine");
    static final String REPORT_FILE = "early-report.txt";

    @Override
    public List<IModFile> scanMods(Iterable<IModFile> mods) {
        try {
            check(mods);
        } catch (Throwable t) {
            // Never be the reason a modpack doesn't start.
            LOGGER.error("Check Engine: early check failed", t);
        }
        // Never throw Forge's loading error from here: a false alarm would stop a modpack that works.
        return List.of();
    }

    private static void check(Iterable<IModFile> mods) throws IOException {
        // Did the last session that reached the title screen really work (no crash after)? Settle that before
        // anything compares against the last good launch.
        Path folder = FMLPaths.GAMEDIR.get().resolve("checkengine");
        // the game isn't running yet: the window takes the player's language from the game's settings file
        checkengine.core.text.Lang.use(checkengine.core.text.Lang.languageFromOptions(FMLPaths.GAMEDIR.get()));
        Path report = folder.resolve(REPORT_FILE);
        LaunchIntercept.Message repeat;
        List<LoadBlockers.Blocker> rules;
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("early check")) {
            // The first moment of this launch (0.27): written down, and its end will be too, whatever happens next
            checkengine.core.scan.LaunchRecord.begin(FMLPaths.GAMEDIR.get().resolve("checkengine"));
            // which launcher runs this game decides which fixes may switch mods (0.31); a development game keeps them all
            checkengine.core.scan.Launcher.decide(FMLPaths.GAMEDIR.get(), !net.minecraftforge.fml.loading.FMLLoader.isProduction());
            // whether this modpack has Check Pack.bat: no sentence names it when it doesn't (0.31)
            checkengine.core.ui.CheckPackBat.decide(FMLPaths.GAMEDIR.get());
            checkengine.core.scan.GoodLaunch.hookSessionEnd(FMLPaths.GAMEDIR.get().resolve("checkengine"));
            // the still-alive stamp (0.28): own thread, one small file every 60 s
            checkengine.core.scan.AliveStamp.start(FMLPaths.GAMEDIR.get().resolve("checkengine"));
            checkengine.core.scan.GoodLaunch.settle(FMLPaths.GAMEDIR.get(),
                    FMLPaths.GAMEDIR.get().resolve("checkengine"));
            startPackScan();
            repeat = LaunchIntercept.repeatCrash(FMLPaths.GAMEDIR.get(), folder, snapshot(mods));
            rules = DependencyRules.check(mods, Map.of());
        }
        // a search whose last round crashed before the title screen: go on or stop, before the loader has its say (0.31.4)
        if (repeat != null && repeat.level() == LaunchIntercept.Level.ROUND) {
            intercept(repeat, folder);
            repeat = null;
        }
        Report scan = null;
        if (!rules.isEmpty()) {
            // Forge may not have added the mods packed inside other jars yet: count them too before saying anything.
            // Only the jars have to be read for that, not the whole scan (0.31.3).
            List<ModJar> jars = waitForJars();
            if (jars == null) {
                // Without the scan, mods packed inside other jars (Kotlin for Forge, Puzzles Access API...) look
                // missing. Not sure means not saying "won't start": never be the reason a pack doesn't load.
                LOGGER.warn("Check Engine: the mods folder scan didn't finish in time, so possible problems are only logged: {}",
                        rules.stream().map(LoadBlockers.Blocker::toString).toList());
                if (repeat != null) intercept(repeat, folder);
                else settings(folder, 17);
                return;
            }
            rules = DependencyRules.check(mods, checkengine.core.scan.PackedIn.versions(
                    jars.stream().flatMap(j -> j.nestedMods().stream()).toList()));
            // something will really stop the game: the whole scan says what to do about it
            if (!rules.isEmpty()) scan = waitForScan();
        }
        if (rules.isEmpty()) {
            // only what was checked (0.27): Forge's own requirement rules, not the mods' code
            LOGGER.info("Check Engine: requirements checked: no mod is missing and no version is refused");
            Files.deleteIfExists(report);
            if (repeat != null) intercept(repeat, folder); // the last launch crashed and nothing changed: it will again
            else settings(folder, 17);
            return;
        }
        List<RootProblem> problems = LoadBlockers.analyze(rules, DependencyRules.coreMods(mods),
                scan == null ? List.of() : scan.jars(), FMLPaths.MODSDIR.get());
        if (scan != null && scan.changes() != null) problems = scan.changes().annotate(problems);
        List<Finding> roots = problems.stream().map(RootProblem::toFinding).toList();
        LOGGER.error("Check Engine: {} root problem(s) will stop this modpack from loading. Details: {}", roots.size(),
                report);
        roots.forEach(f -> LOGGER.error("  {}", f.title()));
        save(report, roots);
        if (otherPluginsMayAddMods()) {
            // Another mod in the mods folder can add mods of its own after this check, so Forge might still be fine.
            LOGGER.warn("Check Engine: other mod-finding plugins are installed, so this is only logged");
            return;
        }
        if (StripMine.running(folder) != null) {
            // A Misfire round: mods are off on purpose, so advice about them would only mislead. Forge decides.
            LOGGER.warn("Check Engine: Find the Bad Mod test round, some mods are switched off on purpose");
            return;
        }
        // Ignition off: nothing from Check Engine. Forge's own check stops the game by itself.
        if (!checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get()).on(checkengine.core.scan.Modules.Part.IGNITION)) return;
        // The warning window: Quit closes the game, Load anyway lets Forge's own check decide.
        intercept(LaunchIntercept.willFail(problems, scan == null ? null : scan.changes(), report), folder);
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

    /** The mods Forge found, for "did anything change since the last launch?". */
    private static PackSnapshot snapshot(Iterable<IModFile> mods) {
        Map<String, PackSnapshot.Entry> out = new TreeMap<>();
        for (IModFile file : mods) {
            if (file.getModFileInfo() == null) continue;
            for (IModInfo m : file.getModInfos()) {
                out.put(m.getModId(), new PackSnapshot.Entry(m.getDisplayName(), m.getVersion().toString(),
                        file.getFileName()));
            }
        }
        return new PackSnapshot(LocalDateTime.now().withNano(0).toString(), null, null, out);
    }

    /** Service jars in the mods folder other than this one (e.g. Sinytra Connector) can add mods after we run. */
    private static boolean otherPluginsMayAddMods() {
        List<Path> others = ModDirTransformerDiscoverer.allExcluded().stream().filter(p -> !isCheckEngine(p)).toList();
        // A plugin jar known to add no mod but itself can't make "X is missing" wrong: it no longer silences the
        // window (0.27). One nobody checked still does, and so does Sinytra Connector (it is not on that list).
        List<Path> mayAdd = others.stream().filter(p -> !checkengine.core.scan.PluginJars.addsNoOtherMods(p)).toList();
        if (!others.isEmpty()) {
            LOGGER.info("Check Engine: other plugin jars: {} (may add mods: {})",
                    others.stream().map(p -> String.valueOf(p.getFileName())).toList(),
                    mayAdd.stream().map(p -> String.valueOf(p.getFileName())).toList());
        }
        return !mayAdd.isEmpty();
    }

    /** True for this jar (any copy or version of it). */
    private static boolean isCheckEngine(Path jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            // The packed-in mod jar has the same path in every version, also from before the package rename.
            return zip.getEntry(EarlyCheck.class.getName().replace('.', '/') + ".class") != null
                    || zip.getEntry("META-INF/jarjar/checkengine-mod.jar") != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Every jar of the mods folder as Check Engine read it: the first part of the scan. */
    private static final CompletableFuture<List<ModJar>> JARS = new CompletableFuture<>();

    private static List<ModJar> waitForJars() {
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("waiting for the packed-in mods")) {
            return JARS.get(30, TimeUnit.SECONDS); // a big pack on a busy disk can take a while
        } catch (Exception e) {
            return null;
        }
    }

    private static Report waitForScan() {
        try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.holding("waiting for the mods folder scan")) {
            return EarlyHandoff.scan().get(30, TimeUnit.SECONDS); // a big pack on a busy disk can take a while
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
        if (EarlyHandoff.scan() != null) {
            EarlyHandoff.scan().thenAccept(r -> JARS.complete(r == null ? null : r.jars()));
            return;
        }
        EarlyHandoff.offer(CompletableFuture.supplyAsync(() -> {
            try (checkengine.core.scan.CostClock cost = checkengine.core.scan.CostClock.background("mods folder scan")) {
                Side side = FMLLoader.getDist() == Dist.CLIENT ? Side.CLIENT : Side.SERVER;
                ScanOptions found = PackFolder.locate(FMLPaths.GAMEDIR.get(), side).options();
                ScanOptions options = new ScanOptions(side, FMLLoader.versionInfo().mcVersion(),
                        FMLLoader.versionInfo().forgeVersion(), found.clientOnlyFiles(), ScanOptions.Loader.FORGE);
                return PackScanner.scan(FMLPaths.MODSDIR.get(), options, JARS::complete);
            } catch (IOException | RuntimeException e) {
                LOGGER.error("Check Engine: modpack scan failed", e);
                return null;
            } finally {
                JARS.complete(null); // the scan stopped before it got to them: nobody waits for nothing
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

    @Override
    public String name() {
        return "checkengine";
    }

    @Override
    public void scanFile(IModFile file, Consumer<Path> pathConsumer) {
        // finds no mods of its own
    }

    @Override
    public void initArguments(Map<String, ?> arguments) {
    }

    @Override
    public boolean isValid(IModFile modFile) {
        return true;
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
}
