package checkengine.core.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.intercept.LauncherLocks;
import checkengine.core.scan.Launcher;
import checkengine.core.text.Lang;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 0.31: no sentence shown in an untested launcher names a fix it doesn't get (Go back, Put it back, Find the Bad Mod,
 * Check Pack.bat, Fix it, Undo the last join fix). Every window and in-game text is checked, except the texts of pages
 * and buttons an untested launcher never reaches: those are listed below with the reason, and must still exist.
 */
class HiddenFixesTest {
    private static final List<Launcher> UNTESTED = List.of(Launcher.MODRINTH, Launcher.FTB, Launcher.ATLAUNCHER, Launcher.UNKNOWN);

    /** Key starts of texts no untested launcher shows, and why. */
    private static final Map<String, String> NEVER_SHOWN = new LinkedHashMap<>();
    static {
        NEVER_SHOWN.put("find.", "only while Find the Bad Mod starts or runs, and it can't start");
        NEVER_SHOWN.put("cli.", "the command line tool, not a launcher's game");
        NEVER_SHOWN.put("window.ready.", "Go back's log line: readyLine says nothing in these launchers");
        NEVER_SHOWN.put("window.goback.", "the window's Go back page: no Go back offered");
        NEVER_SHOWN.put("window.code.CE-10", "the result of a Find the Bad Mod search");
        NEVER_SHOWN.put("checkengine.goback.", "the Go back page");
        NEVER_SHOWN.put("checkengine.find.", "the Find the Bad Mod pages");
        NEVER_SHOWN.put("checkengine.crash.go_back", "Crash Help's Go back button");
        NEVER_SHOWN.put("checkengine.crash.find", "Crash Help's Find the Bad Mod button");
        NEVER_SHOWN.put("checkengine.crash.fix.go_back", "only next to the Go back button");
        NEVER_SHOWN.put("checkengine.health.go_back", "Modpack Health's Go back button");
        NEVER_SHOWN.put("checkengine.health.goback.", "the Go back tab's plan and Put it back line: the tab shows one line instead");
        NEVER_SHOWN.put("checkengine.tip.go_back", "tooltip of a hidden button");
        NEVER_SHOWN.put("checkengine.join.fix", "Fix it on join: not offered");
    }

    /**
     * Put it back is offered on every launcher (0.31). These texts name the EARLIER Go back it undoes; they offer no
     * new one. Exact keys, so any other Put it back text is still read by the check.
     */
    private static final List<String> NAMES_EARLIER_GO_BACK = List.of("checkengine.putback.sub", "checkengine.tip.put_back",
            "checkengine.settings.putback.what", "checkengine.settings.putback.what.no_crash");

    /** Lines of the "?" pages that the screens swap for the one launcher line (CrashDoctorScreen.help, HubScreen.help). */
    private static final List<String> SWAPPED_ON_SCREEN = List.of("checkengine.crash.help.3", "checkengine.crash.help.4",
            "checkengine.health.help.4");

    @AfterEach
    void forget() {
        System.clearProperty(Launcher.PROPERTY);
    }

    private static final Pattern ENTRY = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private static Map<String, String> texts(Path file) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = ENTRY.matcher(Files.readString(file));
        while (m.find()) out.put(m.group(1), m.group(2).replace("\\\"", "\"").replace("\\n", "\n"));
        return out;
    }

    private static Path top() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("settings.gradle"))) return p;
        }
        throw new IllegalStateException("no settings.gradle above " + Path.of("").toAbsolutePath());
    }

    private static boolean neverShown(String key) {
        return NEVER_SHOWN.keySet().stream().anyMatch(key::startsWith) || NAMES_EARLIER_GO_BACK.contains(key);
    }

    @Test
    void noWindowOrScreenTextNamesAHiddenFix() throws Exception {
        Map<String, String> all = new LinkedHashMap<>(texts(top().resolve("core/src/main/resources/checkengine/text/en_us.json")));
        all.putAll(texts(top().resolve("mod/src/main/resources/assets/checkengine/lang/en_us.json")));
        String rounds = Lang.get("crash.find.rounds");
        for (Launcher l : UNTESTED) {
            System.setProperty(Launcher.PROPERTY, l.name());
            List<String> bad = new ArrayList<>();
            for (Map.Entry<String, String> e : all.entrySet()) {
                if (neverShown(e.getKey()) || SWAPPED_ON_SCREEN.contains(e.getKey())) continue;
                // the three search hints are shown with the rounds sentence filled in
                String text = e.getKey().startsWith("crash.find.") ? Lang.get(e.getKey(), rounds) : e.getValue();
                if (HiddenFixes.namesHidden(HiddenFixes.reword(text))) bad.add(e.getKey() + ": " + HiddenFixes.reword(text));
            }
            assertEquals(List.of(), bad, l.name());
        }
        // every key start listed as never shown still names a real text: the list can't hide a new one by going stale
        for (String start : NEVER_SHOWN.keySet()) {
            assertTrue(all.keySet().stream().anyMatch(k -> k.startsWith(start)), "no text starts with " + start);
        }
        for (String key : SWAPPED_ON_SCREEN) assertTrue(all.containsKey(key), key);
    }

    @Test
    void theWindowSaysEverySuchSentenceTheOtherWay() {
        List<String> old = HiddenFixes.pairs().stream().map(p -> p[0]).toList();
        for (Launcher l : UNTESTED) {
            System.setProperty(Launcher.PROPERTY, l.name());
            LaunchIntercept.Message m = LauncherLocks.forLauncher(new LaunchIntercept.Message(LaunchIntercept.Level.MAY_FAIL,
                    old, old, List.of(), old, null));
            for (String s : m.problems()) assertFalse(HiddenFixes.namesHidden(s), l + ": " + s);
            for (String s : m.details()) assertFalse(HiddenFixes.namesHidden(s), l + ": " + s);
            for (String s : m.fixes()) assertFalse(HiddenFixes.namesHidden(s), l + ": " + s);
        }
    }

    @Test
    void theGoBackTabsHelpSaysTheLauncherLine() {
        System.setProperty(Launcher.PROPERTY, Launcher.FTB.name());
        String help = String.join(" ", ScreenHelp.explain("Modpack Health", "Go back", null));
        assertFalse(HiddenFixes.namesHidden(help), help);
        assertTrue(help.contains("Check Engine can't switch mods on or off in FTB App yet."), help);
    }

    @Test
    void whereTheFixesAreOfferedEverySentenceStaysAsItWas() {
        for (Launcher l : List.of(Launcher.CURSEFORGE, Launcher.PRISM, Launcher.MULTIMC, Launcher.MINECRAFT)) {
            System.setProperty(Launcher.PROPERTY, l.name());
            for (String[] p : HiddenFixes.pairs()) assertEquals(p[0], HiddenFixes.reword(p[0]), l.name());
        }
        System.clearProperty(Launcher.PROPERTY);
        for (String[] p : HiddenFixes.pairs()) assertEquals(p[0], HiddenFixes.reword(p[0]), "nothing decided: a test or a tool");
    }
}
