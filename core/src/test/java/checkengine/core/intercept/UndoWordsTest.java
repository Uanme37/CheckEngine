package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import checkengine.core.model.Side;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import checkengine.core.text.Lang;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Go back pages say how to undo, and always one line about worlds when mods go off (0.31.2). */
class UndoWordsTest {
    @TempDir
    Path game;

    private static final List<Path> SCREENS = List.of(Path.of("../mod/src/main/java/checkengine/client/"),
            Path.of("../mod-26/src/main/java/checkengine/client/"), Path.of("../forge-mod/src/main/java/checkengine/forge/client/"));

    private static String text(Page p) {
        StringBuilder sb = new StringBuilder();
        p.sections().forEach(s -> s.lines().forEach(l -> sb.append(l.text()).append('\n')));
        return sb.toString();
    }

    private static Page goBack(List<String> lines, boolean choice, List<String> worlds, boolean mods) {
        LaunchIntercept.Message m = new LaunchIntercept.Message(LaunchIntercept.Level.SAFE_START, List.of("x"), List.of(), List.of(),
                List.of(), null).withGoBack(lines, new LaunchIntercept.GoBackOffer("Last worked 29 Nov 12:00", choice, false, b -> { }, worlds, mods));
        return Popup.goBackPage(m, new AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> { });
    }

    /** E5: the failed page used to end at "Nothing is deleted." */
    @Test
    void theFailedPageSaysHowToGetBack() {
        String said = text(Popup.goBackFailedPage(new IllegalStateException("x"), () -> { }));
        assertTrue(said.contains("Put it back") && said.contains("Go back again"), said);
    }

    /** E8 */
    @Test
    void aConfigEditIsOnlyNamedWhereConfigsGoBack() {
        String edit = "Can't keep your edit to demo-machines.toml";
        List<String> lines = List.of("Turn off 1 new mod", "Turn off Demo Pipes", "Put back config/demo.toml", edit);
        String both = text(goBack(lines, true, List.of(), true));
        int at = both.indexOf(edit), configs = both.indexOf(Lang.get("window.goback.both.note"));
        assertTrue(configs >= 0 && at > configs, "under Mods and configs, not in the list for both:\n" + both);
        assertTrue(both.indexOf("Put back config/demo.toml") > configs, "a real line of the plan too:\n" + both);
        assertTrue(text(goBack(lines, false, List.of(), true)).contains(edit));
    }

    /** B19: the four cases where the warning by date is quiet. Each still gets one calm line. */
    @Test
    void modsGoingOffAlwaysGetAWorldLine() throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods")), ce = game.resolve("checkengine");
        TestJars.neoMod("a", "1", null).writeTo(mods, "a-1.jar");
        TestJars.neoMod("old", "1", null).writeTo(mods, "old-1.jar");
        var r = PackScanner.scan(mods, new ScanOptions(Side.CLIENT, "1.21.1", "21.1.1", Set.of()));
        PackSnapshot.of(r.jars(), r.options()).save(ce, PackSnapshot.FILE, System.currentTimeMillis());
        long before = System.currentTimeMillis() - 86_400_000;
        // 1: a mod that was out for that one good start comes back; 2: a copied world with an old date
        TestJars.neoMod("back", "1", null).writeTo(mods, "back-1.jar");
        Path copied = Files.writeString(Files.createDirectories(game.resolve("saves/Copied World")).resolve("level.dat"), "x");
        Files.setLastModifiedTime(copied, java.nio.file.attribute.FileTime.fromMillis(before));
        // 3: a server's world is not in saves
        Files.writeString(Files.createDirectories(game.resolve("world")).resolve("level.dat"), "x");
        // 4: a mod was updated and its old version is not kept
        Files.move(mods.resolve("old-1.jar"), game.resolve("old-1.jar"));
        TestJars.neoMod("old", "2", null).writeTo(mods, "old-2.jar");

        LaunchIntercept.Message m = LaunchIntercept.withGoBack(new LaunchIntercept.Message(LaunchIntercept.Level.SAFE_START,
                List.of("x"), List.of(), List.of(), List.of(), null), game);
        assertEquals(List.of(), m.goBackRun().worlds(), "the warning by date stays quiet here");
        String calm = Lang.get("window.goback.worlds.calm");
        assertTrue(calm.contains("world"), calm);
        String said = text(Popup.goBackPage(m, new AtomicReference<>(LaunchIntercept.Choice.CONTINUE), null, () -> { }));
        assertTrue(said.contains(calm), said);
        // the loud one has the names already, and with no mod going off there is nothing to say
        assertFalse(text(goBack(List.of("x", "y"), false, List.of("Demo World"), true)).contains(calm));
        assertFalse(text(goBack(List.of("x", "y"), false, List.of(), false)).contains(calm));
        for (Path s : SCREENS) assertTrue(Files.readString(s.resolve("CrashDoctorScreen.java")).contains("window.goback.worlds.calm"), s.toString());
    }

    /** E25, B10, B12 and B17 in the game's screens. */
    @Test
    void theScreensSayWhatIsLeft() throws Exception {
        for (Path s : SCREENS) {
            assertTrue(Files.readString(s.resolve("JoinPages.java")).contains("checkengine.join.result.worlds"), s.toString());
            String stop = Files.readString(s.resolve("StripMineScreens.java"));
            assertTrue(stop.contains("checkengine.find.stopped.partly.sub"), s.toString());
            for (String f : List.of("CrashDoctorScreen.java", "WarningsScreen.java")) {
                assertTrue(Files.readString(s.resolve(f)).contains("BootCheck.outputFolder(), true)"), s + " " + f);
            }
            assertTrue(Files.readString(s.resolve("SafeRemoveScreen.java")).contains("checkengine.saferemove.putback.failed"), s.toString());
        }
        String lang = Files.readString(Path.of("../mod/src/main/resources/assets/checkengine/lang/en_us.json"));
        assertTrue(lang.contains("Press Undo before you play your own worlds"), "E25");
    }

    /** B10: the result of a search never says every mod is back on when one isn't. */
    @Test
    void aSearchResultNamesTheModThatIsStillOff() {
        var done = new checkengine.core.strip.StripMine.State("x", true, checkengine.core.strip.StripMine.Status.STUCK, 3,
                List.of("a.jar", "b.jar"), List.of(), List.of("demo-pipes.jar"), 0, 6, List.of(), List.of(), 0, List.of(), false);
        String said = LaunchIntercept.stripMineResult(done, null).toText();
        assertTrue(said.contains("demo-pipes.jar"), said);
        assertFalse(said.contains(Lang.get("window.result.mods_back")), said);
    }
}
