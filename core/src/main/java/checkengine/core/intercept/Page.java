package checkengine.core.intercept;

import checkengine.core.crash.CrashTranslator.Confidence;
import java.util.List;

/**
 * One page of the Check Engine window. A feature only says what's on it (panels and buttons); {@link PageCard} lays
 * it out as a card of the parts kit and {@link Popup} shows it.
 *
 * @param tone      the colour of the whole page: red = won't start, amber = warning, green = found/fixed, blue = info
 * @param headline  the page title
 * @param subline   the line under the title, or null
 * @param code      fault code at the top right ("CE-09"), or null
 * @param codeLabel what the code means ("REPEAT CRASH"): the line under the title when there is no subline
 * @param sections  the panels, top to bottom
 * @param actions   the buttons, most important first
 * @param help      a quiet line under the panels, or null
 * @param note      small text at the top right under the code ("394 MODS"), or null
 */
record Page(Tone tone, String headline, String subline, String code, String codeLabel, List<Section> sections,
            List<Action> actions, String help, String note) {
    /** GREY actions are plain buttons; STEEL is a big neutral one. */
    enum Tone { RED, AMBER, GREEN, BLUE, GREY, STEEL }

    /** ANSWER is the crash answer line: "Likely: Demo Machines", drawn as on Crash Help. */
    enum Style { STRONG, TEXT, DIM, ANSWER, RED }

    /**
     * @param confidence only for an ANSWER line
     * @param name       only for an ANSWER line: the mod it points at, or null
     */
    record Line(String text, Style style, Confidence confidence, String name) {
        Line(String text, Style style) {
            this(text, style, null, null);
        }

        static Line strong(String t) {
            return new Line(t, Style.STRONG);
        }

        static Line text(String t) {
            return new Line(t, Style.TEXT);
        }

        static Line dim(String t) {
            return new Line(t, Style.DIM);
        }

        /** What went wrong with the press just now: "Still locked". */
        static Line red(String t) {
            return new Line(t, Style.RED);
        }

        /** "Likely: Demo Machines": {@code word} is how sure, in the window's language. */
        static Line answer(Confidence confidence, String word, String name) {
            return new Line(name == null ? word : word + ": " + name, Style.ANSWER, confidence, name);
        }

        /** The answer without a word for how sure: "Demo Lib failed to load". */
        static Line answer(Confidence confidence, String name) {
            return new Line(name, Style.ANSWER, confidence, name);
        }
    }

    /** A panel: a title and its lines. */
    record Section(String title, Tone tone, Icon icon, List<Line> lines) {}

    /** What a panel is about. */
    enum Icon { ALERT, CHANGED, CHECK, INFO, NEXT }

    /** Where a button goes. */
    enum Kind {
        /** does something: a button in the bar, the first coloured one copper at the left */
        DOES,
        /** opens a page, a file or a web page: a row with "&gt;" in the body */
        OPENS,
        /** closes the window or the page (Load anyway, Continue, Cancel, Done, Quit): at the right of the bar */
        CLOSES
    }

    /** A button. */
    record Action(String label, Tone tone, Runnable run, Kind kind) {
        static Action does(String label, Tone tone, Runnable run) {
            return new Action(label, tone, run, Kind.DOES);
        }

        static Action opens(String label, Tone tone, Runnable run) {
            return new Action(label, tone, run, Kind.OPENS);
        }

        static Action closes(String label, Runnable run) {
            return new Action(label, Tone.GREY, run, Kind.CLOSES);
        }
    }
}
