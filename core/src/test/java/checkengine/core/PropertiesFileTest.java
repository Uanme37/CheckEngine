package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.Quiet;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Check Engine's .properties files have no date line, so no time zone ends up in a shared help file. */
class PropertiesFileTest {
    /** What Java's Date.toString() looks like: "Fri Nov 27 12:00:00 UTC 2026". */
    private static final Pattern DATE_LINE =
            Pattern.compile("^#\\w{3} \\w{3} [ \\d]\\d \\d\\d:\\d\\d:\\d\\d .* \\d{4}$", Pattern.MULTILINE);

    private static Properties sample() {
        Properties p = new Properties();
        p.setProperty("launch_popup", "true");
        p.setProperty("roots", "demo_gadgets\nother_mod");
        p.setProperty("name", "Démo Gadgets \u2603");
        p.setProperty("#note", "kept");
        return p;
    }

    @Test
    void javaItselfWritesTheDateLine() throws IOException {
        StringWriter w = new StringWriter();
        sample().store(w, "Check Engine: test");
        assertTrue(DATE_LINE.matcher(w.toString()).find(), "the pattern must catch what this test guards against");
    }

    @Test
    void noDateLineAndTheCommentStaysOnTop() throws IOException {
        StringWriter w = new StringWriter();
        PropertiesFile.store(sample(), w, "Check Engine: test");
        String text = w.toString();
        assertFalse(DATE_LINE.matcher(text).find(), text);
        assertTrue(text.startsWith("#Check Engine: test" + System.lineSeparator()), text);
        assertEquals(1, text.lines().filter(l -> l.startsWith("#") && !l.startsWith("\\#")).count(), text);
    }

    @Test
    void readsBackTheSame() throws IOException {
        StringWriter w = new StringWriter();
        PropertiesFile.store(sample(), w, "Check Engine: test");
        Properties back = new Properties();
        back.load(new StringReader(w.toString()));
        assertEquals(sample(), back);
    }

    @Test
    void sameEntriesAsJavaWrites() throws IOException {
        StringWriter ours = new StringWriter();
        PropertiesFile.store(sample(), ours, "Check Engine: test");
        StringWriter java = new StringWriter();
        sample().store(java, "Check Engine: test");
        List<String> javaLines = java.toString().lines().filter(l -> !DATE_LINE.matcher(l).matches()).toList();
        assertEquals(javaLines, ours.toString().lines().toList());
    }

    @Test
    void noCommentMeansNoHeaderAtAll() throws IOException {
        StringWriter w = new StringWriter();
        PropertiesFile.store(sample(), w, null);
        assertFalse(w.toString().lines().anyMatch(l -> l.startsWith("#")), w.toString());
    }

    @Test
    void multiLineAndNonLatinCommentsLookLikeJavas() {
        String nl = System.lineSeparator();
        assertEquals("#one" + nl + "#two \\u2603" + nl, PropertiesFile.comment("one\ntwo \u2603"));
    }

    @Test
    void oldDateLineIsDroppedFromTheTopOnly() throws IOException {
        StringWriter old = new StringWriter();
        sample().store(old, "Check Engine: test");
        String cleaned = PropertiesFile.withoutDateLine(old.toString());
        assertFalse(DATE_LINE.matcher(cleaned).find(), cleaned);
        assertTrue(cleaned.startsWith("#Check Engine: test"), cleaned);
        assertEquals(old.toString().lines().count() - 1, cleaned.lines().count());
        // Java's own file with no comment: the date line is the first line
        StringWriter bare = new StringWriter();
        sample().store(bare, null);
        assertFalse(PropertiesFile.withoutDateLine(bare.toString()).startsWith("#"));
        // Below the first entry nothing is touched, and a file without the line comes back as it was
        String later = "#Check Engine: test\nkey=1\n#Fri Nov 27 12:00:00 UTC 2026\n";
        assertEquals(later, PropertiesFile.withoutDateLine(later));
        assertEquals("#Check Engine: test\nkey=1\n", PropertiesFile.withoutDateLine("#Check Engine: test\nkey=1\n"));
        assertEquals("", PropertiesFile.withoutDateLine(""));
    }

    @Test
    void aRealWriterLeavesNoDateLine(@TempDir Path dir) throws IOException {
        Quiet.setOnlyWhenItBreaks(dir, true);
        Quiet.setTitleButton(dir, false);
        try (Stream<Path> files = Files.walk(dir)) {
            List<Path> props = files.filter(f -> f.toString().endsWith(".properties")).toList();
            assertFalse(props.isEmpty());
            for (Path f : props) {
                String text = Files.readString(f, StandardCharsets.UTF_8);
                assertFalse(DATE_LINE.matcher(text).find(), f + ":\n" + text);
            }
        }
        assertTrue(Quiet.onlyWhenItBreaks(dir));
    }
}
