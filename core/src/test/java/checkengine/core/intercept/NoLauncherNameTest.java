package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashHelp;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.PackInfo;
import checkengine.core.ui.UiText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Check Engine never uses the name typed into a launcher (or the folder's name) to name the modpack: a player may
 * have named those after themselves. A folder and launcher name "Maria Garcia Pack" (made up) must not reach any
 * headline, the clipboard, the help file or the window before loading; with the modpack's own file, its name does.
 */
class NoLauncherNameTest {
    @TempDir
    Path tmp;

    private static final String PERSON = "Maria Garcia Pack";

    /** A game folder named after a person, with a launcher file that has the same name; with or without a manifest. */
    private Path game(boolean manifest) throws IOException {
        Path game = Files.createDirectories(tmp.resolve(manifest ? "a" : "b").resolve("Instances").resolve(PERSON));
        Files.createDirectories(game.resolve("mods"));
        Files.createDirectories(game.resolve("checkengine"));
        Files.writeString(game.resolve("minecraftinstance.json"), "{\"name\":\"" + PERSON + "\",\"recommendedRam\":11776,"
                + "\"manifest\":" + (manifest ? "{\"name\":\"Demo Realms\",\"version\":\"2.3\"}" : "null") + ",\"isUnlocked\":true}");
        return game;
    }

    private static LaunchIntercept.Message willCrashAgain() {
        return new LaunchIntercept.Message(LaunchIntercept.Level.MAY_FAIL, List.of("Likely: Crash in demogadgets"),
                List.of("Last launch crashed, and no mods changed since then."), List.of(), List.of("Try updating demogadgets first."), null);
    }

    /** Everything the window before loading and the screens can say that names the modpack, in one piece. */
    private static String everyHeadline(Path game) {
        PackInfo pack = PackInfo.load(game);
        SetupCheck.Warning memory = SetupCheck.memory(game, 4096);
        assertNotNull(memory, "the memory window shows");
        String window = Popup.headline(willCrashAgain(), pack);
        String link = UiText.helpLinkLabel(pack.headlineName(), "https://discord.gg/example");
        // Copy for help from a screen copies its headline and lines
        String clipboard = CrashHelp.forScreen(window, "CE-09", List.of(memory.headline(), memory.problem(), link), null, "Steve99",
                game.resolve("checkengine"));
        return String.join("\n", window, memory.headline(), memory.problem(), memory.detail(), String.valueOf(memory.fix()),
                String.valueOf(memory.fixNote()), link, clipboard);
    }

    private static String helpZip(Path game) throws IOException {
        StringBuilder all = new StringBuilder();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(HelpBundle.create(game, null, "Steve99")))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) all.append(e.getName()).append('\n')
                    .append(new String(in.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
        }
        return all.toString();
    }

    @Test
    void withoutAFileOfItsOwnTheModpackHasNoNameAndIsCalledTheModpack() throws IOException {
        Path game = game(false);
        assertNull(PackInfo.load(game).name());
        String said = everyHeadline(game);
        assertFalse(said.contains("Maria") || said.contains("Garcia"), said);
        assertTrue(said.contains("The modpack recommends") || said.contains("The modpack needs"), said);
        assertTrue(said.contains("The modpack's Discord"), said);
        assertEquals(willCrashAgain().headline(), Popup.headline(willCrashAgain(), PackInfo.load(game)), "the plain headline");
        String zip = helpZip(game);
        assertFalse(zip.contains("Maria") || zip.contains("Garcia"), zip);
    }

    @Test
    void withAManifestTheModpacksOwnNameIsUsedAndStillNeverTheLaunchers() throws IOException {
        Path game = game(true);
        assertEquals("Demo Realms", PackInfo.load(game).name());
        String said = everyHeadline(game);
        assertFalse(said.contains("Maria") || said.contains("Garcia"), said);
        assertTrue(said.contains("Demo Realms will likely crash again"), said);
        assertTrue(said.contains("Low memory for Demo Realms") && said.contains("Demo Realms's Discord"), said);
        String zip = helpZip(game);
        assertFalse(zip.contains("Maria") || zip.contains("Garcia"), zip);
        assertTrue(zip.contains("Modpack: Demo Realms 2.3"), zip);
    }
}
