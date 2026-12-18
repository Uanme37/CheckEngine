package checkengine.client;

import checkengine.ui.CardScreen;
import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.core.scan.Finding;
import checkengine.core.scan.JoinMismatch;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import checkengine.core.scan.JoinMismatch.PlayerMod;
import checkengine.core.scan.Report;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.gui.ModMismatchDisconnectedScreen;

/** Replaces NeoForge's "mod mismatch" kick screen with which mods to add, remove or update. */
public final class JoinMismatchScreen extends CardScreen {
    private static final String KEY = "neoforge.network.negotiation.failure.";

    private JoinMismatchScreen(ModMismatchDisconnectedScreen original, Screen back, List<Finding> findings,
                               List<Failure> failures) {
        // The card itself is JoinPages.mismatch, the same on every game version; this class reads the loader's screen.
        super(JoinPages.mismatchTitle(), (tab, dropped) -> JoinPages.mismatch(findings,
                failures.stream().anyMatch(f -> f.kind() != Kind.OTHER)), () -> Minecraft.getInstance().setScreen(back));
        on("close", () -> Minecraft.getInstance().setScreen(back));
        // Switches off mods the server doesn't have and opens the pages of the ones to download; Undo puts it back
        on("fix", () -> JoinFixScreens.start(failures, back));
        on("mods", () -> Util.getPlatform().openFile(FMLPaths.MODSDIR.get().toFile()));
        on("report", () -> Util.getPlatform().openFile(reportFile().toFile()));
        // the loader's own list of the channels that didn't match
        on("details", () -> Minecraft.getInstance().setScreen(original));
    }

    static Path reportFile() {
        return BootCheck.outputFolder().resolve("join-report.txt");
    }

    /** Our screen in place of NeoForge's, or null if we can't read what went wrong (then NeoForge's stays). */
    static Screen replace(ModMismatchDisconnectedScreen screen) {
        try {
            Map<Identifier, Component> channels = read(screen, "mismatchedChannelData");
            Screen back = read(screen, "parent");
            List<Failure> failures = new ArrayList<>();
            channels.forEach((id, reason) -> failures.add(failure(id.toString(), reason)));
            if (failures.isEmpty()) return null;

            Map<String, PlayerMod> mine = new HashMap<>();
            ModList.get().getMods().forEach(m -> mine.put(m.getModId(),
                    new PlayerMod(m.getDisplayName(), m.getVersion().toString())));
            List<Finding> findings = JoinMismatch.explain(failures, mine, "NeoForge");

            // No server address: this file goes into help files people share.
            Files.createDirectories(BootCheck.outputFolder());
            Files.writeString(reportFile(), JoinMismatch.toText(null, findings),
                    StandardCharsets.UTF_8);
            CheckEngine.LOGGER.warn("Check Engine: couldn't join, {}. Details: {}", Report.summary(findings), reportFile());
            return new JoinMismatchScreen(screen, back == null ? new TitleScreen() : back, JoinMismatch.explain(failures, mine, "NeoForge", true), failures); // names blue on screen only (0.31)
        } catch (ReflectiveOperationException | RuntimeException | IOException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't explain the mod mismatch, showing NeoForge's screen", e);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T read(Object o, String field) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    /** NeoForge's reason is a translation key; it may be wrapped in "Channel of mod X failed: ...". */
    private static Failure failure(String channel, Component reason) {
        Component inner = reason;
        String name = null;
        if (reason.getContents() instanceof TranslatableContents t && t.getKey().equals(KEY + "mod")
                && t.getArgs().length > 1 && t.getArgs()[1] instanceof Component c) {
            inner = c;
            // The mod's name as NeoForge shows it ("CE Server Only"): a mod the player lacks has no name here
            // otherwise, and the card would show its ID (2026-12-02)
            Object n = t.getArgs()[0];
            String s = n instanceof Component nc ? nc.getString() : n == null ? null : n.toString();
            if (s != null && !s.isBlank()) name = s.strip();
        }
        String key = inner.getContents() instanceof TranslatableContents t ? t.getKey() : "";
        Kind kind;
        if (key.equals(KEY + "missing.server.client")) kind = Kind.MISSING_ON_PLAYER;
        else if (key.equals(KEY + "missing.client.server")) kind = Kind.MISSING_ON_SERVER;
        else if (key.startsWith(KEY + "flow.") || key.startsWith(KEY + "version.")) kind = Kind.DIFFERENT;
        else kind = Kind.OTHER;
        return new Failure(channel, kind, inner.getString(), name, null);
    }
}
