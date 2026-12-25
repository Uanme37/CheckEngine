package checkengine.core.intercept;

import checkengine.core.crash.CrashHelp;
import checkengine.core.intercept.LaunchIntercept.Choice;
import checkengine.core.intercept.LaunchIntercept.Level;
import checkengine.core.intercept.LaunchIntercept.Message;
import checkengine.core.intercept.Page.Action;
import checkengine.core.intercept.Page.Icon;
import checkengine.core.intercept.Page.Line;
import checkengine.core.intercept.Page.Section;
import checkengine.core.intercept.Page.Tone;
import checkengine.core.scan.PackInfo;
import checkengine.core.text.Lang;
import checkengine.core.ui.UiText;
import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/**
 * The Check Engine window before the game loads, drawn by the parts kit: the same card, lamps, rows and button bar
 * as the game's screens. Every page is the same size (0.30). Plain Swing, so it can open before Minecraft (and its window) exists. Every page is a
 * {@link Page}; {@link PageCard} lays it out, and one {@link CardPanel} draws it and takes the mouse and keys.
 *
 * <p>Size: the card is laid out on the game's default window (427 x 240) and every kit pixel is a whole number of
 * screen pixels, picked for the screen, so the letters stay crisp at every size. The letters are the game's own, read
 * from the Minecraft files on the player's PC; when those can't be found, ordinary system letters of the same height.
 * No font is packed into Check Engine.
 */
final class Popup {
    /** The screen the card is laid out on, in kit pixels: the game's default window at GUI scale 2. */
    static final int W = 427, H = 240;
    private static final String ISSUES = "https://github.com/Uanme37/CheckEngine/issues";

    private Popup() {}

    /** A sentence of the window, from the text file. */
    static String t(String key, Object... args) {
        return Lang.get("window." + key, args);
    }

    /**
     * Hover tips, found by a button's words: its text key, then its tip's. Continue, Done and Cancel have none: they
     * say what they do.
     */
    private static final String[][] TIPS = {
            {"load_anyway", "tip.load_anyway"}, {"quit", "tip.quit"}, {"dont_ask_again", "tip.dont_ask_again"},
            {"go_back", "tip.go_back"}, {"find_mod", "tip.find"},
            {"copy_for_help", "tip.copy"}, {"report", "help.report"}};

    /** The tip for a button or row with these words, or null. */
    static String tipFor(String label) {
        if (label == null) return null;
        for (String[] tip : TIPS) if (t(tip[0]).equals(label)) return t(tip[1]);
        return null;
    }

    /**
     * Screen pixels per kit pixel on a screen this size: the biggest whole step whose 427 x 240 still leaves room
     * around it (at most 80% of the height, 90% of the width), and never more than 3 (0.30: the 1440p window
     * was too big). 1280 x 720: 2, 1920 x 1080 and bigger: 3.
     */
    static final int MAX_SCALE = 3;

    static int scaleFor(int screenWidth, int screenHeight) {
        int s = 1;
        while (s < MAX_SCALE && H * (s + 1) * 10 <= screenHeight * 8 && W * (s + 1) * 10 <= screenWidth * 9) s++;
        return s;
    }

    /** Set to "system" to make the window use system letters even when the game's are there (to look at the fallback). */
    static final String LETTERS_PROPERTY = "checkengine.window.letters";

    /** The letters a window uses, and one line saying which and why (for the log). */
    record Chosen(Letters letters, String note) {}

    /** Which letters the last window used and why; null when no window was built. */
    static volatile String lettersNote;

    /**
     * The letters for this scale: the game's own, read from the first Minecraft file on this PC that has them; else
     * ordinary system letters of the same height.
     */
    static Chosen chooseLetters(Path gameDir, int scale) {
        Letters.Plain plain = Letters.plain(scale);
        if ("system".equalsIgnoreCase(System.getProperty(LETTERS_PROPERTY))) {
            return new Chosen(plain, "system letters (" + plain.fontName() + "), asked for with -D" + LETTERS_PROPERTY + "=system");
        }
        java.util.List<Path> tried;
        try {
            tried = GameLetters.candidates(gameDir);
        } catch (RuntimeException e) {
            tried = java.util.List.of();
        }
        for (Path jar : tried) {
            GameLetters game = GameLetters.load(jar, plain);
            if (game != null) {
                return new Chosen(game, "the game's own letters (" + game.count() + " characters read from " + jar.getFileName() + ")");
            }
        }
        return new Chosen(plain, "system letters (" + plain.fontName() + "): the game's letters were not found ("
                + (tried.isEmpty() ? "no Minecraft file found to read them from" : tried.size() + " Minecraft files looked at, none had them") + ")");
    }

    /** The letters for this scale; remembers which were picked for the log line. */
    static Letters letters(Path gameDir, int scale) {
        Chosen c = chooseLetters(gameDir, scale);
        lettersNote = c.note();
        return c.letters();
    }

