package checkengine.forge;

import checkengine.core.scan.StartupTimes;
import java.lang.management.ManagementFactory;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;

/**
 * Splits the whole launch into phases: finding mods, setting them up, the rest. No time per mod: most of a mod's work
 * happens while it's built, which can't be timed per mod.
 */
public final class StartupTimer {
    private static final long JVM_START = ManagementFactory.getRuntimeMXBean().getStartTime();
    private static volatile long modsStartedAt;
    private static volatile long loadCompleteAt;
    private static volatile boolean finished;

    private StartupTimer() {}

    /** Called from our mod's constructor. */
    static void install(IEventBus ourBus) {
        modsStartedAt = System.currentTimeMillis();
        ourBus.addListener(EventPriority.LOWEST, false, FMLLoadCompleteEvent.class, e -> loadCompleteAt = System.currentTimeMillis());
    }

    /** Whether every mod has finished loading: the next screen to open is the first one the player sees. */
    public static boolean loaded() {
        return loadCompleteAt > 0;
    }

    /** Called once, when the title screen opens or the dedicated server is ready. */
    public static void finish(boolean server) {
        finish(server, true);
    }

    /**
     * As {@link #finish(boolean)}; {@code title} false = a start that skipped the title screen (the launcher joined a
     * server or world directly), stopped at the first screen after loading (0.27).
     */
    public static void finish(boolean server, boolean title) {
        if (finished) return;
        finished = true;
        try {
            long now = System.currentTimeMillis();
            long loaded = loadCompleteAt > 0 ? loadCompleteAt : now;
            // without the time the window before loading stood open: the player was reading, the game wasn't starting
            StartupTimes.Data data = StartupTimes.measured(JVM_START, modsStartedAt, loaded, now,
                    StartupTimes.windowOpenMs(), LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString());
            StartupTimes.save(BootCheck.outputFolder(), data, server);
            checkengine.core.scan.CostClock.save(BootCheck.outputFolder());
            CheckEngine.LOGGER.info("{}", checkengine.core.scan.CostClock.summary());
            // The last ~10 starts, for the usual time and the slower notice (not during Misfire: half the pack is off)
            // once the scan is done (never waiting for it on the game's thread)
            BootCheck.whenReady(report -> {
                if (checkengine.core.strip.StripMine.running(BootCheck.outputFolder()) != null) return;
                try {
                    checkengine.core.scan.LaunchHistory.record(BootCheck.outputFolder(),
                            checkengine.core.scan.PackSnapshot.of(report.jars(), report.options()),
                            data.totalMs(), data.when());
                } catch (java.io.IOException e) {
                    CheckEngine.LOGGER.warn("Check Engine: couldn't save the launch history", e);
                }
            });
            CheckEngine.LOGGER.info("Check Engine: {} in {} (details: {})", server ? "server ready" : title ? "title screen" : "first screen (the title screen was skipped)",
                    StartupTimes.time(data.totalMs()), BootCheck.outputFolder().resolve(StartupTimes.REPORT_FILE));
        } catch (Exception e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't save startup times", e);
        }
    }
}
