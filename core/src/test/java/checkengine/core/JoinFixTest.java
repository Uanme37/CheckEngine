package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.JoinFix;
import checkengine.core.scan.JoinFix.Action;
import checkengine.core.scan.JoinFix.Step;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JoinFixTest {
    @TempDir
    Path dir;

    @Test
    void switchesOffExtrasLinksTheRestAndCanUndo() throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path ce = dir.resolve("checkengine");
        Path oldCreate = TestJars.neoMod("create", "6.0.4", "").writeTo(mods, "create-6.0.4.jar");
        Path minimap = TestJars.neoMod("xaerominimap", "25.0", "").writeTo(mods, "xaerominimap.jar");

        List<Failure> failures = List.of(
                new Failure("create:main", Kind.DIFFERENT, "", "Create", "6.0.6"),
                new Failure("xaerominimap:main", Kind.MISSING_ON_SERVER, ""),
                new Failure("sophisticatedbackpacks:main", Kind.MISSING_ON_PLAYER, ""));
        List<Step> steps = JoinFix.plan(failures, Map.of("create", oldCreate, "xaerominimap", minimap),
                Map.of("create", "Create"));
        assertEquals(List.of(Action.OPEN_PAGE, Action.SWITCH_OFF, Action.OPEN_PAGE),
                steps.stream().map(Step::action).toList());
        assertEquals("https://www.curseforge.com/minecraft/search?class=mc-mods&search=Create", steps.get(0).url());
        assertTrue(steps.get(2).url().contains("curseforge.com/minecraft/search?class=mc-mods&search=sophisticatedbackpacks"), steps.get(2).url());

        // Never downloads a mod: the old Create stays, only the extra minimap is switched off.
        List<String> done = JoinFix.apply(steps, mods, ce);
        assertTrue(done.get(0).startsWith("Get Create 6.0.6 yourself"), done.get(0));
        assertTrue(Files.exists(mods.resolve("create-6.0.4.jar")));
        assertTrue(Files.exists(mods.resolve("xaerominimap.jar.disabled")));
        try (var list = Files.list(mods)) {
            assertEquals(2, list.count());
        }

        assertEquals(1, JoinFix.undo(mods, ce));
        assertTrue(Files.exists(mods.resolve("xaerominimap.jar")));
    }
    @Test
    void aJarTheGameHoldsOpenGoesOffAtTheNextStartWithoutTheSystemError() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").toLowerCase().contains("win"),
                "only Windows refuses to rename an open file");
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path ce = dir.resolve("checkengine");
        Path extra = TestJars.neoMod("ceclientextra", "1.0", "").writeTo(mods, "ceclientextra-1.0.jar");
        List<Step> steps = JoinFix.plan(List.of(new Failure("ceclientextra:main", Kind.MISSING_ON_SERVER, "")),
                Map.of("ceclientextra", extra), Map.of("ceclientextra", "CE Client Extra"));
        List<String> done;
        try (var open = new java.util.zip.ZipFile(extra.toFile())) { // NeoForge 26.1 holds every jar open like this
            done = JoinFix.apply(steps, mods, ce);
        }
        assertEquals(List.of("CE Client Extra is switched off the next time the game starts"), done);
        assertTrue(JoinFix.isChange(done.get(0)));
        assertTrue(Files.exists(extra), "still on until the next start");
        assertEquals(List.of("ceclientextra-1.0.jar"), Files.readAllLines(ce.resolve("switch-off-pending.txt")));

        // Undo before the restart: it stays on, and the next start leaves it alone
        assertEquals(1, JoinFix.undo(mods, ce));
        assertTrue(Files.exists(extra));
        assertTrue(!Files.exists(ce.resolve("switch-off-pending.txt")));
    }

    @Test
    void theNameNeoForgeGivesIsUsedForAModThePlayerLacks() throws Exception {
        List<Step> steps = JoinFix.plan(List.of(new Failure("ceserveronly:main", Kind.MISSING_ON_PLAYER, "", "CE Server Only", null)),
                Map.of(), Map.of());
        assertEquals("CE Server Only", steps.get(0).name());
        assertTrue(steps.get(0).url().endsWith("search=CE+Server+Only"), steps.get(0).url());
    }
}
