package checkengine.core.scan;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The "still alive" stamp (0.28): a thread of Check Engine's own sleeps 60 s, then rewrites one small file with the
 * time, for as long as the game runs. Once the game is in, the same thread also hands the game's main thread one tiny
 * job a minute and writes down whether the one before was done ({@link MainThreadCheck}). Nothing is on the game's
 * tick and the game never waits for it.
 *
 * <p>What a stamp does NOT prove: a frozen PC or a frozen Java stops this thread too, so a stamp that stops early says
 * nothing about why.
 */
public final class AliveStamp {
    public static final String FILE = "still-alive.txt";
    /** Shared by every part of Check Engine in this game (they don't share classes): which part runs the stamp. */
    static final String PROPERTY = "checkengine.alive.stamp";
    static final long EVERY_MS = 60_000;

    /**
     * @param launchStarted the launch the stamp belongs to
     * @param at            when it was last written
     * @param answered      when the main thread last did its job in the place the game was in, or 0
     * @param missed        how many checks in a row it had missed by then
     */
    public record Stamp(long launchStarted, long at, long answered, int missed) {
        public Stamp(long launchStarted, long at) {
            this(launchStarted, at, 0, 0);
        }
    }

    private AliveStamp() {}

    /** Starts the stamp for this game, once: a second call (from another part of Check Engine) does nothing. */
    public static void start(Path checkEngineFolder) {
        start(checkEngineFolder, EVERY_MS, PROPERTY);
    }

    /** As {@link #start(Path)} with its own interval and once-only key. Returns the thread, or null when not started. */
    static Thread start(Path checkEngineFolder, long everyMs, String onceKey) {
        try {
            synchronized (AliveStamp.class) {
                if (System.getProperty(onceKey) != null) return null;
                System.setProperty(onceKey, "start");
            }
            return thread(checkEngineFolder, everyMs, onceKey, "start", null, null);
        } catch (Throwable ignored) {
            return null; // no stamp this game: the next start just knows less
        }
    }

    /**
     * The game is in (title screen, or straight into a world): from here on the stamp also asks the main thread.
     * Only the mod part can reach the main thread, so its own stamp thread takes over and the first one ends by
     * itself at its next turn. A second call does nothing.
     */
    public static void withMainThread(Path checkEngineFolder, Executor mainThread) {
        withMainThread(checkEngineFolder, mainThread, MainThreadCheck.GAME, EVERY_MS, PROPERTY);
    }

    static Thread withMainThread(Path checkEngineFolder, Executor mainThread, MainThreadCheck check, long everyMs, String onceKey) {
        try {
            synchronized (AliveStamp.class) {
                if ("main".equals(System.getProperty(onceKey))) return null;
                System.setProperty(onceKey, "main");
            }
            return thread(checkEngineFolder, everyMs, onceKey, "main", mainThread, check);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Thread thread(Path folder, long everyMs, String key, String mine, Executor mainThread, MainThreadCheck check) {
        LaunchRecord.Launch launch = LaunchRecord.current(folder);
        long started = launch == null ? 0 : launch.started();
        Thread t = new Thread(() -> run(folder, started, everyMs, key, mine, mainThread, check), "Check Engine still alive");
        t.setDaemon(true); // never keeps a closing game open
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return t;
    }

    private static void run(Path folder, long started, long everyMs, String key, String mine, Executor mainThread, MainThreadCheck check) {
        while (true) {
            try {
                Thread.sleep(everyMs);
            } catch (InterruptedException e) {
                return;
            }
            if (!mine.equals(System.getProperty(key))) return; // the mod part's stamp took over
            long now = System.currentTimeMillis();
            if (check == null) {
                write(folder, started, now);
                continue;
            }
            check.turn(mainThread, now);
            write(folder, new Stamp(started, now, check.answered(), check.missed()));
        }
    }

    /** One small write. Whatever goes wrong stays here: the thread carries on and tries again next time. */
    static void write(Path checkEngineFolder, long started, long now) {
        write(checkEngineFolder, new Stamp(started, now));
    }

    static void write(Path checkEngineFolder, Stamp s) {
        try {
            Files.createDirectories(checkEngineFolder);
            Files.writeString(checkEngineFolder.resolve(FILE), s.launchStarted() + "\n" + s.at() + "\n"
                    + s.answered() + "\n" + s.missed() + "\n", StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            // a full disk, a locked or removed folder: not the game's problem
        }
    }

    /** The last stamp on disk, or null when there is none or it can't be read. */
    public static Stamp read(Path checkEngineFolder) {
        try {
            List<String> lines = Files.readAllLines(checkEngineFolder.resolve(FILE), StandardCharsets.UTF_8);
            long started = Long.parseLong(lines.get(0).strip());
            long at = Long.parseLong(lines.get(1).strip());
            if (lines.size() < 4) return new Stamp(started, at);
            return new Stamp(started, at, Long.parseLong(lines.get(2).strip()), Integer.parseInt(lines.get(3).strip()));
        } catch (Throwable e) {
            return null;
        }
    }
}
