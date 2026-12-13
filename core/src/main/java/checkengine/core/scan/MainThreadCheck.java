package checkengine.core.scan;

import java.util.concurrent.Executor;

/**
 * Does the game's main thread still answer (0.28)? Once a minute the still-alive thread hands it one tiny job and,
 * a minute later, notes whether it was done. One job is out at a time, so a frozen game never piles them up.
 *
 * <p>Joining a world and closing one keep the main thread busy on purpose, for as long as that takes. So every such
 * moment calls {@link #moved}: nothing counts as missed until the main thread has answered once where the game is now.
 * A freeze during a join or a closing save is therefore never called one.
 */
public final class MainThreadCheck {
    /** Missed checks in a row that make a freeze: the main thread did nothing for two minutes or more. */
    public static final int FROZE_AFTER = 2;

    /** The one for this game. */
    static final MainThreadCheck GAME = new MainThreadCheck();

    /** When the main thread last did a job handed to it since the last move; 0 = not yet. */
    private long answered;
    private int missed;
    /** The job that is out, or null. Compared by identity: a late answer from before a move doesn't count. */
    private Object out;

    /** The game is joining, in, leaving or closing a world: start over, count nothing until it answers again. */
    public static void moved() {
        GAME.reset();
    }

    synchronized void reset() {
        answered = 0;
        missed = 0;
        out = null;
    }

    /** One turn of the still-alive thread: was the last job done, and if so hand over the next one. */
    void turn(Executor mainThread, long now) {
        Object job;
        synchronized (this) {
            if (out != null) {
                if (answered > 0) missed++;
                return;
            }
            job = new Object();
            out = job;
        }
        try {
            mainThread.execute(() -> done(job, System.currentTimeMillis()));
        } catch (Throwable t) {
            synchronized (this) {
                if (out == job) out = null; // not taken: ask again next time, never counted as missed
            }
        }
    }

    private synchronized void done(Object job, long at) {
        if (out != job) return;
        out = null;
        missed = 0;
        answered = at;
    }

    synchronized long answered() {
        return answered;
    }

    synchronized int missed() {
        return missed;
    }
}
