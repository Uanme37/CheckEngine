package checkengine;

import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.StartupTimes;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

@Mod(CheckEngine.MOD_ID)
public final class CheckEngine {
    /**
     * Set by /cereport on a singleplayer world: the game's own server runs in the same program, so the player's side
     * picks this up and opens the report screen. Chat mods send clicked commands to the server, so this always works.
     */
    public static volatile boolean reportRequested;
    /** /checkengine join in singleplayer: the player's side opens the explanation screen. */
    public static volatile boolean joinRequested;
    public static final String MOD_ID = "checkengine";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CheckEngine(IEventBus modEventBus, ModContainer modContainer) {
        StartupTimer.install(modEventBus);
        BootCheck.start();
        // No warnings in NeoForge's own loading issue list (2026-12-01): it is a plain list other threads read
        // while mods load, and a write from here can leave an empty slot that crashes the loader's error check.
        NeoForge.EVENT_BUS.addListener(CheckEngine::registerCommands);
        // Mods > Check Engine > Config: the player's warnings switch
        if (net.neoforged.fml.loading.FMLEnvironment.getDist().isClient()) {
            checkengine.client.ClientEvents.configScreen(modContainer);
            checkengine.core.scan.WorldSteps.watchJoins(BootCheck.outputFolder()); // resting until a join (0.31)
        }
        // Dedicated servers measure once they're up (players measure at the title screen, see ClientEvents).
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            if (e.getServer().isDedicatedServer()) {
                BootCheck.launchSucceeded();
                StartupTimer.finish(true);
            }
        });
    }

    private static void registerCommands(RegisterCommandsEvent event) {
        // Ops only, except export in singleplayer: that's when a player needs it most.
        event.getDispatcher().register(Commands.literal("cereport").executes(ctx -> {
            if (!ctx.getSource().getServer().isDedicatedServer()) reportRequested = true;
            return 1;
        }));
        var modules = checkengine.core.scan.Modules.load(FMLPaths.GAMEDIR.get());
        var root = Commands.literal("checkengine");
        if (modules.on(checkengine.core.scan.Modules.Part.PIT_CREW)) root
                .then(Commands.literal("scan").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> DataScan.run(ctx.getSource())));
        root.then(Commands.literal("startup").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> startup(ctx.getSource())));
        if (modules.on(checkengine.core.scan.Modules.Part.PIT_PASS)) root.then(Commands.literal("join").requires(s -> Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_GAMEMASTERS).test(s)
                                || !s.getServer().isDedicatedServer())
                        .executes(ctx -> join(ctx.getSource())));
        root.then(Commands.literal("export")
                        .requires(s -> Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_GAMEMASTERS).test(s)
                                || !s.getServer().isDedicatedServer())
                        .executes(ctx -> export(ctx.getSource())));
        event.getDispatcher().register(root);
    }

    /** /checkengine export: one zip with the reports, mod list and logs, to send to whoever is helping. */
    private static int export(CommandSourceStack source) {
        try {
            String path = HelpBundle.create(FMLPaths.GAMEDIR.get(), BootCheck.get(),
                    source.getEntity() instanceof net.minecraft.world.entity.player.Player p
                            ? p.getName().getString() : null).toAbsolutePath().toString();
            source.sendSuccess(() -> Component.literal("Check Engine: help file saved: ").append(Component.literal(
                    path.substring(path.lastIndexOf(java.io.File.separatorChar) + 1)).withStyle(s -> s.withUnderlined(true)
                    .withClickEvent(source.getServer().isDedicatedServer() ? null
                            : new ClickEvent.OpenFile(BootCheck.outputFolder().toString()))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(path))))), false);
            source.sendSuccess(() -> Component.literal("Send it to whoever is helping you. Check Engine removes the "
                    + "player names, Windows names, server addresses and logins it recognises. Look it over before you share it. Nothing was sent anywhere."), false);
            return 1;
        } catch (java.io.IOException e) {
            source.sendFailure(Component.literal("Check Engine: couldn't make the help file: " + checkengine.core.ui.Problem.say(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "help file", e)));
            return 0;
        }
    }

    /** /checkengine startup: the last launch's total and a rough split, with a link to the full report. */
    /** /checkengine join: why the last player was kicked with "Invalid player data", from this server's log. */
    private static int join(CommandSourceStack source) {
        if (!source.getServer().isDedicatedServer()) { // singleplayer: show it on the explanation screen
            joinRequested = true;
            return 1;
        }
        java.nio.file.Path log = FMLPaths.GAMEDIR.get().resolve("logs").resolve("latest.log");
        checkengine.core.crash.JoinFailure.Result r;
        try {
            r = checkengine.core.crash.JoinFailure.fromLog(
                    new String(java.nio.file.Files.readAllBytes(log), java.nio.charset.StandardCharsets.UTF_8), BootCheck.ready()); // lenient: logs can hold odd bytes
        } catch (java.io.IOException | RuntimeException e) {
            r = null;
        }
        if (r == null) {
            source.sendSuccess(() -> Component.literal("Check Engine: no \"Invalid player data\" kick in this session's log."), false);
            return 0;
        }
        checkengine.core.scan.Finding f = r.finding();
        LOGGER.warn("Check Engine: {}: {} Fix: {}", f.title(), f.detail(), f.fix());
        source.sendSuccess(() -> Component.literal("Check Engine: " + f.title()).withStyle(net.minecraft.ChatFormatting.RED), false);
        for (String line : f.detail().split("\n")) source.sendSuccess(() -> Component.literal(line), false);
        source.sendSuccess(() -> Component.literal("Fix: " + f.fix()).withStyle(net.minecraft.ChatFormatting.GREEN), false);
        return 1;
    }

    private static int startup(CommandSourceStack source) {
        StartupTimes.Data d = StartupTimes.load(BootCheck.outputFolder());
        if (d == null) {
            source.sendFailure(Component.literal("Check Engine: no startup times yet. They're measured on the next launch."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Check Engine: last startup took " + StartupTimes.time(d.totalMs())
                + ". " + StartupTimes.breakdown(d)), false);
        String cost = checkengine.core.scan.CostClock.lastSummary(BootCheck.outputFolder());
        if (cost != null) source.sendSuccess(() -> Component.literal(cost), false);
        String path = BootCheck.outputFolder().resolve(StartupTimes.REPORT_FILE).toAbsolutePath().toString();
        source.sendSuccess(() -> Component.literal("Full report: ").append(Component.literal("checkengine/"
                + StartupTimes.REPORT_FILE).withStyle(s -> s.withUnderlined(true)
                .withClickEvent(source.getServer().isDedicatedServer() ? null
                            : new ClickEvent.OpenFile(path))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(path))))), false);
        return 1;
    }
}
