package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.Message;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The window before loading starts a search too: it says the same about worlds (0.31.1). */
class SearchWorldWarningWindowTest {
    private static List<String> lines(Message m) {
        return Popup.stripMinePage(m, false, new AtomicReference<>(), null, () -> { }).sections().stream()
                .flatMap(s -> s.lines().stream()).map(l -> l.text()).toList();
    }

    @Test
    void theStartPageOfAModSearchHasIt() {
        for (boolean locked : new boolean[] {false, true}) {
            List<String> page = lines(WindowPicturesTest.crashAgainMessage().withStripMine(() -> { }, 128, () -> locked));
            assertTrue(page.contains(LaunchIntercept.t("find.world.1")), page.toString());
            assertTrue(page.contains(LaunchIntercept.t("find.world.2")), page.toString());
        }
    }

    @Test
    void aConfigSearchDoesNot() {
        List<String> page = lines(WindowPicturesTest.crashAgainMessage().withStripMine(() -> { }, 12, () -> false, true));
        assertEquals(List.of(), page.stream().filter(l -> l.equals(LaunchIntercept.t("find.world.1"))).toList());
    }
}
