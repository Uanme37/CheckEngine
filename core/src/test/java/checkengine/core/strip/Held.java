package checkengine.core.strip;

import java.io.Closeable;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/** A file another program holds, so it can't be moved: Windows locks it, elsewhere its folder can't be changed. */
final class Held implements Closeable {
    private final FileInputStream open;
    private final Path folder;

    Held(Path file) throws IOException {
        if (System.getProperty("os.name").startsWith("Windows")) {
            open = new FileInputStream(file.toFile()); // opened this way, Windows refuses every move and delete
            folder = null;
        } else {
            open = null;
            folder = file.getParent();
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"));
        }
    }

    @Override
    public void close() throws IOException {
        if (open != null) open.close();
        else Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
}
