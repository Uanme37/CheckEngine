package checkengine.core.strip;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

/** A file nobody else can read for a moment: another program has it locked (Windows), or no right to read it. */
public final class HeldFile implements Closeable {
    private final FileChannel locked;
    private final Path file;

    private HeldFile(FileChannel locked, Path file) {
        this.locked = locked;
        this.file = file;
    }

    public static HeldFile unreadable(Path file) throws IOException {
        if (System.getProperty("os.name").startsWith("Windows")) {
            FileChannel c = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
            c.lock();
            return new HeldFile(c, file);
        }
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        return new HeldFile(null, file);
    }

    @Override
    public void close() throws IOException {
        if (locked != null) locked.close();
        else Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
    }
}
