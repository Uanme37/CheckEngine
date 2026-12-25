package checkengine.client;

import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.StartupTimer;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.scan.Finding;
import checkengine.core.scan.Report;
import checkengine.core.strip.StripMine;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.ModMismatchDisconnectedScreen;

@EventBusSubscriber(modid = CheckEngine.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    /** True once the player closed the warning screen (or there was nothing to show). */
    static boolean done;
    /** True once this launch's screens were worked out (the title can open again behind them). */
    private static boolean chainBuilt;
    private static boolean memoryRecorded;
    private static boolean crashShown;
    /** True once the launcher's direct join got into a world before any title screen showed. */
    private static boolean joinedDirectly;
    private static boolean crashSeen;
    private static boolean openReport;
    /** The kick screen already explained (each one only once). */
    private static Screen joinExplained;

    /** True while the player goes from our page about the datapack errors to the game's own. */
    private static boolean datapackExplained;

    private ClientEvents() {}

    static {
        CeLook.apply(); // Check Engine's name, lamp and help link on the shared screens
    }

    /** The first time the title screen opens, show the boot check's problems in front of it. */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        // Never be the reason the game crashes: anything unexpected is logged and the game goes on as normal.
        try {
            opening(event);
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't show its screen, carrying on without it", t);
        }
    }

    /** The launcher joined a world or server directly and the player is in: that start worked (0.27). */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        try {
            checkengine.core.scan.WorldSteps.joined(BootCheck.outputFolder()); // every join (0.28)
            if (memoryRecorded || joinedDirectly) return; // a normal start: the title screen already said so
            joinedDirectly = true;
            BootCheck.launchSucceededInWorld();
            watchMainThread();
            StartupTimer.finish(false, false);
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't record the launch", t);
        }
    }

    // ---- 0.28: where the game is, for the launch record (world on every join, title on leaving, saving) ----

    /** Leaving a world or server. */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        try {
            if (event.getPlayer() == null) return; // sent with no player when nothing was joined
            checkengine.core.scan.WorldSteps.left(BootCheck.outputFolder());
        } catch (Throwable t) {
            // never the reason the game stops
        }
    }

    /** The game's own world starts closing: its last save. */
    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        try {
            checkengine.core.scan.WorldSteps.closingSave(BootCheck.outputFolder());
        } catch (Throwable t) {
            // never the reason the game stops
        }
    }

    /** The game's own world is closed and saved. */
    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        try {
            checkengine.core.scan.WorldSteps.serverStopped(BootCheck.outputFolder());
        } catch (Throwable t) {
            // never the reason the game stops
        }
    }

    /** The game's own world starts opening: the main thread is busy until the player is in. */
    @SubscribeEvent
    public static void onServerAboutToStart(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) {
        try {
            checkengine.core.scan.WorldSteps.worldOpens(BootCheck.outputFolder());
        } catch (Throwable t) {
            // never the reason the game stops
        }
    }

    /** The game is in: from now on the still-alive thread also asks the main thread once a minute (0.28). */
    private static void watchMainThread() {
        checkengine.core.scan.AliveStamp.withMainThread(BootCheck.outputFolder(), job -> Minecraft.getInstance().execute(job));
    }

    /**
     * A screen that only shows while a world or server is being joined. Before any title screen, it means the
     * launcher joined directly. Not "any screen": 26.1 opens a loading message before the title screen.
     */
    private static boolean joining(Screen screen) {
        return screen instanceof net.minecraft.client.gui.screens.ConnectScreen
                || screen instanceof net.minecraft.client.gui.screens.LevelLoadingScreen;
    }

    private static void opening(ScreenEvent.Opening event) {
        // Joining a server: Check Engine stays out of the way while the game connects (0.30.1). The progress screen and
        // the "Connecting" screen are handled first and alone, before any other check: on Forge 1.20.1, running the
        // checks below on these two screens made direct joins hang at "Timed out" far more often (2026-12-18 join tests).
        Screen opens = event.getNewScreen();
        if (opens instanceof net.minecraft.client.gui.screens.ProgressScreen) return;
        if (opens instanceof net.minecraft.client.gui.screens.ConnectScreen) {
            checkengine.core.scan.WorldSteps.joiningServer(); // busy on purpose until the player is in (0.28)
            if (StartupTimer.loaded()) StartupTimer.finish(false, false);
            return;
        }
        // During a Misfire round, the loader's warnings screen only lists what the test switched off.
        if (StripMineScreens.skipWarnings(event.getNewScreen())) {
            event.setCanceled(true);
            return;
        }
        // Kicked for a mod mismatch: say which mods, once (the Details button opens NeoForge's own screen).
        if (event.getNewScreen() instanceof ModMismatchDisconnectedScreen mismatch
                && !(event.getCurrentScreen() instanceof JoinMismatchScreen) && BootCheck.on(checkengine.core.scan.Modules.Part.PIT_PASS)) {
            Screen ours = JoinMismatchScreen.replace(mismatch);
            if (ours != null) event.setNewScreen(ours);
            return;
        }
        // "Errors in currently selected datapacks": the log names what the game's own screen doesn't (0.30)
        if (event.getNewScreen() instanceof net.minecraft.client.gui.screens.DatapackLoadFailureScreen games
                && !datapackExplained && BootCheck.on(checkengine.core.scan.Modules.Part.MECHANIC)) {
            Screen ours = DatapackFailScreen.before(games);
            if (ours != null) {
                datapackExplained = true; // Continue opens the game's own screen: not ours again
                event.setNewScreen(ours);
            }
            return;
        }
        if (event.getNewScreen() instanceof TitleScreen
                || event.getNewScreen() instanceof net.minecraft.client.gui.screens.worldselection.SelectWorldScreen) datapackExplained = false;
        // The launcher joined a server or world directly: no title screen ever opens, so the start clock stops at the
        // first joining screen after every mod has loaded (0.27). A normal start stops it at the title screen just below.
        if (joining(event.getNewScreen())) {
            checkengine.core.scan.WorldSteps.joining(); // busy on purpose until the player is in (0.28)
            if (StartupTimer.loaded()) StartupTimer.finish(false, false);
        }
        // A server join that never got in is over once the title screen or the server list is back (0.31)
        if (event.getNewScreen() instanceof TitleScreen
                || event.getNewScreen() instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen) {
            checkengine.core.scan.WorldSteps.backAtTitle(BootCheck.outputFolder());
        }
        if (!(event.getNewScreen() instanceof TitleScreen title)) return;
        watchMainThread(); // does nothing the second time
        // Misfire: each round's result, or the answer, goes in front of everything else. 26.1 can open the title
        // screen again while ours is waiting for an answer: keep ours.
        if (StripMineScreens.open && event.getCurrentScreen() == StripMineScreens.showing) {
            event.setNewScreen(event.getCurrentScreen());
            return;
        }
        Screen strip = StripMineScreens.onTitle(title, event.getCurrentScreen());
        if (strip != null) {
            if (!memoryRecorded) {
                memoryRecorded = true;
                if (!joinedDirectly) BootCheck.launchSucceeded();
                StartupTimer.finish(false);
            }
            event.setNewScreen(strip);
            return;
        }
        if (StripMine.running(BootCheck.outputFolder()) != null) return;
        if (done) return;
        CheckEngine.LOGGER.debug("Check Engine: title screen opening over {}", event.getCurrentScreen());
        if (!memoryRecorded) {
            memoryRecorded = true;
            if (!joinedDirectly) BootCheck.launchSucceeded();
            StartupTimer.finish(false);
        }
        // 26.1 can open the title screen more than once while starting up, so keep showing ours until it's closed.
        if (event.getCurrentScreen() instanceof BootWarningScreen || event.getCurrentScreen() instanceof CrashDoctorScreen
                || (event.getCurrentScreen() != null && (event.getCurrentScreen() == PackUpdatedScreen.showing
                        || event.getCurrentScreen() == SafeRemoveScreen.showing
                        || event.getCurrentScreen() == DowngradeScreen.showing))) {
            event.setNewScreen(event.getCurrentScreen());
            return;
        }
        // Work the screens out once per launch, like 1.21.1 and Forge (2026-12-02): when the last of ours (the backup or
        // worlds screen) opens the title, running again showed WARNINGS with the "went back" warning the backup screen had
        // already shown.
        if (chainBuilt) return;
        chainBuilt = true;
        Report report = BootCheck.get();
        fixedToast(report);
        // Quiet mode: the pack maker can hide warnings players don't need
        List<Finding> findings = report == null ? List.of() : checkengine.core.scan.PackInfo.load(
                BootCheck.outputFolder().getParent()).visible(BootCheck.worthShowing(report)).stream()
                    // the backup screen already says a mod went back a version: don't say it twice
                    .filter(f -> !(f.code().equals(checkengine.core.scan.Changes.DOWNGRADE_CODE)
                            && BootCheck.on(checkengine.core.scan.Modules.Part.SCRAPYARD) && DowngradeScreen.willShow(report.changes()))).toList();
        // the player's own choices: warnings they said "Got it" to, or warnings off altogether
        findings = checkengine.core.scan.Quiet.toShow(BootCheck.outputFolder(), findings);
        Screen next = title;
        if (!findings.isEmpty() && BootCheck.on(checkengine.core.scan.Modules.Part.IGNITION)) next = new BootWarningScreen(title, findings);
        // Mechanic first: if the last game crashed, that's what the player wants to know about (shown once).
        LastCrash crash = BootCheck.crashToOpen();
        // A world still uses a mod that's gone: say what it loses before it's opened.
        if (crash == null && report != null) {
            Screen worlds = BootCheck.on(checkengine.core.scan.Modules.Part.SCRAPYARD)
                    ? SafeRemoveScreen.of(next, BootCheck.worldsUsingRemovedMods(), report.changes()) : null;
            if (worlds != null) next = worlds;
        }
        // A mod went back to an older version: offer a backup of the worlds played last before one is opened.
        if (crash == null && report != null) {
            Screen down = BootCheck.on(checkengine.core.scan.Modules.Part.SCRAPYARD) ? DowngradeScreen.of(next, report.changes()) : null;
            if (down != null) next = down;
        }
        // After a pack update, once: what's new, updated and gone. Shown FIRST, before the backup and worlds screens (
        // 2026-12-01): those can quit the game, and the player should know what changed before deciding.
        // Not for a player who only wants to hear from Check Engine when something breaks.
        if (crash == null && report != null && !checkengine.core.scan.Quiet.onlyWhenItBreaks(BootCheck.outputFolder())) {
            Screen updated = BootCheck.on(checkengine.core.scan.Modules.Part.PIT_CREW) ? PackUpdatedScreen.of(next, report.changes()) : null;
            if (updated != null) next = updated;
        }
        // A kick (Invalid player data) last session that the kick screen didn't explain
        if (crash == null) {
            Screen join = BootCheck.on(checkengine.core.scan.Modules.Part.PIT_PASS) ? JoinFailScreen.lastSession(next) : null;
            if (join != null) next = join;
        }
        if (crash != null && !crashShown) {
            crashShown = true;
            next = crashScreen(next, crash, report);
        }
        if (next == title) {
            done = true;
            return;
        }
        event.setNewScreen(next);
    }

    /**
     * Backup for Mechanic: in some big packs another mod puts the plain title screen back over ours before it's
     * seen. If the title screen gets drawn while an unseen crash is waiting, open Mechanic on top of it.
     */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        try {
            // Pit Stop button on the title screen (beside Accessibility / Language)
            TitleButtons.init(event.getScreen(), event.getListenersList(), event::addListener,
                    BootCheck.crashToOpen() != null && !crashSeen);
            explainJoinKick(event);
            // Another mod (FancyMenu...) put the title screen over our backup screen before it was answered: back on top
            // (the one in front: the update screen, then the backup screen, then the worlds screen; each is null once answered)
            Screen front = PackUpdatedScreen.showing != null ? PackUpdatedScreen.showing
                    : DowngradeScreen.showing != null ? DowngradeScreen.showing : SafeRemoveScreen.showing;
            if (event.getScreen() instanceof TitleScreen && front != null
                    && Minecraft.getInstance().screen != front && downgradeReopens++ < 3) {
                Screen ours = front;
                CheckEngine.LOGGER.info("Check Engine: the title screen covered its startup screen, opening it again");
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(ours));
                return;
            }
            if (event.getScreen() instanceof CrashDoctorScreen) {
                crashSeen = true;
                return;
            }
            if (!(event.getScreen() instanceof TitleScreen title) || crashSeen || done) return;
            LastCrash crash = BootCheck.crashToOpen();
            if (crash == null || StripMine.running(BootCheck.outputFolder()) != null) return;
            crashSeen = true;
            crashShown = true;
            Report report = BootCheck.get();
            CheckEngine.LOGGER.info("Check Engine: the title screen covered Crash Help, opening it again");
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(
                    crashScreen(title, crash, report)));
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't show its screen, carrying on without it", t);
        }
    }

    /** Kicked with "Invalid player data": open the explanation over the kick screen, once. */
    private static void explainJoinKick(ScreenEvent.Init.Post event) {
        Screen s = event.getScreen();
        if (!(s instanceof net.minecraft.client.gui.screens.DisconnectedScreen) || s == joinExplained) return;
        if (!BootCheck.on(checkengine.core.scan.Modules.Part.PIT_PASS)) return;
        String reason = net.minecraft.client.resources.language.I18n.get("multiplayer.disconnect.invalid_player_data");
        // everything written on the kick screen: the reason is one of its text widgets
        StringBuilder said = new StringBuilder();
        for (var l : event.getListenersList()) {
            if (l instanceof net.minecraft.client.gui.components.AbstractWidget w) said.append(w.getMessage().getString()).append('\n');
        }
        if (said.indexOf(reason) < 0) {
            // not "Invalid player data": one of the two kick reasons mods cause (0.30), or nothing of ours
            Screen kick = JoinFailScreen.kick(s, said.toString());
            if (kick == null) return;
            joinExplained = s;
            CheckEngine.LOGGER.info("Check Engine: kicked for a reason mods cause, explaining it");
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(kick));
            return;
        }
        joinExplained = s;
        CheckEngine.LOGGER.info("Check Engine: kicked with Invalid player data, explaining it");
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(JoinFailScreen.of(s, true)));
    }

    private static boolean fixedChecked;
    private static int downgradeReopens;

    /**
     * Mechanic for the last crash. A crash from before Check Engine was installed whose mod is gone or a new version
     * since then gets a toast instead ("Looks fixed" / "Might be fixed"), and the game goes on to {@code next}.
     */
    private static Screen crashScreen(Screen next, LastCrash crash, Report report) {
        // "X is missing" while X is installed now: the answer is out of date. One quiet line, no screen (0.27).
        String installed = crash.missingModNowInstalled(report);
        if (installed != null) {
            crashSeen = true;
            return afterCrash(next, report);
        }
        if (crash.beforeInstall()) {
            String[] toast = crash.sinceToast(crash.since(report), checkengine.core.scan.ModNames.of(report));
            if (toast != null) {
                crashSeen = true; // the backup check on the title screen mustn't show it again
                CheckEngine.LOGGER.info("{}: {}", toast[0], toast[1]);
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().getToastManager().addToast(CeToast.fixed(toast[1])));
                return afterCrash(next, report);
            }
        }
        return new CrashDoctorScreen(() -> afterCrash(next, report), report == null ? crash : crash.withChanges(report.changes()));
    }

    /**
     * What waits behind Crash Help: the backup screen, then the worlds screen, then {@code next} (2026-12-01; the
     * update screen stays skipped). Worked out when the player leaves Crash Help, so a Go back, Put it back or Rescue
     * world done there never leaves a screen that is no longer true: those change the mods, and the next start checks again.
     */
    private static Screen afterCrash(Screen next, Report report) {
        if (report == null || !BootCheck.on(checkengine.core.scan.Modules.Part.SCRAPYARD)) return next;
        java.nio.file.Path ce = BootCheck.outputFolder(), game = ce.getParent();
        long started = ProcessHandle.current().info().startInstant().map(java.time.Instant::toEpochMilli).orElse(0L);
        Screen worlds = SafeRemoveScreen.of(next, checkengine.core.world.AfterCrash.worlds(game, ce, started, report.changes(),
                BootCheck.worldsUsingRemovedMods()), report.changes());
        if (worlds != null) next = worlds;
        checkengine.core.scan.Changes down = checkengine.core.world.AfterCrash.downgrades(game, ce, started, report.changes());
        Screen backup = down == null ? null : DowngradeScreen.of(next, down);
        return backup != null ? backup : next;
    }

    /** Mods > Check Engine > Config opens the player's warnings switch. Called on the player's side only. */
    public static void configScreen(net.neoforged.fml.ModContainer container) {
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (net.neoforged.neoforge.client.gui.IConfigScreenFactory) (c, parent) -> WarningsScreen.of(parent));
    }

    /** "Fixed!": a problem or warning from the last launch is gone. Once per launch, never during Misfire. */
    private static void fixedToast(Report report) {
        if (fixedChecked || report == null || StripMine.running(BootCheck.outputFolder()) != null) return;
        fixedChecked = true;
        try {
            checkengine.core.scan.WarningLog.update(BootCheck.outputFolder(),
                    checkengine.core.scan.PackInfo.load(BootCheck.outputFolder().getParent())
                            .visible(BootCheck.worthShowing(report)),
                    java.time.LocalDateTime.now().withSecond(0).withNano(0).toString());
        } catch (java.io.IOException | RuntimeException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't update the warning log", e);
        }
        String slower = TitleButtons.slowerNotice();
        if (slower != null) CheckEngine.LOGGER.info("Check Engine: {}", slower);
        // only what players could see: a hidden warning going away is no news to them
        java.util.List<String> fixed = checkengine.core.scan.FixedProblems.update(BootCheck.outputFolder(),
                checkengine.core.scan.PackInfo.load(BootCheck.outputFolder().getParent())
                        .visible(BootCheck.worthShowing(report)));
        if (!fixed.isEmpty()) CheckEngine.LOGGER.info("Check Engine: fixed since last launch: {}", fixed);
        if (checkengine.core.scan.Quiet.onlyWhenItBreaks(BootCheck.outputFolder())) fixed = java.util.List.of();
        // One toast for both, wrapping long text, so nothing is cut off and two toasts don't stack over the logo
        // names for reading only: what is saved keeps the IDs
        fixed = fixed.stream().map(checkengine.core.scan.ModNames.of(report)::title).toList();
        java.util.List<checkengine.core.scan.StartNotice.Line> toast = checkengine.core.scan.StartNotice.lines(fixed, slower);
        if (toast.isEmpty()) return;
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().getToastManager().addToast(
                new CeToast(toast)));
    }

    /** Draws the Pit Stop button's lamp, start time and "!" over the plain button. */
    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        try {
            TitleButtons.render(event.getScreen(), event.getGuiGraphics());
        } catch (Throwable t) {
            // the button still works without its drawing
        }
    }

    /** "Open report" in the scan's chat line runs this; the screen opens on the next tick, after chat closes. */
    @SubscribeEvent
    public static void onClientCommands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("cereport").executes(c -> {
            openReport = true;
            return 1;
        }));
    }

    @SubscribeEvent
    public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (CheckEngine.joinRequested) { // /checkengine join in singleplayer
            CheckEngine.joinRequested = false;
            Minecraft.getInstance().setScreen(JoinFailScreen.of(null, false));
            return;
        }
        if (!openReport && !CheckEngine.reportRequested) return;
        openReport = false;
        CheckEngine.reportRequested = false;
        try {
            Minecraft.getInstance().setScreen(ReportScreen.open());
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't show the report, it's in checkengine/scan-report.txt", t);
        }
    }

    /**
     * Clicking "[Open report]" in chat. Caught here on the player's side, because a clicked command can go straight
     * to the server (Forge does that), which doesn't know it.
     */
    @SubscribeEvent
    public static void onChatClick(ScreenEvent.MouseButtonPressed.Pre event) {
        try {
            if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.ChatScreen chat)) return;
            Minecraft mc = Minecraft.getInstance();
            var finder = new net.minecraft.client.gui.ActiveTextCollector.ClickableStyleFinder(chat.getFont(),
                    (int) event.getMouseX(), (int) event.getMouseY());
            mc.gui.getChat().captureClickableText(finder, mc.getWindow().getGuiScaledHeight(), mc.gui.getGuiTicks(),
                    net.minecraft.client.gui.components.ChatComponent.DisplayMode.FOREGROUND);
            net.minecraft.network.chat.Style style = finder.result();
            if (style == null || !(style.getClickEvent() instanceof net.minecraft.network.chat.ClickEvent.RunCommand run && "/cereport".equals(run.command()))) return;
            openReport = true;
            event.setCanceled(true);
        } catch (Throwable t) {
            CheckEngine.LOGGER.error("Check Engine: couldn't open the report", t);
        }
    }
}
