package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.PackInfo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.31.4 (audit of 0.31.0): C13, E8, E10, E17, E18, E19, M6. */
class WindowWordsTest {
    @TempDir
    Path tmp;
    private static final List<String> SCREENS = List.of("../mod/src/main/java/checkengine/client/",
            "../mod-26/src/main/java/checkengine/client/", "../forge-mod/src/main/java/checkengine/forge/client/");

    private static String source(String folder, String file) throws Exception {
        return Files.readString(Path.of(folder, file), StandardCharsets.UTF_8);
    }

    @Test
    void theOneDriveWindowSaysHowPerLauncherAndWorldsFirst() throws Exception {
        for (String l : List.of("CurseForge", "Prism", "launcher's settings")) {
            Path game = Files.createDirectories(tmp.resolve(l.substring(0, 5) + "/OneDrive/instances/Demo/minecraft"));
            if (l.equals("CurseForge")) Files.writeString(game.resolve("minecraftinstance.json"), "{}");
            if (l.equals("Prism")) Files.writeString(game.getParent().resolve("instance.cfg"), "name=Demo\n");
            SetupCheck.Warning w = SetupCheck.folder(game, Map.of());
            assertTrue(w.fix().startsWith("First copy your worlds (the saves folder)"), w.fix());
            assertTrue(w.fixNote() != null && w.fixNote().contains(l), l + ": " + w.fixNote());
        }
    }

    @Test
    void copyForHelpInTheWindowKnowsTheGameFolder() throws Exception {
        String text = Files.readString(Path.of("src/main/java/checkengine/core/intercept/Popup.java"), StandardCharsets.UTF_8);
        assertFalse(text.contains("text, null, null, null)"), "it must know the folder to take its name out");
    }

    @Test
    void whatOnlyCountsWithConfigsStandsUnderThatChoiceInTheGameToo() throws Exception {
        for (String s : SCREENS) assertTrue(source(s, "CrashDoctorScreen.java").contains("GoBack.aboutConfigs"), s);
    }

    @Test
    void stillLockedIsRedAndFirst() throws Exception {
        for (String s : SCREENS) {
            String text = source(s, "StripMineScreens.java");
            int still = text.indexOf("checkengine.find.unlock.still"), why = text.indexOf("checkengine.find.unlock.why");
            assertTrue(still > 0 && still < why, s);
            assertTrue(text.substring(still, still + 60).contains("Kit.RED"), s);
        }
    }

    @Test
    void reportToCheckEngineSaysItOpensAWebPage() {
        String help = LaunchIntercept.t("help.report");
        assertTrue(help.contains("opens a web page") && help.contains("Nothing is sent until you post it"), help);
    }

    @Test
    void theNamesThatAreTakenOutArePlayerNames() throws Exception {
        for (String s : List.of("../mod/", "../mod-26/", "../forge-mod/")) {
            String lang = source(s + "src/main/resources/assets/checkengine/lang/", "en_us.json");
            assertFalse(lang.contains("removes the names, addresses"), s);
            assertTrue(lang.contains("player names"), s);
        }
    }

    @Test
    void theExampleLeavesTheGoBackChoiceToCheckEngine() throws Exception {
        Path config = Files.createDirectories(tmp.resolve("config"));
        PackInfo.writeExample(tmp);
        Path example = config.resolve(PackInfo.EXAMPLE_FILE);
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(example)) {
            p.load(in);
        }
        assertEquals("", p.getProperty("go_back_configs"));
        Files.copy(example, config.resolve(PackInfo.FILE));
        assertFalse(PackInfo.goBackConfigsFirst(tmp, true), "Mods only first when the blamed mod changed");
    }
}
