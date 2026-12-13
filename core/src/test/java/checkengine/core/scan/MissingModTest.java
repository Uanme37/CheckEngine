package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.TestJars;
import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.model.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Finding a mod that is only known by its ID: who needs it, its author, the link, the search and the wrong jar. */
class MissingModTest {
    @TempDir
    Path dir;

    private static String needs(String id, String lib, String author, String link) {
        return (author == null ? "" : "authors = \"" + author + "\"\n") + "displayName = \"" + id.toUpperCase() + "\"\n"
                + "[[dependencies." + id + "]]\nmodId = \"" + lib + "\"\ntype = \"required\"\nversionRange = \"[1,)\"\n"
                + "ordering = \"NONE\"\nside = \"BOTH\"\n" + (link == null ? "" : "referralUrl = \"" + link + "\"\n");
    }

    private RootProblem scan() throws Exception {
        Report r = PackScanner.scan(dir.resolve("mods"), new ScanOptions(Side.CLIENT, "1.21.1", "21.1.251", Set.of()));
        return r.roots().stream().filter(p -> p.missing() != null).findFirst().orElseThrow();
    }

    private void jar(String id, String extra, String file) throws Exception {
        TestJars.neoMod(id, "1.0", extra).writeTo(Files.createDirectories(dir.resolve("mods")), file);
    }

    @Test
    void saysItIsAnIdWhoMadeTheModThatNeedsItAndWhereToLook() throws Exception {
        jar("demofarm", needs("demofarm", "demolib", "Alex", "https://example.com/demo-library"), "demofarm-1.0.jar");
        MissingMod m = scan().missing();
        assertEquals(List.of("demolib is the mod's ID, not its page name. The page may be called something else.",
                "DEMOFARM is by Alex. A library is usually by the same author as the mod that needs it."), m.lines());
        assertEquals(List.of("Link from DEMOFARM: https://example.com/demo-library", "Search CurseForge for demolib"),
                m.pages().stream().map(MissingMod.Page::label).toList());
        assertEquals("https://example.com/demo-library", m.pages().get(0).url());
        assertTrue(m.pages().get(1).url().endsWith("&search=demolib"), m.pages().get(1).url());
        assertNull(m.wrongJarLine());
    }

    @Test
    void noAuthorHintWhenTheModsThatNeedItAreByDifferentPeople() throws Exception {
        jar("demofarm", needs("demofarm", "demolib", "Alex", null), "demofarm-1.0.jar");
        jar("demotools", needs("demotools", "demolib", "Bob", null), "demotools-1.0.jar");
        assertEquals(1, scan().missing().lines().size());
        assertEquals(1, scan().missing().pages().size());
    }

    @Test
    void onlyAPlainWebAddressIsALink() {
        assertEquals("https://example.com/x", MissingMod.web("https://example.com/x"));
        for (String bad : new String[] {null, "", "file:///C:/x", "javascript:alert(1)", "example.com/x", "https://user:word@demo/x", "https:// x"}) {
            assertNull(MissingMod.web(bad), bad);
        }
    }

    @Test
    void theAddedJarThatLooksLikeItButHasAnotherIdIsNamed() throws Exception {
        jar("strawdemo", needs("strawdemo", "haydemolib", "Alex", null), "strawdemo-1.0.jar");
        jar("haydemo", "displayName = \"Hay Demo\"", "Haydemo-forge-1.20.1-1.0.2.jar");
        RootProblem found = scan();
        Changes changes = new Changes("2026-10-08T12:30", List.of(new Changes.Change(Changes.Type.ADDED, "haydemo",
                "Hay Demo", null, "1.0.2", "Haydemo-forge-1.20.1-1.0.2.jar")));
        RootProblem r = changes.annotate(List.of(found)).get(0);
        String line = "You added Haydemo-forge-1.20.1-1.0.2.jar, but its ID is haydemo, and STRAWDEMO needs haydemolib.";
        assertEquals(line, r.missing().wrongJarLine());
        assertTrue(r.toFinding().detail().contains(line), r.toFinding().detail());
        // on the window's first panel, under the problem it belongs to
        assertTrue(LaunchIntercept.willFail(List.of(r), changes, null).details().contains(line));
    }

    @Test
    void aJarThatDoesNotLookLikeItIsNotBlamed() {
        assertTrue(MissingMod.alike("haydemolib", "Haydemo-forge-1.20.1-1.0.2.jar"));
        assertTrue(MissingMod.alike("haydemo", "Hay Demo Lib"));
        assertFalse(MissingMod.alike("haydemolib", "othermod-1.0.jar"));
        assertFalse(MissingMod.alike("demolib", "demo-1.0.jar"), "four shared letters are too few");
    }

    @Test
    void theIdSentenceKeepsTheIdWhenTheModHasAKnownName() {
        ModNames names = ModNames.of(Map.of("demolib", "Demo Library"));
        assertEquals("Install Demo Library. demolib is the mod's ID, not its page name.",
                names.text("Install demolib. demolib is the mod's ID, not its page name.", List.of("demolib"), false));
    }

    @Test
    void aListOfAuthorsAndNoAuthorBothRead() {
        assertEquals("Alex, Bob", JarReader.modsFromToml("[[mods]]\nmodId = \"a\"\nauthors = [\"Alex\", \"Bob\"]\n", "1").get(0).authors());
        assertNull(JarReader.modsFromToml("[[mods]]\nmodId = \"a\"\n", "1").get(0).authors());
    }
}
