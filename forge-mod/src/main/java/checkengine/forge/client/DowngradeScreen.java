package checkengine.forge.client;

import checkengine.core.scan.Changes;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.core.world.SafeRemove;
import checkengine.ui.CardScreen;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * A mod went back to an older version since the modpack last worked: worlds saved with the newer one can lose its
 * blocks or not open. Offer a backup of the worlds played last before one is opened.
 */
final class DowngradeScreen {
    private static final int WORLDS = 3;
    static boolean shown;
    /** Ours while it's open (26.1 may try to open the title screen over it). */
    static Screen showing;

    private DowngradeScreen() {}

    /** True when the backup screen will show this launch (a mod went back a version and there are worlds). */
    static boolean willShow(Changes changes) {
        return !shown && changes != null && changes.changes().stream().anyMatch(Changes.Change::downgrade)
                && !SafeRemove.recentWorlds(FMLPaths.GAMEDIR.get(), WORLDS).isEmpty();
    }

    /** The screen, or null when nothing went back a version or there are no worlds. */
    static Screen of(Screen next, Changes changes) {
        if (shown || changes == null) return null;
        List<Changes.Change> down = changes.changes().stream().filter(Changes.Change::downgrade).toList();
        if (down.isEmpty()) return null;
        List<Path> worlds = SafeRemove.recentWorlds(FMLPaths.GAMEDIR.get(), WORLDS);
        if (worlds.isEmpty()) return null;
        shown = true;
        List<Block> body = new ArrayList<>();
        List<Object> mods = new ArrayList<>();
        for (Changes.Change c : down.subList(0, Math.min(5, down.size()))) {
            mods.add((mods.isEmpty() ? "" : "\n") + c.name() + ": " + c.from() + " -> " + c.to());
            mods.add(Kit.TEXT);
        }
        if (down.size() > 5) {
            mods.add("\n" + tr("checkengine.downgrade.more", down.size() - 5));
            mods.add(Kit.MUTED);
        }
        body.add(new Card.Lamp(Card.LampKind.WARNING, mods.toArray()));
        body.add(new Card.Gap(4));
        body.add(new Card.Para(tr("checkengine.downgrade.why.1"), Kit.TEXT));
        body.add(new Card.Para(tr("checkengine.downgrade.why.2"), Kit.MUTED));
        body.add(new Card.Gap(4));
        body.add(new Card.Heading(tr("checkengine.downgrade.worlds")));
        for (Path w : worlds) body.add(new Card.Para(w.getFileName().toString(), Kit.TEXT));
        Runnable go = () -> {
            showing = null;
            Minecraft.getInstance().setScreen(next);
        };
        List<SafeRemoveScreen.Backup> copies = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Path w : worlds) {
            copies.add(() -> SafeRemove.backup(w, "going back a version"));
            names.add(w.getFileName().toString());
        }
        return showing = CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.downgrade.name"), down.size() == 1
                        ? tr("checkengine.downgrade.sub.one") : tr("checkengine.downgrade.sub.many"), Kit.AMBER, body,
                List.of(new Card.Button("backup", tr("checkengine.downgrade.backup"))), true,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), go)
                .on("close", go)
                .on("backup", () -> SafeRemoveScreen.backUp(names, copies, next, s -> showing = s, go));
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
