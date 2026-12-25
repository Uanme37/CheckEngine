package checkengine.core.ui;

import checkengine.core.scan.Launcher;
import checkengine.core.text.Lang;
import java.util.ArrayList;
import java.util.List;

/**
 * Sentences that point at a fix that is not offered in this launcher (0.31): where Check Engine may not switch mods on
 * or off ({@link Launcher#jarsAllowed}), each one is said another way: what a player can do by hand in the launcher.
 * Everywhere else every sentence stays as it is.
 */
public final class HiddenFixes {
    /**
     * The names of the fixes an untested launcher doesn't get. No sentence shown there may name one. Put it back and
     * Undo the last join fix are not here: undoing what Check Engine changed earlier is offered on every launcher.
     */
    public static final List<String> NAMES = List.of("Find the Bad Mod", "Go back", "Check Pack.bat", "Fix it");

    private static final String BY_HAND = "switch off half of the mods in the launcher and start the game; keep the half "
            + "that still crashes and repeat.";

    private HiddenFixes() {}

    /** Old sentence, then the one said instead in an untested launcher. */
    public static List<String[]> pairs() {
        String rounds = Lang.get("crash.find.rounds");
        List<String[]> out = new ArrayList<>();
        out.add(new String[] {Lang.get("crash.find.hint", rounds), "Check Engine couldn't tell which mod did this. To find it, " + BY_HAND});
        out.add(new String[] {Lang.get("crash.find.other_hint", rounds), "Check Engine can't tell which other mod caused it. To find it, " + BY_HAND});
        out.add(new String[] {Lang.get("crash.find.real_one", rounds), "switch off half of the mods in the launcher at a time to find the real one."});
        out.add(new String[] {Lang.get("window.stop.nothing_changed"), Lang.get("window.stop.nothing_changed_no_search") + " To find the cause, " + BY_HAND});
        out.add(new String[] {Lang.get("window.safe_start.fix"), "The list shows what changed since then: switch those mods off in the launcher to undo it. Or press Load anyway to try once more."});
        out.add(new String[] {Lang.get("window.result.config.stuck.fix"), "Put these back one at a time."});
        return out;
    }

    /** {@code text} as this launcher allows it: unchanged where the fixes are offered. */
    public static String reword(String text) {
        // a sentence saved by an earlier game may still name Check Pack.bat: drop it here too when the modpack has none
        text = CheckPackBat.reword(text);
        if (text == null || Launcher.jarsAllowed()) return text;
        // the Store's Minecraft Launcher has no switch for a mod: there it is done in the mods folder (0.31.4)
        boolean noSwitch = Launcher.current() == Launcher.MINECRAFT_STORE;
        for (String[] p : pairs()) text = text.replace(p[0], noSwitch ? p[1].replace("in the launcher", "in the mods folder (add .disabled to the file's name)") : p[1]);
        return text;
    }

    /** Whether {@code text} names a fix this launcher doesn't get. */
    public static boolean namesHidden(String text) {
        if (text == null || Launcher.jarsAllowed()) return false;
        for (String n : NAMES) if (text.contains(n)) return true;
        return false;
    }
}
