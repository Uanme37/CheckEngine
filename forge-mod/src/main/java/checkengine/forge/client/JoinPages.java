package checkengine.forge.client;

import checkengine.core.scan.Finding;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Join Help's pages, the same on every game version: the mods-don't-match card, "Fix it" working and done. What each
 * loader's kick screen says is read in JoinMismatchScreen (one per loader); this class only lays the answer out.
 */
final class JoinPages {
    private JoinPages() {}

    static String mismatchTitle() {
        return tr("checkengine.join.mismatch.name");
    }

    /**
     * Can't join, mods don't match: what to add, remove or update, each with its fix. Clicks: "fix", "mods", "report",
     * "details", "close".
     *
     * @param canFix whether Check Engine can do part of it (then Fix it is the copper button)
     */
    static Card.Spec mismatch(List<Finding> findings, boolean canFix) {
        // a launcher Check Engine may not switch mods in: no Fix it, one line instead (0.31)
        String locked = canFix ? checkengine.core.scan.Launcher.lockedLine() : null;
        if (locked != null) canFix = false;
        List<Block> body = new ArrayList<>();
        boolean first = true;
        for (Finding f : findings) {
            if (!first) body.add(new Card.Gap(4));
            first = false;
            if (f.fix() != null && !f.fix().isBlank()) body.add(new Card.Lamp(Card.LampKind.CRASHED, f.title(), Kit.TEXT, "\n" + f.fix(), Kit.MUTED));
            else body.add(new Card.Lamp(Card.LampKind.CRASHED, f.title(), Kit.TEXT));
        }
        body.add(new Card.Gap(5));
        body.add(new Card.Divider());
        body.add(new Card.Gap(4));
        if (canFix) {
            body.add(new Card.Para(tr("checkengine.join.fix.what"), Kit.MUTED));
            body.add(new Card.Gap(4));
        }
        if (locked != null) {
            body.add(new Card.Para(locked, Kit.MUTED));
            body.add(new Card.Gap(4));
        }
        body.add(new Card.Row("mods", tr("checkengine.find.open_mods"), null));
        body.add(new Card.Gap(2));
        body.add(new Card.Row("report", tr("checkengine.warnings.report"), tr("checkengine.join.report.summary")));
        body.add(new Card.Gap(2));
        body.add(new Card.Row("details", tr("checkengine.join.details"), tr("checkengine.join.details.summary")));
        Card.Header header = new Card.Header(Kit.Icon.RED_LAMP, mismatchTitle(), findings.size() == 1
                ? tr("checkengine.join.mismatch.one") : tr("checkengine.join.mismatch.many", findings.size()), Kit.RED, null, null)
                .withoutHelp();
        return new Card.Spec(header, List.of(new Card.Tab(null, body)), 0, new Card.Bar(
                canFix ? List.of(new Card.Button("fix", tr("checkengine.join.fix"))) : List.of(), canFix,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), null));
    }

    /** "Fix it" is running: nothing to press. */
    static Screen working() {
        return CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.join.working.name"), tr("checkengine.rescue.working.sub"), Kit.AMBER,
                List.of(new Card.Para(tr("checkengine.join.working.1"), Kit.TEXT), new Card.Para(tr("checkengine.join.working.2"), Kit.MUTED)),
                List.of(), false, List.of(), () -> { });
    }

    /**
     * What "Fix it" did and what is left for the player.
     *
     * @param done     one line per thing done or not done, as the fix reports them
     * @param changed  whether any mod was changed (then the game has to restart, and Undo is offered)
     * @param pages    web pages of the mods the player has to download themselves
     * @param undo     puts the mods back the way they were
     */
    static Screen result(List<String> done, List<Boolean> wasChange, List<String> pages, Screen back, Runnable undo) {
        boolean changed = wasChange.contains(Boolean.TRUE);
        List<Block> body = new ArrayList<>();
        for (int i = 0; i < done.size(); i++) body.add(new Card.Para(done.get(i), wasChange.get(i) ? Kit.TEXT : Kit.MUTED));
        if (done.isEmpty()) body.add(new Card.Para(tr("checkengine.join.result.nothing"), Kit.TEXT));
        if (changed) {
            body.add(new Card.Gap(4));
            body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.join.result.restart"), Kit.TEXT));
        }
        if (changed) {
            body.add(new Card.Gap(2));
            body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.join.result.worlds"), Kit.TEXT));
        }
        if (!pages.isEmpty()) {
            body.add(new Card.Gap(5));
            body.add(new Card.Row("pages", tr("checkengine.join.pages"), tr("checkengine.join.pages.summary")).keepingSummary());
        }
        List<Card.Button> left = new ArrayList<>();
        if (changed) {
            left.add(new Card.Button("quit", tr("checkengine.screen.quit")));
            left.add(new Card.Button("undo", tr("checkengine.join.undo")));
        }
        Runnable close = () -> Minecraft.getInstance().setScreen(back);
        return CardScreen.page(changed ? Kit.Icon.GREEN_LAMP : Kit.Icon.AMBER_LAMP,
                tr(changed ? "checkengine.join.result.fixed.name" : "checkengine.join.result.none.name"),
                tr(changed ? "checkengine.join.result.fixed.sub" : "checkengine.join.result.none.sub"), changed ? Kit.GREEN : Kit.AMBER,
                body, left, changed, List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close)
                .on("close", close)
                .on("quit", () -> Minecraft.getInstance().stop())
                .on("pages", () -> pages.forEach(p -> Util.getPlatform().openUri(java.net.URI.create(p))))
                .on("undo", () -> {
                    undo.run();
                    close.run();
                });
    }

    private static String tr(String key, Object... args) {
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
