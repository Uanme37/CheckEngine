package checkengine.forge.client;

import checkengine.ui.CardScreen;
import checkengine.core.scan.Finding;
import checkengine.core.scan.JoinMismatch;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import checkengine.core.scan.JoinMismatch.PlayerMod;
import checkengine.core.scan.Report;
import checkengine.forge.BootCheck;
import checkengine.forge.CheckEngine;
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
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.client.gui.ModMismatchDisconnectedScreen;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.ConnectionData.ModMismatchData;
import net.minecraftforge.network.NetworkRegistry;
import org.apache.commons.lang3.tuple.Pair;

/** Replaces Forge's "mod mismatch" kick screen with which mods to add, remove or update. */
public final class JoinMismatchScreen extends CardScreen {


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

    /** Our screen in place of Forge's, or null if we can't read what went wrong (then Forge's stays). */
    static Screen replace(ModMismatchDisconnectedScreen screen) {
        try {
            ModMismatchData data = read(screen, "modMismatchData");
            Screen back = read(screen, "parent");
            if (data == null || !data.containsMismatches()) return null;

            // Forge lists each channel with a version, or ABSENT when one side doesn't have it. "From server" means
            // the server is the side that's missing things; otherwise the player is.
            String absent = NetworkRegistry.ABSENT.version();
            boolean fromServer = data.mismatchedDataFromServer();
            List<Failure> failures = new ArrayList<>();
            data.mismatchedModData().forEach((ResourceLocation id, String version) -> {
                Pair<String, String> present = data.presentModData().get(id);
                String name = present == null ? null : present.getLeft();
                String presentVersion = present == null ? null : present.getRight();
                if (absent.equals(version)) {
                    failures.add(new Failure(id.toString(), fromServer ? Kind.MISSING_ON_SERVER : Kind.MISSING_ON_PLAYER,
                            null, name, fromServer ? null : presentVersion));
                } else {
                    failures.add(new Failure(id.toString(), Kind.DIFFERENT, null, name,
                            fromServer ? version : presentVersion));
                }
            });

            Map<String, PlayerMod> mine = new HashMap<>();
            ModList.get().getMods().forEach(m -> mine.put(m.getModId(),
                    new PlayerMod(m.getDisplayName(), m.getVersion().toString())));
            List<Finding> findings = JoinMismatch.explain(failures, mine, "Forge");

            // No server address: this file goes into help files people share.
            Files.createDirectories(BootCheck.outputFolder());
            Files.writeString(reportFile(), JoinMismatch.toText(null, findings),
                    StandardCharsets.UTF_8);
            CheckEngine.LOGGER.warn("Check Engine: couldn't join, {}. Details: {}", Report.summary(findings), reportFile());
            return new JoinMismatchScreen(screen, back == null ? new TitleScreen() : back, JoinMismatch.explain(failures, mine, "Forge", true), failures); // names blue on screen only (0.31)
        } catch (ReflectiveOperationException | RuntimeException | IOException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't explain the mod mismatch, showing Forge's screen", e);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T read(Object o, String field) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return (T) f.get(o);
    }
}
