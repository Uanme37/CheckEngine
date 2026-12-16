package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.ui.ModLine;
import checkengine.core.ui.kit.Kit;
import org.junit.jupiter.api.Test;

/** What the 0.30 modpack round asked for: mod names that stand out, the right log line. */
class AfterRoundTest {
    private static final int T = Kit.TEXT, N = Kit.NAME;

    @Test
    void aModsNameGetsItsOwnColourInEveryKindOfLine() {
        assertArrayEquals(new Object[] {"Switch off: ", T, "Demo Machines", N}, ModLine.parts("", "Switch off: Demo Machines", T, N));
        assertArrayEquals(new Object[] {"Switched back on: ", T, "Demo Machines", N},
                ModLine.parts("", "Switched back on: Demo Machines", T, N));
        assertArrayEquals(new Object[] {"- Put back ", T, "Demo Machines", N, " (demomachines-1.2.jar)", T},
                ModLine.parts("- ", "Put back Demo Machines (demomachines-1.2.jar)", T, N));
        assertArrayEquals(new Object[] {"Switch ", T, "Demo Machines", N, " back to the version that worked (dm-1.1.jar)", T},
                ModLine.parts("", "Switch Demo Machines back to the version that worked (dm-1.1.jar)", T, N));
        assertArrayEquals(new Object[] {"Turn off ", T, "Demo Gadgets", N}, ModLine.parts("", "Turn off Demo Gadgets", T, N));
    }

    @Test
    void aConfigLineOrALineItDoesNotKnowStaysOneColour() {
        assertArrayEquals(new Object[] {"- Put back config/demo.toml", T}, ModLine.parts("- ", "Put back config/demo.toml", T, N));
        assertArrayEquals(new Object[] {"Put back your configs", T}, ModLine.parts("", "Put back your configs", T, N));
        assertArrayEquals(new Object[] {"Nothing to go back to.", T}, ModLine.parts("", "Nothing to go back to.", T, N));
    }

    @Test
    void theLogSaysWhichButtonClosedTheGameBeforeLoading() {
        assertEquals("the player chose Quit before loading", checkengine.core.intercept.LaunchIntercept.quitLine());
    }
}
