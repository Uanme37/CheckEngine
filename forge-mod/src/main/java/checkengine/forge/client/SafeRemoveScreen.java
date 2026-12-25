package checkengine.forge.client;

import checkengine.forge.CheckEngine;
import checkengine.core.scan.Changes;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.core.world.SafeRemove;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/** Before a world opens without a mod it still uses: what goes, a one-click backup, or the mod back on. */
final class SafeRemoveScreen {
    /** Ours while it's open (26.1 may try to open the title screen over it). */
    static Screen showing;
    static boolean shown;

    private SafeRemoveScreen() {}

    private static void go(Screen s) {
        showing = null;
        Minecraft.getInstance().setScreen(s);
    }

    /** One world to copy: its name on screen, and the copying itself (gives back the copy's folder). */
    interface Backup {
        Path run() throws IOException;
    }

    /**
     * The same page in a round of Find the Bad Mod (0.31.1), where the search itself has the mods off. Without
     * "Switch them back on", which would spoil the round.
     */
    static Screen inSearch(Screen next, List<SafeRemove.WorldHit> hits) {
        return of(next, hits, null, true);
    }

    /** The screen, or null when no world uses a removed mod. */
    static Screen of(Screen next, List<SafeRemove.WorldHit> hits, Changes changes) {
        return of(next, hits, changes, false);
    }

    private static Screen of(Screen next, List<SafeRemove.WorldHit> hits, Changes changes, boolean search) {
        if (shown || hits.isEmpty()) return null;
        shown = true;
        List<Block> body = new ArrayList<>();
        for (SafeRemove.WorldHit h : hits.subList(0, Math.min(3, hits.size()))) {
            if (!body.isEmpty()) body.add(new Card.Gap(4));
            List<Object> parts = new ArrayList<>(List.of(tr("checkengine.rescue.sub", h.name()), Kit.TEXT));
            h.byMod().forEach((mod, u) -> {
                parts.add("\n" + mod + ": " + SafeRemove.describe(u));
                parts.add(Kit.MUTED);
            });
            body.add(new Card.Lamp(Card.LampKind.CRASHED, parts.toArray()));
        }
        if (hits.size() > 3) body.add(new Card.Para(hits.size() == 4 ? tr("checkengine.saferemove.more.one")
                : tr("checkengine.saferemove.more", hits.size() - 3), Kit.MUTED));
        body.add(new Card.Gap(5));
        body.add(new Card.Divider());
        body.add(new Card.Gap(4));
        body.add(new Card.Para(tr("checkengine.saferemove.know.1"), Kit.TEXT));
        body.add(new Card.Para(tr(search ? "checkengine.find.world.2" : "checkengine.saferemove.know.2"), Kit.MUTED));
        // A mod the player switched off (renamed to .disabled) can go straight back on.
        Path mods = FMLPaths.GAMEDIR.get().resolve("mods");
        List<String> canPutBack = new ArrayList<>();
        if (changes != null) {
            for (Changes.Change c : changes.changes()) {
                if (c.type() == Changes.Type.REMOVED && c.file() != null
                        && Files.isRegularFile(checkengine.core.strip.StripMine.offFile(mods, c.file()))
                        && !Files.exists(mods.resolve(c.file()))) {
                    canPutBack.add(c.file());
                }
            }
        }
        if (!canPutBack.isEmpty()) {
            body.add(new Card.Gap(5));
            body.add(new Card.Row("putback", tr("checkengine.saferemove.putback"), tr("checkengine.saferemove.putback.summary")).keepingSummary());
        }
        List<Backup> copies = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (SafeRemove.WorldHit h : hits) {
            copies.add(() -> SafeRemove.backup(h.folder()));
            names.add(h.name());
        }
        return showing = CardScreen.page(Kit.Icon.RED_LAMP, tr("checkengine.saferemove.name"), hits.size() == 1
                        ? tr("checkengine.saferemove.sub.one") : tr("checkengine.saferemove.sub.many", hits.size()), Kit.RED, body,
                List.of(new Card.Button("backup", tr("checkengine.saferemove.backup"))), true,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), () -> go(next))
                .on("close", () -> go(next))
                .on("backup", () -> backUp(names, copies, next, s -> showing = s, () -> go(next)))
                .on("putback", () -> {
                    List<String> failed = SafeRemove.switchBackOn(mods, checkengine.forge.BootCheck.outputFolder(), canPutBack);
                    if (!failed.isEmpty()) { // said by name, not only logged (0.31.2)
                        go(showing = CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.saferemove.name"), tr("checkengine.find.stopped.partly.sub"), Kit.AMBER,
                                List.of(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.saferemove.putback.failed", String.join(", ", failed)), Kit.TEXT)),
                                List.of(new Card.Button("quit", tr("checkengine.screen.quit"))), true,
                                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), () -> go(next))
                                .on("close", () -> go(next)).on("quit", () -> Minecraft.getInstance().stop()));
                        return;
                    }
                    showing = null;
                    Minecraft.getInstance().stop();
                });
    }

    /**
     * Copies worlds in the background: a page that says so, then what was copied (or what couldn't be). Shared with
     * the "mods went back a version" screen.
     *
     * @param names  each world's name, for the line when its copy fails
     * @param track  told which of our screens is open (26.1 may try to open the title screen over it)
     * @param leave  what Continue does on the last page
     */
    static void backUp(List<String> names, List<Backup> copies, Screen next, Consumer<Screen> track, Runnable leave) {
        Screen working = CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.backup.working.name"), tr("checkengine.rescue.working.sub"),
                Kit.AMBER, List.of(new Card.Para(copies.size() == 1 ? tr("checkengine.backup.working.one")
                        : tr("checkengine.backup.working.many", copies.size()), Kit.TEXT)), List.of(), false, List.of(), () -> { });
        track.accept(working);
        Minecraft.getInstance().setScreen(working);
        Thread t = new Thread(() -> {
            List<Block> lines = new ArrayList<>();
            boolean ok = true;
            for (int i = 0; i < copies.size(); i++) {
                try {
                    lines.add(new Card.Lamp(Card.LampKind.WORKED, "\"" + copies.get(i).run().getFileName() + "\"", Kit.TEXT));
                } catch (IOException | RuntimeException e) {
                    CheckEngine.LOGGER.warn("Check Engine: couldn't back up {}", names.get(i), e);
                    lines.add(new Card.Lamp(Card.LampKind.CRASHED, tr("checkengine.backup.failed.line", names.get(i), checkengine.core.ui.Problem.say(net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "back up world", e)), Kit.TEXT));
                    ok = false;
                }
                lines.add(new Card.Gap(2));
            }
            boolean done = ok;
            Minecraft.getInstance().execute(() -> {
                Screen result = CardScreen.page(done ? Kit.Icon.GREEN_LAMP : Kit.Icon.RED_LAMP,
                        tr(done ? "checkengine.backup.done.name" : "checkengine.backup.failed.name"),
                        tr(done ? "checkengine.backup.done.sub" : "checkengine.backup.failed.sub"), done ? Kit.GREEN : Kit.RED, lines,
                        List.of(), false, List.of(new Card.Button("close", tr("checkengine.screen.continue"))), leave)
                        .on("close", leave);
                track.accept(result);
                Minecraft.getInstance().setScreen(result);
            });
        }, "Check Engine world backup");
        t.setDaemon(true);
        t.start();
    }

    private static String tr(String key, Object... args) {
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
