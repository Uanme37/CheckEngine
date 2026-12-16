package checkengine.core.crash;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Whether Crash Help is on screen for the very first time in this modpack folder: then it says what it is (0.30). */
public final class FirstTime {
    static final String FILE = "crash-help-seen.txt";

    private FirstTime() {}

    /**
     * True once: the first time Crash Help shows a crash of the last game. A crash from an earlier game, or from
     * before Check Engine was installed, doesn't use it up: "your last game crashed" would not be true there.
     */
    public static boolean take(Path checkEngineFolder, boolean lastGame) {
        if (!lastGame) return false;
        try {
            Path seen = checkEngineFolder.resolve(FILE);
            if (Files.exists(seen)) return false;
            Files.createDirectories(checkEngineFolder);
            Files.writeString(seen, "Crash Help has been shown, so it no longer says what it is.\n");
            return true;
        } catch (IOException | RuntimeException e) {
            return false; // can't be remembered: better never than every time
        }
    }
}
