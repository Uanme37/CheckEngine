package checkengine.core.ui;

import checkengine.core.scan.Finding;
import checkengine.core.ui.kit.Card;

/**
 * The lamp of a warning on the Health and Warnings tabs: red for a problem (the game will crash or a mod won't load),
 * as the Problems found screen draws it; amber for every other warning (0.30).
 */
public final class HealthLamp {
    private HealthLamp() {}

    public static Card.LampKind of(Finding.Severity severity) {
        return severity == Finding.Severity.ERROR ? Card.LampKind.CRASHED : Card.LampKind.WARNING;
    }
}
