package checkengine.core.ui;

import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;

/**
 * The answer line of a crash: "Likely: Demo Machines", how sure in its colour and the mod, nothing else. The answer's
 * own sentence goes on the next line. Crash Help and the window before loading both draw it with this, so the two
 * never say it differently.
 */
public final class Answer {
    private Answer() {}

    /**
     * @param word how sure, in the screen's language ("Likely")
     * @param name the mod the answer points at, or null: then only the word is shown
     */
    public static Card.Block lamp(Confidence confidence, String word, String name) {
        Card.LampKind lamp = switch (confidence) {
            // Sure about a crash is not good news: never the green tick (the word keeps its colour)
            case SURE -> Card.LampKind.CRASHED;
            case LIKELY -> Card.LampKind.WARNING;
            default -> Card.LampKind.OFF;
        };
        int colour = switch (confidence) {
            case SURE -> Kit.GREEN;
            case LIKELY -> Kit.AMBER;
            default -> Kit.MUTED;
        };
        if (confidence == Confidence.NOT_SURE || name == null) return new Card.Lamp(lamp, word, colour);
        return new Card.Lamp(lamp, word + ": ", colour, name, Kit.TEXT);
    }

    /**
     * The answer's sentence under the answer line: "X is installed, but wasn't ready ... (likely Y)" loses its
     * " (likely Y)" when the line above already says "Likely: Y", so the mod and the word aren't said twice.
     *
     * @param name the mod the answer line shows, as it is shown (null: the sentence stays as it is)
     */
    public static String sentence(String sentence, String name) {
        // On the screen only (2026-12-02): "Crusher (demomachines) keeps crashing the world" -> "Crusher keeps
        // crashing the world", the mod is on the answer line. Copy for help and the reports keep the ID.
        if (sentence != null) sentence = sentence.replaceFirst("^(.+?) \\([a-z0-9_.-]+\\)( keeps crashing the world)", "$1$2");
        if (sentence == null || name == null || name.isBlank()) return sentence;
        String tail = " (likely " + name + ")";
        return sentence.endsWith(tail) ? sentence.substring(0, sentence.length() - tail.length()) : sentence;
    }

    /** The text key of how sure: "checkengine.confidence.likely". */
    public static String key(Confidence confidence) {
        return "checkengine.confidence." + confidence.name().toLowerCase(java.util.Locale.ROOT);
    }
}
