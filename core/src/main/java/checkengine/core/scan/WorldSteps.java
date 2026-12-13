package checkengine.core.scan;

import java.nio.file.Path;

/**
 * Follows the game in and out of worlds for the launch record (0.28): "world" on every join, back to "title" on
 * leaving, "saving" while the world closes. The loader parts only pass their events on; the rules live here.
 *
 * <p>Events only, nothing per tick. The closing save has a beginning and an end the game tells us about ("the server
 * is stopping" and "the server is gone"), so it is a place the game can be in. A save in the middle of play (an
 * autosave, or the save on pausing) has no end event and is not written down.
 *
 * <p>Every move also starts the main thread check over ({@link MainThreadCheck}): joining and closing a world keep
 * the main thread busy on purpose.
 *
 * <p>Nothing here may ever be the reason a game stops: every call swallows what goes wrong.
 */
public final class WorldSteps {
    /** The world is closing: everything until the server is gone counts as its last save. */
    private static volatile boolean closing;

    private WorldSteps() {}

    /** A world or server is being joined: the game is busy until it is in. The place stays what it was. */
    public static void joining() {
        MainThreadCheck.moved();
    }

    /** The player is in a world or on a server. */
    public static void joined(Path checkEngineFolder) {
        try {
            MainThreadCheck.moved();
            if (closing) return; // an old world still closing: its end sets the place
            LaunchRecord.now(checkEngineFolder, LaunchRecord.WORLD);
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The player left the world or server. */
    public static void left(Path checkEngineFolder) {
        try {
            MainThreadCheck.moved();
            if (closing) return; // still saving: serverStopped says when it is over
            LaunchRecord.now(checkEngineFolder, LaunchRecord.TITLE);
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The game's own world is closing: its last save starts now. */
    public static void closingSave(Path checkEngineFolder) {
        try {
            closing = true;
            MainThreadCheck.moved();
            LaunchRecord.now(checkEngineFolder, LaunchRecord.SAVING);
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The game's own world is closed and saved. */
    public static void serverStopped(Path checkEngineFolder) {
        try {
            closing = false;
            MainThreadCheck.moved();
            LaunchRecord.now(checkEngineFolder, LaunchRecord.TITLE);
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** For tests in other packages: as in a game that just started. */
    public static void resetForTests() {
        reset();
    }

    /** For tests: as in a game that just started. */
    static void reset() {
        closing = false;
        MainThreadCheck.moved();
    }
}
