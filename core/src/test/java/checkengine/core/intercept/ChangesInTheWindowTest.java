package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.Changes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 0.30: an answer that points at "the Fix tab" must not do so in the window before loading, which has no tabs.
 * There the changes are listed in the window itself and the sentence points at that list.
 */
class ChangesInTheWindowTest {
    private static final String FIX = "A mod added or updated since the game last started fine may be the cause: "
            + "the Fix tab lists what changed. Check Engine can't tell which other mod caused it.";

    private static Message crashed() {
        return new Message(Level.MAY_FAIL, List.of("demomachines's code patch failed"), List.of(), List.of(), List.of(FIX), null);
    }

    @Test
    void theChangesAreListedInTheWindowAndTheSentencePointsThere() {
        Changes changes = new Changes("2026-12-11T14:00", List.of(
                new Changes.Change(Changes.Type.ADDED, "demodungeons", "Demo Dungeons", null, "3.1", "demodungeons-3.1.jar")));
        Message m = LaunchIntercept.sayChanges(crashed(), changes);
        assertEquals(List.of("New: Demo Dungeons 3.1"), m.changed());
        assertEquals(List.of("A mod added or updated since the game last started fine may be the cause: they are listed "
                + "here under Changed since it last worked. Check Engine can't tell which other mod caused it."), m.fixes());
        assertTrue(m.changedSince() != null && m.changedSince().contains("14:00"), m.changedSince());
        assertFalse(m.toText().contains(" tab "), m.toText());
    }

    @Test
    void withNothingChangedTheSentenceAboutChangesIsLeftOut() {
        for (Changes none : new Changes[] {null, new Changes("2026-12-11T14:00", List.of())}) {
            Message m = LaunchIntercept.sayChanges(crashed(), none);
            assertEquals(List.of("Check Engine can't tell which other mod caused it."), m.fixes(), "there is no list to point at");
            assertTrue(m.changed().isEmpty());
        }
    }
}
