package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.JoinFailure;
import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.scan.BadVersions;
import checkengine.core.scan.Finding;
import checkengine.core.scan.JoinFix;
import checkengine.core.scan.JoinMismatch;
import checkengine.core.scan.ModNames;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import checkengine.core.strip.StripMine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every answer on screen says the mod's name, not its ID (0.30). The demo mod's ID ("demofarmx") is nowhere in its
 * name ("Harvest Valley"), so an ID that slips through can't pass for the name.
 */
class NamesNotIdsTest {
    private static final String ID = "demofarmx", NAME = "Harvest Valley";
    private static final String CONFIG_CRASH = """
            ---- Minecraft Crash Report ----
            Description: Mod loading failures have occurred; consult the issue messages for more details

            net.neoforged.fml.config.ModConfig$ConfigLoadingException: Failed loading config file demofarmx-common.toml of type COMMON for modid demofarmx
            \tat net.neoforged.fml.config.ConfigTracker.loadConfig(ConfigTracker.java:90) ~[loader-4.0.42.jar%23110!/:4.0] {}
            """;

    @TempDir
    Path game;

    private Path ce() {
        return game.resolve("checkengine");
    }

    private void jar(String file, String id, String name, String version) throws IOException {
        Path jar = game.resolve("mods").resolve(file);
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            zip.write(("modLoader=\"javafml\"\nloaderVersion=\"[4,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id
                    + "\"\nversion=\"" + version + "\"\ndisplayName=\"" + name + "\"\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private Report scan() throws IOException {
        jar("HarvestValley-1.0.jar", ID, NAME, "1.0");
        return PackScanner.scan(game.resolve("mods"), ScanOptions.of(checkengine.core.model.Side.CLIENT));
    }

    private Path crash(String text) throws IOException {
        Path f = game.resolve("crash-reports").resolve("crash-2026-12-01_12.00.00-client.txt");
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
        return f;
    }

    private static void noId(String shown) {
        // a file's own name ("config/demofarmx-common.toml") may hold the ID: it has to, to find the file
        String rest = shown.replaceAll("[\\w./<> -]*demofarmx-common\\.toml(?:\\.broken)?", "FILE");
        assertFalse(rest.contains(ID), shown);
    }

    @Test
    void theWindowForABrokenSettingsFileNamesTheMod() throws IOException {
        scan();
        Files.createDirectories(ce());
        Files.writeString(ce().resolve("crash-doctor.properties"), "session_started=" + (System.currentTimeMillis() - 30 * 60_000) + "\n");
        Files.createDirectories(game.resolve("config"));
        Files.write(game.resolve("config/demofarmx-common.toml"), new byte[0]);
        Files.setLastModifiedTime(game.resolve("config/demofarmx-common.toml"), FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        Map<String, PackSnapshot.Entry> mods = new TreeMap<>(Map.of(ID, new PackSnapshot.Entry(NAME, "1.0", "HarvestValley-1.0.jar")));
        PackSnapshot now = new PackSnapshot("2026-12-01T11:59", "1.21.1", "21.1.209", mods);
        assertEquals(null, LaunchIntercept.repeatCrash(game, ce(), now), "the first launch has nothing to compare with");
        Path crash = crash(CONFIG_CRASH);
        Files.setLastModifiedTime(crash, FileTime.fromMillis(System.currentTimeMillis() + 2_000));
        LaunchIntercept.Message m = LaunchIntercept.repeatCrash(game, ce(), now);
        assertNotNull(m);
        assertTrue(String.join("\n", m.fixes()).contains(NAME), m.fixes().toString());
        noId(m.toText());
    }

    @Test
    void crashHelpNamesTheModInEveryLine() throws IOException {
        Report report = scan();
        crash(CONFIG_CRASH);
        LastCrash last = CrashDoctor.latest(game);
        ModNames names = ModNames.of(report).rememberingNames(last.reportNames());
        Finding f = last.main(names);
        noId(f.title());
        noId(f.detail());
        noId(f.fix());
        assertTrue(f.fix().contains(NAME), f.fix());
        for (var s : last.explained().suspects()) noId(last.reason(s, names));
    }

    @Test
    void theReasonForAnotherSuspectNamesTheOtherMod() throws IOException {
        Report report = scan();
        jar("Mines-1.0.jar", "demominesx", "Deep Mines", "1.0");
        report = PackScanner.scan(game.resolve("mods"), ScanOptions.of(checkengine.core.model.Side.CLIENT));
        LastCrash last = new LastCrash(crash("x"), "2026-12-01T12:00", new checkengine.core.crash.CrashTranslator.Explanation(null, null,
                List.of(new Finding(Finding.Severity.ERROR, "crash", "Crash in " + ID, "", "", List.of())),
                checkengine.core.crash.CrashTranslator.Confidence.LIKELY, List.of(
                        new checkengine.core.crash.CrashTranslator.Suspect(ID, null, "it called into demominesx, where it crashed"),
                        new checkengine.core.crash.CrashTranslator.Suspect("demominesx", null, "the code " + ID + " looked for belongs to it"))), null, List.of(), null, null, false);
        assertEquals("the code " + NAME + " looked for belongs to it",
                last.reason(last.explained().suspects().get(1), ModNames.of(report)));
        assertEquals("it called into Deep Mines, where it crashed", last.reason(last.explained().suspects().get(0), ModNames.of(report)));
    }

    @Test
    void theLooksFixedToastNamesTheMod() throws IOException {
        Report report = scan();
        LastCrash last = new LastCrash(crash("x"), "2026-12-01T12:00", CrashDoctor.latest(game).explained(), null, List.of(), ID, "0.9", true);
        for (CrashDoctor.Since s : new CrashDoctor.Since[] {CrashDoctor.Since.GONE, CrashDoctor.Since.CHANGED}) {
            String text = last.sinceToast(s, ModNames.of(report))[1];
            assertTrue(text.startsWith(NAME + " crashed the game before."), text);
        }
    }

    @Test
    void aFailedJoinNamesTheModByItsIdAndByItsJar() throws IOException {
        Report report = scan();
        String head = "[21Oct2026 12:00:01.100] [Server thread/ERROR] [x/]: Couldn't place player in world\n"
                + "java.lang.NullPointerException: demo\n";
        String mixin = head + "\tat net.minecraft.server.players.PlayerList.handler$zbc000$" + ID + "$onPlace(PlayerList.java:5)\n";
        String frame = head + "\tat demo.farm.Join.run(Join.java:5) ~[HarvestValley-1.0.jar%23300!/:1.0]\n";
        for (String log : new String[] {mixin, frame}) {
            Finding f = JoinFailure.fromLog(log, report).finding();
            assertEquals(NAME + " broke the join", f.title());
            assertTrue(f.fix().startsWith("Update " + NAME + "."), f.fix());
            noId(f.detail());
        }
    }

    @Test
    void aKnownBadVersionIsNamed() throws IOException {
        Files.createDirectories(game.resolve("config"));
        Files.writeString(game.resolve("config").resolve("checkengine-pack.properties"), "bad_version.1=demofarmx, 1.0, it breaks saves\n");
        List<Finding> all = scan().findings().stream().filter(f -> f.code().equals(BadVersions.CODE)).toList();
        assertEquals(1, all.size());
        assertTrue(all.get(0).title().contains(NAME), all.get(0).title());
        noId(all.get(0).title() + all.get(0).detail() + all.get(0).fix());
    }

    @Test
    void aKnownLibraryTheServerHasIsNamedWhenTheLoaderGivesNoName() {
        JoinMismatch.Failure f = new JoinMismatch.Failure("balm:main", JoinMismatch.Kind.MISSING_ON_PLAYER, null, null, "21.0");
        JoinMismatch.Failure g = new JoinMismatch.Failure("cloth_config:main", JoinMismatch.Kind.MISSING_ON_PLAYER, null, null, "15.0");
        assertEquals("You don't have: Cloth Config API", JoinMismatch.explain(List.of(g), Map.of(), "NeoForge").get(0).title());
        assertEquals("Cloth Config API", JoinFix.plan(List.of(f, g), Map.of(), Map.of()).get(1).name());
    }

    @Test
    void aSearchResultsCrashLineIsNamed() throws IOException {
        scan();
        assertEquals("Crash in " + NAME, StripMine.crashWithNames("Crash in " + ID, game.resolve("mods")));
    }

    /** The game's screens can't run here, so their source is read: no sentence gets a mod's ID handed to it directly. */
    @Test
    void noScreenHandsAnIdToASentence() throws IOException {
        Pattern raw = Pattern.compile("\\btr\\((?:[^()]|\\([^()]*\\))*?,\\s*\\w+(?:\\(\\))?\\.(?:mod|modId|culprit)\\(\\)\\s*[,)]");
        TreeSet<String> found = new TreeSet<>();
        for (String module : new String[] {"mod", "mod-26", "forge-mod"}) {
            try (Stream<Path> files = Files.walk(Path.of("..", module, "src", "main", "java"))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    Matcher m = raw.matcher(Files.readString(p, StandardCharsets.UTF_8));
                    while (m.find()) found.add(module + "/" + p.getFileName() + ": " + m.group());
                }
            }
        }
        assertEquals(new TreeSet<String>(), found);
    }
}