    /** Screen pixels per window pixel that Windows display scaling adds (1.25 at 125%); 1 when it is switched off. */
    static double displayScale() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration()
                .getDefaultTransform().getScaleX();
    }

    /** The whole step for this screen, counted in real screen pixels (not the ones display scaling makes up). */
    private static int screenScale() {
        Rectangle b = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration().getBounds();
        double ds = displayScale();
        return scaleFor((int) Math.round(b.width * ds), (int) Math.round(b.height * ds));
    }

    private static JDialog dialog(byte[] logoPng) throws Exception {
        System.setProperty("java.awt.headless", "false");
        // Windows display scaling (125%, 150%) would stretch every kit pixel to 3.75 screen pixels and make the letters
        // uneven: the window counts real screen pixels itself. Works when Java's window system isn't started yet, which
        // is the normal case this early; else paintComponent undoes the stretch.
        System.setProperty("sun.java2d.uiScale", "1");
        if (GraphicsEnvironment.isHeadless()) throw new IllegalStateException("no screen");
        UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        JDialog d = new JDialog((java.awt.Frame) null, "Check Engine", true);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.setAlwaysOnTop(true);
        d.setResizable(false);
        Image logo = logoPng == null ? null : ImageIO.read(new ByteArrayInputStream(logoPng));
        if (logo != null) d.setIconImage(logo);
        return d;
    }

    static Choice show(Message m, byte[] logoPng) throws Exception {
        return show(m, logoPng, new PackInfo(null, null), null);
    }

    static Choice show(Message m, byte[] logoPng, PackInfo pack, Path gameDir) throws Exception {
        Opened o = open(m, logoPng, pack, gameDir);
        o.dialog().setLocationRelativeTo(null);
        o.dialog().setVisible(true); // blocks until closed
        return o.choice().get();
    }

    /**
     * A window that is built but not shown yet, with the answer it will give. The answer starts as "load" and only a
     * button changes it: closing the window with its X, or Esc on a main page, loads the game as it is, the same as
     * Load anyway. Neither ever quits; only the Quit button does.
     */
    record Opened(JDialog dialog, AtomicReference<Choice> choice, Frame frame) {}

    static Opened open(Message m, byte[] logoPng, PackInfo pack, Path gameDir) throws Exception {
        Lang.use(Lang.languageFromOptions(gameDir));
        JDialog d = dialog(logoPng);
        int scale = screenScale();
        Frame frame = new Frame(d, letters(gameDir, scale), scale, pack, gameDir);
        AtomicReference<Choice> choice = new AtomicReference<>(Choice.CONTINUE);
        AtomicReference<Page> main = new AtomicReference<>();
        Runnable back = () -> frame.show(main.get(), () -> d.dispose());
        main.set(m.level() == Level.ROUND ? roundPage(m, choice, frame, back) : mainPage(m, pack, choice, d,
                () -> frame.show(stripMinePage(m, false, choice, frame, back), back),
                () -> frame.show(goBackPage(m, choice, frame, back), back)));
        frame.show(main.get(), () -> d.dispose());
        return new Opened(d, choice, frame);
    }

    /** A launcher setting that will hurt the modpack (memory, Java): the fix, Load anyway and "Don't ask again". */
    static Choice showSetting(SetupCheck.Warning w, byte[] logoPng, Path checkEngineFolder) throws Exception {
        Opened o = openSetting(w, logoPng, checkEngineFolder);
        o.dialog().setLocationRelativeTo(null);
        o.dialog().setVisible(true);
        return o.choice().get();
    }

    static Opened openSetting(SetupCheck.Warning w, byte[] logoPng, Path checkEngineFolder) throws Exception {
        Path gameDir = checkEngineFolder.getParent();
        Lang.use(Lang.languageFromOptions(gameDir));
        JDialog d = dialog(logoPng);
        int scale = screenScale();
        Frame frame = new Frame(d, letters(gameDir, scale), scale, PackInfo.load(gameDir), gameDir);
        AtomicReference<Choice> choice = new AtomicReference<>(Choice.CONTINUE);
        frame.show(settingPage(w, choice, d, () -> SetupCheck.ignore(checkEngineFolder, w.key())), () -> d.dispose());
        return new Opened(d, choice, frame);
    }

    /** The settings page: amber "!" lamp, the problem and the fix; Don't ask again, Load anyway (or Continue), Quit. */
    static Page settingPage(SetupCheck.Warning w, AtomicReference<Choice> choice, JDialog d, Runnable ignore) {
        Action quit = Action.closes(t("quit"), () -> {
            choice.set(Choice.QUIT);
            d.dispose();
        });
        Action go = Action.closes(w.quitFirst() ? t("load_anyway") : t("continue"), () -> d.dispose());
        Action never = Action.does(t("dont_ask_again"), Tone.GREY, () -> {
            ignore.run();
            d.dispose();
        });
        List<Line> fix = new ArrayList<>(List.of(Line.text(w.fix())));
        if (w.fixNote() != null) for (String n : w.fixNote().split("\n")) fix.add(Line.dim(n));
        List<Section> sections = List.of(
                new Section(null, Tone.AMBER, Icon.ALERT, List.of(Line.strong(w.problem()), Line.dim(w.detail()))),
                new Section(t("fix"), Tone.GREEN, Icon.CHECK, fix));
        return new Page(Tone.AMBER, w.headline(), null, w.code(), w.codeLabel(), sections, List.of(never, go, quit), null, null);
    }

    /** The first page: what's wrong, what changed, the fix. */
    static Page mainPage(Message m, PackInfo pack, AtomicReference<Choice> choice, JDialog d, Runnable openFind,
                         Runnable openGoBack) {
        // Green only when the search named one culprit: narrowed down or gave up still needs the player
        boolean named = m.level() == Level.FOUND;
        Tone tone = m.level() == Level.WILL_FAIL ? Tone.RED : named ? Tone.GREEN : Tone.AMBER;
        List<Section> sections = new ArrayList<>();
        List<Line> problem = new ArrayList<>();
        // a repeat crash says it as Crash Help does: "Likely: Demo Machines", the answer's sentence under it
        if (m.answer() != null) problem.add(!m.answer().says() ? Line.answer(m.answer().confidence(), m.answer().name())
                : Line.answer(m.answer().confidence(), m.answer().word(), m.answer().name()));
        for (int i = 0; i < m.problems().size(); i++) {
            problem.add(m.answer() != null ? Line.text(m.problems().get(i)) : Line.strong(m.problems().get(i)));
            if (i == 0) m.details().forEach(dl -> problem.add(Line.dim(dl)));
        }
        sections.add(new Section(m.level() == Level.WILL_FAIL ? t("whats_wrong")
                : LaunchIntercept.searchDone(m.level()) ? (!named ? t("what_it_found") : m.stripMineConfigs() ? t("the_bad_config") : t("the_bad_mod"))
                : m.level() == Level.STOPPED || m.level() == Level.SAFE_START ? t("last_stop") : t("last_crash"), tone, LaunchIntercept.searchDone(m.level()) ? Icon.CHECK : Icon.ALERT, problem));
        if (!m.changed().isEmpty()) {
            sections.add(new Section(m.changedSince() == null ? t("changed") : t("changed_since", m.changedSince()), Tone.AMBER,
                    Icon.CHANGED, m.changed().stream().map(Line::text).toList()));
        }
        if (!m.fixes().isEmpty()) {
            List<Line> fix = new ArrayList<>(m.fixes().stream()
                    .map(f -> Line.text(m.fixes().size() > 1 ? "• " + f : f)).toList());
            // the orange button is the search, the fix often isn't: say which comes first (0.31.4)
            String find = m.stripMineConfigs() ? t("find_config") : t("find_mod");
            if (m.level() == Level.MAY_FAIL && m.stripMine() != null && m.fixes().stream().noneMatch(f -> f.contains(find))) {
                fix.add(Line.dim(t("didnt_help", find)));
            }
            sections.add(new Section(t("fix"), Tone.GREEN, Icon.CHECK, fix));
        }
        // a missing mod is only known by its ID: say so, and who may have made it
        List<Line> find = new ArrayList<>();
        m.missing().stream().limit(MISSING_SHOWN).forEach(x -> x.lines().forEach(l -> find.add(Line.dim(l))));
        if (!find.isEmpty()) sections.add(new Section(t("find_it"), Tone.BLUE, Icon.INFO, find));
        List<Action> actions = new ArrayList<>();
        if (m.quitFix() != null) actions.add(Action.does(t("quit_and_fix"), Tone.GREEN, () -> {
            m.quitFix().run();
            choice.set(Choice.QUIT);
            d.dispose();
        }));
        if (m.quitFix() instanceof LaunchIntercept.QuitFixes two) actions.add(Action.does(two.secondLabel(), Tone.GREY, () -> {
            two.second().run();
            choice.set(Choice.QUIT);
            d.dispose();
        }));
        if (m.goBackRun() != null) actions.add(Action.opens(t("go_back"), Tone.AMBER, openGoBack));
        if (m.stripMine() != null) actions.add(Action.opens(m.stripMineConfigs() ? t("find_config") : t("find_mod"), Tone.AMBER, openFind));
        m.missing().stream().limit(MISSING_SHOWN).flatMap(x -> x.pages().stream())
                .forEach(p -> actions.add(Action.opens(p.label(), Tone.GREY, () -> browse(p.url()))));
        if (m.report() != null) actions.add(Action.opens(t("full_error"), Tone.GREY, () -> openReport(m)));
        actions.add(Action.closes(t("load_anyway"), () -> d.dispose()));
        actions.add(Action.closes(t("quit"), () -> {
            choice.set(Choice.QUIT);
            d.dispose();
        }));
        // the line under the title says what the code means ("Repeat crash"), so every page has a title and a subtitle
        return new Page(tone, headline(m, pack), null, faultCode(m), t("label." + faultCode(m)), sections, actions, null, null);
    }

    /** "DEMO REALMS WON'T START" when the modpack's own name is known (and short enough), else the plain headline. */
    static String headline(Message m, PackInfo pack) {
        String name = pack.headlineName();
        if (name == null) return m.headline();
        return switch (m.level()) {
            case WILL_FAIL -> t("headline.wont_start", name);
            case MAY_FAIL -> t("headline.crash_again", name);
            default -> m.headline();
        };
    }

    /** Missing mods that get their own search row; the rest are in the report. */
    private static final int MISSING_SHOWN = 3;

    private static void browse(String link) {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(link));
        } catch (Exception ignored) {
            // no browser: the link is in the modpack's config file
        }
    }

    /** "Round 3 of 9. The last round crashed while loading.": Continue, or Stop with one question before it (0.31.4). */
    static Page roundPage(Message m, AtomicReference<Choice> choice, Frame frame, Runnable back) {
        List<Section> sections = List.of(new Section(null, Tone.AMBER, Icon.ALERT, List.of(
                Line.strong(m.problems().get(0)), Line.text(t("round.continue")),
                Line.text(t(m.stripMineConfigs() ? "round.stop.configs" : "round.stop")))));
        return new Page(Tone.AMBER, m.headline(), t("round.sub"), null, null, sections, List.of(
                Action.does(t("stop"), Tone.GREY, () -> frame.show(stopPage(m, choice, frame, back), back)),
                Action.closes(t("continue"), () -> frame.dialog().dispose())), null, null);
    }

    /** "Stop the search?" */
    static Page stopPage(Message m, AtomicReference<Choice> choice, Frame frame, Runnable back) {
        List<Section> sections = List.of(new Section(null, Tone.RED, Icon.ALERT, List.of(
                Line.strong(t(m.stripMineConfigs() ? "round.sure.configs" : "round.sure")), Line.text(t("round.sure.closes")))));
        return new Page(Tone.RED, t("round.ask"), t("round.ask.sub"), null, null, sections, List.of(
                Action.does(t("round.stop_it"), Tone.AMBER, () -> stopSearch(m, choice, frame)),
                Action.closes(t("cancel"), back)), null, null);
    }

    /**
     * Stops it. The game found its mods before this window opened, so it can't go on with the ones that just came back:
     * from here every way out closes it, also the window's X.
     */
    static void stopSearch(Message m, AtomicReference<Choice> choice, Frame frame) {
        choice.set(Choice.QUIT);
        Runnable quit = () -> frame.dialog().dispose();
        try {
            List<String> said = ((LaunchIntercept.StopSearch) m.quitFix()).stop().get();
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < said.size(); i++) lines.add(i == 0 ? Line.strong(said.get(i)) : Line.text(said.get(i)));
            lines.add(Line.text(t("round.play_again")));
            frame.show(new Page(Tone.GREEN, t("round.done"), t("round.done.sub"), null, null, List.of(
                    new Section(null, Tone.GREEN, Icon.CHECK, lines)), List.of(Action.closes(t("quit"), quit)), null, null), quit);
        } catch (RuntimeException e) {
            checkengine.core.ui.Problem.record(java.nio.file.Path.of("checkengine").toAbsolutePath(), "stop the search (window)", e);
            frame.show(new Page(Tone.RED, t("round.failed"), t("round.done.sub"), null, null, List.of(
                    new Section(null, Tone.RED, Icon.ALERT, List.of(Line.text(t("round.failed.why"))))),
                    List.of(Action.closes(t("quit"), quit)), null, null), quit);
        }
    }

    /** Find the Bad Config: no mod changed since the modpack last worked, but several configs did. */
    static Page findConfigPage(Message m, AtomicReference<Choice> choice, Frame frame, Runnable back) {
        int n = m.stripMineMods();
        List<Section> sections = List.of(
                new Section(t("find.how"), Tone.AMBER, Icon.INFO, List.of(
                        Line.text(t("find.config.how.1", n)), Line.text(t("find.config.how.2")))),
                new Section(t("safe"), Tone.GREEN, Icon.CHECK, List.of(
                        Line.text(t("find.config.safe.1")), Line.dim(t("find.config.safe.2")))),
                new Section(t("now"), Tone.GREY, Icon.NEXT, List.of(Line.text(t("find.config.now", m.stripMineRounds())))));
        List<Action> actions = List.of(
                Action.does(t("find.start"), Tone.AMBER, () -> {
                    choice.set(Choice.STRIP_MINE);
                    frame.dialog().dispose();
                }),
                Action.closes(t("cancel"), back));
        return new Page(Tone.AMBER, t("find_config"), t("find.config.sub"), null, null, sections, actions, null, t("note.configs", n));
    }

    /** "Go back to when it worked?": everything that changes, in player words, that it's safe, then Go back or Cancel. */
    static Page goBackPage(Message m, AtomicReference<Choice> choice, Frame frame, Runnable back) {
        List<String> lines = m.goBack().subList(1, m.goBack().size());
        List<Line> list = new ArrayList<>();
        list.add(Line.dim(m.goBack().get(0) + "."));
        LaunchIntercept.GoBackOffer offer = m.goBackRun();
        // With "Mods only" to choose, what happens to configs stands under "Mods and configs" (0.31.2)
        List<String> both = offer.choice() ? lines.stream().filter(checkengine.core.strip.GoBack::aboutConfigs).toList() : List.of();
        List<String> always = lines.stream().filter(l -> !both.contains(l)).toList();
        addLines(list, always);
        List<Section> sections = new ArrayList<>();
        if (m.isStripMineLocked()) {
            sections.add(new Section(t("goback.unlock"), Tone.RED, Icon.ALERT, List.of(
                    Line.text(t("unlock.why")), Line.text(t("unlock.how")), Line.dim(t("unlock.then_back")))));
        }
        if (offer.worlds().isEmpty() && offer.mods()) {
            sections.add(new Section(t("goback.worlds"), Tone.AMBER, Icon.INFO, List.of(Line.text(t("goback.worlds.calm")))));
        }
        if (!offer.worlds().isEmpty()) {
            sections.add(new Section(t("goback.worlds"), Tone.RED, Icon.ALERT, List.of(
                    Line.strong(LaunchIntercept.worldsPlayed(offer.worlds())), Line.text(t("goback.worlds.why")), Line.text(t("goback.worlds.copy")))));
        }
        sections.add(new Section(t("goback.what_changes"), Tone.AMBER, Icon.CHANGED, list));
        if (offer.choice()) {
            List<Line> configs = new ArrayList<>(List.of(Line.text(t("goback.mods_only.note")), Line.text(t("goback.both.note"))));
            addLines(configs, both);
            sections.add(new Section(t("goback.configs"), Tone.BLUE, Icon.INFO, configs));
        }
        sections.add(new Section(t("safe"), Tone.GREEN, Icon.CHECK, List.of(
                Line.text(t("goback.safe.1")), Line.dim(t("goback.safe.2")))));
        sections.add(new Section(t("now"), Tone.GREY, Icon.NEXT, List.of(
                Line.text(t("goback.now.1")), Line.dim(t("goback.now.2")))));
        List<Action> actions = new ArrayList<>();
        if (offer.choice()) {
            Action all = goBackAction(t("goback.both"), true, m, choice, frame);
            Action mods = goBackAction(t("goback.mods_only"), false, m, choice, frame);
            actions.add(offer.configsFirst() ? all : mods);
            actions.add(offer.configsFirst() ? mods : all);
        } else {
            actions.add(goBackAction(t("go_back"), true, m, choice, frame));
        }
        actions.add(Action.closes(t("cancel"), back)); // not "Back": beside "Go back" it reads like the same button
        return new Page(Tone.AMBER, t("goback.title"), offer.lastWorked(), null, null, sections, actions, null, null);
    }

    /** Up to ten of these lines, what can't be done dimmed, then "...and 3 more". */
    private static void addLines(List<Line> to, List<String> lines) {
        lines.stream().limit(10).forEach(l -> to.add(l.contains("can't put it back") || l.startsWith("Can't keep")
                ? Line.dim("• " + l) : Line.text("• " + l)));
        if (lines.size() > 10) to.add(Line.dim(t("goback.more", lines.size() - 10)));
    }

    /** One Go back button: does it, then the game closes; if it fails, says so instead of closing. The first is copper. */
    static Action goBackAction(String label, boolean configs, Message m, AtomicReference<Choice> choice, Frame frame) {
        return Action.does(label, Tone.AMBER, () -> {
            try {
                m.goBackRun().run().accept(configs);
                choice.set(Choice.QUIT);
                frame.dialog().dispose();
            } catch (RuntimeException e) {
                // the full error to our file (the game folder is the working folder this early); the page says it plainly
                checkengine.core.ui.Problem.record(java.nio.file.Path.of("checkengine").toAbsolutePath(), "go back (window)", e);
                Runnable quit = () -> {
                    choice.set(Choice.QUIT);
                    frame.dialog().dispose();
                };
                // Esc never quits: here it closes the window like its X does, and the game loads as it is
                frame.show(goBackFailedPage(e, quit), () -> frame.dialog().dispose());
            }
        });
    }

    static Page goBackFailedPage(RuntimeException e, Runnable quit) {
        // player words only: the system's message can hold a folder path, the error name means nothing to players
        String why = checkengine.core.ui.Problem.say(e);
        List<Section> sections = List.of(
                new Section(null, Tone.RED, Icon.ALERT, List.of(Line.text(t("goback.failed", why)), Line.dim(t("goback.failed.hint")))),
                new Section(t("safe"), Tone.GREEN, Icon.CHECK, List.of(Line.text(t("goback.failed.safe")), Line.text(t("goback.failed.back")))));
        return new Page(Tone.RED, t("goback.failed.title"), t("goback.failed.sub"), null, null, sections,
                List.of(Action.closes(t("quit"), quit)), null, null);
    }

    /** What Find the Bad Mod is, before it starts, with Quit and start, and Cancel. */
    static Page stripMinePage(Message m, boolean stillLocked, AtomicReference<Choice> choice, Frame frame, Runnable back) {
        if (m.stripMineConfigs()) return findConfigPage(m, choice, frame, back);
        List<Section> sections = new ArrayList<>();
        // CurseForge-installed modpacks are locked: the app would download the switched-off mods again.
        if (m.isStripMineLocked()) {
            List<Line> unlock = new ArrayList<>(List.of(Line.text(t("unlock.why")), Line.text(t("unlock.how")),
                    Line.dim(t("unlock.then_start"))));
            if (stillLocked) unlock.add(0, Line.red(t("unlock.still"))); // first: what the press just now came to
            sections.add(new Section(t("find.unlock"), Tone.RED, Icon.ALERT, unlock));
        }
        // before how it works: the one line that can cost a world (0.31.4)
        sections.add(new Section(null, Tone.RED, Icon.ALERT, List.of(
                Line.strong(t("find.world.1")), Line.text(t("find.world.2")))));
        sections.add(new Section(t("find.how"), Tone.AMBER, Icon.INFO, List.of(
                Line.text(t("find.how.1")), Line.text(t(m.level() == Level.STOPPED ? "find.how.2.stop" : "find.how.2")), Line.text(t("find.how.3")))));
        sections.add(new Section(t("safe"), Tone.GREEN, Icon.CHECK, List.of(
                Line.text(t("find.safe.1")), Line.dim(t("find.safe.2")))));
        sections.add(new Section(t("now"), Tone.GREY, Icon.NEXT, List.of(m.stripMineMods() > 1
                ? Line.text(t("find.now.rounds", m.stripMineRounds(), m.stripMineMods())) : Line.text(t("find.now.text")))));
        List<Action> actions = List.of(
                Action.does(t("find.start"), Tone.AMBER, () -> {
                    if (m.isStripMineLocked()) { // checked again: the app saves the switch right away
                        frame.show(stripMinePage(m, true, choice, frame, back), back);
                        return;
                    }
                    choice.set(Choice.STRIP_MINE);
                    frame.dialog().dispose();
                }),
                Action.closes(t("cancel"), back));
        return new Page(Tone.AMBER, t("find_mod"), t(m.level() == Level.STOPPED ? "find.sub.stop" : "find.sub"), null, null, sections, actions, null,
                m.stripMineMods() > 1 ? t("note.mods", m.stripMineMods()) : null);
    }

    /** The "?" page: what this window is, in plain words, and where to get help. */
    static Page helpPage(Page of, PackInfo pack, Frame frame, Runnable back) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(t("help.what")));
        String meaning = of.code() == null || !Lang.has("window.code." + of.code()) ? null : t("code." + of.code());
        if (meaning != null) lines.add(Line.dim(meaning));
        lines.add(Line.dim(t("help.safe")));
        lines.add(Line.dim(t("help.report")));
        List<Action> actions = new ArrayList<>();
        actions.add(Action.opens(t("copy_for_help"), Tone.GREY, () -> frame.show(copiedPage(of, frame.gameDir(), back), back)));
        if (pack.supportLink() != null) {
            String link = pack.supportLink();
            actions.add(Action.opens(UiText.helpLinkLabel(pack.headlineName(), link), Tone.GREY, () -> browse(link)));
        }
        actions.add(Action.opens(t("report"), Tone.GREY, () -> browse(ISSUES)));
        actions.add(Action.closes(t("done"), back));
        return new Page(Tone.BLUE, t("help.title"), t("help.sub"), null, null, List.of(new Section(null, Tone.BLUE, Icon.INFO, lines)),
                actions, null, null);
    }

    /** The text Copy for help puts on the clipboard for a page. */
    static String copyText(Page p) {
        return copyText(p, null);
    }

    /** The same, knowing the game's folder: its name, its worlds and the player's name in its log are taken out (0.31.4). */
    static String copyText(Page p, Path gameDir) {
        List<String> text = new ArrayList<>();
        for (Section s : p.sections()) {
            if (s.title() != null) text.add(UiText.sentence(s.title()));
            s.lines().forEach(l -> text.add(l.text()));
        }
        return CrashHelp.forScreen(UiText.afterName(p.headline()), p.code(), text, null, null, gameDir == null ? null : gameDir.resolve("checkengine"));
    }

    /** Copy for help: what this page says and the versions go on the clipboard; shows exactly what was copied. */
    static Page copiedPage(Page p, Path gameDir, Runnable back) {
        String message = copyText(p, gameDir);
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(message), null);
        } catch (RuntimeException ignored) {
            // no clipboard: the page still shows the text
        }
        return copiedPage(message, back);
    }

    /** The Copy for help page for text already copied. */
    static Page copiedPage(String message, Runnable back) {
        List<Line> what = new ArrayList<>();
        for (String l : message.split("\n")) what.add(Line.dim(l));
        return new Page(Tone.GREEN, t("copied.title"), t("copied.sub"), null, null, List.of(
                new Section(null, Tone.GREEN, Icon.INFO, List.of(Line.text(t("copied.how")), Line.dim(t("copied.privacy")))),
                new Section(t("copied.what"), Tone.GREY, Icon.INFO, what)),
                List.of(Action.closes(t("done"), back)), null, null);
    }

    /** Fallback when the window can't open: the plain system box (TinyFD if it's there), Yes = quit. */
    static Choice simple(Message m) throws Exception {
        boolean round = m.level() == Level.ROUND;
        String text = (m.toText() + "\n\n" + t(round ? "simple.ask.round" : "simple.ask")).replace('"', '`').replace('\'', '`');
        Class<?> tfd = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
        Object yes = tfd.getMethod("tinyfd_messageBox", CharSequence.class, CharSequence.class, CharSequence.class,
                CharSequence.class, boolean.class).invoke(null, "Check Engine", text, "yesno", "error", true);
        if (round && Boolean.TRUE.equals(yes)) m.quitFix().run();
        return Boolean.TRUE.equals(yes) ? Choice.QUIT : Choice.CONTINUE;
    }

    /** Opens the full report in the system's text editor; the window stays open. */
    private static void openReport(Message m) {
        try {
            java.awt.Desktop.getDesktop().open(m.report().toFile());
        } catch (Exception ignored) {
            // nothing to open; the window still has the summary
        }
    }

    /** The fault code of the first problem: "CE-01". What it means is on the "?" page. */
    static String faultCode(Message m) {
        if (m.level() == Level.MAY_FAIL) return "CE-09";
        if (m.level() == Level.STOPPED) return "CE-15";
        if (m.level() == Level.SAFE_START) return "CE-12";
        if (LaunchIntercept.searchDone(m.level())) return "CE-10";
        String p = m.problems().get(0).toLowerCase(java.util.Locale.ROOT);
        if (p.contains("fabric version") || p.contains("wrong build")) return "CE-02";
        if (p.contains("broken")) return "CE-03";
        if (p.contains("switched off")) return "CE-04";
        if (p.contains("too old") || p.contains("too new") || p.contains("version")) return "CE-05";
        if (p.contains("doesn't work with")) return "CE-06";
        return "CE-01";
    }

    /** The window and what every page in it shares. */
    record Frame(JDialog dialog, Letters letters, int scale, PackInfo pack, Path gameDir) {
        /** Shows a page in the window, which stays where it is: every page is the same size. Esc runs {@code escape}. */
        void show(Page page, Runnable escape) {
            boolean helpPage = page.tone() == Tone.BLUE || page.headline().equals(t("copied.title"));
            CardPanel[] self = new CardPanel[1];
            Runnable back = () -> show(page, escape);
            self[0] = new CardPanel(page, !helpPage, letters, scale, displayScale(), escape,
                    () -> show(helpPage(page, pack, this, back), back),
                    () -> show(copiedPage(page, gameDir, back), back));
            boolean first = dialog.getContentPane() == null || !(dialog.getContentPane() instanceof CardPanel);
            java.awt.Point centre = first ? null : new java.awt.Point(dialog.getX() + dialog.getWidth() / 2, dialog.getY() + dialog.getHeight() / 2);
            dialog.setContentPane(self[0]);
            dialog.pack();
            if (centre != null) dialog.setLocation(centre.x - dialog.getWidth() / 2, centre.y - dialog.getHeight() / 2);
            self[0].requestFocusInWindow();
            dialog.repaint();
        }
    }

    /**
     * One page, drawn by the kit and taking the mouse and keys the way the game's screens do: a click or Enter on a
     * part runs it, Tab and Shift+Tab move between parts, the wheel and the arrow keys scroll the body, Page Up and
     * Page Down scroll a page, Esc closes the page (a main page: the window, so the game loads; a side page: back to
     * the main page; never Quit), Ctrl+C is Copy for help.
     */
    static final class CardPanel extends JComponent {
        private final Page page;
        private final Card.Spec spec;
        private final Letters letters;
        private final int scale;
        /** Screen pixels per window unit when it was last drawn (1 unless display scaling is still on). */
        private double device = 1;
        private final Runnable escape, help, copy;
        private int scroll;
        private Card.Laid laid;
        private String mouse;
        private int focus = -1;
        /** Whether the mouse has rested on the part under it long enough for its tip. */
        private boolean tipReady;
        private final javax.swing.Timer tipTimer = new javax.swing.Timer(Kit.TIP_DELAY_MS, e -> {
            tipReady = true;
            repaint();
        });

        CardPanel(Page page, boolean withHelp, Letters letters, int scale, Runnable escape, Runnable help, Runnable copy) {
            this(page, withHelp, letters, scale, 1, escape, help, copy);
        }

        /** @param ds screen pixels per window unit (Windows display scaling when it couldn't be switched off) */
        CardPanel(Page page, boolean withHelp, Letters letters, int scale, double ds, Runnable escape, Runnable help, Runnable copy) {
            this.page = page;
            this.spec = PageCard.spec(page, withHelp);
            this.letters = letters;
            this.scale = scale;
            this.escape = escape;
            this.help = help;
            this.copy = copy;
            tipTimer.setRepeats(false);
            setFocusable(true);
            setFocusTraversalKeysEnabled(false); // Tab moves between the card's parts
            relayout();
            Kit.Rect card = laid.card();
            // in window units: display scaling still on (Java's window system was already started) makes them bigger
            setPreferredSize(new Dimension((int) Math.ceil(card.w() * scale / ds), (int) Math.ceil(card.h() * scale / ds)));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    String at = at(e);
                    if (focus >= 0 || !java.util.Objects.equals(at, mouse)) {
                        tipReady = false;
                        tipTimer.restart();
                        mouse = at;
                        focus = -1;
                        setCursor(Cursor.getPredefinedCursor(at == null ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
                        repaint();
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    mouse = null;
                    tipReady = false;
                    tipTimer.stop();
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) press(at(e));
                }

                @Override
                public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                    scrollBy(e.getWheelRotation() * Kit.LINE * 2);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
            key("TAB", () -> moveFocus(1));
            key("shift TAB", () -> moveFocus(-1));
            key("ENTER", () -> press(focused()));
            key("SPACE", () -> press(focused()));
            key("ESCAPE", escape);
            key("UP", () -> scrollBy(-Kit.LINE));
            key("DOWN", () -> scrollBy(Kit.LINE));
            key("PAGE_UP", () -> scrollBy(-laid.body().box().h()));
            key("PAGE_DOWN", () -> scrollBy(laid.body().box().h()));
            key("HOME", () -> scrollBy(-Integer.MAX_VALUE / 2));
            key("END", () -> scrollBy(Integer.MAX_VALUE / 2));
            key("ctrl C", () -> {
                if (copy != null && withHelp) copy.run();
            });
            key("meta C", () -> {
                if (copy != null && withHelp) copy.run();
            });
        }

        /** The page this panel shows. */
        Page page() {
            return page;
        }

        private void key(String stroke, Runnable run) {
            String name = "ce:" + stroke;
            getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), name);
            getActionMap().put(name, new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    run.run();
                }
            });
        }

        private void relayout() {
            Canvas m = measure();
            laid = Card.layoutFull(m, W, H, spec, scroll);
            scroll = laid.body().scroll();
        }

        private Canvas measure() {
            return Canvas.measuring(new AwtCanvas(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB)
                    .createGraphics(), letters, scale));
        }

        /** The id of the part at the mouse, or null. Body parts only count where the body shows them. */
        private String at(MouseEvent e) {
            int x = (int) Math.floor(e.getX() * device / scale) + laid.card().x();
            int y = (int) Math.floor(e.getY() * device / scale) + laid.card().y();
            for (Card.Hit h : laid.hits()) {
                if (inside(h.box(), x, y) && (h.within() == null || inside(h.within(), x, y))) return h.id();
            }
            return null;
        }

        private static boolean inside(Kit.Rect r, int x, int y) {
            return x >= r.x() && y >= r.y() && x < r.right() && y < r.bottom();
        }

        /** The parts Tab can reach: everything clickable that shows. */
        private List<Card.Hit> reachable() {
            List<Card.Hit> out = new ArrayList<>();
            for (Card.Hit h : laid.hits()) {
                Kit.Rect w = h.within();
                if (w == null || h.box().bottom() > w.y() && h.box().y() < w.bottom()) out.add(h);
            }
            return out;
        }

        private String focused() {
            List<Card.Hit> r = reachable();
            return focus >= 0 && focus < r.size() ? r.get(focus).id() : null;
        }

        private void moveFocus(int by) {
            List<Card.Hit> r = reachable();
            if (r.isEmpty()) return;
            focus = focus < 0 ? (by > 0 ? 0 : r.size() - 1) : Math.floorMod(focus + by, r.size());
            // a focused row out of sight scrolls into view
            Card.Hit h = r.get(focus);
            Kit.Rect w = h.within();
            if (w != null) {
                if (h.box().y() < w.y()) scrollBy(h.box().y() - w.y());
                else if (h.box().bottom() > w.bottom()) scrollBy(h.box().bottom() - w.bottom());
            }
            repaint();
        }

        private void scrollBy(int pixels) {
            int next = Math.max(0, Math.min(laid.body().maxScroll(), scroll + pixels));
            if (next == scroll) return;
            String keep = focused();
            scroll = next;
            relayout();
            if (keep != null) {
                List<Card.Hit> r = reachable();
                focus = -1;
                for (int i = 0; i < r.size(); i++) if (r.get(i).id().equals(keep)) focus = i;
            }
            repaint();
        }

        private void press(String id) {
            if (id == null) return;
            if (id.equals("help")) {
                help.run();
                return;
            }
            int i = PageCard.index(id);
            if (i >= 0 && i < page.actions().size()) page.actions().get(i).run().run();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            // draw in real screen pixels, so every kit pixel is exactly {@code scale} of them
            java.awt.geom.AffineTransform t = g2.getTransform();
            device = t.getScaleX();
            if (device != 1) g2.setTransform(new java.awt.geom.AffineTransform(1, 0, 0, 1, t.getTranslateX(), t.getTranslateY()));
            g2.translate(-laid.card().x() * scale, -laid.card().y() * scale);
            AwtCanvas c = new AwtCanvas(g2, letters, scale);
            c.fill(laid.card().x(), laid.card().y(), laid.card().right(), laid.card().bottom(), Kit.VOID);
            String hot = focus >= 0 ? focused() : mouse;
            Card.draw(c, laid, hot);
            // a tip: after a short rest of the mouse, at once on a part Tab reached; inside the card (the window is no bigger)
            Card.Hit hit = hot == null || "help".equals(hot) ? null : laid.hit(hot);
            String tip = hit == null ? null : tipFor(hit.says());
            if (tip != null && (focus >= 0 || tipReady)) Kit.tip(c, Card.tip(c, tip, laid, hit, laid.card()));
            g2.dispose();
        }
    }
}
