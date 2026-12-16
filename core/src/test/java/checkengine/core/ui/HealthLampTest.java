package checkengine.core.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.scan.Finding;
import checkengine.core.ui.kit.Card;
import org.junit.jupiter.api.Test;

/** The Health tab draws a "won't load" problem red, as Problems found does; every other warning amber (0.30). */
class HealthLampTest {
    @Test
    void aProblemIsRedAndEveryOtherWarningAmber() {
        assertEquals(Card.LampKind.CRASHED, HealthLamp.of(Finding.Severity.ERROR));
        for (Finding.Severity s : Finding.Severity.values()) {
            if (s != Finding.Severity.ERROR) assertEquals(Card.LampKind.WARNING, HealthLamp.of(s), s.name());
        }
    }
}
