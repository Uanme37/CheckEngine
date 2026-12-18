package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.forge.CheckEngine;
import checkengine.core.crash.BrokenConfig;
import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.crash.DatapackFail;
import checkengine.core.model.ModJar;
import checkengine.core.scan.Report;
import checkengine.core.ui.Answer;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * "Errors in currently selected datapacks prevented the world from loading": the game's screen names nobody, so this
 * one comes first when the log does. Continue goes on to the game's own screen. Also the page after a broken settings
 * file was renamed, which Crash Help uses too.
 */
final class DatapackFailScreen {
    private DatapackFailScreen() {}

    /** The page in front of {@code games} (the game's own screen), or null when the log names nothing. */
    static Screen before(Screen games) {
        Path game = FMLPaths.GAMEDIR.get();
        Report report = BootCheck.ready();
        if (report == null) return null;
        String log;
        try {
            log = new String(Files.readAllBytes(game.resolve("logs").resolve("latest.log")), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
        Set<String> installed = new HashSet<>();
        for (ModJar jar : report.jars()) {
            jar.mods().forEach(m -> installed.add(m.modId()));
            jar.nestedMods().forEach(m -> installed.add(m.modId()));
        }
        DatapackFail.Result r = DatapackFail.of(game, log, installed,
                DatapackFail.switchedOff(game.resolve("mods"),
                        report.options().loader() == checkengine.core.scan.ScanOptions.Loader.FORGE));
        if (r == null) return null;
        CheckEngine.LOGGER.info("Check Engine: the world didn't open: {} {}", r.kind(), r.mod());
        Runnable close = () -> Minecraft.getInstance().setScreen(games);
        String name = r.jar() != null ? r.jar().name() : modName(r.mod());
        List<Block> body = new ArrayList<>();
        List<Card.Button> left = new ArrayList<>();
        boolean config = r.kind() == DatapackFail.Kind.CONFIG;
        Confidence sure = config ? Confidence.SURE : Confidence.LIKELY;
        body.add(Answer.lamp(sure, tr(Answer.key(sure)), config ? r.config().path() : name));
        body.add(new Card.Gap(6));
        switch (r.kind()) {
            case CONFIG -> {
                body.add(new Card.Para(tr("checkengine.datapack.config"), Kit.TEXT));
                body.add(new Card.Para(tr("checkengine.config.rename.note", modName(r.mod())), Kit.TEXT));
                kept(body, r.config());
                dovetail(body, r.config());
                if (keptDate(r.config()) != null) left.add(new Card.Button("copyback", tr("checkengine.config.copy")));
                left.add(new Card.Button("rename", tr("checkengine.config.rename")));
            }
            case SWITCHED_OFF -> {
                body.add(new Card.Para(tr("checkengine.datapack.off"), Kit.TEXT));
                body.add(new Card.Para(tr("checkengine.datapack.off.fix"), Kit.TEXT));
                left.add(new Card.Button("on", tr("checkengine.datapack.switch_on")));
            }
            case MISSING -> {
                body.add(new Card.Para(tr("checkengine.datapack.missing"), Kit.TEXT));
                body.add(new Card.Para(tr("checkengine.datapack.missing.fix"), Kit.TEXT));
                if (r.dimension()) {
                    // the fix mod is only named where its own page lists a file for this Minecraft
                    body.add(new Card.Para(tr("checkengine.datapack.dimension") + (DatapackFail.dimensionFixMod(report.options().minecraftVersion())
                            ? " " + tr("checkengine.datapack.dimension.fix") : ""), Kit.MUTED));
                }
            }
            case MOD -> {
                body.add(new Card.Para(tr("checkengine.datapack.mod"), Kit.TEXT));
                body.add(new Card.Para(tr("checkengine.datapack.mod.fix"), Kit.TEXT));
            }
        }
        body.add(new Card.Gap(3));
        body.add(new Card.Para(tr("checkengine.datapack.next"), Kit.MUTED));
        return CardScreen.page(Kit.Icon.RED_LAMP, tr("checkengine.datapack.name"), tr("checkengine.datapack.sub"), Kit.RED, body, left,
                !left.isEmpty(), List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close)
                .on("close", close)
                .on("rename", () -> Minecraft.getInstance().setScreen(rename(r.config(), games)))
                .on("copyback", () -> Minecraft.getInstance().setScreen(putBack(r.config(), games)))
                .on("on", () -> Minecraft.getInstance().setScreen(switchOn(r.jar(), games)));
    }

    /** "Dovetail has a copy of it with your settings from 10 Dec 20:41.", when that is so. */
    static void dovetail(List<Block> body, BrokenConfig.Found found) {
        String copy = BrokenConfig.dovetailCopy(found);
        if (copy != null) {
            body.add(new Card.Para(checkengine.core.text.Lang.get("window.config.dovetail", checkengine.core.ui.UiText.date(copy)), Kit.MUTED));
        }
    }

    /** When Check Engine kept a good copy of the broken file ("2026-12-10T20:41"), else null. */
    static String keptDate(BrokenConfig.Found found) {
        return BrokenConfig.goodCopyDate(found, BootCheck.outputFolder());
    }

    /** What "Put the last good copy back" does, when there is such a copy. */
    static void kept(List<Block> body, BrokenConfig.Found found) {
        String date = keptDate(found);
        if (date != null) body.add(new Card.Para(tr("checkengine.config.copy.note", checkengine.core.ui.UiText.date(date)), Kit.TEXT));
    }

    /** Puts the kept copy in the broken file's place; the broken file is moved aside as .broken first. */
    static Screen putBack(BrokenConfig.Found found, Screen next) {
        Runnable close = () -> Minecraft.getInstance().setScreen(next);
        boolean ok;
        String text;
        try {
            String date = keptDate(found);
            String aside = BrokenConfig.putBack(found, BootCheck.outputFolder());
            CheckEngine.LOGGER.info("Check Engine: put the kept copy of a broken config back: {}, the broken one is now {}", found.path(), aside);
            text = tr("checkengine.config.copied", found.path(), checkengine.core.ui.UiText.date(date), aside);
            ok = true;
        } catch (IOException | RuntimeException e) {
            text = checkengine.core.ui.Problem.say(BootCheck.outputFolder(), "put a kept config back", e);
            ok = false;
        }
        List<Block> body = new ArrayList<>(List.of(new Card.Para(text, Kit.TEXT)));
        if (ok) body.add(new Card.Para(tr("checkengine.config.copied.next"), Kit.TEXT));
        return result(ok, tr(ok ? "checkengine.config.copied.name" : "checkengine.config.not_copied.name"), body, close);
    }

    /** Renames the broken settings file and says what it is called now. */
    static Screen rename(BrokenConfig.Found found, Screen next) {
        Runnable close = () -> Minecraft.getInstance().setScreen(next);
        boolean ok;
        String text;
        try {
            String now = BrokenConfig.rename(found);
            CheckEngine.LOGGER.info("Check Engine: renamed a broken config: {} is now {}", found.path(), now);
            text = tr("checkengine.config.renamed", found.path(), now);
            ok = true;
        } catch (IOException | RuntimeException e) {
            text = checkengine.core.ui.Problem.say(BootCheck.outputFolder(), "rename a broken config", e);
            ok = false;
        }
        List<Block> body = new ArrayList<>(List.of(new Card.Para(text, Kit.TEXT)));
        if (ok) body.add(new Card.Para(tr("checkengine.config.renamed.next", modName(found.mod())), Kit.TEXT));
        return result(ok, tr(ok ? "checkengine.config.renamed.name" : "checkengine.config.not_renamed.name"), body, close);
    }

    private static Screen switchOn(DatapackFail.Off jar, Screen next) {
        Runnable close = () -> Minecraft.getInstance().setScreen(next);
        boolean ok;
        String text;
        try {
            checkengine.core.scan.GoodLaunch.changedOnDisk(BootCheck.outputFolder());
            DatapackFail.switchOn(jar.file());
            text = tr("checkengine.datapack.on", jar.name());
            ok = true;
        } catch (IOException | RuntimeException e) {
            text = checkengine.core.ui.Problem.say(BootCheck.outputFolder(), "switch a mod back on", e);
            ok = false;
        }
        return result(ok, tr(ok ? "checkengine.datapack.on.name" : "checkengine.datapack.not_on.name"), List.of(new Card.Para(text, Kit.TEXT)), close);
    }

    private static Screen result(boolean ok, String name, List<Block> body, Runnable close) {
        return CardScreen.page(ok ? Kit.Icon.GREEN_LAMP : Kit.Icon.RED_LAMP, name,
                tr(ok ? "checkengine.config.nothing_deleted" : "checkengine.config.nothing_changed"), ok ? Kit.GREEN : Kit.RED, body, List.of(),
                false, List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close).on("close", close);
    }

    /** The mod's name: an answer never shows its ID when a name is known. */
    private static String modName(String id) {
        Report report = BootCheck.ready();
        // a mod taken out since the modpack last worked is called what its own jar called it
        return checkengine.core.scan.ModNames.of(report).remembering(report == null ? null : report.changes()).onScreen().shown(id);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
