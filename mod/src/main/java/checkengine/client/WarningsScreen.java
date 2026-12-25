package checkengine.client;

import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.core.scan.Finding;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.ModNames;
import checkengine.core.scan.Quiet;
import checkengine.core.scan.Report;
import checkengine.core.strip.GoBack;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

/**
 * SETTINGS (Mods > Check Engine > Config, or the Settings button on MODPACK HEALTH): three levers (only show problems,
 * the window before loading, the title screen button) and the warnings hidden with Don't show again, each with Show
 * again. After a Go back, also Put it back. The class keeps its old name.
 */
final class WarningsScreen {
    /** Hidden warnings listed one by one; more than this (or a narrow screen) folds into one row. */
    private static final int LISTED = 5;
    /** Game pixels: under this width the hidden list is one row, so the card stays short. */
    private static final int NARROW = 400;

    private WarningsScreen() {}

    static Screen of(Screen parent) {
        return of(parent, false);
    }

    /** fromHealth: opened with MODPACK HEALTH's Settings button, so no button back to it (it's one step back). */
    static Screen of(Screen parent, boolean fromHealth) {
        Path ce = BootCheck.outputFolder();
        Path game = FMLPaths.GAMEDIR.get();
        Runnable back = () -> Minecraft.getInstance().setScreen(parent);
        CardScreen[] self = new CardScreen[1];
        boolean[] joinUndone = new boolean[1];
        CardScreen screen = new CardScreen(tr("checkengine.settings.name").toUpperCase(java.util.Locale.ROOT),
                (tab, dropped) -> spec(ce, game, fromHealth, self[0] != null && self[0].width < NARROW, joinUndone[0]), back);
        self[0] = screen;
        screen.on("joinundo", () -> {
            try {
                joinUndone[0] = JoinFix.undo(FMLPaths.MODSDIR.get(), ce) > 0;
            } catch (IOException | RuntimeException e) {
                CheckEngine.LOGGER.warn("Check Engine: join fix undo failed", e);
            }
            screen.refresh();
        });
        screen.on("close", back);
        screen.on("help", () -> Minecraft.getInstance().setScreen(help(screen)));
        screen.on("quiet", () -> {
            save(() -> Quiet.setOnlyWhenItBreaks(ce, !Quiet.onlyWhenItBreaks(ce)));
            screen.refresh();
        });
        screen.on("window", () -> {
            save(() -> checkengine.core.intercept.LaunchIntercept.setPopup(ce, !checkengine.core.intercept.LaunchIntercept.popupOn(ce)));
            screen.refresh();
        });
        screen.on("button", () -> {
            save(() -> Quiet.setTitleButton(ce, !Quiet.titleButton(ce, game)));
            screen.refresh();
        });
        for (int i = 0; i < LISTED; i++) {
            int n = i;
            screen.on("show:" + i, () -> {
                List<Finding> found = found();
                List<String> keys = found == null ? List.of() : Quiet.hiddenKeys(ce, found);
                if (n < keys.size()) Quiet.showAgain(ce, found, keys.get(n));
                screen.refresh();
            });
        }
        screen.on("showall", () -> {
            List<Finding> found = found();
            if (found != null) Quiet.showAllAgain(ce, found);
            screen.refresh();
        });
        // MODPACK HEALTH from here too, for modpacks whose title screen hides the button (a menu mod)
        screen.on("health", () -> Minecraft.getInstance().setScreen(HubScreen.open(screen)));
        screen.on("putback", () -> {
            String undo = GoBack.done(ce) ? GoBack.undoSummary(ce) : null;
            if (undo != null) Minecraft.getInstance().setScreen(putBack(screen, undo));
        });
        return screen;
    }

    private interface Change {
        void run() throws IOException;
    }

    private static void save(Change change) {
        try {
            change.run();
        } catch (IOException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't save the setting", e);
        }
    }

    /** This launch's findings, or null while the check of the modpack is still running. */
    private static List<Finding> found() {
        Report report = BootCheck.ready();
        return report == null ? null : BootCheck.worthShowing(report);
    }

    private static Block lever(String id, String key, boolean on) {
        return new Card.Lever(id, tr(key), tr(key + ".note"), on, tr(on ? "checkengine.screen.on" : "checkengine.screen.off"));
    }

