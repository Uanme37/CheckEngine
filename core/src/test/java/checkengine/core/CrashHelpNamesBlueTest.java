package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.ui.Answer;
import checkengine.core.ui.Marks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 0.31 B9 run: on Crash Help the answer's sentence ("Crash in X (x)") and the Go back line ("Go back to before X was
 * added.") showed the mod in white while the lines around them were blue. On screen they now carry the blue-name mark;
 * what a person copies stays plain.
 */
class CrashHelpNamesBlueTest {
    private static final String NAME = "Demo Machines";

    @Test
    void theAnswersSentenceMarksTheName() {
        String s = "Crash in Demo Machines (demomachines)";
        String m = Answer.marked(s, Marks.name(NAME));
        assertEquals("Crash in " + Marks.name(NAME) + " (demomachines)", m);
        assertEquals(s, Marks.plain(m));
        // a plain name works the same
        assertEquals(m, Answer.marked(s, NAME));
    }

    @Test
    void onlyWholeWordsAndOnlyOnce() {
        assertEquals("Created by " + Marks.name("Create") + ", then Create",
                Answer.marked("Created by Create, then Create", "Create"));
        String already = "Crash in " + Marks.name(NAME);
        assertEquals(already, Answer.marked(already, NAME));
    }

    @Test
    void nothingToMarkLeavesTheSentence() {
        assertEquals("Game crashed", Answer.marked("Game crashed", NAME));
        assertEquals("Crash in Demo Machines", Answer.marked("Crash in Demo Machines", null));
        assertEquals(null, Answer.marked(null, NAME));
        assertFalse(Marks.has(Answer.marked("Crash in Demo Machines", "")));
    }

    @Test
    void everyCrashHelpCopyMarksBothLines() throws Exception {
        for (String f : List.of("../mod/src/main/java/checkengine/client/CrashDoctorScreen.java",
                "../mod-26/src/main/java/checkengine/client/CrashDoctorScreen.java",
                "../forge-mod/src/main/java/checkengine/forge/client/CrashDoctorScreen.java")) {
            String s = Files.readString(Path.of(f));
            assertTrue(s.contains("Answer.sentence(shown.title(), name), name)"), f + ": sentence");
            assertTrue(s.contains("Marks.name(change.name()))"), f + ": go back added");
            assertTrue(s.contains("Marks.name(change.name()), change.from())"), f + ": go back version");
        }
    }

    @Test
    void theHealthLastCrashTabMarksTheNameToo() throws Exception {
        for (String f : List.of("../mod/src/main/java/checkengine/client/HubScreen.java",
                "../mod-26/src/main/java/checkengine/client/HubScreen.java",
                "../forge-mod/src/main/java/checkengine/forge/client/HubScreen.java")) {
            String s = Files.readString(Path.of(f));
            assertTrue(s.contains("Answer.sentence(crash.main(d.names()).title(), null), blamed)"), f);
        }
    }
}
