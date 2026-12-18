package checkengine.core.ui;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Check Pack.bat is only named on screen when that modpack has it (0.31, Prism round): a modpack folder without the
 * file can't run it, so the sentences that send a player there say it another way or leave it out. Decided once as the
 * game starts, next to the launcher; outside a game (the command line, which Check Pack.bat itself runs, and tests)
 * nothing is decided and every sentence stays as it is.
 */
public final class CheckPackBat {
    public static final String FILE = "Check Pack.bat";
    public static final String PROPERTY = "checkengine.checkPackBat";

    /** Old words, then the words said when the modpack has no Check Pack.bat. */
    private static final String[][] PAIRS = {
            {" (or run Check Pack.bat)", ""},
            {"Changed your mind? Check Pack.bat (goback putback) puts it all back.",
                    "Changed your mind? Put it back, on Modpack Health's Go back tab, undoes it all."},
            {"Nothing is deleted. Check Pack.bat (goback putback) undoes what was done.", "Nothing is deleted."},
            {" Check Pack.bat's serverpack command builds a server copy without these mods.", ""},
    };

    private CheckPackBat() {}

    /** Whether the modpack in {@code gameDir} has Check Pack.bat: in the game folder or the instance folder above it. */
    public static boolean present(Path gameDir) {
        if (gameDir == null) return false;
        Path dir = gameDir.toAbsolutePath().normalize();
        if (Files.isRegularFile(dir.resolve(FILE))) return true;
        Path up = dir.getParent();
        return up != null && Files.isRegularFile(up.resolve(FILE));
    }

    /** Decides once for this game, as it starts; a later call keeps the first answer. */
    public static boolean decide(Path gameDir) {
        String kept = System.getProperty(PROPERTY);
        if (kept != null) return Boolean.parseBoolean(kept);
        boolean here = present(gameDir);
        System.setProperty(PROPERTY, Boolean.toString(here));
        return here;
    }

    /** False only when this game decided the modpack has no Check Pack.bat. */
    public static boolean shown() {
        return !"false".equals(System.getProperty(PROPERTY));
    }

    /** {@code text} without Check Pack.bat when this modpack doesn't have it; unchanged otherwise. */
    public static String reword(String text) {
        if (text == null || shown()) return text;
        for (String[] p : PAIRS) text = text.replace(p[0], p[1]);
        return text;
    }
}
