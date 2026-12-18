package checkengine.core.intercept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator.Confidence;
import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.CrashAnswer;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.scan.PackInfo;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The window before loading as the real page builders make it, drawn by the parts kit at three screen sizes. The
 * pictures go to build/window-pictures so the look can be checked without starting a game. Left: the game's own
 * letters, read from a Minecraft file on this PC (CE_MC_JAR, else CurseForge's Install folder). Right: the fallback,
 * ordinary system letters of the same height. Without a Minecraft file on the PC only the fallback is drawn.
 */
class WindowPicturesTest {
    private static final PackInfo PACK = new PackInfo("Demo Realms", null);
    private static final int[][] SCREENS = {{1280, 720}, {1920, 1080}, {2560, 1440}};

    /**
     * A Minecraft file on this PC that has the game's letters: one in a launcher's folders ({@link #launcherJar}), else
     * the one the build downloaded into Gradle's cache; or null.
     */
    static Path minecraftJar() {
        Path inLauncher = launcherJar();
        if (inLauncher != null) return inLauncher;
        for (Path p : checkengine.core.TestFolders.minecraftJarTries()) {
            if (Files.isRegularFile(p) && GameLetters.load(p, Letters.plain(1)) != null) return p;
        }
        return null;
    }

    /** Only a Minecraft file in a launcher's own folders (CE_MC_JAR, minecraft_jar=, CurseForge's Install folder), or null. */
    static Path launcherJar() {
        java.util.List<Path> tries = new java.util.ArrayList<>();
        String env = System.getenv("CE_MC_JAR");
        if (env != null) tries.add(Path.of(env));
        tries.addAll(checkengine.core.TestFolders.minecraftJarTries().subList(0, checkengine.core.TestFolders.minecraftJarTries().size() - 1));
        // the search looks beside the launcher's Instances folder, as it does for a real game folder
        tries.addAll(GameLetters.candidates(Path.of(System.getProperty("user.home"), "curseforge", "minecraft", "Instances", "none")));
        for (Path p : tries) if (Files.isRegularFile(p) && GameLetters.load(p, Letters.plain(1)) != null) return p;
        return null;
    }

    /** The game's own letters at this scale, or null when no Minecraft file with them is on this PC. */
    static Letters gameLetters(int scale) {
        Path jar = minecraftJar();
        return jar == null ? null : GameLetters.load(jar, Letters.plain(scale));
    }

    /** The page drawn as the window does, at this scale. */
    private static BufferedImage window(Page page, Letters letters, int scale) {
        Popup.CardPanel panel = new Popup.CardPanel(page, true, letters, scale, () -> { }, () -> { }, () -> { });
        int w = panel.getPreferredSize().width, h = panel.getPreferredSize().height;
        BufferedImage win = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = win.createGraphics();
        g.setClip(0, 0, w, h);
        panel.setSize(w, h);
        panel.paint(g);
        g.dispose();
        return win;
    }

    /** A dark screen of this size with the window in the middle. */
    private static BufferedImage screen(BufferedImage win, int sw, int sh) {
        BufferedImage screen = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
        Graphics2D s = screen.createGraphics();
        s.setColor(new java.awt.Color(0x2B2D31));
        s.fillRect(0, 0, sw, sh);
        s.drawImage(win, (sw - win.getWidth()) / 2, (sh - win.getHeight()) / 2, null);
        s.dispose();
        return screen;
    }

    /**
     * Draws the page as the window does, in the middle of a dark screen of this size: with the game's letters when a
     * Minecraft file is on this PC, and the system-letters fallback beside it; returns the colours of the first one
     * (system letters are smoothed, so only the game-letters window is held to the 17 colours).
     */
    private static Set<Integer> picture(String name, Page page, int sw, int sh) throws Exception {
        int scale = Popup.scaleFor(sw, sh);
        Letters game = gameLetters(scale), plain = Letters.plain(scale);
        BufferedImage win = window(page, game != null ? game : plain, scale);
        int w = win.getWidth(), h = win.getHeight();
        BufferedImage screen = screen(win, sw, sh);
        if (game != null) {
            BufferedImage both = new BufferedImage(sw * 2 + 16, sh, BufferedImage.TYPE_INT_RGB);
            Graphics2D b = both.createGraphics();
            b.drawImage(screen, 0, 0, null);
            b.setColor(java.awt.Color.WHITE);
            b.fillRect(sw, 0, 16, sh);
            b.drawImage(screen(window(page, plain, scale), sw, sh), sw + 16, 0, null);
            b.dispose();
            screen = both;
        }
        File dir = new File("build/window-pictures");
        dir.mkdirs();
        ImageIO.write(screen, "png", new File(dir, name + "-" + sw + "x" + sh + ".png"));
        Set<Integer> colours = new HashSet<>();
        // smoothed system letters blend colours: the palette is only checked when the game's letters drew the window
        if (game == null) return Set.of();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) colours.add(win.getRGB(x, y) & 0xFFFFFF);
        return colours;
    }

    private static final Runnable NOTHING = () -> { };

    static Page wontStart() {
        Message m = new Message(Level.WILL_FAIL, List.of("Demo Machines needs Demo Lib, which isn't in the modpack"),
                List.of("3 mods can't load without it."), List.of(), List.of("Install Demo Lib 2.0 or newer (for NeoForge 1.21.1)."),
                Path.of("report.txt"));
        return Popup.mainPage(m, PACK, new AtomicReference<>(Choice.CONTINUE), null, NOTHING, NOTHING);
    }

    static Message crashAgainMessage() {
        return new Message(Level.MAY_FAIL, List.of("Demo Machines' 3D models didn't load, so the game stopped."),
                List.of(LaunchIntercept.t("repeat.when", "29 Nov 12:00")), List.of(),
                List.of("Try updating Demo Machines first. If it still crashes, press Find the Bad Mod to search for the real one."),
                Path.of("report.txt")).withAnswer(new CrashAnswer(Confidence.LIKELY, "Demo Machines"));
    }

    static Page crashAgain() {
        Message m = crashAgainMessage().withStripMine(NOTHING, 128, () -> false);
        return Popup.mainPage(m, PACK, new AtomicReference<>(Choice.CONTINUE), null, NOTHING, NOTHING);
    }

    static Page lowMemory() {
        SetupCheck.Warning w = new SetupCheck.Warning("ignore_memory", "CE-08", LaunchIntercept.t("memory.sub", "4 GB", "8 GB"),
                LaunchIntercept.t("memory.title.named", "Demo Realms"), LaunchIntercept.t("memory.panel"),
                LaunchIntercept.t("memory.problem.recommends", "Demo Realms", "8 GB"),
                LaunchIntercept.t("memory.detail", 128, "4 GB"), LaunchIntercept.t("memory.fix", "8 GB"),
                LaunchIntercept.t("steps.curseforge.memory") + ".\n" + LaunchIntercept.t("memory.pc_fine", 32, "8 GB"), true);
        return Popup.settingPage(w, new AtomicReference<>(Choice.CONTINUE), null, NOTHING);
    }

    @Test
    void theWindowsPagesAreDrawnByTheKitInItsSixteenColoursAtEveryScreenSize() throws Exception {
        for (int[] sc : SCREENS) {
            for (Object[] p : new Object[][] {{"1-wont-start", wontStart()}, {"2-will-likely-crash-again", crashAgain()},
                    {"3-not-enough-memory", lowMemory()},
                    {"4-hand-drawn-symbols", WindowOverlapTest.pages().get("won't start, changed and fixes")}}) {
                Set<Integer> colours = picture((String) p[0], (Page) p[1], sc[0], sc[1]);
                assertTrue(Kit.PALETTE.containsAll(colours), p[0] + " uses colours outside the palette: " + colours.stream()
                        .filter(c -> !Kit.PALETTE.contains(c)).map(c -> String.format("#%06X", c)).toList());
            }
        }
    }

    @Test
    void theLettersAreSevenPixelCapitalsOnWholeSteps() {
        checkengine.core.TestFolders.need(minecraftJar() != null, "no Minecraft file with the game's letters on this PC");
        for (int scale = 1; scale <= 4; scale++) {
            Letters l = gameLetters(scale);
            assertEquals(6, l.width("H"), "5 wide + 1 apart, as the game");
            int[] rows = inkRows(l, "H", scale);
            assertEquals(7 * scale, rows[1] - rows[0] + 1, "capitals are 7 kit pixels tall at scale " + scale);
            assertEquals(0, rows[0] % scale, "on whole steps");
        }
    }

    /** First and last row with ink when {@code text} is drawn at the top of a picture. */
    private static int[] inkRows(Letters l, String text, int scale) {
        BufferedImage img = new BufferedImage(20 * scale, 12 * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        l.draw(g, text, 0, 0, 0xFFFFFF, scale);
        g.dispose();
        int top = -1, bottom = -1;
        for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) {
            // smoothed letters fade out at the edge: count a pixel as ink from half brightness
            if ((img.getRGB(x, y) & 0xFF) < 128) continue;
            if (top < 0) top = y;
            bottom = y;
        }
        return new int[] {top, bottom};
    }

    /** The fallback's capitals are as tall as the game's (to a screen pixel) and stand on the same line. */
    @Test
    void theSystemLettersAreSizedToMatchTheGamesCapitals() {
        for (int scale = 1; scale <= 4; scale++) {
            int[] rows = inkRows(Letters.plain(scale), "H", scale);
            int tall = rows[1] - rows[0] + 1;
            assertTrue(Math.abs(tall - 7 * scale) <= 1, "capital " + tall + " screen pixels tall at scale " + scale + ", the game's is " + 7 * scale);
            assertTrue(Math.abs(rows[1] + 1 - 7 * scale) <= 1, "stands on the game's baseline at scale " + scale + ": foot at " + (rows[1] + 1));
        }
    }

    /** Asked for by name, the window uses system letters and says so; else it says which letters it found and where. */
    @Test
    void theWindowSaysWhichLettersItUsesAndWhy() {
        String before = System.getProperty(Popup.LETTERS_PROPERTY);
        try {
            System.setProperty(Popup.LETTERS_PROPERTY, "system");
            Popup.Chosen forced = Popup.chooseLetters(null, 2);
            assertInstanceOf(Letters.Plain.class, forced.letters());
            assertTrue(forced.note().startsWith("system letters (") && forced.note().contains("asked for"), forced.note());
            System.clearProperty(Popup.LETTERS_PROPERTY);
            // a game folder with no Minecraft files anywhere near it
            Popup.Chosen none = Popup.chooseLetters(Path.of("build", "tmp", "no-game-here", "instances", "demo"), 2);
            if (none.letters() instanceof Letters.Plain) {
                assertTrue(none.note().startsWith("system letters (") && none.note().contains("not found"), none.note());
            } else {
                assertTrue(none.note().startsWith("the game's own letters ("), none.note());
            }
            Path jar = launcherJar();
            if (jar != null) {
                // the folder CurseForge gives a modpack: the game's files are in Install beside Instances
                Popup.Chosen found = Popup.chooseLetters(jarsInstance(jar), 2);
                assertInstanceOf(GameLetters.class, found.letters(), found.note());
                assertTrue(found.note().startsWith("the game's own letters (") && found.note().contains(" characters read from "), found.note());
                assertFalse(found.note().contains(System.getProperty("user.name")), "only the file's name, never its folder: " + found.note());
            }
        } finally {
            if (before == null) System.clearProperty(Popup.LETTERS_PROPERTY);
            else System.setProperty(Popup.LETTERS_PROPERTY, before);
        }
    }

    /** A game folder path that makes the search look in the launcher folder this Minecraft file is in. */
    private static Path jarsInstance(Path jar) {
        Path p = jar.toAbsolutePath();
        while (p != null && !(p.getFileName() != null && (p.getFileName().toString().equals("Install")))) p = p.getParent();
        return p == null ? jar.toAbsolutePath().getParent() : p.getParent().resolve("Instances").resolve("none");
    }

    @Test
    void everyCharacterOfTheWindowsEnglishTextIsInTheSystemLettersOrDrawnByHand() throws Exception {
        Letters.Plain l = Letters.plain(1);
        java.util.Map<String, String> core = checkengine.core.json.Json.parseObject(new String(
                WindowPicturesTest.class.getResourceAsStream("/checkengine/text/en_us.json").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8)).entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(java.util.Map.Entry::getKey, e -> String.valueOf(e.getValue())));
        StringBuilder all = new StringBuilder("↓→•~+");
        core.forEach((k, v) -> {
            if (k.startsWith("window.")) all.append(LaunchIntercept.t(k.substring(7)));
            else if (k.startsWith("confidence.")) all.append(v);
        });
        java.util.Set<String> missing = new java.util.TreeSet<>();
        all.codePoints().filter(cp -> !l.has(cp) && !Letters.DRAWN.containsKey(cp))
                .forEach(cp -> missing.add(new String(Character.toChars(cp))));
        assertTrue(missing.isEmpty(), "not in the system letters and not drawn: " + missing);
        // the hand-drawn marks keep their widths
        assertEquals(6, Letters.drawnWidth('↓'));
        assertEquals(6, Letters.drawnWidth('→'));
        assertEquals(4, Letters.drawnWidth('•'));
        assertEquals(6, Letters.drawnWidth('*'));
        // with the game's letters: a mark the game has no picture of, and always the "*", is the hand-drawn one
        Letters game = gameLetters(1);
        if (game != null) {
            assertEquals(6, game.width("*"), "the list mark is ours, as tall as + and ~");
            String rest = all.toString().replaceAll("[↓→•*]", "");
            assertTrue(game.width(rest) > 0);
        }
    }

    @Test
    void theWindowGrowsInWholeStepsWithTheScreen() {
        assertEquals(2, Popup.scaleFor(1280, 720));
        assertEquals(3, Popup.scaleFor(1920, 1080));
        assertEquals(3, Popup.scaleFor(2560, 1440));
        assertEquals(3, Popup.scaleFor(3840, 2160));
        assertEquals(1, Popup.scaleFor(800, 600));
    }

    @Test
    void theOneActionToPressIsCopperAndWhatClosesTheWindowIsAtTheRight() {
        Card.Spec spec = PageCard.spec(wontStart());
        assertEquals(List.of("Load anyway", "Quit"), spec.bar().right().stream().map(Card.Button::label).toList());
        // Full error opens something: a row in the body, so the bar always fits
        assertTrue(spec.tabs().get(0).body().stream().anyMatch(b -> b instanceof Card.Row r && r.main().equals("Full error")));
        assertEquals("CE-01", spec.header().right1());
        assertEquals("DEMO REALMS WON'T START", spec.header().title());
        // the repeat crash: Find the Bad Mod is the copper one
        Card.Spec again = PageCard.spec(crashAgain());
        assertTrue(again.bar().recommended());
        assertEquals(List.of("Find the Bad Mod"), again.bar().left().stream().map(Card.Button::label).toList());
    }

    @Test
    void theRepeatCrashSaysLikelyAndTheModThenTheSentence() {
        Card.Spec spec = PageCard.spec(crashAgain());
        assertEquals("DEMO REALMS WILL LIKELY CRASH AGAIN", spec.header().title());
        List<Card.Block> body = spec.tabs().get(0).body();
        Card.Lamp answer = (Card.Lamp) body.stream().filter(b -> b instanceof Card.Lamp).findFirst().orElseThrow();
        // the same line as Crash Help: the word in amber, the mod in the text colour, nothing else
        assertEquals(List.of("Likely: ", Kit.AMBER, "Demo Machines", Kit.TEXT), List.of(answer.parts()).subList(0, 4));
        assertEquals(Card.LampKind.WARNING, answer.lamp());
        // the answer's sentence and the line under it belong to the lamp line: they line up with its words
        assertEquals(List.of("\nDemo Machines' 3D models didn't load, so the game stopped.", Kit.TEXT,
                "\nThe last launch (29 Nov 12:00) crashed, and no mods changed since then.", Kit.MUTED), List.of(answer.parts()).subList(4, 8));
        assertEquals("STARTUP WILL LIKELY FAIL AGAIN", new Message(Level.MAY_FAIL, List.of("x"), List.of(), List.of(), List.of(), null).headline());
    }

    @Test
    void theMemoryPageHasTheAmberLampAndDontAskAgainIsAPlainButton() {
        Card.Spec spec = PageCard.spec(lowMemory());
        assertEquals(Kit.Icon.AMBER_LAMP, spec.header().icon());
        assertEquals(Kit.AMBER, spec.header().subtitleColour());
        assertFalse(spec.bar().recommended(), "a settings warning has nothing to recommend: no copper");
        assertEquals(List.of("Don't ask again"), spec.bar().left().stream().map(Card.Button::label).toList());
        assertEquals(List.of("Load anyway", "Quit"), spec.bar().right().stream().map(Card.Button::label).toList());
        assertFalse(spec.tabs().get(0).body().stream().anyMatch(b -> b instanceof Card.Row), "no '>' rows on this page");
    }

    @Test
    void everyWindowSentenceIsInTheTextFile() {
        for (Page p : List.of(wontStart(), crashAgain(), lowMemory())) {
            assertInstanceOf(Page.class, p);
            for (Page.Section s : p.sections()) for (Page.Line l : s.lines()) assertFalse(l.text().startsWith("window."), l.text());
            for (Page.Action a : p.actions()) assertFalse(a.label().startsWith("window."), a.label());
            assertFalse(p.headline().startsWith("window."), p.headline());
        }
    }
}
