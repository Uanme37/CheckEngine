package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import checkengine.core.crash.WorldRescue;
import checkengine.core.strip.HeldFile;
import checkengine.core.text.Lang;
import checkengine.core.world.SafeRemove;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A backup says "made" only when all of the world is in it, and Rescue world never leaves its setting on (audit of 0.31.0). */
class WorldBackupTest {
    @TempDir
    Path tmp;

    private Path world(Path at) throws IOException {
        Files.createDirectories(at.resolve("region"));
        Files.createDirectories(at.resolve("empty"));
        Files.writeString(at.resolve("level.dat"), "level");
        Files.writeString(at.resolve("session.lock"), "x");
        Files.writeString(at.resolve("region/r.0.0.mca"), "chunks");
        Files.writeString(at.resolve("region/r.0.1.mca"), "more chunks");
        return at;
    }

    private Path saves() throws IOException {
        return Files.createDirectories(tmp.resolve("game/saves"));
    }

    private static List<String> filesIn(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(f -> dir.relativize(f).toString().replace('\\', '/')).sorted().toList();
        }
    }

    private static List<String> worldsShown(Path saves) throws IOException {
        try (Stream<Path> s = Files.list(saves)) {
            return s.filter(w -> Files.isRegularFile(w.resolve("level.dat"))).map(w -> w.getFileName().toString()).sorted().toList();
        }
    }

    private static final List<String> ALL = List.of("level.dat", "region/r.0.0.mca", "region/r.0.1.mca");

    private void link(Path link, Path to) throws IOException {
        try {
            Files.createSymbolicLink(link, to);
        } catch (FileSystemException | UnsupportedOperationException e) {
            assumeTrue(false, "no right to make links on this PC: " + e);
        }
    }

    @Test
    void aLinkedWorldIsReallyCopied() throws IOException {
        Path real = world(tmp.resolve("elsewhere/My World"));
        Path linked = saves().resolve("My World");
        link(linked, real);
        assertEquals(ALL, filesIn(SafeRemove.backup(linked)));
    }

    @Test
    void aLinkedFolderInsideAWorldIsCopiedToo() throws IOException {
        Path w = world(saves().resolve("My World"));
        Path far = Files.createDirectories(tmp.resolve("elsewhere/DIM1"));
        Files.writeString(far.resolve("r.mca"), "end");
        link(w.resolve("DIM1"), far);
        assertTrue(Files.isRegularFile(SafeRemove.backup(w).resolve("DIM1/r.mca")));
    }

    @Test
    void aFolderWithoutAWorldIsNoBackup() throws IOException {
        Path w = Files.createDirectories(saves().resolve("Not a world"));
        assertThrows(IOException.class, () -> SafeRemove.backup(w));
        assertEquals(List.of(), worldsShown(saves()));
    }

    @Test
    void aBackupThatFailedNeverLooksFinished() throws Exception {
        Path w = world(saves().resolve("My World"));
        try (HeldFile held = HeldFile.unreadable(w.resolve("region/r.0.1.mca"))) {
            assertThrows(IOException.class, () -> SafeRemove.backup(w));
        }
        assertEquals(List.of("My World"), worldsShown(saves()), "the half copy isn't in the world list");
        try (Stream<Path> s = Files.list(saves())) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                assertTrue(n.equals("My World") || n.endsWith("(not finished)"), n);
            }
        }
        assertEquals(ALL, filesIn(SafeRemove.backup(w)), "and it works the next time, in the same minute");
        assertEquals(ALL, filesIn(SafeRemove.backup(w)), "twice in one minute");
    }

    private Path config(String text) throws IOException {
        Path f = Files.createDirectories(tmp.resolve("game/config")).resolve("neoforge-server.toml");
        return Files.writeString(f, text);
    }

    private static final String OFF = "removeErroringBlockEntities = false\nremoveErroringEntities = false\n";

    @Test
    void withoutARecordTheSettingStaysOff() throws IOException {
        Path w = world(saves().resolve("My World")), game = tmp.resolve("game"), config = config(OFF);
        // a folder in the record's place: it can't be written
        Files.createDirectories(game.resolve("checkengine/world-rescue.properties/x"));
        assertThrows(IOException.class, () -> WorldRescue.start(game, game.resolve("checkengine"), w));
        assertEquals(OFF, Files.readString(config));
    }

    @Test
    void thePlayersOwnValuesComeBack() throws IOException {
        Path w = world(saves().resolve("My World")), game = tmp.resolve("game"), ce = game.resolve("checkengine");
        String own = "removeErroringBlockEntities = true\nremoveErroringEntities = false\n";
        Path config = config(own);
        WorldRescue.start(game, ce, w);
        assertEquals(OFF.replace("false", "true"), Files.readString(config));
        WorldRescue.start(game, ce, w); // a second one before the first was finished
        WorldRescue.finish(ce);
        assertEquals(own, Files.readString(config));
    }

    /** The loader's setting has no place and no name in it: it removes whatever errors. */
    @Test
    void noTextSaysJustThatOne() throws IOException {
        String how = Lang.get("crash.world.rescue_how");
        assertFalse(how.contains("just that one"), how);
        assertTrue(how.contains("anything else that errors"), how);
        for (String m : List.of("mod", "mod-26", "forge-mod")) {
            String lang = Files.readString(Path.of("../" + m + "/src/main/resources/assets/checkengine/lang/en_us.json"), StandardCharsets.UTF_8);
            assertTrue(lang.lines().anyMatch(l -> l.contains("\"checkengine.tip.rescue\"") && l.contains("anything else that errors")), m);
            String screen = Files.readString(Path.of("../" + (m.equals("mod") ? "mod/src/main/java/checkengine/client/CrashDoctorScreen.java"
                    : m.equals("mod-26") ? "mod-26/src/main/java/checkengine/client/CrashDoctorScreen.java"
                    : "forge-mod/src/main/java/checkengine/forge/client/CrashDoctorScreen.java")), StandardCharsets.UTF_8);
            assertTrue(screen.contains("new Card.Lamp(Card.LampKind.WARNING, tr(\"checkengine.rescue.also\"), Kit.TEXT)"), m + ": not small and grey");
            // Forge 1.20.1 keeps the setting inside the one world
            assertEquals(!m.equals("forge-mod"), screen.contains("tr(\"checkengine.rescue.only_this\")"), m);
        }
    }
}
