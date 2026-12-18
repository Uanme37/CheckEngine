package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Prism Launcher and MultiMC mark a mod file with a second name as "hard linked elsewhere" (player report 2026-12-14):
 * in their instances Check Engine makes no second names of mods, and removes the ones it made before, but never the
 * only copy of an old version (0.30).
 */
class PrismKeepTest {
    @TempDir
    Path root;

    /** A Prism instance: instance.cfg one folder above the game folder. */
    private Path prismGame() throws Exception {
        Path inst = Files.createDirectories(root.resolve("instances/DemoPack"));
        Files.writeString(inst.resolve("instance.cfg"), "InstanceType=OneSix\nname=DemoPack\n");
        return Files.createDirectories(inst.resolve(".minecraft"));
    }

    private static Path jar(Path mods, String name, String text) throws Exception {
        Files.createDirectories(mods);
        return Files.writeString(mods.resolve(name), text);
    }

    private static long names(Path file) throws Exception {
        return ((Number) Files.getAttribute(file, "unix:nlink")).longValue();
    }

    private static boolean twoNames(Path a, Path b) throws Exception {
        return Files.isSameFile(a, b);
    }

    @Test
    void onlyAPrismOrMultiMcInstanceCounts() throws Exception {
        assertTrue(KeptJars.linkMarked(prismGame()));
        Path curse = Files.createDirectories(root.resolve("curseforge/Instances/Demo"));
        Files.writeString(curse.resolve("minecraftinstance.json"), "{}");
        assertFalse(KeptJars.linkMarked(curse));
        assertFalse(KeptJars.linkMarked(null));
    }

    @Test
    void inPrismNoModGetsASecondNameAndTheGoBackTabSaysWhy() throws Exception {
        Path game = prismGame();
        Path mods = game.resolve("mods");
        jar(mods, "demomachines-1.2.jar", "machines");
        Path ce = game.resolve("checkengine");
        String note = KeptJars.keep(mods, ce, ce.resolve("pending"));
        assertEquals("In Prism Launcher, Go back can't bring back an older version of an updated mod, or a mod that was deleted.", note);
        assertFalse(Files.exists(ce.resolve("pending/lastgood/mods/demomachines-1.2.jar")), "no second name in Prism");
        assertTrue(Files.isRegularFile(ce.resolve("pending/lastgood/kept.properties")));
    }

    @Test
    void keptFilesWithTwoNamesGoButTheOnlyCopyOfAnOldVersionStays() throws Exception {
        Path game = prismGame();
        Path mods = game.resolve("mods");
        Path ce = game.resolve("checkengine");
        // the set an older Check Engine kept: a link to a mod that is still in mods/, a link to one that is switched
        // off, and the only copy of an old version the launcher has since deleted
        Path still = jar(mods, "demomachines-1.2.jar", "machines");
        Path off = jar(mods, "demogadgets-2.0.jar.disabled", "gadgets");
        Path old = ce.resolve(KeptJars.FOLDER).resolve("mods");
        Files.createDirectories(old);
        Files.createLink(old.resolve("demomachines-1.2.jar"), still);
        Files.createLink(old.resolve("demogadgets-2.0.jar"), off);
        Files.writeString(old.resolve("demotools-1.0.jar"), "only copy");
        java.util.Properties p = new java.util.Properties();
        for (String n : List.of("demomachines-1.2.jar", "demogadgets-2.0.jar", "demotools-1.0.jar")) {
            Path f = old.resolve(n);
            p.setProperty(n, Files.size(f) + "|" + Files.getLastModifiedTime(f).toMillis() + "|" + KeptJars.sha1(f));
        }
        try (var w = Files.newBufferedWriter(old.getParent().resolve(KeptJars.INDEX))) {
            p.store(w, null);
        }
        assertTrue(twoNames(still, old.resolve("demomachines-1.2.jar")));

        Path pending = ce.resolve("pending");
        KeptJars.keep(mods, ce, pending);
        KeptJars.promote(pending, ce);

        Path now = ce.resolve(KeptJars.FOLDER).resolve("mods");
        assertFalse(Files.exists(now.resolve("demomachines-1.2.jar")), "still in mods/: the second name goes");
        assertFalse(Files.exists(now.resolve("demogadgets-2.0.jar")), "switched off but there: the second name goes");
        assertEquals("only copy", Files.readString(now.resolve("demotools-1.0.jar")), "the only copy stays");
        assertNotNull(KeptJars.usable(ce, "demotools-1.0.jar"), "and Go back can still use it");
        assertEquals("machines", Files.readString(still), "the mod itself is untouched");
        assertFalse(Files.exists(ce.resolve(KeptJars.FOLDER + "-old")));
        if (Files.getFileStore(still).supportsFileAttributeView("unix")) {
            assertEquals(1, names(still));
            assertEquals(1, names(off));
        }
    }
}
