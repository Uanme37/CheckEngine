package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.forge.CheckEngine;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.strip.StripMine;
import checkengine.core.strip.StripMineHelper;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Find the Bad Mod's pages: starting a search from Crash Help, each round on the title screen, and the result. Each
 * is one card without tabs; the button to press next is the copper one.
 */
final class StripMineScreens {
    /** Our own screen, so going back to the title screen from it doesn't show it again. */
    static Screen showing;
    /** True while our screen waits for an answer (26.1 may try to open the title screen over it). */
    static boolean open;

    private StripMineScreens() {}

    private static Path game() {
        return FMLPaths.GAMEDIR.get();
    }

    private static Path mods() {
        return game().resolve("mods");
    }

    private static void go(Screen s) {
        open = false;
        Minecraft.getInstance().setScreen(s);
    }

    /** "FIND THE BAD MOD", from the feature's name. */
    private static String name() {
        return tr("checkengine.crash.find").toUpperCase(Locale.ROOT);
    }

    private static Card.Button button(String id, String key) {
        return new Card.Button(id, tr(key));
    }

    /** A heading and its lines; the first line bright, the rest grey. */
    private static void part(List<Block> body, String heading, String... lines) {
        if (!body.isEmpty()) body.add(new Card.Gap(4));
        body.add(new Card.Heading(heading));
        for (int i = 0; i < lines.length; i++) body.add(new Card.Para(lines[i], i == 0 ? Kit.TEXT : Kit.MUTED));
    }

    /** Half the mods are off in a round: a world played like that loses what is theirs, for good (0.31.1). */
    private static void worldLine(List<Block> body) {
        body.add(new Card.Gap(4));
        body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.find.world.1"), Kit.AMBER, "\n" + tr("checkengine.find.world.2"), Kit.TEXT));
    }

    /** After a config search: where the files are that changed while it ran, if any did (0.31.1). */
    private static void editsLine(List<Block> body, StripMine.State s) {
        String folder = checkengine.core.strip.ConfigStrip.editsKeptIn(s);
        if (folder == null) return;
        body.add(new Card.Gap(3));
        body.add(new Card.Para(tr("checkengine.find.result.edits_kept", folder), Kit.TEXT));
    }

    /** "Find the mod behind this crash?" from the Crash Help screen. */
    static Screen confirmStart(Screen back, LastCrash crash) {
        return confirmStart(back, crash, false);
    }

    private static Screen confirmStart(Screen back, LastCrash crash, boolean stillLocked) {
        // No mod changed since the modpack last worked, but several configs did: search those instead.
        List<String> configs = checkengine.core.strip.ConfigStrip.suspects(game(),
                BootCheck.outputFolder(), crash.changes());
        if (!configs.isEmpty()) return confirmConfigs(back, crash, configs);
        int mods = countMods();
        int rounds = mods <= 1 ? 1 : 32 - Integer.numberOfLeadingZeros(mods - 1);
        List<Block> body = new ArrayList<>();
        if (StripMine.lockedByCurseForge(game())) {
            body.add(new Card.Lamp(Card.LampKind.CRASHED, tr("checkengine.find.unlock"), Kit.RED));
            body.add(new Card.Gap(2));
            if (stillLocked) body.add(new Card.Para(tr("checkengine.find.unlock.still"), Kit.RED)); // first: what the press came to
            body.add(new Card.Para(tr("checkengine.find.unlock.why"), Kit.TEXT));
            body.add(new Card.Para(StripMine.UNLOCK_STEPS, Kit.TEXT));
            body.add(new Card.Gap(4));
            body.add(new Card.Divider());
        }
        worldLine(body); // before how it works: the one line that can cost a world (0.31.4)
        part(body, tr("checkengine.find.how"), tr("checkengine.find.how.1"), tr("checkengine.find.how.2"), tr("checkengine.find.how.3"));
        part(body, tr("checkengine.find.now"), tr("checkengine.find.now.text", rounds, mods));
        body.add(new Card.Gap(5));
        body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.find.safe.1"), Kit.TEXT, "\n" + tr("checkengine.find.safe.2"), Kit.MUTED));
        Runnable cancel = () -> go(back);
        return show(CardScreen.page(Kit.Icon.AMBER_LAMP, name(), tr("checkengine.find.start.sub"), Kit.MUTED, body,
                List.of(button("start", "checkengine.find.start")), true, List.of(button("close", "checkengine.screen.cancel")), cancel)
                .on("close", cancel)
                .on("start", () -> {
                    if (StripMine.lockedByCurseForge(game())) { // checked again: the app saves the switch right away
                        go(confirmStart(back, crash, true));
                        return;
                    }
                    open = false;
                    try {
                        StripMine.start(mods(), BootCheck.outputFolder(), crash.main().title(),
                                StripMine.isStartupCrash(crash.explained().description()), false);
                        StripMineHelper.launch(game(), mods(), BootCheck.outputFolder());
                        Minecraft.getInstance().stop();
                    } catch (IOException e) {
                        CheckEngine.LOGGER.warn("Check Engine: couldn't start Find the Bad Mod", e);
                        go(back);
                    }
                }));
    }

