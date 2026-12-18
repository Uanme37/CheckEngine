package checkengine.client;

import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.core.scan.Finding;
import checkengine.core.scan.Quiet;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * WARNINGS (PROBLEMS FOUND when one of them will stop a mod or the game): shown once before the title screen when the
 * check of the modpack found something. Every finding with its fix in a body that scrolls, one bottom bar, "?" top
 * right. Nothing here is a recommended action, so no button is copper.
 */
public final class BootWarningScreen extends CardScreen {
    BootWarningScreen(Screen next, List<Finding> findings) {
        this(next, findings, new Screen[1]);
    }

    private BootWarningScreen(Screen next, List<Finding> findings, Screen[] self) {
        super(title(errors(findings)),
                (tab, dropped) -> spec(findings, dropped != null), () -> leave(next));
        self[0] = this;
        on("close", () -> leave(next));
        on("help", () -> Minecraft.getInstance().setScreen(help(self[0])));
        on("hide", () -> {
            Quiet.gotIt(BootCheck.outputFolder(), findings);
            leave(next);
        });
        // a lever, as on SETTINGS: it flips where it is and the player stays on the screen
        on("quiet", () -> {
            try {
                Quiet.setOnlyWhenItBreaks(BootCheck.outputFolder(), !Quiet.onlyWhenItBreaks(BootCheck.outputFolder()));
            } catch (IOException e) {
                CheckEngine.LOGGER.warn("Check Engine: couldn't save the warnings switch", e);
            }
            ((CardScreen) self[0]).refresh();
        });
        on("report", () -> Util.getPlatform().openFile(BootCheck.reportFile().toFile()));
    }

    /** The page title in capitals: PROBLEMS FOUND, or WARNINGS (the word is kept once, as the tab writes it). */
    private static String title(boolean problems) {
        return problems ? tr("checkengine.warnings.problems.name")
                : tr("checkengine.warnings.name").toUpperCase(java.util.Locale.ROOT);
    }

    private static boolean errors(List<Finding> findings) {
        return findings.stream().anyMatch(f -> f.severity() == Finding.Severity.ERROR);
    }

    private static Card.Spec spec(List<Finding> findings, boolean reportDropped) {
        List<Finding> problems = findings.stream().filter(f -> f.severity() == Finding.Severity.ERROR).toList();
        List<Finding> warnings = findings.stream().filter(f -> f.severity() != Finding.Severity.ERROR).toList();
        boolean bad = !problems.isEmpty();
        List<String> counts = new ArrayList<>();
        if (bad) counts.add(problems.size() == 1 ? tr("checkengine.warnings.count.problem")
                : tr("checkengine.warnings.count.problems", problems.size()));
        if (!warnings.isEmpty()) counts.add(warnings.size() == 1 ? tr("checkengine.warnings.count.warning")
                : tr("checkengine.warnings.count.warnings", warnings.size()));
        Card.Header header = new Card.Header(bad ? Kit.Icon.RED_LAMP : Kit.Icon.AMBER_LAMP,
                title(bad), String.join(", ", counts),
                bad ? Kit.RED : Kit.AMBER, null, null);

        List<Block> body = new ArrayList<>();
        // Names instead of IDs, for reading only: Don't show again saves the finding as it is, by its key
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.of(BootCheck.ready()).onScreen();
        boolean both = bad && !warnings.isEmpty();
        if (both) body.add(new Card.Heading(counts.get(0)));
        add(body, problems, Card.LampKind.CRASHED, names);
        if (both) {
            body.add(new Card.Gap(4));
            body.add(new Card.Heading(counts.get(1)));
        }
        add(body, warnings, Card.LampKind.WARNING, names);
        body.add(new Card.Gap(5));
        body.add(new Card.Divider());
        body.add(new Card.Gap(4));
        // the switch few players want sits in the list, not in the bar: the same lever as on SETTINGS
        boolean quiet = Quiet.onlyWhenItBreaks(BootCheck.outputFolder());
        body.add(new Card.Lever("quiet", tr("checkengine.switch.only_problems"), tr("checkengine.switch.only_problems.note"),
                quiet, tr(quiet ? "checkengine.screen.on" : "checkengine.screen.off")));
        // the bar had no room for it (a narrow window, or a longer language): it moves in here
        if (reportDropped) {
            body.add(new Card.Gap(2));
            body.add(new Card.Row("report", tr("checkengine.warnings.report"), tr("checkengine.warnings.report.summary")));
        }
        return new Card.Spec(header, List.of(new Card.Tab(null, body)), 0, new Card.Bar(
                List.of(new Card.Button("hide", tr("checkengine.warnings.hide"))), false,
                List.of(new Card.Button("report", tr("checkengine.warnings.report")),
                        new Card.Button("close", tr("checkengine.screen.continue"))), "report"));
    }

    /** Each finding: a lamp, its sentence, and its fix in grey under it. */
    private static void add(List<Block> body, List<Finding> list, Card.LampKind lamp, checkengine.core.scan.ModNames names) {
        boolean first = true;
        for (Finding raw : list) {
            Finding f = names.show(raw, List.of());
            if (!first) body.add(new Card.Gap(4));
            first = false;
            if (f.fix() != null && !f.fix().isBlank()) body.add(new Card.Lamp(lamp, f.title(), Kit.TEXT, "\n" + f.fix(), Kit.MUTED));
            else body.add(new Card.Lamp(lamp, f.title(), Kit.TEXT));
        }
    }

    /** "?": what this screen is, in plain words. */
    private static Screen help(Screen back) {
        List<Block> body = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            if (i > 1) body.add(new Card.Gap(4));
            body.add(new Card.Para(tr("checkengine.warnings.help." + i), i == 1 ? Kit.TEXT : Kit.MUTED));
        }
        return CardScreen.page(Kit.Icon.QUESTION, tr("checkengine.warnings.help.name"), tr("checkengine.warnings.help.sub"),
                Kit.MUTED, body, List.of(), false, List.of(new Card.Button("close", tr("checkengine.screen.done"))),
                () -> Minecraft.getInstance().setScreen(back)).on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    private static void leave(Screen next) {
        ClientEvents.done = true;
        Minecraft.getInstance().setScreen(next);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
