package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.ui.Answer;
import org.junit.jupiter.api.Test;

/** The answer's sentence under "Likely: X" doesn't say "(likely X)" a second time. */
class AnswerTest {
    private static final String SENTENCE = "Architectury API is installed, but wasn't ready when a mod asked for it";

    @Test
    void theBracketGoesWhenTheAnswerLineNamesThatMod() {
        assertEquals(SENTENCE, Answer.sentence(SENTENCE + " (likely Omega Config Architectury)", "Omega Config Architectury"));
    }

    @Test
    void theBracketStaysWhenTheAnswerLineNamesAnotherModOrNone() {
        String s = SENTENCE + " (likely Omega Config Architectury)";
        assertEquals(s, Answer.sentence(s, "Demo Machines"));
        assertEquals(s, Answer.sentence(s, null));
        assertEquals("Update Demo Machines.", Answer.sentence("Update Demo Machines.", "Demo Machines"));
    }

    @Test
    void theModIdLeavesTheWorldCrashSentenceOnScreen() {
        assertEquals("Crusher keeps crashing the world", Answer.sentence("Crusher (demomachines) keeps crashing the world", "Demo Machines"));
        assertEquals("Crusher keeps crashing the world", Answer.sentence("Crusher (demomachines) keeps crashing the world", null));
        // only the mod ID right before "keeps crashing the world"; other brackets stay
        String other = "A block or machine keeps crashing the world (maybe demogadgets)";
        assertEquals(other, Answer.sentence(other, null));
    }
}
