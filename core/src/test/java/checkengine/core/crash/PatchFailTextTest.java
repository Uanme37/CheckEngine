package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.Finding;
import org.junit.jupiter.api.Test;

/**
 * 0.27: when the title names the mod whose patch failed, the fix must not say "couldn't tell which mod did this"
 * right under that name. What isn't known is the other mod.
 */
class PatchFailTextTest {
    private static final String NAMED = """
            Description: Initializing game

            org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
            	at net.minecraft.client.main.Main.main(Main.java:182) ~[forge-47.4.4.jar:?] {re:mixin}
            Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: LVT in net/minecraft/client/renderer/LevelRenderer::m_109599_ does not match. [demomachines.mixins.json:client.MixinLevelRenderer from mod demomachines->@Inject::demo$renderLevel(...)V]

            A detailed walkthrough of the error, its code path and all known details is as follows:
            	Suspected Mods: NONE
            """;

    private static final String UNNAMED = """
            Description: Initializing game

            org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered
            	at net.minecraft.client.main.Main.main(Main.java:182) ~[forge-47.4.4.jar:?] {re:mixin}
            Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: LVT in net/minecraft/client/renderer/LevelRenderer::m_109599_ does not match.

            A detailed walkthrough of the error, its code path and all known details is as follows:
            	Suspected Mods: NONE
            """;

    private static Finding main(String report) {
        return CrashTranslator.translate(report).findings().get(0);
    }

    @Test
    void aNamedModIsNotFollowedByCouldntTellWhichMod() {
        Finding f = main(NAMED);
        assertEquals("demomachines's code patch failed", f.title());
        assertFalse(f.fix().contains("couldn't tell which mod did this"), f.fix());
        assertTrue(f.fix().contains("Check Engine can't tell which other mod caused it."), f.fix());
        assertTrue(f.fix().contains("the Fix tab lists what changed."), f.fix());
        assertTrue(f.fix().contains("Press Find the Bad Mod to search for it"), f.fix());
    }

    @Test
    void withNoModNamedTheOldSentenceStays() {
        Finding f = main(UNNAMED);
        assertEquals("A mod's code patch failed", f.title());
        assertTrue(f.fix().contains("Check Engine couldn't tell which mod did this."), f.fix());
        assertFalse(f.fix().contains("which other mod"), f.fix());
    }

    /** With the search switched off, or in a message to a helper, the button is left out of both sentences. */
    @Test
    void theButtonIsLeftOutWhereThereIsNoButton() {
        for (String report : new String[] {NAMED, UNNAMED}) {
            String fix = main(report).fix();
            String off = CrashTranslator.withoutMisfire(fix);
            assertFalse(off.contains("Find the Bad Mod"), off);
            assertTrue(off.contains("Send Copy for help or the help file to the modpack's author."), off);
            String helper = CrashTranslator.withoutSearchHint(fix);
            assertFalse(helper.contains("Find the Bad Mod"), helper);
        }
        assertTrue(CrashTranslator.withoutMisfire(main(NAMED).fix()).contains("can't tell which other mod caused it."));
    }
}
