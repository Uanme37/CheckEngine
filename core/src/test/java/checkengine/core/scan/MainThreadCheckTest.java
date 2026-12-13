package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;

/** Does the main thread still answer (0.28)? Nothing counts as missed until it has answered where the game is now. */
class MainThreadCheckTest {
    /** A main thread that does its jobs only when told to. */
    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
    private final Executor main = jobs::add;
    private final MainThreadCheck check = new MainThreadCheck();

    private void mainThreadRuns() {
        while (!jobs.isEmpty()) jobs.poll().run();
    }

    @Test
    void aGameThatAnswersMissesNothing() {
        for (int i = 1; i <= 5; i++) {
            check.turn(main, i);
            mainThreadRuns();
            assertTrue(check.answered() > 0);
            assertEquals(0, check.missed());
        }
    }

    @Test
    void aFrozenGameMissesEveryCheckAndGetsOneJobOnly() {
        check.turn(main, 1);
        mainThreadRuns();

        for (int i = 2; i <= 11; i++) check.turn(main, i); // frozen: one job out, nine turns that found it not done

        assertEquals(9, check.missed());
        assertEquals(1, jobs.size(), "a frozen game must not pile up jobs");
    }

    @Test
    void aHangThatPassesIsForgotten() {
        check.turn(main, 1);
        mainThreadRuns();
        for (int i = 2; i <= 5; i++) check.turn(main, i);
        assertEquals(3, check.missed());

        mainThreadRuns(); // it was only slow

        assertEquals(0, check.missed());
    }

    @Test
    void aLongJoinCountsNothing() {
        check.turn(main, 1);
        mainThreadRuns(); // at the title screen

        check.reset(); // the join begins
        for (int i = 2; i <= 20; i++) check.turn(main, i);

        assertEquals(0, check.missed(), "busy on purpose");
        assertEquals(0, check.answered());
    }

    @Test
    void anAnswerFromBeforeTheMoveDoesNotCount() {
        check.turn(main, 1); // handed over at the title screen, not done yet
        check.reset(); // the join begins

        mainThreadRuns();

        assertEquals(0, check.answered(), "that job was from before");
    }

    @Test
    void aFreezeAfterTheJoinCounts() {
        check.reset();
        check.turn(main, 1);
        mainThreadRuns(); // in the world, and it answers
        for (int i = 2; i <= 4; i++) check.turn(main, i);

        assertEquals(2, check.missed());
        assertTrue(check.missed() >= MainThreadCheck.FROZE_AFTER);
    }

    @Test
    void aMainThreadThatTakesNoJobsIsNeverCalledFrozen() {
        check.turn(main, 1);
        mainThreadRuns();
        Executor closed = job -> { throw new java.util.concurrent.RejectedExecutionException("closing"); };

        for (int i = 2; i <= 6; i++) check.turn(closed, i);

        assertEquals(0, check.missed());
    }
}
