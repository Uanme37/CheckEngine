package checkengine.core;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;

/**
 * Where the tests that read real files find them: test-folders.properties in the repository's top folder (never in
 * git), with {@code evidence=} and {@code crash_library=} (and optionally {@code minecraft_jar=}). Where that file is
 * there, a folder or file it should lead to that is missing FAILS the test, naming the path. Where it is not (a build on
 * another machine), those tests are skipped and say why.
 */
public final class TestFolders {
    public static final String FILE = "test-folders.properties";

    private static Properties loaded;

    private TestFolders() {}

    /** The repository's top folder: the first folder up from here with settings.gradle in it, or null. */
    static Path top() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("settings.gradle"))) return p;
        }
        return null;
    }

    private static synchronized Properties settings() {
        if (loaded != null) return loaded;
        Properties p = new Properties();
        Path top = top();
        if (top != null && Files.isRegularFile(top.resolve(FILE))) {
            try (Reader in = Files.newBufferedReader(top.resolve(FILE), StandardCharsets.UTF_8)) {
                p.load(in);
                p.setProperty("#found", "true");
            } catch (IOException e) {
                Assertions.fail(FILE + " is there but can't be read: " + e);
            }
        }
        loaded = p;
        return p;
    }

    /** Whether this machine has test-folders.properties: then nothing these tests need may be missing. */
    public static boolean configured() {
        return settings().getProperty("#found") != null;
    }

    /** Fails when this machine is set up for these tests, skips when it isn't. */
    public static void need(boolean ok, String what) {
        if (configured()) Assertions.assertTrue(ok, what + " (" + FILE + " is there, so this fails instead of skipping)");
        else Assumptions.assumeTrue(ok, what + ": skipped, no " + FILE);
    }

    private static Path folder(String key, String what) {
        String set = settings().getProperty(key);
        need(set != null && !set.isBlank(), "no " + key + "= in " + FILE + " (" + what + ")");
        return Path.of(set.strip());
    }

    /** A folder inside the evidence folder; must be there on a machine set up for it. */
    public static Path evidence(String sub) {
        Path dir = folder("evidence", "real logs and files").resolve(sub);
        need(Files.exists(dir), "missing in the evidence folder: " + dir);
        return dir;
    }

    /** The crash library: a folder of real crash reports. */
    public static Path crashLibrary() {
        Path dir = folder("crash_library", "real crash reports");
        need(Files.isDirectory(dir), "the crash library is not there: " + dir);
        return dir;
    }

    /**
     * A Minecraft client jar with the game's letters: {@code minecraft_jar=} when set, then the one the build itself
     * downloads into Gradle's cache, so these tests find it on any machine that built the mods. Null when there is none.
     */
    public static List<Path> minecraftJarTries() {
        List<Path> tries = new ArrayList<>();
        String set = settings().getProperty("minecraft_jar");
        if (set != null && !set.isBlank()) tries.add(Path.of(set.strip()));
        String gradleHome = System.getenv("GRADLE_USER_HOME");
        Path gradle = gradleHome != null && !gradleHome.isBlank() ? Path.of(gradleHome)
                : Path.of(System.getProperty("user.home"), ".gradle");
        tries.add(gradle.resolve("caches/neoformruntime/artifacts/minecraft_1.21.1_client.jar"));
        return tries;
    }
}
