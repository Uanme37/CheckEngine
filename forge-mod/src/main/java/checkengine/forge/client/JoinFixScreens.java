package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.forge.CheckEngine;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.JoinMismatch.Failure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

/** "Fix it" on the can't-join screen: a working screen, then what was done and what's left for the player. */
final class JoinFixScreens {
    private JoinFixScreens() {}

    static void start(List<Failure> failures, Screen back) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(JoinPages.working());
        Thread t = new Thread(() -> {
            List<String> done;
            List<JoinFix.Step> steps = List.of();
            try {
                Path mods = FMLPaths.MODSDIR.get();
                Map<String, Path> jars = new HashMap<>();
                Map<String, String> names = new HashMap<>();
                ModList.get().getMods().forEach(m -> {
                    names.put(m.getModId(), m.getDisplayName());
                    Path file = m.getOwningFile().getFile().getFilePath();
                    // Only jars sitting in mods/, not mods packed inside another jar.
                    if (file != null && mods.equals(file.getParent()) && Files.isRegularFile(file)) jars.put(m.getModId(), file);
                });
                steps = JoinFix.plan(failures, jars, names);
                done = JoinFix.apply(steps, mods, BootCheck.outputFolder());
            } catch (Exception e) {
                CheckEngine.LOGGER.warn("Check Engine: join fix failed", e);
                done = List.of("Couldn't fix the mods. The game log has the details."); // no system message on screen: it can hold a folder path
            }
            List<String> result = done;
            List<JoinFix.Step> pages = steps.stream().filter(s -> s.action() == JoinFix.Action.OPEN_PAGE).toList();
            mc.execute(() -> mc.setScreen(result(result, pages, back)));
        }, "Check Engine join fix");
        t.setDaemon(true);
        t.start();
    }

    private static Screen result(List<String> done, List<JoinFix.Step> pages, Screen back) {
        // a line that names something done (switched off now or at the next start) is a change; the rest is why not
        List<Boolean> changes = done.stream().map(JoinFix::isChange).toList();
        return JoinPages.result(done, changes, pages.stream().map(JoinFix.Step::url).toList(), back, () -> {
            try {
                JoinFix.undo(FMLPaths.MODSDIR.get(), BootCheck.outputFolder());
            } catch (Exception e) {
                CheckEngine.LOGGER.warn("Check Engine: join fix undo failed", e);
            }
        });
    }
}
