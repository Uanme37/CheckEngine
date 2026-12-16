package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The clash finder against the real jars of a clash, kept in a private folder. Without that folder: not checked. */
class ClashFinderEvidenceTest {
    @TempDir
    Path mods;

    private static String line(String config, String cls, String method) {
        return "Mixin apply failed " + config + ":" + cls + " -> net.minecraft.world.item.ItemStack: x.InvalidInjectionException "
                + "Variable modifier target for net/minecraft/world/item/ItemStack::" + method + " was removed by another injector [x";
    }

    @Test
    void bothBrokenModsPointAtTheSameThirdOneAndNeverAtEachOther() throws Exception {
        String set = System.getenv("CHECKENGINE_EVIDENCE");
        Assumptions.assumeTrue(set != null && !set.isBlank(), "CHECKENGINE_EVIDENCE is not set: real jars not checked");
        Path saved = Path.of(set).resolve("clash-jars-2026-12-14");
        Assumptions.assumeTrue(Files.isDirectory(saved), "the three jars are not there: not checked");
        for (String jar : List.of("lodestone.jar", "tridot.jar")) Files.copy(saved.resolve(jar), mods.resolve(jar));
        String lodestone = line("lodestone.mixins.json", "common.ItemStackMixin", "lodestone$getTooltip");
        String tridot = line("tridot.mixins.json", "client.ItemStackMixin", "tridot$getTooltip");
        assertEquals(List.of(), ClashFinder.find(mods, lodestone));
        assertEquals(List.of(), ClashFinder.find(mods, tridot));
        Files.copy(saved.resolve("dungeon_difficulty.jar"), mods.resolve("dungeon_difficulty.jar"));
        assertEquals(List.of("dungeon_difficulty.jar"), ClashFinder.find(mods, lodestone));
        assertEquals(List.of("dungeon_difficulty.jar"), ClashFinder.find(mods, tridot));
    }
}
