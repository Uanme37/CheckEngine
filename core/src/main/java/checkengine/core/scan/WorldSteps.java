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

    /**
     * How long a join must have been going on before it is written down as "joining" (0.31). A join that gets in
     * sooner writes nothing for it. A game stopped inside these first seconds keeps the place it had.
     */
    public static final long JOIN_MARK_MS = 5_000;

    /** Guards the place: the join helper's write and the game's own moves never cross. */
    private static final Object LOCK = new Object();
    /** Counts joins; the helper only writes for the join it was woken for. */
    private static volatile long joins;
    /** A join is going on and has not got in, left or failed back to the title screen. */
    private static volatile boolean pending;
    /** The helper wrote "joining" for the join going on. */
    private static boolean marked;
    private static volatile Thread helper;
    /** Where and after how long the helper writes; set by {@link #watchJoins}. */
    private static volatile Path folder;
    private static volatile long markAfter = JOIN_MARK_MS;

    private WorldSteps() {}

    /** A world or server is being joined: the game is busy until it is in. The place stays what it was. */
    public static void joining() {
        MainThreadCheck.moved();
    }

    /**
     * The game's own world starts opening. Without a title screen before it (the launcher joined it directly), startup
     * has worked from here on: a crash before the player is in is the world's, not a start that failed (0.31.4).
     */
    public static void worldOpens(Path checkEngineFolder) {
        joining();
        try {
            LaunchRecord.Launch now = LaunchRecord.current(checkEngineFolder);
            if (now != null && !now.gotIn()) GoodLaunch.reachedWorld(checkEngineFolder);
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /**
     * A server is being joined ("Connecting" opens): as {@link #joining}, and only flags are set here, on the game's
     * thread: no file is touched while "Connecting" opens (0.31: the Forge join hang). The helper started by
     * {@link #watchJoins} writes "joining" when the join is still going on {@link #JOIN_MARK_MS} later.
     */
    public static void joiningServer() {
        MainThreadCheck.moved();
        joins++;
        pending = true;
        Thread h = helper;
        if (h != null) java.util.concurrent.locks.LockSupport.unpark(h);
    }

    /**
     * Starts the join helper once per game, while the game loads (never at a join): a resting thread that wakes only
     * when a join begins. Safe to call more than once.
     */
    public static void watchJoins(Path checkEngineFolder) {
        watchJoins(checkEngineFolder, JOIN_MARK_MS);
    }

    static void watchJoins(Path checkEngineFolder, long markAfterMs) {
        try {
            synchronized (LOCK) {
                folder = checkEngineFolder;
                markAfter = markAfterMs;
                if (helper != null) return;
                Thread t = new Thread(WorldSteps::helperLoop, "Check Engine join mark");
                t.setDaemon(true);
                helper = t;
                t.start();
            }
        } catch (Throwable ignored) {
            // then a join is never written down: the place stays what it was, as before 0.31
        }
    }

    private static void helperLoop() {
        long handled = 0;
        while (true) {
            try {
                while (!pending || joins == handled) java.util.concurrent.locks.LockSupport.park(WorldSteps.class);
                long join = joins;
                handled = join;
                Thread.sleep(markAfter);
                synchronized (LOCK) {
                    Path where = folder;
                    if (where != null && pending && joins == join && !closing && !marked) {
                        LaunchRecord.now(where, LaunchRecord.JOINING);
                        marked = true;
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Throwable ignored) {
                // never the game's problem
            }
        }
    }

    /** The join is over without getting in: the title screen (or the server list) is back. */
    public static void backAtTitle(Path checkEngineFolder) {
        try {
            synchronized (LOCK) {
                pending = false;
                if (!marked) return; // nothing was written for it: nothing to put back
                marked = false;
                LaunchRecord.now(checkEngineFolder, LaunchRecord.TITLE);
            }
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** No join going on any more; call inside {@link #LOCK}. */
    private static void joinOver() {
        pending = false;
        marked = false;
    }

    /** The player is in a world or on a server. */
    public static void joined(Path checkEngineFolder) {
        try {
            synchronized (LOCK) {
                joinOver();
                MainThreadCheck.moved();
                if (closing) return; // an old world still closing: its end sets the place
                LaunchRecord.now(checkEngineFolder, LaunchRecord.WORLD);
            }
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The player left the world or server. */
    public static void left(Path checkEngineFolder) {
        try {
            synchronized (LOCK) {
                joinOver();
                MainThreadCheck.moved();
                if (closing) return; // still saving: serverStopped says when it is over
                LaunchRecord.now(checkEngineFolder, LaunchRecord.TITLE);
            }
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The game's own world is closing: its last save starts now. */
    public static void closingSave(Path checkEngineFolder) {
        try {
            synchronized (LOCK) {
                joinOver();
                closing = true;
                MainThreadCheck.moved();
                LaunchRecord.now(checkEngineFolder, LaunchRecord.SAVING);
            }
        } catch (Throwable ignored) {
            // never the game's problem
        }
    }

    /** The game's own world is closed and saved. */
    public static void serverStopped(Path checkEngineFolder) {
        try {
            synchronized (LOCK) {
                joinOver();
                closing = false;
                MainThreadCheck.moved();
                LaunchRecord.now(checkEngineFolder, LaunchRecord.TITLE);
            }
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
        pending = false;
        marked = false;
        MainThreadCheck.moved();
    }
}
