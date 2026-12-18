package checkengine.core.ui;

import static checkengine.core.TestJars.neoMod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashHelp;
import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.model.Side;
import checkengine.core.scan.Finding;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.IssueText;
import checkengine.core.scan.ModNames;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.RootProblem;
import checkengine.core.scan.ScanOptions;
import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.31: mod names are blue on every screen and in the window, and the mark that makes them blue never shows up as text
 * anywhere: not in Copy for help, the help zip, the log, the issue text or the command line, which all name mods plainly.
 */
class BlueNamesTest {
    private static final ModNames NAMES = ModNames.of(Map.of("demolib", "Demo Library", "demomobs", "Demo Mobs"));
    private static final Finding FOUND = new Finding(Finding.Severity.ERROR, "CE-02", "demomobs needs demolib",
            "demomobs can't load without demolib.", "Add demolib.", List.of()).naming("demomobs", "demolib");

    @TempDir
    Path pack;

    /** What a canvas was asked to draw: each run of letters with its colour. */
    private static final class Paper implements Canvas {
        final List<String> runs = new ArrayList<>();
        final List<Integer> colours = new ArrayList<>();

        @Override
        public void fill(int x0, int y0, int x1, int y1, int rgb) {
        }

        @Override
        public void text(String text, int x, int y, int rgb) {
            runs.add(text);
            colours.add(rgb);
        }

        @Override
        public int width(String text) {
            return 6 * text.length();
        }

        @Override
        public void clip(int x0, int y0, int x1, int y1) {
        }

        @Override
        public void unclip() {
        }
    }

    @Test
    void onAScreenTheNamesAreMarkedAndDrawnBlueWithoutTheMarks() {
        Finding shown = NAMES.onScreen().show(FOUND, List.of());
        assertEquals(Marks.name("Demo Mobs") + " needs " + Marks.name("Demo Library"), shown.title());
        Paper paper = new Paper();
        Kit.text(paper, 0, 0, 1000, shown.title(), Kit.TEXT);
        for (String run : paper.runs) assertFalse(Marks.has(run), "a mark drawn as a letter: " + run);
        assertEquals(List.of("Demo", "Mobs", "needs", "Demo", "Library"), paper.runs);
        assertEquals(List.of(Kit.NAME, Kit.NAME, Kit.TEXT, Kit.NAME, Kit.NAME), paper.colours);
    }

    @Test
    void aLineCutFromALongerOneStillDrawsItsHalfNameBlue() {
        Paper paper = new Paper();
        // a name cut at the line's end: "Demo" on one line, "Library" (and its end mark) on the next
        Marks.draw(Marks.START + "Demo", 0, 0, Kit.TEXT, paper::text, paper::width);
        Marks.draw("Library" + Marks.END + " is missing", 0, 10, Kit.TEXT, paper::text, paper::width);
        assertEquals(List.of("Demo", "Library", " is missing"), paper.runs);
        assertEquals(List.of(Kit.NAME, Kit.NAME, Kit.TEXT), paper.colours);
        assertEquals(6 * "Demo Library".length(), new Paper().width(Marks.plain(Marks.name("Demo Library"))));
    }

    @Test
    void namesBuiltForAnythingButAScreenAreNeverMarked() {
        // the command line, logs and reports use the names as they are made: plain
        assertEquals("Demo Mobs needs Demo Library", NAMES.show(FOUND, List.of()).title());
        assertEquals("Demo Mobs", NAMES.shown("demomobs"));
        // Copy for help writes "Name (id)", also from a screen's names
        assertEquals("Demo Mobs (demomobs) needs Demo Library (demolib)", NAMES.onScreen().help(FOUND, List.of()).title());
        assertFalse(Marks.has(NAMES.onScreen().help(FOUND, List.of()).fix()));
    }

    @Test
    void copyForHelpFromAScreenOrTheWindowNamesModsPlainly() {
        Finding shown = NAMES.onScreen().show(FOUND, List.of());
        String copied = CrashHelp.forScreen("Problems", "CE-02", List.of(shown.title(), shown.detail()), null, null, null);
        assertFalse(Marks.has(copied), copied);
        assertTrue(copied.contains("Demo Mobs needs Demo Library"), copied);
    }

    @Test
    void theIssueTextNamesModsPlainly() {
        Finding marked = FOUND.reworded(NAMES.onScreen().show(FOUND, List.of()).title(), FOUND.detail(), FOUND.fix());
        assertFalse(Marks.has(IssueText.problem(marked)), IssueText.problem(marked));
        assertFalse(Marks.has(IssueText.clue(marked)));
    }

    @Test
    void theWindowIsBlueButItsLogLineIsPlain() {
        LaunchIntercept.Message m = LaunchIntercept.willFail(List.of(new RootProblem("CE-01", "Missing mod: balm",
                "demomobs needs balm.", "Add balm.", null, List.of("demomobs"), List.of(), List.of("balm"))), null, null);
        assertTrue(m.problems().stream().anyMatch(Marks::has), "the window shows the name in blue: " + m.problems());
        String log = m.toText();
        assertFalse(Marks.has(log), log);
        assertTrue(log.contains("Balm"), log);
    }

    @Test
    void theHelpZipNamesModsPlainlyEvenFromAFileThatHadAMark() throws Exception {
        Path mods = Files.createDirectories(pack.resolve("mods"));
        neoMod("demomobs", "1.0", null).writeTo(mods, "demomobs-1.0.jar");
        Files.createDirectories(pack.resolve("logs"));
        Files.writeString(pack.resolve("logs/latest.log"), "[main/INFO]: Check Engine: " + Marks.name("Demo Mobs") + " needs a library\n");
        Path zip = HelpBundle.create(pack, PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of())));
        int entries = 0;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; entries++) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(Marks.has(text), "a mark in " + e.getName());
                if (e.getName().equals("logs/latest.log")) assertTrue(text.contains("Demo Mobs needs a library"), text);
            }
        }
        assertTrue(entries > 1);
    }
}