    private static Card.Spec spec(Path ce, Path game, boolean fromHealth, boolean narrow, boolean joinUndone) {
        List<Block> body = new ArrayList<>();
        body.add(lever("quiet", "checkengine.switch.only_problems", Quiet.onlyWhenItBreaks(ce)));
        body.add(new Card.Gap(3));
        body.add(new Card.Divider());
        body.add(new Card.Gap(3));
        body.add(lever("window", "checkengine.switch.window", checkengine.core.intercept.LaunchIntercept.popupOn(ce)));
        body.add(new Card.Gap(3));
        body.add(new Card.Divider());
        body.add(new Card.Gap(3));
        body.add(lever("button", "checkengine.switch.title_button", Quiet.titleButton(ce, game)));
        body.add(new Card.Gap(3));
        body.add(new Card.Divider());
        body.add(new Card.Gap(3));

        // The warnings hidden with Don't show again, each with its way back.
        List<Finding> found = found();
        List<String> keys = found == null ? List.of() : Quiet.hiddenKeys(ce, found);
        body.add(new Card.Pair(tr("checkengine.settings.hidden"), Kit.TEXT, keys.isEmpty() ? tr("checkengine.settings.hidden.none")
                : tr("checkengine.settings.hidden.count", keys.size()), Kit.MUTED));
        if (!keys.isEmpty()) {
            body.add(new Card.Gap(2));
            if (narrow || keys.size() > LISTED) {
                body.add(new Card.ListButton("showall", keys.size() == 1 ? tr("checkengine.settings.hidden.one")
                        : tr("checkengine.settings.hidden.many", keys.size()), tr("checkengine.settings.show_all")));
            } else {
                // Names instead of IDs, for reading only: what is saved is the key
                ModNames names = ModNames.of(BootCheck.ready()).onScreen();
                Map<String, String> titles = new HashMap<>();
                for (Finding f : found) titles.put(f.key(), names.show(f, List.of()).title());
                for (int i = 0; i < keys.size(); i++) {
                    body.add(new Card.ListButton("show:" + i, titles.getOrDefault(keys.get(i), keys.get(i)), tr("checkengine.settings.show_again")));
                }
            }
        }
        // The modpack maker keeps some warnings quiet: say so, or "Only show problems: Off" looks broken
        long byModpack = found == null ? 0 : found.stream().filter(checkengine.core.scan.PackInfo.load(game)::hides).count();
        if (byModpack > 0) {
            body.add(new Card.Gap(3));
            body.add(new Card.Para(byModpack == 1 ? tr("checkengine.settings.by_modpack.one")
                    : tr("checkengine.settings.by_modpack.many", byModpack), Kit.MUTED));
        }
        // What Join Help's "Fix it" switched off, as long as it can still be put back
        Report report = BootCheck.ready();
        if (joinUndone) {
            body.add(new Card.Gap(3));
            body.add(new Card.Divider());
            body.add(new Card.Gap(3));
            body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.putback.done"), Kit.TEXT, "\n" + tr("checkengine.putback.restart"), Kit.MUTED));
        } else if (report != null && JoinFix.canUndo(FMLPaths.MODSDIR.get(), ce, report.jars())) {
            body.add(new Card.Gap(3));
            body.add(new Card.Divider());
            body.add(new Card.Gap(3));
            body.add(new Card.ListButton("joinundo", tr("checkengine.settings.join_undo"), tr("checkengine.join.undo")));
            String untested = checkengine.core.scan.Launcher.undoLine(); // an undo is offered on every launcher (0.31)
            if (untested != null) body.add(new Card.Para(untested, Kit.MUTED));
        }
        String undo = GoBack.done(ce) ? GoBack.undoSummary(ce) : null;
        if (undo != null) {
            body.add(new Card.Gap(3));
            body.add(new Card.Divider());
            body.add(new Card.Gap(3));
            body.add(new Card.Para(tr("checkengine.health.goback.went_back", undo), Kit.TEXT));
            String untested = checkengine.core.scan.Launcher.undoLine();
            if (untested != null) body.add(new Card.Para(untested, Kit.MUTED));
        }
        List<Card.Button> left = new ArrayList<>();
        if (!fromHealth) left.add(new Card.Button("health", tr("checkengine.settings.open_health")));
        if (undo != null) left.add(new Card.Button("putback", tr("checkengine.goback.put_back")));
        // "Done": this page is opened from another screen, it isn't in front of the game
        return new Card.Spec(new Card.Header(Kit.Icon.LEVER, tr("checkengine.settings.name").toUpperCase(java.util.Locale.ROOT), tr("checkengine.settings.sub"), Kit.MUTED, null, null),
                List.of(new Card.Tab(null, body)), 0,
                new Card.Bar(left, false, List.of(new Card.Button("close", tr("checkengine.screen.done"))), null));
    }

