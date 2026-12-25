package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.model.Dependency;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import checkengine.core.version.VersionRange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Advice to turn a mod off or remove it says only what is known, and what goes with the mod (0.31.3). */
class NewModAdviceTest {
    @TempDir
    Path game;

    private static final String CRASH = "---- Minecraft Crash Report ----\nTime: 2026-12-18 18:45:25\nDescription: Unexpected error\n\n"
            + "java.lang.IllegalStateException: x\n\tat TRANSFORMER/demomachines@1.0/demo.machines.Ticker.tick(Ticker.java:34)\n\n"
            + "-- System Details --\n\tMod List:\n\t\tdemomachines-1.0.jar |Demo Machines |demomachines |1.0 |x\n";

    private LastCrash crash(int alsoAdded) throws IOException {
        Path dir = Files.createDirectories(game.resolve("crash-reports"));
        Files.writeString(dir.resolve("crash-2026-12-18_18.45.24-client.txt"), CRASH);
        LastCrash c = CrashDoctor.latest(game);
        List<Changes.Change> all = new ArrayList<>();
        all.add(new Changes.Change(Changes.Type.ADDED, "demomachines", "Demo Machines", null, "1.0", "demomachines-1.0.jar"));
        for (int i = 0; i < alsoAdded; i++) {
            all.add(new Changes.Change(Changes.Type.ADDED, "demo" + i, "Demo " + i, null, "1.0", "demo" + i + ".jar"));
        }
        return c.withChanges(new Changes("2026-10-02T15:00", all));
    }

    private ModJar jar(String id, String entry, List<ModInfo> inside, String... needs) throws IOException {
        Path f = Files.createDirectories(game.resolve("mods")).resolve(id + "-1.0.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(f))) {
            zip.putNextEntry(new ZipEntry(entry));
        }
        List<Dependency> deps = new ArrayList<>();
        for (String n : needs) deps.add(new Dependency(n, Dependency.Type.REQUIRED, VersionRange.parseLenient("[1,)"),
                Dependency.DepSide.BOTH, null));
        return new ModJar(f, ModJar.Kind.NEOFORGE, List.of(new ModInfo(id, "1.0", "Name " + id, deps)), inside, null);
    }

    private Report pack(ModJar... jars) {
        return new Report(game.resolve("mods"), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of()), List.of(jars), List.of());
    }

    @Test
    void anOldGoodStartIsNeverRightBefore() throws IOException {
        LastCrash c = crash(39);
        String fix = c.fixShown(c.main().fix());
        assertFalse(fix.contains("right before"), fix);
        assertTrue(fix.contains("new since the modpack last worked (" + checkengine.core.ui.UiText.date("2026-10-02T15:00")
                + "), with 39 others"), fix);
        assertTrue(fix.startsWith("Turn demomachines off first"), fix);
        assertTrue(fix.contains("copy the world first"), fix);
    }

    @Test
    void theOnlyNewModIsSaidPlainly() throws IOException {
        LastCrash c = crash(0);
        String fix = c.fixShown(c.main().fix());
        assertFalse(fix.contains("others"), fix);
        assertTrue(crash(1).fixShown(c.main().fix()).contains("with 1 other."), fix);
    }

    @Test
    void theWindowBeforeLoadingSaysTheSame() throws IOException {
        LastCrash c = crash(39);
        String window = String.join(" ", LaunchIntercept.mayFail(c, null).fixes());
        assertTrue(window.contains("new since the modpack last worked"), window);
        assertFalse(window.contains("Try updating"), window);
    }

    @Test
    void theInGamePageDoesNotSayRightBeforeEither() throws IOException {
        for (String f : List.of("../mod", "../mod-26", "../forge-mod")) {
            String lang = Files.readString(Path.of(f, "src/main/resources/assets/checkengine/lang/en_us.json"), StandardCharsets.UTF_8);
            assertFalse(lang.contains("right before this crash"), f);
        }
    }

    @Test
    void removingAModWithBlocksSaysWhatGoesWithIt() throws IOException {
        String fix = "If there's a newer version of demomachines, update it. If you already have the newest one, remove demomachines "
                + "or make a help file and send that to its author.";
        LastCrash c = crash(0).withChanges(null);
        String blocks = c.fixShown(fix, pack(jar("demomachines", "assets/demomachines/blockstates/press.json", List.of())));
        assertTrue(blocks.startsWith(fix), blocks);
        assertTrue(blocks.contains("copy the world first"), blocks);
        assertEquals(fix, c.fixShown(fix, pack(jar("demomachines", "demo/Mod.class", List.of()))), "nothing of it is in a world");
        assertEquals("Install balm.", c.fixShown("Install balm.", pack(jar("demomachines", "demo/Mod.class", List.of()))));
    }

    @Test
    void removingAModOthersNeedNamesThem() throws IOException {
        String fix = "Update demomachines, or remove it if that doesn't help.";
        String said = crash(0).withChanges(null).fixShown(fix, pack(jar("demomachines", "demo/Mod.class", List.of()),
                jar("addona", "a/Mod.class", List.of(), "demomachines"), jar("addonb", "b/Mod.class", List.of(), "demomachines")));
        assertTrue(said.contains("2 installed mods need it: Name addona, Name addonb."), said);
    }

    @Test
    void aModPackedInsideAnotherJarNamesThatJar() throws IOException {
        ModInfo inner = new ModInfo("demomachines", "1.0", "Demo Machines", List.of());
        String said = crash(0).withChanges(null).fixShown("Try updating demomachines first.", pack(jar("bigdemo", "b/Mod.class", List.of(inner))));
        assertTrue(said.contains("It comes inside bigdemo-1.0.jar"), said);
    }

    @Test
    void anotherCrashHelperDoesNotHideTheOtherProblems() throws IOException {
        for (String f : List.of("../mod/src/main/java/checkengine/client/", "../mod-26/src/main/java/checkengine/client/",
                "../forge-mod/src/main/java/checkengine/forge/client")) {
            assertFalse(Files.readString(Path.of(f, "CrashDoctorScreen.java"), StandardCharsets.UTF_8)
                    .contains("!v.slim() && !others.isEmpty()"), f);
        }
    }

    @Test
    void anOldReportCopiedInTodayKeepsItsOwnDate() throws IOException {
        assertEquals("2026-12-18 18:45", crash(0).when());
    }
}
