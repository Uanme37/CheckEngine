package checkengine.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the real Check Pack.bat the way a drag in Windows does (audit of 0.31.0: C3, C6, C7, C12). Everything it looks at
 * is made up: its own user folders, its own Java, and a stand-in for Windows' explorer, so no window opens.
 */
@EnabledOnOs(OS.WINDOWS)
class CheckPackBatTest {
    @TempDir
    Path tmp;

    private Path bat, windows, marker;
    private boolean javaHome = true;
    private String answers = "", pcSetting;

    @BeforeEach
    void copyTheTool() throws IOException {
        Path tool = Files.createDirectories(tmp.resolve("tool"));
        bat = Files.copy(Path.of("../Check Pack.bat"), tool.resolve("Check Pack.bat"));
        Files.copy(Path.of(System.getProperty("check-pack-test-jar")), tool.resolve("checkengine-cli.jar"));
        marker = tmp.resolve("MARKER.txt");
        // curl says "curl: (1) Protocol ..." to a folder's path and does nothing: proof that it was asked
        windows = Files.createDirectories(tmp.resolve("windows"));
        Files.copy(Path.of(System.getenv("SystemRoot"), "System32", "curl.exe"), windows.resolve("explorer.exe"));
    }

    /** What the window shows when {@code dropped} (as Windows writes it: quoted only when it has a space) is dropped on it. */
    private String drop(String dropped) throws Exception {
        String line = "\"\"" + bat + "\"" + (dropped.isEmpty() ? "" : " " + dropped) + "\"";
        ProcessBuilder b = new ProcessBuilder(Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe").toString(), "/d", "/c", line);
        Map<String, String> env = b.environment();
        env.keySet().removeIf(k -> k.equalsIgnoreCase("NoDefaultCurrentDirectoryInExePath") || k.equalsIgnoreCase("JAVA_HOME")
                || k.equalsIgnoreCase("Path") || k.equalsIgnoreCase("SystemRoot"));
        String system = System.getenv("SystemRoot"), java = System.getProperty("java.home");
        env.put("Path", system + "\\System32;" + java + "\\bin");
        env.put("SystemRoot", windows.toString());
        if (javaHome) env.put("JAVA_HOME", java);
        if (pcSetting != null) env.put("SERVER", pcSetting);
        for (String k : new String[] {"USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP"}) {
            env.put(k, Files.createDirectories(tmp.resolve("user")).toString());
        }
        Path in = Files.writeString(tmp.resolve("answers.txt"), answers + "\r\n".repeat(12)), out = tmp.resolve("out.txt");
        Process p = b.directory(Files.createDirectories(tmp.resolve("here")).toFile()).redirectErrorStream(true)
                .redirectInput(in.toFile()).redirectOutput(out.toFile()).start();
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            throw new AssertionError("still running after a minute:\n" + Files.readString(out, StandardCharsets.ISO_8859_1));
        }
        return Files.readString(out, StandardCharsets.ISO_8859_1);
    }

