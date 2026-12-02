package checkengine.forge.client;

import checkengine.core.scan.Changes;
import checkengine.core.scan.PackInfo;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/** After a modpack update, once: what went back a version, what is gone, new and updated. */
final class PackUpdatedScreen {
    /** Ours while it's open (26.1 may try to open the title screen over it). */
    static Screen showing;
    /** Shown once per game. */
    static boolean shown;

    private PackUpdatedScreen() {}

    /** The screen, or null when the changes don't look like a modpack update. */
    static Screen of(Screen next, Changes changes) {
        if (shown || PackInfo.load(FMLPaths.GAMEDIR.get()).hidesScreen("update-notes")) return null;
        List<Changes.Change> mods = checkengine.core.scan.UpdateNotes.forPlayers(changes);
        if (mods.isEmpty()) return null;
        List<Block> body = new ArrayList<>();
        // Every mod is listed (the body scrolls); what can break a world comes first.
        int back = add(body, "checkengine.updated.rolled_back", Kit.AMBER, mods, Changes.Type.UPDATED, true);
        add(body, "checkengine.updated.removed", Kit.TEXT, mods, Changes.Type.REMOVED, false);
        add(body, "checkengine.updated.new", Kit.TEXT, mods, Changes.Type.ADDED, false);
        add(body, "checkengine.updated.updated", Kit.TEXT, mods, Changes.Type.UPDATED, false);
        String name = PackInfo.load(FMLPaths.GAMEDIR.get()).headlineName();
        Runnable leave = () -> {
            showing = null;
            Minecraft.getInstance().setScreen(next);
        };
        shown = true;
        String title = name != null ? tr("checkengine.updated.named", name).toUpperCase(Locale.ROOT) : tr("checkengine.updated.name");
        // amber when a mod went back a version: that is the part that can cost a world
        return showing = CardScreen.page(back > 0 ? Kit.Icon.AMBER_LAMP : Kit.Icon.GREEN_LAMP, title,
                mods.size() == 1 ? tr("checkengine.updated.sub.one") : tr("checkengine.updated.sub.many", mods.size()),
                back > 0 ? Kit.AMBER : Kit.GREEN, body, List.of(), false,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), leave).on("close", leave);
    }

    /** One group: its name with the count, then a line per mod. Returns how many it had. */
    private static int add(List<Block> body, String key, int colour, List<Changes.Change> mods, Changes.Type type, boolean downgrades) {
        List<Changes.Change> list = mods.stream().filter(c -> c.type() == type && c.downgrade() == downgrades)
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name())).toList();
        if (list.isEmpty()) return 0;
        if (!body.isEmpty()) body.add(new Card.Gap(4));
        body.add(new Card.Heading(tr(key, list.size())));
        for (Changes.Change c : list) {
            body.add(new Card.Para(switch (type) {
                case ADDED -> c.name() + " " + c.to();
                case UPDATED -> c.name() + " " + c.from() + " -> " + c.to();
                default -> c.name();
            }, colour));
        }
        return list.size();
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
