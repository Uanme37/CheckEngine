package checkengine.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The commands that change mods or configs refuse while the game runs, and say so (0.31.2). */
class CliRunningGameTest {
    @TempDir
    Path game;

    private static final String[][] COMMANDS = {{"goback", "go"}, {"goback", "go-mods"}, {"goback", "putback"},
            {"newmods", "off"}, {"newmods", "putback"}, {"undo-configs"}, {"findbadmod", "start"}, {"findbadmod", "stop"},
            {"findbadmod", "replan"}, {"findbadmod"}};

    @Test
    void refusedWhileTheGameRunsAndNotAfterwards() throws Exception {
        Path ce = Files.createDirectories(game.resolve("checkengine")), mods = Files.createDirectories(game.resolve("mods"));
        for (String id : new String[] {"demo_a", "demo_b", "demo_c"}) {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(mods.resolve(id + ".jar")))) {
                zip.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
                zip.write(("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"x\"\n[[mods]]\nmodId=\"" + id
                        + "\"\nversion=\"1.0\"\n").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        // the way a running game holds its own file
        try (FileChannel c = FileChannel.open(ce.resolve("running-1.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            c.write(ByteBuffer.wrap("123".getBytes(StandardCharsets.UTF_8)));
            c.lock(1L << 40, 1, false);
            for (String[] cmd : COMMANDS) {
                String[] said = new String[1];
                assertEquals(2, run(cmd, said), String.join(" ", cmd) + ": " + said[0]);
                assertTrue(said[0].contains(checkengine.core.text.Lang.get("cli.game_running")), String.join(" ", cmd) + ": " + said[0]);
            }
            try (var s = Files.list(mods)) {
                assertEquals(3, s.filter(p -> p.toString().endsWith(".jar")).count());
            }
        }
        String[] said = new String[1];
        assertEquals(0, run(new String[] {"goback", "putback"}, said), said[0]);
    }

    private int run(String[] cmd, String[] said) {
        PrintStream out = System.out, err = System.err;
        var in = System.in;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        PrintStream to = new PrintStream(all, true, StandardCharsets.UTF_8);
        try {
            System.setOut(to);
            System.setErr(to);
            System.setIn(new java.io.ByteArrayInputStream(new byte[0]));
            String[] args = cmd.length == 1 ? new String[] {cmd[0], game.toString()} : new String[] {cmd[0], game.toString(), cmd[1]};
            return switch (cmd[0]) {
                case "goback" -> CheckEngineCli.goBack(args);
                case "newmods" -> CheckEngineCli.newMods(args);
                case "undo-configs" -> CheckEngineCli.undoConfigs(args);
                default -> StripMineCli.run(args);
            };
        } finally {
            System.setOut(out);
            System.setErr(err);
            System.setIn(in);
            said[0] = all.toString(StandardCharsets.UTF_8);
        }
    }
}
