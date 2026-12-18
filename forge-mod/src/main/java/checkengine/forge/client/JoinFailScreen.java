package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.core.crash.JoinFailure;
import checkengine.core.scan.Finding;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Kicked with "Invalid player data": in singleplayer the game's own log has the error, so say which mod did it and
 * what to do. On someone else's server the error is in the server's log, so say who can find it.
 */
final class JoinFailScreen {
    /** The time on a log line: "[21Oct2026 12:00:09.500]" or "[12:00:09]". */
    private static final Pattern TIME = Pattern.compile("(\\d{2}):(\\d{2}):(\\d{2})");

    private JoinFailScreen() {}

    /**
     * A kick that mods cause (0.30): one message too big, or one the game couldn't read. Null when the text on the
     * kick screen is neither, and then the game's own screen stays as it is.
     */
    static Screen kick(Screen back, String reason) {
        checkengine.core.scan.Report report = BootCheck.ready();
        java.util.Set<String> ids = new java.util.HashSet<>();
        if (report != null) {
            for (checkengine.core.model.ModJar jar : report.jars()) {
                jar.mods().forEach(m -> ids.add(m.modId()));
                jar.nestedMods().forEach(m -> ids.add(m.modId()));
            }
        }
        checkengine.core.crash.KickReasons.Result r = checkengine.core.crash.KickReasons.of(reason, ids);
        if (r == null) return null;
        Runnable close = () -> Minecraft.getInstance().setScreen(back);
        String key = r.kind() == checkengine.core.crash.KickReasons.Kind.TOO_BIG ? "checkengine.kick.big" : "checkengine.kick.unreadable";
        List<Block> body = new ArrayList<>();
        body.add(new Card.Para(tr(key + ".1"), Kit.TEXT));
        // whose message it was is a fact from the kick text itself, so it gets no confidence word
        if (r.mod() != null && report != null) {
            body.add(new Card.Para(tr("checkengine.kick.mod",
                    checkengine.core.scan.ModNames.of(report).onScreen().shown(r.mod())), Kit.TEXT));
        }
        body.add(new Card.Gap(3));
        body.add(new Card.Lamp(Card.LampKind.WARNING, tr(key + ".2"), Kit.TEXT));
        body.add(new Card.Gap(3));
        body.add(new Card.Para(tr("checkengine.kick.back"), Kit.MUTED));
        return CardScreen.page(Kit.Icon.AMBER_LAMP, tr(key + ".name"), tr(key + ".sub"), Kit.AMBER, body, List.of(), false,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close).on("close", close);
    }

    /** @param recentOnly only use a kick from the last two minutes (the player was just kicked) */
    static Screen of(Screen back, boolean recentOnly) {
        Runnable close = () -> Minecraft.getInstance().setScreen(back);
        Path logs = FMLPaths.GAMEDIR.get().resolve("logs");
        String log;
        try {
            log = new String(Files.readAllBytes(logs.resolve("latest.log")), StandardCharsets.UTF_8); // lenient: logs can hold odd bytes
        } catch (Exception e) {
            log = null;
        }
        JoinFailure.Result r = log == null ? null : JoinFailure.fromLog(log, BootCheck.ready());
        if (r != null && recentOnly && !recent(log)) r = null;
        if (r == null) {
            // The reason is on the server: say who can find it.
            return CardScreen.page(Kit.Icon.AMBER_LAMP, tr("checkengine.join.server.name"), tr("checkengine.join.invalid_data"), Kit.AMBER,
                    List.of(new Card.Para(tr("checkengine.join.server.1"), Kit.TEXT), new Card.Gap(3),
                            new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.join.server.2"), Kit.TEXT), new Card.Gap(3),
                            new Card.Para(tr("checkengine.join.server.3"), Kit.MUTED)),
                    List.of(), false, List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close).on("close", close);
        }
        JoinFailure.markShown(BootCheck.outputFolder(), r);
        return explained(r, tr("checkengine.join.failed.name"), close);
    }

    /** On the title screen: the last session had a kick nobody explained (the popup missed it). Null when none. */
    static Screen lastSession(Screen next) {
        JoinFailure.Result r = JoinFailure.lastSession(FMLPaths.GAMEDIR.get(),
                BootCheck.outputFolder(), BootCheck.ready());
        if (r == null) return null;
        return explained(r, tr("checkengine.join.failed.last.name"), () -> {
            JoinFailure.markShown(BootCheck.outputFolder(), r);
            Minecraft.getInstance().setScreen(next);
        });
    }

    private static Screen explained(JoinFailure.Result r, String headline, Runnable close) {
        Path logs = FMLPaths.GAMEDIR.get().resolve("logs");
        Finding f = r.finding();
        List<Block> body = new ArrayList<>();
        // What happened, then the fix: it's what the player came for. The full error is in the log (the row below).
        List<Object> parts = new ArrayList<>(List.of(f.title(), Kit.TEXT));
        for (String l : f.detail().split("\n")) {
            parts.add("\n" + (l.startsWith("The error:") ? oneLine(l) : l));
            parts.add(Kit.MUTED);
        }
        body.add(new Card.Lamp(Card.LampKind.CRASHED, parts.toArray()));
        body.add(new Card.Gap(4));
        body.add(new Card.Heading(tr("checkengine.crash.tab.fix")));
        body.add(new Card.Para(f.fix(), Kit.TEXT));
        body.add(new Card.Gap(5));
        body.add(new Card.Row("logs", tr("checkengine.join.open_logs"), tr("checkengine.join.open_logs.summary")));
        return CardScreen.page(Kit.Icon.RED_LAMP, headline, tr("checkengine.join.invalid_data"), Kit.RED, body, List.of(), false,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), close)
                .on("close", close).on("logs", () -> Util.getPlatform().openFile(logs.toFile()));
    }

    /** "The error: NullPointerException: Cannot invoke ...", without the exception's package. */
    private static String oneLine(String error) {
        return error.replaceFirst("^The error: (?:[a-z0-9_]+\\.)+", "The error: ");
    }

    /** True when the last "Couldn't place player in world" line is from the last two minutes. */
    private static boolean recent(String log) {
        int at = log.lastIndexOf("Couldn't place player in world");
        int start = log.lastIndexOf('\n', at) + 1;
        Matcher m = TIME.matcher(log.substring(start, at));
        if (!m.find()) return true; // no time on the line: trust it
        LocalTime t = LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        long seconds = Duration.between(t, LocalTime.now()).getSeconds();
        if (seconds < 0) seconds += 24 * 3600; // past midnight
        return seconds <= 120;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
