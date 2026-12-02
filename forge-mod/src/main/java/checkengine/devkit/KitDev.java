package checkengine.devkit;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Opens the parts kit's test page in a development game started with -Dcheckengine.dev=true: the client command
 * /cekit, or straight from the title screen with -Dcheckengine.dev.kit=title.
 * This whole package is for development games: the jar task leaves it out, so it is in no released jar.
 */
@Mod.EventBusSubscriber(modid = "checkengine", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class KitDev {
    private static final boolean DEV = Boolean.getBoolean("checkengine.dev");
    private static boolean open, titleDone;
    /** The screens already checked for overlaps in this game. */
    private static final java.util.Set<Object> checked = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** Every size we shoot, in GUI pixels: the smallest, 1280x720 and 2560x1440 (both 427x240 at auto scale), 1920x1080. */
    private static final int[][] SIZES = {{320, 240}, {427, 240}, {426, 240}, {480, 270}};

    private KitDev() {
    }

    @SubscribeEvent
    public static void onClientCommands(net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
        if (!DEV) return;
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("cekit").executes(c -> {
            open = true; // opened on the next tick, after the chat has closed
            return 1;
        }));
    }

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (!DEV) return;
        Minecraft mc = Minecraft.getInstance();
        if (!titleDone && "title".equals(System.getProperty("checkengine.dev.kit"))
                && mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
            titleDone = true;
            open = true;
        }
        // every Check Engine screen that opens is laid out at every size and checked for overlaps (a file, not a crash)
        if (mc.screen instanceof checkengine.ui.CardScreen cs && checked.add(cs)) overlaps(mc, cs);
        DevTour.tick(mc);
        if (open) {
            open = false;
            mc.setScreen(new KitDemoScreen(mc.screen));
        }
    }

    private static void overlaps(Minecraft mc, checkengine.ui.CardScreen cs) {
        checkengine.ui.CardScreen.Build b = cs.build();
        int tabs = b.spec(0, null).tabs().size();
        // the game's letters are 8 pixels tall with the descenders
        java.util.List<String> found = checkengine.core.ui.kit.Overlaps.check(checkengine.ui.GuiCanvas.measuring(mc.font), 8,
                b::spec, tabs, SIZES);
        String name = cs.getTitle().getString();
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add(name + ": " + (found.isEmpty() ? "no overlaps" : found.size() + " overlaps"));
        found.forEach(f -> lines.add("  " + f));
        try {
            java.nio.file.Path out = mc.gameDirectory.toPath().resolve("checkengine-overlaps.txt");
            java.nio.file.Files.write(out, lines, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException ignored) {
            // the check is only for development games
        }
    }
}
