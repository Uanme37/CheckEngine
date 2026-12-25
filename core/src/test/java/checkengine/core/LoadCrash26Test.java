package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.crash.CrashLines;
import org.junit.jupiter.api.Test;

/**
 * NeoForge 26.1 writes a crash while loading without a "Mod loading issue for" section: the mod is only named in
 * "- Name (id) has failed to load correctly". Crash Help needs that mod, or a mod that is already removed gets
 * "update it or remove it" instead of "no longer installed" (2026-12-02).
 */
class LoadCrash26Test {
    static final String REPORT = """
            ---- Minecraft Crash Report ----
            Time: 2026-12-02 08:29:59
            Description: Bootstrap

            net.neoforged.fml.ModLoadingException: Loading errors encountered:
            \t- Demo Gadgets (demogadgets) has failed to load correctly
            \t  java.lang.IllegalStateException: demo crash

            \tat net.neoforged.fml.ModLoader.waitForFuture(ModLoader.java:253) ~[loader-11.0.15.jar:11.0] {}
            \tat net.neoforged.fml.ModLoader.constructMods(ModLoader.java:124) ~[loader-11.0.15.jar:11.0] {}

            -- System Details --
            \t\tdemogadgets-1.0.jar |Demo Gadgets |demogadgets |1.0 |Manifest: NOSIGNATURE
            """;

    @Test
    void theModThatFailedToLoadIsTheCulprit() {
        assertEquals("demogadgets", CrashLines.culprit(REPORT));
    }

    /** "Bootstrap" is how 26.1 heads such a report: the search then takes the title screen itself for "no crash". */
    @Test
    void itIsACrashWhileLoading() {
        assertEquals(true, checkengine.core.strip.StripMine.isStartupCrash("Bootstrap"));
        assertEquals(false, checkengine.core.strip.StripMine.isStartupCrash("Ticking entity"));
    }

    @Test
    void checkEngineItselfIsNeverTheCulpritFromThatLine() {
        assertEquals(null, CrashLines.culprit(REPORT.replace("Demo Gadgets (demogadgets)", "Check Engine (checkengine)")));
    }
}
