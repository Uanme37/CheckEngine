package checkengine.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Find the Bad Mod in Check Pack.bat says it about worlds before the start and in every round (0.31.1). */
class CliSearchWorldWarningTest {
    @TempDir
    Path game;

    @Test
    void beforeTheStartAndInEveryRound() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods"));
        for (String id : new String[] {"demo_a", "demo_b", "demo_c", "demo_d"}) {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(mods.resolve(id + ".jar")))) {
                zip.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
                zip.write(("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"x\"\n[[mods]]\nmodId=\"" + id
                        + "\"\nversion=\"1.0\"\n").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        // crash while playing, game closed, round 1: no answer from the files, "it crashed"; round 2: stop
        String out = run("n\ny\n\ny\nstop\n");
        String line = checkengine.core.text.Lang.get("window.find.world.1") + "\n" + checkengine.core.text.Lang.get("window.find.world.2") + "\n";
        assertTrue(out.indexOf(line) >= 0 && out.indexOf(line) < out.indexOf("=== Round 1"), out);
        assertTrue(out.contains("=== Round 2"), out);
        assertEquals(3, out.split(java.util.regex.Pattern.quote(line), -1).length - 1, "once before the start, once per round:\n" + out);
    }

    private String run(String answers) throws Exception {
        PrintStream was = System.out;
        InputStream in = System.in;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            System.setIn(new ByteArrayInputStream(answers.getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            StripMineCli.run(new String[] {"findbadmod", game.toString()});
        } finally {
            System.setOut(was);
            System.setIn(in);
        }
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
