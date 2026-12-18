package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.core.scan.ReportSections;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The /checkengine scan report in game: each finding with its lines, opened from "Open report" in chat. */
final class ReportScreen {
    private ReportScreen() {}

    static Screen open() {
        Path file = BootCheck.outputFolder().resolve("scan-report.txt");
        Runnable close = () -> Minecraft.getInstance().setScreen(null);
        // "Done": this page is opened from the chat, it isn't in front of the game starting
        List<Card.Button> done = List.of(new Card.Button("close", tr("checkengine.screen.done")));
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return CardScreen.page(Kit.Icon.OFF_LAMP, tr("checkengine.report.none.name"), tr("checkengine.report.none.sub"), Kit.MUTED,
                    List.of(new Card.Para(tr("checkengine.report.none.1"), Kit.TEXT), new Card.Para(tr("checkengine.report.none.2"), Kit.MUTED)),
                    List.of(), false, done, close).on("close", close);
        }
        ReportSections.Parsed report = ReportSections.parse(text);
        List<Block> body = new ArrayList<>();
        // names for reading only: the text file keeps the IDs, which is what a modpack maker searches for
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.of(BootCheck.ready()).onScreen();
        boolean problems = false;
        boolean warnings = false;
        for (ReportSections.Block b : report.blocks()) {
            problems |= b.severity().equals("ERROR");
            warnings |= b.severity().equals("WARNING");
            if (!body.isEmpty()) body.add(new Card.Gap(5));
            body.add(new Card.Lamp(switch (b.severity()) {
                case "ERROR" -> Card.LampKind.CRASHED;
                case "WARNING" -> Card.LampKind.WARNING;
                default -> Card.LampKind.OFF;
            }, names.title(b.title()), Kit.TEXT));
            for (ReportSections.Entry e : b.lines()) {
                body.add(switch (e.kind()) {
                    case ITEM -> new Card.Para("- " + e.text(), Kit.TEXT);
                    case MORE -> new Card.Para("   " + e.text(), Kit.MUTED);
                    case HEADING -> new Card.Para(e.text(), Kit.TEXT);
                    case FIX -> new Card.Para(tr("checkengine.report.fix", names.with(b.title(), e.text())), Kit.TEXT);
                    case TEXT -> new Card.Para(e.text(), Kit.MUTED);
                });
            }
        }
        if (body.isEmpty()) body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.report.ok"), Kit.TEXT));
        body.add(new Card.Gap(5));
        body.add(new Card.Row("text", tr("checkengine.report.open_text"), tr("checkengine.report.open_text.summary")));
        // The report's own first line is the headline ("2 problems, 1 warning")
        String summary = report.summary().isEmpty() ? null : report.summary().replaceAll("\\.$", "");
        return CardScreen.page(problems ? Kit.Icon.RED_LAMP : warnings ? Kit.Icon.AMBER_LAMP : Kit.Icon.GREEN_LAMP,
                tr("checkengine.report.name"), summary == null ? tr("checkengine.report.sub") : summary,
                problems ? Kit.RED : warnings ? Kit.AMBER : Kit.GREEN, body, List.of(), false, done, close)
                .on("close", close).on("text", () -> Util.getPlatform().openFile(file.toFile()));
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
