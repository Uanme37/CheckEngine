package checkengine.core.scan;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Whether an earlier game from this folder is still running or closing (0.30). Every game holds a lock on one small
 * file until it is completely gone; the system lets go of it however the game ends. So: lock free = that game's exit
 * note is there, or never comes. Lock held = too early to say how it ended.
 *
 * <p>Each game has a file of its own: on Linux and Mac, closing a file drops every lock this game has on it, so a
 * game never opens its own file again. The locked byte is far past the end, so the start time in it stays readable.
 */
final class RunningGame {
    /** Set to the number of the file this game holds. Shared by every part of Check Engine in this game. */
    static final String PROPERTY = "checkengine.running.file";
    private static final int FILES = 4;
    private static final long LOCKED_BYTE = 1L << 40;

    /** Kept for as long as the game runs. */
    private static FileChannel held;

    private RunningGame() {}

    private static Path file(Path checkEngineFolder, int n) {
        return checkEngineFolder.resolve("running-" + n + ".lock");
    }

    /** This game, which began at {@code started}, is running. Whatever goes wrong: the next start just knows less. */
    static synchronized void hold(Path checkEngineFolder, long started) {
        if (System.getProperty(PROPERTY) != null) return;
        try {
            Files.createDirectories(checkEngineFolder);
            for (int n = 1; n <= FILES; n++) {
                FileChannel c = take(file(checkEngineFolder, n), started);
                if (c == null) continue;
                held = c;
                System.setProperty(PROPERTY, Integer.toString(n));
                return;
            }
        } catch (IOException | RuntimeException ignored) {
            // no lock this game
        }
    }

    /** The open file when this game got it, or null when another game holds it. */
    static FileChannel take(Path file, long started) throws IOException {
        FileChannel c = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (c.tryLock(LOCKED_BYTE, 1, false) != null) {
                c.truncate(0);
                c.write(StandardCharsets.UTF_8.encode(Long.toString(started)), 0);
                return c;
            }
        } catch (OverlappingFileLockException e) {
            // held in this same game
        } catch (IOException | RuntimeException e) {
            c.close();
            throw e;
        }
        c.close();
        return null;
    }

    /** Whether any game holds one of the files. False when that can't be told. */
    static boolean anyThere(Path checkEngineFolder) {
        for (int n = 1; n <= FILES; n++) {
            Path file = file(checkEngineFolder, n);
            if (!Files.isRegularFile(file)) continue;
            try (FileChannel c = FileChannel.open(file, StandardOpenOption.WRITE);
                 FileLock lock = c.tryLock(LOCKED_BYTE, 1, false)) {
                if (lock == null) return true;
            } catch (OverlappingFileLockException e) {
                return true;
            } catch (IOException | RuntimeException e) {
                // can't be read: not known
            }
        }
        return false;
    }

    /** Whether the game that began at {@code started} is still there. False when that isn't known. */
    static boolean stillThere(Path checkEngineFolder, long started) {
        String mine = System.getProperty(PROPERTY);
        for (int n = 1; n <= FILES; n++) {
            if (Integer.toString(n).equals(mine)) continue;
            Path file = file(checkEngineFolder, n);
            try {
                if (!Files.isRegularFile(file)) continue;
                if (!Files.readString(file).strip().equals(Long.toString(started))) continue;
                try (FileChannel c = FileChannel.open(file, StandardOpenOption.WRITE);
                     FileLock lock = c.tryLock(LOCKED_BYTE, 1, false)) {
                    return lock == null;
                } catch (OverlappingFileLockException e) {
                    return true;
                }
            } catch (IOException | RuntimeException e) {
                // can't be read: not known
            }
        }
        return false;
    }
}
