package checkengine.core.scan;

/**
 * What Check Engine's title screen button shows: the last start time ("2:41"), an up arrow when that start was
 * clearly slower than usual, and "!" while there's a problem the player hasn't dealt with yet: a warning without
 * "Got it", or a crash explanation not opened. With "Only tell me when it breaks" on, "!" is only for crashes and
 * problems that stop the game.
 *
 * @param time   "2:41", or "" before the first measured start
 * @param slower the last start was clearly slower than usual
 * @param alert  something to look at
 * @param broken that something is a crash or a problem that stops the game (the lamp goes red)
 * @param warnings warnings showing this launch that the player hasn't hidden
 * @param problems problems that stop the game that the player hasn't hidden
 */
public record TitleButtonState(String time, boolean slower, boolean alert, boolean broken, int warnings, int problems) {
    /** The one lamp of Check Engine: on the title screen button and in the header of MODPACK HEALTH. */
    public enum Lamp { GREEN, AMBER, RED }

    /**
     * Red when a crash or a problem waits, amber when warnings are open (not hidden) or the last start was clearly
     * slower, green otherwise. The title screen button and MODPACK HEALTH both ask here, so they cannot disagree, with
     * one exception: with "Only show problems" on, MODPACK HEALTH still shows open warnings ({@link #forHealth}).
     *
     * @param crashedSinceItWorked a crash since the modpack last worked: red until a launch works again
     */
    public Lamp lamp(boolean crashedSinceItWorked) {
        return broken || crashedSinceItWorked ? Lamp.RED : slower || alert ? Lamp.AMBER : Lamp.GREEN;
    }

    /**
     * Whether the button shows "!": something to look at, or a crash since the modpack last worked. A crash is never
     * calm, also with "Only show problems" on (2026-12-01: red with "!", same rule as the lamp).
     */
    public boolean showsAlert(boolean crashedSinceItWorked) {
        return alert || crashedSinceItWorked;
    }

    /**
     * MODPACK HEALTH's own state: the one exception to the shared lamp rule (2026-12-01). "Only show problems"
     * keeps the title screen button calm, but MODPACK HEALTH is opened on purpose and its Warnings tab lists them:
     * open warnings (still there, not hidden with Don't show again) make its header amber with their count, whatever
     * that setting says. Red still wins.
     *
     * @param openWarnings warnings still there and not hidden
     */
    public TitleButtonState forHealth(int openWarnings) {
        if (openWarnings <= warnings) return this;
        return new TitleButtonState(time, slower, true, broken, openWarnings, problems);
    }

    /** What the line under MODPACK HEALTH's title is about: always the reason for the lamp's colour. */
    public enum Says { CRASHED, PROBLEMS, SLOWER, WARNINGS, FINE }

    /**
     * The reason for {@link #lamp}, most serious first. A slower start is said as such ("Started slower than usual"),
     * also when warnings are open too: the header never says "Started fine" under an amber or red lamp.
     */
    public Says says(boolean crashedSinceItWorked) {
        if (crashedSinceItWorked) return Says.CRASHED;
        if (problems > 0) return Says.PROBLEMS;
        if (broken) return Says.CRASHED; // a crash whose explanation hasn't been opened yet
        if (slower) return Says.SLOWER;
        return alert && warnings > 0 ? Says.WARNINGS : Says.FINE;
    }

    /**
     * @param lastMs          the last start, or -1 when not measured
     * @param slower          {@link LaunchHistory#slower} found a slowdown
     * @param unseenWarnings  warnings showing this launch without "Got it"
     * @param unseenProblems  problems that stop the game (or crash it) without "Got it"
     * @param crashUnseen     a crash whose explanation hasn't been opened yet
     * @param onlyWhenBreaks  the player's "Only tell me when it breaks"
     */
    public static TitleButtonState of(long lastMs, boolean slower, int unseenWarnings, int unseenProblems,
                                      boolean crashUnseen, boolean onlyWhenBreaks) {
        boolean alert = crashUnseen || unseenProblems > 0 || (!onlyWhenBreaks && unseenWarnings > 0);
        return new TitleButtonState(lastMs < 0 ? "" : clock(lastMs), slower, alert, crashUnseen || unseenProblems > 0,
                onlyWhenBreaks ? 0 : unseenWarnings, unseenProblems);
    }

    /** 161_000 -> "2:41", 3_725_000 -> "1:02:05". */
    static String clock(long ms) {
        long s = Math.round(ms / 1000.0);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    /** The caption under the button: "2:41", "4:06 ↑". */
    public String caption() {
        return slower && !time.isEmpty() ? time + " ↑" : time;
    }

    /** The tooltip: what each mark means, in a few words. */
    public String tooltip() {
        StringBuilder sb = new StringBuilder("Check Engine");
        if (!time.isEmpty()) sb.append("\nLast start: ").append(time);
        if (slower) sb.append("\nSlower than usual");
        if (alert) sb.append("\nSomething to look at");
        return sb.append("\nClick to open").toString();
    }
}
