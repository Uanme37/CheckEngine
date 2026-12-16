package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FirstTimeTest {
    @TempDir
    Path folder;

    @Test
    void onlyTheFirstCrashOfTheLastGameSaysWhatTheScreenIs() {
        Path ce = folder.resolve("checkengine");
        assertFalse(FirstTime.take(ce, false), "an earlier game's crash: 'your last game crashed' is not true");
        assertTrue(FirstTime.take(ce, true), "and it didn't use the first time up");
        assertFalse(FirstTime.take(ce, true), "once");
    }

    @Test
    void aFolderThatCantBeWrittenNeverSaysItEveryTime() throws Exception {
        Path file = Files.writeString(folder.resolve("checkengine"), "a file, not a folder");
        assertFalse(FirstTime.take(file, true));
        assertFalse(FirstTime.take(file, true));
    }
}