    /** "Find the bad config?": like the mod search, over the config files changed since the modpack last worked. */
    private static Screen confirmConfigs(Screen back, LastCrash crash, List<String> configs) {
        int rounds = 32 - Integer.numberOfLeadingZeros(configs.size() - 1);
        List<Block> body = new ArrayList<>();
        part(body, tr("checkengine.find.how"), tr("checkengine.find.config.how.1", configs.size()), tr("checkengine.find.config.how.2"));
        part(body, tr("checkengine.find.now"), tr("checkengine.find.config.now", rounds));
        body.add(new Card.Gap(5));
        body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.find.config.safe.1"), Kit.TEXT,
                "\n" + tr("checkengine.find.config.safe.2"), Kit.MUTED));
        Runnable cancel = () -> go(back);
        return show(CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.find.config.name").toUpperCase(Locale.ROOT),
                tr("checkengine.find.config.sub"), Kit.MUTED, body, List.of(button("start", "checkengine.find.start")), true,
                List.of(button("close", "checkengine.screen.cancel")), cancel)
                .on("close", cancel)
                .on("start", () -> {
                    open = false;
                    try {
                        checkengine.core.strip.ConfigStrip.start(game(), BootCheck.outputFolder(),
                                configs, crash.main().title(),
                                StripMine.isStartupCrash(crash.explained().description()), false);
                        StripMineHelper.launch(game(), mods(), BootCheck.outputFolder());
                        Minecraft.getInstance().stop();
                    } catch (IOException e) {
                        CheckEngine.LOGGER.warn("Check Engine: couldn't start Find the Bad Config", e);
                        go(back);
                    }
                }));
    }

    /** "12 mods are switched off." / "3 config files are back to how they were when the modpack last worked." */
    private static String offText(StripMine.State s) {
        // NeoForge 26.1: a jar still locked isn't renamed, the loader skips it, so it's off all the same
        int n = s.disabled().size() + (s.configs() ? 0 : StripMine.lockedOn(mods(), BootCheck.outputFolder()).size());
        String key = s.configs() ? "checkengine.find.off.configs" : "checkengine.find.off.mods";
        return n == 1 ? tr(key + ".one") : tr(key + ".many", n);
    }

    private static String roundsToGo(String key, int rounds, Object... first) {
        Object[] args = new Object[first.length + (rounds == 1 ? 0 : 1)];
        System.arraycopy(first, 0, args, 0, first.length);
        if (rounds != 1) args[first.length] = rounds;
        return tr(key + (rounds == 1 ? ".one" : ".many"), args);
    }

    /** The row that stops the search, at the foot of each round's page. */
    private static void stopRow(List<Block> body) {
        body.add(new Card.Gap(5));
        body.add(new Card.Row("stop", tr("checkengine.find.stop"), tr("checkengine.find.stop.summary")));
    }

    /** The title screen during a search, or null when there's nothing to show. */
    static Screen onTitle(Screen title, Screen previous) {
        Path folder = BootCheck.outputFolder();
        StripMine.State done = StripMine.finished(folder);
        if (done != null) return result(title, done);
        StripMine.State s = StripMine.running(folder);
        if (s == null || (previous != null && previous == showing)) return null;
        List<Block> body = new ArrayList<>();
        if (s.startup()) {
            StripMine.markWorked(folder);
            // No crash: the bad mod is one of the suspects that were switched off this round.
            int after = (int) s.suspects().stream().filter(s.toDisable()::contains).count();
            int roundsAfter = after <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(after - 1);
            body.add(new Card.Lamp(Card.LampKind.WORKED, offText(s) + " " + tr("checkengine.find.nocrash.fine"), Kit.TEXT,
                    "\n" + tr(s.configs() ? "checkengine.find.nocrash.so.config" : "checkengine.find.nocrash.so.mod"), Kit.MUTED));
            body.add(new Card.Gap(4));
            body.add(new Card.Para(after <= 1 ? tr("checkengine.find.nocrash.found")
                    : roundsToGo("checkengine.find.nocrash.next", roundsAfter, s.round() + 1), Kit.TEXT));
            stopRow(body);
            CardScreen[] self = new CardScreen[1];
            self[0] = CardScreen.page(Kit.Icon.GREEN_LAMP, name() + ": " + tr(StripMine.afterStop(BootCheck.outputFolder()) ? "checkengine.find.nocrash.title.stop" : "checkengine.find.nocrash.title"),
                    tr("checkengine.find.round", s.round()) + ", " + (after <= 1 ? tr("checkengine.find.suspects.found")
                            : tr("checkengine.find.suspects", after)), Kit.GREEN, body,
                    List.of(button("quit", "checkengine.screen.quit")), true, List.of(), () -> askStop(self[0], title));
            self[0].on("quit", () -> {
                open = false;
                Minecraft.getInstance().stop();
            }).on("stop", () -> askStop(self[0], title));
            return show(self[0]);
        }
        // Worlds that use a mod this round has off, by name: once per start, in front of this page (0.31.1)
        Screen worlds = s.configs() || !BootCheck.on(checkengine.core.scan.Modules.Part.SCRAPYARD) ? null
                : SafeRemoveScreen.inSearch(title, BootCheck.worldsUsingRemovedMods());
        if (worlds != null) return worlds;
        body.add(new Card.Lamp(Card.LampKind.WARNING, offText(s), Kit.TEXT, "\n" + tr("checkengine.find.play.do"), Kit.TEXT));
        if (!s.configs()) worldLine(body);
        body.add(new Card.Gap(4));
        body.add(new Card.Para(tr("checkengine.find.play.crash"), Kit.MUTED));
        body.add(new Card.Para(roundsToGo("checkengine.find.play.nocrash", s.roundsLeft()), Kit.MUTED));
        stopRow(body);
        CardScreen[] self = new CardScreen[1];
        // no copper here: what comes next is playing, and "No crash" is only right after a test
        self[0] = CardScreen.page(Kit.Icon.AMBER_LAMP, name() + ": " + tr("checkengine.find.play.title"),
                tr("checkengine.find.round", s.round()) + ", " + tr("checkengine.find.suspects", s.suspects().size()), Kit.AMBER, body,
                List.of(button("nocrash", "checkengine.find.play.button")), false,
                List.of(button("close", "checkengine.screen.continue")), () -> go(title));
        self[0].on("close", () -> go(title)).on("nocrash", () -> {
            open = false;
            StripMine.markWorked(folder);
            Minecraft.getInstance().stop();
        }).on("stop", () -> askStop(self[0], title));
        return show(self[0]);
    }

    private static Screen result(Screen title, StripMine.State s) {
        String found = s.found();
        Runnable done = () -> {
            try {
                StripMine.clear(BootCheck.outputFolder());
            } catch (IOException ignored) {
                // shown again next time; harmless
            }
        };
        Runnable leave = () -> {
            done.run();
            go(title);
        };
        List<Block> body = new ArrayList<>();
        List<Card.Button> left = new ArrayList<>();
        Runnable fix = null;
        String rounds = s.round() == 1 ? tr("checkengine.find.result.rounds.one") : tr("checkengine.find.result.rounds.many", s.round());
        if (found != null && s.configs()) {
            body.add(new Card.Lamp(Card.LampKind.WORKED, found, Kit.TEXT, "\n" + (s.crash().isEmpty()
                    ? tr("checkengine.find.result.config.nocrash") : tr("checkengine.find.result.crash", StripMine.crashWithNames(s.crash(), mods()))), Kit.MUTED,
                    "\n" + rounds + " " + tr("checkengine.find.result.configs_back"), Kit.MUTED));
            part(body, tr("checkengine.crash.tab.fix"), tr("checkengine.find.fix.config"), tr("checkengine.find.fix.config.or"));
            left.add(button("fix", "checkengine.find.fix.config.button"));
            fix = () -> {
                done.run();
                try {
                    checkengine.core.scan.ConfigCheckpoint.restoreOne(game(), BootCheck.outputFolder(), found);
                } catch (IOException e) {
                    CheckEngine.LOGGER.warn("Check Engine: couldn't put the config back", e);
                }
                open = false;
                Minecraft.getInstance().stop();
            };
        } else if (found != null) {
            List<String> off = List.of(found);
            try {
                off = StripMine.switchOffPlan(mods(), found);
            } catch (IOException ignored) {
                // just the jar
            }
            List<String> plan = off;
            boolean afterStop = StripMine.afterStop(BootCheck.outputFolder());
            body.add(new Card.Lamp(Card.LampKind.WORKED, StripMine.modName(mods(), found), Kit.TEXT, "\n" + (s.crash().isEmpty()
                    ? tr("checkengine.find.result.mod.nocrash") : tr(afterStop ? "checkengine.find.result.stop" : "checkengine.find.result.crash", checkengine.core.strip.StripMine.crashWithNames(s.crash(), mods()))), Kit.MUTED,
                    "\n" + rounds + " " + backLine(s), Kit.MUTED));
            part(body, tr("checkengine.crash.tab.fix"), plan.size() > 1 ? tr("checkengine.find.fix.mod.with", plan.size() - 1)
                    : tr("checkengine.find.fix.mod"), tr("checkengine.find.fix.mod.or"));
            // a launcher Check Engine may not switch mods in: the mod is named, the switching is the player's (0.31.3)
            String lockedHere = checkengine.core.scan.Launcher.lockedLine();
            if (lockedHere != null) {
                body.add(new Card.Gap(3));
                body.add(new Card.Para(lockedHere, Kit.MUTED));
            } else {
                left.add(button("fix", "checkengine.find.fix.mod.button"));
            }
            if (lockedHere == null) fix = () -> {
                done.run();
                List<String> locked = StripMine.switchOff(mods(), plan);
                // NeoForge 26.1 holds the jars open until the game exits: rename those on the way out.
                if (!locked.isEmpty()) {
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> StripMine.switchOff(mods(), locked)));
                }
                open = false;
                Minecraft.getInstance().stop();
            };
        } else if (s.gaveUp()) {
            body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.find.gaveup.1"), Kit.TEXT));
            body.add(new Card.Gap(3));
            body.add(new Card.Para(tr("checkengine.find.gaveup.2"), Kit.MUTED));
        } else {
            body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.find.stuck", String.join(", ", s.suspects())), Kit.TEXT));
            body.add(new Card.Gap(3));
            body.add(new Card.Para(backLine(s), Kit.MUTED));
        }
        editsLine(body, s);
        body.add(new Card.Gap(5));
        body.add(new Card.Row("mods", tr("checkengine.find.open_mods"), null));
        String headline = found != null ? tr(s.configs() ? "checkengine.find.result.config.title" : "checkengine.find.result.mod.title")
                : tr(s.gaveUp() ? "checkengine.find.result.gaveup.title" : "checkengine.find.result.stuck.title");
        // The code of this result (CE-10) sits where Crash Help has its own
        Card.Header header = new Card.Header(found != null ? Kit.Icon.GREEN_LAMP : Kit.Icon.AMBER_LAMP, headline,
                tr("checkengine.find.result.sub"), found != null ? Kit.GREEN : Kit.AMBER, "CE-10", null).withoutHelp();
        CardScreen screen = new CardScreen(headline, (tab, dropped) -> new Card.Spec(header, List.of(new Card.Tab(null, body)), 0,
                new Card.Bar(left, found != null, List.of(button("close", "checkengine.screen.continue")), null)), leave);
        screen.on("close", leave).on("mods", () -> Util.getPlatform().openFile(mods().toFile()));
        if (fix != null) screen.on("fix", fix);
        return show(screen);
    }

    /** "Every mod is switched back on.", or the ones that aren't, by name (0.31.2). */
    private static String backLine(StripMine.State s) {
        return s.disabled().isEmpty() ? tr("checkengine.find.result.mods_back") : tr("checkengine.find.still_off", String.join(", ", s.disabled()));
    }

    /** "Stop the search?": one wrong click shouldn't throw away a search that's rounds in. */
    private static void askStop(Screen round, Screen title) {
        Runnable cancel = () -> go(show(round));
        go(show(CardScreen.page(Kit.Icon.RED_LAMP, tr("checkengine.find.stop.name"), tr("checkengine.find.stop.sub"), Kit.RED,
                List.of(new Card.Para(tr("checkengine.find.stop.sure"), Kit.TEXT)),
                List.of(button("stop", "checkengine.find.stop")), false, List.of(button("close", "checkengine.screen.cancel")), cancel)
                .on("close", cancel).on("stop", () -> stop(title))));
    }

    /**
     * During a search the loader's "warnings while loading" screen only says what the test switched off (a missing
     * performance mod...). Skip it like Proceed would. Returns true if it did; error screens are never skipped, and the
     * worlds page still comes on the title screen.
     */
    static boolean skipWarnings(Screen screen) {
        if (screen == null || !screen.getClass().getName().endsWith(".LoadingErrorScreen")) return false;
        if (StripMine.running(BootCheck.outputFolder()) == null) return false;
        try {
            java.lang.reflect.Field errors = screen.getClass().getDeclaredField("modLoadErrors");
            errors.setAccessible(true);
            if (!((java.util.List<?>) errors.get(screen)).isEmpty()) return false;
            Runnable next;
            try {
                java.lang.reflect.Field task = screen.getClass().getDeclaredField("nextScreenTask");
                task.setAccessible(true);
                next = (Runnable) task.get(screen);
            } catch (NoSuchFieldException e) {
                next = () -> Minecraft.getInstance().setScreen(null); // Forge 1.20.1's Proceed does this
            }
            Minecraft.getInstance().execute(next);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false; // the player clicks Proceed themselves
        }
    }

    private static void stop(Screen title) {
        List<Block> body = new ArrayList<>();
        boolean all = false;
        String name = "checkengine.find.stopped.name";
        try {
            StripMine.State stopped = StripMine.stop(mods(), BootCheck.outputFolder());
            all = stopped == null || stopped.disabled().isEmpty();
            body.add(all ? new Card.Para(tr("checkengine.find.stopped.text"), Kit.TEXT)
                    : new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.find.still_off", String.join(", ", stopped.disabled())), Kit.TEXT));
            editsLine(body, stopped);
            StripMine.clear(BootCheck.outputFolder());
        } catch (IOException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't stop Find the Bad Mod", e);
            all = false;
            name = "checkengine.find.stopped.failed.name";
            body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.find.stopped.failed"), Kit.TEXT));
        }
        go(show(CardScreen.page(all ? Kit.Icon.GREEN_LAMP : Kit.Icon.AMBER_LAMP, tr(name),
                tr(all ? "checkengine.find.stopped.sub" : "checkengine.find.stopped.partly.sub"), all ? Kit.GREEN : Kit.AMBER,
                body,
                List.of(button("quit", "checkengine.screen.quit")), true, List.of(button("close", "checkengine.screen.continue")),
                () -> go(title))
                .on("quit", () -> {
                    open = false;
                    Minecraft.getInstance().stop();
                }).on("close", () -> go(title))));
    }

    private static Screen show(Screen s) {
        showing = s;
        open = true;
        return s;
    }

    private static int countMods() {
        try (Stream<Path> f = Files.list(mods())) {
            return (int) f.filter(p -> p.getFileName().toString().endsWith(".jar")).count() - 1;
        } catch (IOException e) {
            return 0;
        }
    }

    private static String tr(String key, Object... args) {
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