    /** "?": what the switches do, in plain words. */
    private static Screen help(Screen back) {
        List<Block> body = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            if (i > 1) body.add(new Card.Gap(4));
            body.add(new Card.Para(tr("checkengine.settings.help." + i), i == 1 ? Kit.TEXT : Kit.MUTED));
        }
        return CardScreen.page(Kit.Icon.QUESTION, tr("checkengine.settings.help.name"), tr("checkengine.settings.help.sub"),
                Kit.MUTED, body, List.of(), false, List.of(new Card.Button("close", tr("checkengine.screen.done"))),
                () -> Minecraft.getInstance().setScreen(back)).on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    /** "Put it back?": what it does, then Put it back or Cancel. {@code back} is the screen it was opened from. */
    static Screen putBack(Screen back, String undo) {
        Runnable cancel = () -> Minecraft.getInstance().setScreen(back);
        List<Block> body = new ArrayList<>();
        body.add(new Card.Heading(tr("checkengine.goback.what_changes")));
        body.add(new Card.Para(undo + ".", Kit.TEXT));
        String untested = checkengine.core.scan.Launcher.undoLine(); // offered on every launcher (0.31)
        if (untested != null) body.add(new Card.Para(untested, Kit.MUTED));
        // every mod it would move, by name, read from the mods folder as it is now: nothing is switched unseen
        for (String line : GoBack.putBackLines(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder())) {
            body.add(new Card.Para(checkengine.core.ui.ModLine.parts("", line, Kit.TEXT, Kit.NAME)));
        }
        // "including what made it crash" only when something did crash before Go back (0.30 round)
        body.add(new Card.Para(tr(GoBack.putBackAfterCrash(BootCheck.outputFolder()) ? "checkengine.settings.putback.what"
                : "checkengine.settings.putback.what.no_crash"), Kit.MUTED));
        body.add(new Card.Gap(5));
        // the kept-copies words only when old versions Go back placed move there (0.31)
        body.add(new Card.Lamp(Card.LampKind.WORKED, tr(checkengine.core.strip.GoBack.putBackMovesOldVersions(BootCheck.outputFolder())
                ? "checkengine.settings.putback.safe" : "checkengine.settings.putback.safe.none"), Kit.TEXT));
        return CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.settings.putback.name"), tr("checkengine.putback.sub"), Kit.MUTED,
                body, List.of(new Card.Button("putback", tr("checkengine.goback.put_back"))), true,
                List.of(new Card.Button("close", tr("checkengine.screen.cancel"))), cancel) // not "Back": beside "Put it back" it reads alike
                .on("close", cancel)
                .on("putback", () -> {
                    List<Block> said = new ArrayList<>();
                    boolean putOk = true;
                    // amber when a mod is still on until the next start: it is not "back to how you had it" yet
                    boolean all = true;
                    try {
                        GoBack.PutBackResult done = GoBack.putBackNow(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder(), true);
                        checkengine.core.strip.GoBackPlans.refresh(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder());
                        said.addAll(putBackSaid(done, tr("checkengine.settings.putback.nothing")));
                        all = done.complete();
                    } catch (IOException | RuntimeException e) {
                        CheckEngine.LOGGER.warn("Check Engine: couldn't put it back", e);
                        said.add(new Card.Para(tr("checkengine.putback.failed", checkengine.core.ui.Problem.say(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "put it back", e)), Kit.TEXT));
                        putOk = false;
                    }
                    said.add(new Card.Gap(1));
                    said.add(new Card.Para(tr("checkengine.putback.restart"), Kit.MUTED));
                    Minecraft.getInstance().setScreen(CardScreen.page(!putOk ? Kit.Icon.RED_LAMP : all ? Kit.Icon.GREEN_LAMP : Kit.Icon.AMBER_LAMP, tr("checkengine.putback.name"),
                            tr(all ? "checkengine.putback.sub" : "checkengine.putback.partly.sub"), !putOk ? Kit.RED : all ? Kit.GREEN : Kit.AMBER,
                            said,
                            List.of(new Card.Button("quit", tr("checkengine.screen.quit"))), true,
                            List.of(new Card.Button("close", tr("checkengine.screen.done"))), cancel)
                            .on("quit", () -> Minecraft.getInstance().stop()).on("close", cancel));
                });
    }

    /**
     * What Put it back really did, one line per mod by name. "It is back to how you had it" only when it is: while a
     * mod waits for the next start to be switched off (the game holds its file open), the page says so instead.
     */
    static List<Block> putBackSaid(GoBack.PutBackResult done, String nothing) {
        List<Block> out = new ArrayList<>();
        if (done.now().isEmpty() && done.complete()) {
            out.add(new Card.Para(nothing, Kit.TEXT));
            return out;
        }
        int n = done.said().size();
        out.add(new Card.Para(!done.complete() ? tr("checkengine.putback.partly")
                : n == 1 ? tr("checkengine.putback.done_count.one") : tr("checkengine.putback.done_count.many", n), Kit.TEXT));
        for (String line : done.now()) out.add(new Card.Para(checkengine.core.ui.ModLine.parts("", line, Kit.TEXT, Kit.NAME)));
        for (String line : done.nextStart()) out.add(new Card.Para(checkengine.core.ui.ModLine.parts("", line, Kit.AMBER, Kit.NAME)));
        for (String line : done.left()) out.add(new Card.Para(checkengine.core.ui.ModLine.parts("", line, Kit.AMBER, Kit.NAME)));
        return out;
    }

    private static String tr(String key, Object... args) {
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
