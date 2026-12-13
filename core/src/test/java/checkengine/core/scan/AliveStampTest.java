package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The still-alive stamp (0.28): its own thread, one small file, never a problem for the game. */
class AliveStampTest {
    @TempDir
    Path ce;

    private static String key(String name) {
        String k = "checkengine.test.alive." + name + "." + System.nanoTime();
        System.clearProperty(k);
        return k;
    }

    private AliveStamp.Stamp waitForStamp(long newerThan) throws Exception {
        for (int i = 0; i < 400; i++) {
            AliveStamp.Stamp s = AliveStamp.read(ce);
            if (s != null && s.at() > newerThan) return s;
            Thread.sleep(25);
        }
        return null;
    }

    @Test
    void itWritesTheLaunchAndTheTimeAndKeepsGoing() throws Exception {
        LaunchRecord.begin(ce, 4_242);
        long before = System.currentTimeMillis();

        Thread t = AliveStamp.start(ce, 40, key("keeps"));
        try {
            assertNotNull(t);
            assertTrue(t.isDaemon(), "must never keep a closing game open");
            assertEquals("Check Engine still alive", t.getName());

            AliveStamp.Stamp first = waitForStamp(0);
            assertNotNull(first, "no stamp was written");
            assertEquals(4_242, first.launchStarted());
            assertTrue(first.at() >= before);

            AliveStamp.Stamp later = waitForStamp(first.at());
            assertNotNull(later, "the stamp did not keep going");
        } finally {
            t.interrupt();
        }
    }

    @Test
    void nothingIsWrittenBeforeTheFirstInterval() throws Exception {
        LaunchRecord.begin(ce, 1_000);

        Thread t = AliveStamp.start(ce, 60_000, key("waits"));
        try {
            Thread.sleep(150);
            assertNull(AliveStamp.read(ce));
        } finally {
            t.interrupt();
        }
    }

    @Test
    void aSecondStartInTheSameGameDoesNothing() {
        String once = key("once");
        Thread first = AliveStamp.start(ce, 60_000, once);
        try {
            assertNotNull(first);
            assertNull(AliveStamp.start(ce, 60_000, once), "the early part and the mod part share one stamp");
        } finally {
            first.interrupt();
        }
    }

    @Test
    void aFolderThatCannotBeWrittenNeverStopsTheThread() throws Exception {
        Path notAFolder = Files.writeString(ce.resolve("a-file"), "x");

        Thread t = AliveStamp.start(notAFolder, 20, key("broken"));
        try {
            Thread.sleep(200); // several failed writes
            assertTrue(t.isAlive(), "a failed write ended the stamp thread");
        } finally {
            t.interrupt();
        }
        AliveStamp.write(notAFolder, 1, 2); // and a direct write does not throw either
    }

    @Test
    void anUnreadableStampIsNoStamp() throws Exception {
        assertNull(AliveStamp.read(ce));
        Files.writeString(ce.resolve(AliveStamp.FILE), "not a number\n");
        assertNull(AliveStamp.read(ce));
        Files.writeString(ce.resolve(AliveStamp.FILE), "5\n");
        assertNull(AliveStamp.read(ce));
        AliveStamp.write(ce, 5, 9);
        assertEquals(new AliveStamp.Stamp(5, 9), AliveStamp.read(ce));
    }

    @Test
    void theStampWithTheMainThreadTakesOverFromTheFirstOne() throws Exception {
        LaunchRecord.begin(ce, 4_242);
        String key = key("takeover");
        Thread first = AliveStamp.start(ce, 20, key);
        MainThreadCheck check = new MainThreadCheck();
        Thread second = AliveStamp.withMainThread(ce, Runnable::run, check, 20, key);
        try {
            assertNotNull(second);
            first.join(5_000);
            assertTrue(!first.isAlive(), "one stamp thread at a time");
            assertNull(AliveStamp.withMainThread(ce, Runnable::run, check, 20, key), "once per game");
            AliveStamp.Stamp s = null;
            for (int i = 0; i < 400 && (s == null || s.answered() == 0); i++) {
                Thread.sleep(25);
                s = AliveStamp.read(ce);
            }
            assertNotNull(s);
            assertTrue(s.answered() > 0, "the main thread's answer is in the stamp");
            assertEquals(0, s.missed());
            assertEquals(4_242, s.launchStarted());
        } finally {
            first.interrupt();
            second.interrupt();
        }
    }

    @Test
    void aMainThreadThatStopsAnsweringIsInTheNextLaunchsRecord() throws Exception {
        LaunchRecord.begin(ce, 4_242);
        AliveStamp.write(ce, new AliveStamp.Stamp(4_242, 900_000, 600_000, 4));

        LaunchRecord.begin(ce, 1_000_000);

        assertEquals(900_000, LaunchRecord.previousAlive(ce));
        assertEquals(600_000, LaunchRecord.previousAnswered(ce));
        assertEquals(4, LaunchRecord.previousMissed(ce));
    }
}
