package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: the Put it back page says "the old versions go back into Check Engine's kept copies" only when Go back placed an
 * old version that Put it back moves there; mods Go back only switched back on are not old versions.
 */
class PutBackWordsTest {
    @TempDir
    Path game;

    private Path ce() throws Exception {
        return Files.createDirectories(game.resolve("checkengine"));
    }

    private void record(String in, String on) throws Exception {
        Files.writeString(ce().resolve(GoBack.FILE), String.join("\n",
                "#Check Engine: what Go back did (Put it back undoes it)", "in=" + in, "off=", "on=" + on,
                "time=2026-12-01T21\\:46\\:59", ""));
    }

    private void jar(String id, String file) throws Exception {
        TestJars.neoMod(id, "1.0", null).writeTo(Files.createDirectories(game.resolve("mods")), file);
    }

    @Test
    void modsGoBackOnlySwitchedOnAreNoOldVersions() throws Exception {
        jar("demomobs", "demomobs-2.2.2.jar");
        record("", "demomobs-2.2.2.jar");
        assertTrue(GoBack.putBackTurnsOff(ce()), "Put it back switches it off again");
        assertFalse(GoBack.putBackMovesOldVersions(ce()), "but it is not an old version: no kept-copies words");
    }

    @Test
    void anOldVersionGoBackPlacedGoesToTheKeptCopies() throws Exception {
        jar("demovents", "demovents-2.1.0.jar");
        record("demovents-2.1.0.jar", "");
        assertTrue(GoBack.putBackMovesOldVersions(ce()));
    }

    @Test
    void anOldVersionThatIsGoneAlreadyIsNotSaid() throws Exception {
        Files.createDirectories(game.resolve("mods"));
        record("demovents-2.1.0.jar", "");
        assertFalse(GoBack.putBackMovesOldVersions(ce()));
    }
}
