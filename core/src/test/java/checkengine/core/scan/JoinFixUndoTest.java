package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.model.ModJar;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** "Undo the last join fix" in Settings: offered only while it can be undone without harm. */
class JoinFixUndoTest {
    @TempDir
    Path dir;
    private Path mods, ce, extra;

    @BeforeEach
    void fixed() throws Exception {
        mods = Files.createDirectories(dir.resolve("mods"));
        ce = dir.resolve("checkengine");
        extra = TestJars.neoMod("demoextra", "1.0", "").writeTo(mods, "demoextra-1.0.jar");
        assertFalse(JoinFix.canUndo(mods, ce, List.of()), "no fix yet");
        JoinFix.apply(JoinFix.plan(List.of(new Failure("demoextra:main", Kind.MISSING_ON_SERVER, "")),
                Map.of("demoextra", extra), Map.of("demoextra", "Demo Extra")), mods, ce);
    }

    @Test
    void offeredWhileTheModIsOffAndGoneAfterTheUndo() throws Exception {
        assertTrue(JoinFix.canUndo(mods, ce, List.of()));
        assertEquals(1, JoinFix.undo(mods, ce));
        assertTrue(Files.exists(extra));
        assertFalse(JoinFix.canUndo(mods, ce, List.of()));
    }

    @Test
    void notOfferedWhenAnotherVersionOfThatModIsInTheModpackAgain() throws Exception {
        Path newer = TestJars.neoMod("demoextra", "2.0", "").writeTo(mods, "demoextra-2.0.jar");
        ModJar jar = JarReader.read(newer);
        assertFalse(JoinFix.canUndo(mods, ce, List.of(jar)), "two copies of one mod would stop the game from loading");
    }

    @Test
    void notOfferedWhenThePlayerPutItBackAlreadyAndUndoNeverWritesOverIt() throws Exception {
        Files.writeString(extra, "the player's own");
        assertFalse(JoinFix.canUndo(mods, ce, List.of()));
        JoinFix.undo(mods, ce);
        assertEquals("the player's own", Files.readString(extra));
    }

    @Test
    void theListNamesTheModWithoutAWebAddress() throws Exception {
        List<String> done = JoinFix.apply(JoinFix.plan(List.of(new Failure("demolib:main", Kind.MISSING_ON_PLAYER, "", "Demo Library", "1.2")),
                Map.of(), Map.of()), mods, ce);
        assertEquals(List.of("Get Demo Library 1.2 yourself"), done);
    }
}