    private static void mod(Path mods, String id, String needs) throws IOException {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1.0\"\ndisplayName=\"Demo "
                + id + "\"\n" + (needs == null ? "" : "[[dependencies." + id + "]]\nmodId=\"" + needs
                + "\"\ntype=\"required\"\nversionRange=\"[1,)\"\nordering=\"NONE\"\nside=\"BOTH\"\n");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(Files.createDirectories(mods).resolve(id + "-1.0.jar")))) {
            z.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            z.write(toml.getBytes(StandardCharsets.UTF_8));
        }
    }

    private Path good(String name) throws IOException {
        Path root = Files.createDirectories(tmp.resolve(name));
        mod(root.resolve("mods"), "gears", null);
        return root;
    }

    private void nothingWasChecked(String out) {
        assertFalse(out.contains("Looks good"), out);
        assertTrue(out.contains("Nothing was checked"), out);
    }

    @Test
    void aGoodModpackStillLooksGood() throws Exception {
        Path root = good("Rock & Stone");
        String out = drop("\"" + root + "\"");
        assertTrue(out.contains("Looks good to launch."), out);
        assertTrue(Files.isRegularFile(root.resolve("checkengine/check-report.txt")), out);
    }

    @Test
    void aServerSettingOfThePcIsNoAnswerAndNoTempFileStays() throws Exception {
        Path root = good("Demo");
        pcSetting = root.toString();
        String out = drop(root.toString());
        assertTrue(out.contains("Looks good to launch."), out);
        assertFalse(out.contains("They match"), out);
        try (var s = Files.list(tmp.resolve("user"))) {
            assertEquals(java.util.List.of(), s.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("checkengine-")).toList());
        }
        assertFalse(out.contains("--neoforge"), out);
        assertTrue(out.contains("Launcher: "), out);
    }

    @Test
    void aProblemIsSaidOnce() throws Exception {
        Path root = Files.createDirectories(tmp.resolve("Demo"));
        mod(root.resolve("mods"), "gears", "pipes");
        String out = drop(root.toString());
        String fix = "Fix: Install pipes";
        assertTrue(out.contains(fix), out);
        assertEquals(out.indexOf(fix), out.lastIndexOf(fix), out);
        assertTrue(out.contains("Fix the problems above"), out);
    }

    private Path crashed(String description, String error) throws IOException {
        Path root = good("Demo");
        Files.writeString(root.resolve("minecraftinstance.json"), "{\"isUnlocked\": true, \"isLocked\": false}");
        Files.writeString(Files.createDirectories(root.resolve("crash-reports")).resolve("crash-2026-12-10_10.00.00-client.txt"),
                "---- Minecraft Crash Report ----\n// Hi\n\nTime: 2026-12-10 10:00:00\nDescription: " + description + "\n\n" + error
                        + "\n\tat demo.gears.Wheel.turn(Wheel.java:10)\n");
        answers = "\r\ny\r\nn\r\nn\r\n"; // no server, then yes: explain the crash
        return root;
    }

    /** F3+C crashes the game on purpose: there is no bad mod to look for (0.31.4). */
    @Test
    void aTestCrashOffersNoSearch() throws Exception {
        String out = drop(crashed("Manually triggered debug crash", "java.lang.Throwable: Manually triggered debug crash").toString());
        assertTrue(out.contains("Test crash (F3+C)"), out);
        assertFalse(out.contains("Not sure which mod"), out);
        assertTrue(out.contains("Asking someone for help?"), out);
    }

    @Test
    void aRealCrashStillOffersTheSearchAndHidesTheUserFolder() throws Exception {
        String out = drop(crashed("Ticking entity", "java.lang.IllegalStateException: wheel fell off").toString());
        assertTrue(out.contains("Not sure which mod"), out);
        assertTrue(out.contains("Crash report: "), out);
        String line = out.lines().filter(l -> l.startsWith("Crash report: ")).findFirst().orElse("");
        assertFalse(line.contains("Users\\") && !line.contains("<user>"), line);
    }

    @Test
    void theHelpFileOpensTheFolderAndRunsNothing() throws Exception {
        Path root = good("Demo");
        for (String end : new String[] {".bat", ".cmd"}) {
            Files.writeString(root.resolve("checkengine" + end), "@echo ran> \"" + marker + "\"\r\n");
        }
        answers = "\r\ny\r\n"; // no server to compare with, then yes to the help file
        String out = drop(root.toString());
        assertTrue(out.contains("Help file saved"), out);
        for (int i = 0; i < 20 && !Files.exists(marker); i++) Thread.sleep(100); // it would run on its own, beside the tool
        assertFalse(Files.exists(marker), "a file of the modpack ran");
        assertTrue(out.contains("curl: ("), "the folder is opened by Windows' own explorer: " + out);
    }

    @Test
    void aFolderThatIsNotThereIsNotMade() throws Exception {
        Path root = tmp.resolve("Typo");
        String out = drop(root.toString());
        nothingWasChecked(out);
        assertTrue(out.contains("doesn't exist"), out);
        assertFalse(Files.exists(root), "a folder was made");
    }

    /** What isn't there is not repeated: its path has the Windows user name in it. */
    @Test
    void aPathThatIsNotThereIsNotRepeated() throws Exception {
        for (String name : new String[] {"Typo", "Typo.zip"}) {
            String out = drop(tmp.resolve(name).toString());
            assertTrue(out.contains("doesn't exist"), out);
            assertTrue(out.contains("Nothing was checked"), out);
            assertFalse(out.contains("Typo") || out.contains(tmp.toString()), out);
        }
        Path root = good("Demo");
        answers = tmp.resolve("NoServer") + "\r\n";
        String out = drop(root.toString());
        assertTrue(out.contains("Looks good to launch."), out);
        assertTrue(out.contains("doesn't exist"), out);
        assertFalse(out.contains("NoServer"), out);
    }

    @Test
    void anEmptyFolderIsNotGood() throws Exception {
        Path root = Files.createDirectories(tmp.resolve("Empty"));
        nothingWasChecked(drop(root.toString()));
        try (Stream<Path> s = Files.list(root)) {
            assertEquals(0, s.count(), "something was made in it");
        }
        Files.createDirectories(root.resolve("mods"));
        nothingWasChecked(drop(root.toString()));
    }

    @Test
    void aFabricModpackIsNotGood() throws Exception {
        Path root = good("Woven");
        Files.writeString(root.resolve("minecraftinstance.json"),
                "{\"gameVersion\":\"1.21.1\",\"baseModLoader\":{\"name\":\"fabric-0.16.0-1.21.1\"}}");
        nothingWasChecked(drop(root.toString()));
    }

    @Test
    void theModsInsideAPrismFolderAreChecked() throws Exception {
        for (String inner : new String[] {"minecraft", ".minecraft"}) {
            Path root = Files.createDirectories(tmp.resolve("Prism" + inner));
            mod(root.resolve(inner).resolve("mods"), "gears", "gearlib");
            String out = drop(root.toString());
            assertTrue(out.contains("gearlib") && out.contains("Fix the problems above"), out);
            assertTrue(Files.isRegularFile(root.resolve(inner).resolve("checkengine/check-report.txt")), out);
            assertFalse(Files.exists(root.resolve("checkengine")), "the report lies with the game's own files");
        }
    }

    @Test
    void aBackslashAtTheEndIsFine() throws Exception {
        String out = drop("\"" + good("Two Words") + "\\\"");
        assertTrue(out.contains("Looks good to launch."), out);
    }

    @Test
    void aPastedPathWorksAndAnEmptyAnswerSaysSo() throws Exception {
        answers = "\"" + good("Rock&Stone") + "\\\"\r\n";
        String out = drop("");
        assertTrue(out.contains("Looks good to launch."), out);
        answers = "\r\n";
        out = drop("");
        nothingWasChecked(out);
    }

    @Test
    void theSecondHalfOfAFolderNameNeverRuns() throws Exception {
        Path root = good("Rock&echo ran");
        String out = drop(tmp.resolve("Rock") + "&echo ran> " + marker);
        assertFalse(Files.exists(marker), "the name ran as a command: " + out);
        nothingWasChecked(out);
        assertTrue(out.contains("Rename the folder"), out);
        // also when another folder in the same drop is quoted
        out = drop("\"" + root + "\" " + tmp.resolve("Rock") + "&echo ran> " + marker);
        assertFalse(Files.exists(marker), "the name ran as a command: " + out);
    }

    @Test
    void aJavaBatInTheCurrentFolderNeverRuns() throws Exception {
        javaHome = false;
        Files.writeString(Files.createDirectories(tmp.resolve("here")).resolve("java.bat"), "@echo ran> \"" + marker + "\"\r\n");
        String out = drop(good("Demo").toString());
        assertFalse(Files.exists(marker), "java.bat ran: " + out);
        assertTrue(out.contains("Looks good to launch."), out);
    }

    /** cmd reads a .bat with bare line feeds wrong now and then. */
    @Test
    void everyLineEndsTheWindowsWay() throws IOException {
        String text = Files.readString(bat, StandardCharsets.ISO_8859_1);
        assertEquals(text.split("\n", -1).length, text.split("\r\n", -1).length);
    }
}
