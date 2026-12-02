package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The 26.1 Crash Help fixes live only in mod-26's copy of the screens. A tool that copies the screens across can drop
 * them without a compile error (2026-12-02), so the build checks they are still there.
 */
class CrashHelp26SourceTest {
    private static String read(String f) throws Exception {
        return Files.readString(Path.of("../mod-26/src/main/java/checkengine/client/" + f));
    }

    @Test
    void everyWayOutOfCrashHelpGoesThroughLeave() throws Exception {
        String s = read("CrashDoctorScreen.java");
        assertFalse(s.contains("setScreen(next.get())"), "a way out skips leave()");
        assertFalse(s.contains("leave(next).get()"), "broken copy");
        assertEquals(4, s.split(java.util.regex.Pattern.quote("leave(next.get())"), -1).length - 1, "ways out through leave()");
    }

    @Test
    void theBackupAndWorldsScreensKeepTheCheckOpen() throws Exception {
        String s = read("CrashDoctorScreen.java");
        assertTrue(s.contains("next != SafeRemoveScreen.showing && next != DowngradeScreen.showing"), "leave() lost the backup/worlds screens");
    }

    @Test
    void theWarningsAreBuiltOnce() throws Exception {
        String s = read("ClientEvents.java");
        assertTrue(s.contains("if (chainBuilt) return;") && s.contains("chainBuilt = true;"), "WARNINGS can repeat after the backup/worlds screens");
    }
}
