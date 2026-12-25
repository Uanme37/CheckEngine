package checkengine.client;

import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.crash.CrashHelp;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Changes;
import checkengine.core.scan.Finding;
import checkengine.core.scan.HelpBundle;
import checkengine.core.scan.ModNames;
import checkengine.core.strip.GoBack;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

/**
 * CRASH HELP: shown once before the title screen when the previous game crashed. Two tabs (Fix, Crash lines), "?" top
 * right, one bottom bar: the fix buttons left (copper for the recommended one), Copy for help and Continue right.
 * Its side pages (Go back, Rescue world, Copied for help...) are the same card without tabs.
 */
public final class CrashDoctorScreen extends CardScreen {
    private static final String ISSUES = "https://github.com/Uanme37/CheckEngine/issues";

    /** What the screen needs to know about the crash, worked out once when it opens. */
    private record View(ModNames names, Finding main, Finding shown, boolean slim, boolean find, Path world,
                        boolean rescuable, GoBack.Plan plan, boolean gone,
                        checkengine.core.crash.BrokenConfig.Found broken, boolean firstTime, String locked) {
        boolean canGoBack() {
            return plan != null && !plan.isEmpty();
        }
    }

    CrashDoctorScreen(Screen next, LastCrash crash) {
        this(() -> next, crash);
    }

    /** {@code next} is worked out when the player leaves Crash Help: what comes after may have changed by then. */
    CrashDoctorScreen(java.util.function.Supplier<Screen> next, LastCrash crash) {
        this(next, crash, new Screen[1], view(crash));
    }

    private CrashDoctorScreen(java.util.function.Supplier<Screen> next, LastCrash crash, Screen[] self, View v) {
        super(tr("checkengine.crash.name"), (tab, dropped) -> spec(crash, v, tab, dropped),
                () -> Minecraft.getInstance().setScreen(next.get()));
        self[0] = this;
        on("close", () -> Minecraft.getInstance().setScreen(next.get()));
        on("help", () -> Minecraft.getInstance().setScreen(help(self[0])));
        on("goback", () -> Minecraft.getInstance().setScreen(goBack(self[0], v.plan(), changeOf(crash) != null)));
        on("changes", () -> Minecraft.getInstance().setScreen(v.canGoBack() ? goBack(self[0], v.plan(), changeOf(crash) != null) : changed(self[0], crash)));
        on("find", () -> Minecraft.getInstance().setScreen(StripMineScreens.confirmStart(self[0], crash)));
        on("rename", () -> Minecraft.getInstance().setScreen(DatapackFailScreen.rename(v.broken(), next.get())));
        on("copyback", () -> Minecraft.getInstance().setScreen(DatapackFailScreen.putBack(v.broken(), next.get())));
        on("rescue", () -> Minecraft.getInstance().setScreen(rescue(self[0], next, crash, v.world())));
        on("copy", () -> copyForHelp(self[0], crash));
        on("report", () -> Util.getPlatform().openFile(crash.file().toFile()));
        on("log", () -> openLog(crash));
        on("helpfile", CrashDoctorScreen::makeHelpFile);
        on("issue", () -> Util.getPlatform().openUri(ISSUES));
        // Ctrl+C anywhere on the screen = the Copy for help button (not with another crash helper: it has its own)
        if (!v.slim()) onCopy(() -> copyForHelp(self[0], crash));
    }

    private static View view(LastCrash crash) {
        Finding main = crash.main();
        // a mod removed since the crash keeps its name from the crash report, not its ID
        ModNames names = ModNames.of(BootCheck.ready()).rememberingNames(crash.reportNames()).onScreen();
        // Another crash helper mod already showed the logs when the game closed: then Crash Help keeps to what it can fix.
        boolean slim = checkengine.core.scan.StepAside.quiet(
                checkengine.core.scan.StepAside.Feature.COPY_FOR_HELP, FMLPaths.GAMEDIR.get(), BootCheck.ready());
        // An F3+C test crash has no mod behind it: nothing to find, nothing to go back to.
        boolean debug = "debug-crash".equals(main.code());
        boolean find = BootCheck.on(checkengine.core.scan.Modules.Part.MISFIRE) && !debug;
        // A broken mob or machine crashes the world every time it loads: offer to remove it, safely.
        Path world = checkengine.core.crash.WorldRescue.newestWorld(FMLPaths.GAMEDIR.get());
        boolean rescuable = checkengine.core.crash.WorldRescue.fits(main) && world != null;
        // Worked out in the background since the game started (it reads every jar); null if it isn't ready.
        GoBack.Plan plan = crash.beforeInstall() || debug ? null : checkengine.core.strip.GoBackPlans.now();
        // a launcher Check Engine may not switch mods in: no Go back, no search, one line instead (0.31)
        String locked = (find || plan != null && !plan.isEmpty()) ? checkengine.core.scan.Launcher.lockedLine() : null;
        if (locked != null) {
            plan = null;
            find = false;
        }
        return new View(names, main, crash.main(names), slim, find, world, rescuable, plan, crash.headlineGone(BootCheck.ready()),
                // the crash names one settings file that couldn't be read (0.30)
                checkengine.core.crash.BrokenConfig.find(FMLPaths.GAMEDIR.get(), crash.file()),
                checkengine.core.crash.FirstTime.take(FMLPaths.GAMEDIR.get().resolve("checkengine"),
                        !crash.earlier() && !crash.beforeInstall()), locked);
    }

    // ---- the screen ----

    private static Card.Spec spec(LastCrash crash, View v, int tab, String dropped) {
        Card.Header header = new Card.Header(Kit.Icon.RED_LAMP, tr("checkengine.crash.name"),
                tr(crash.beforeInstall() ? "checkengine.crash.before_install" : crash.earlier() ? "checkengine.crash.earlier" : "checkengine.crash.title"), Kit.RED,
                checkengine.core.ui.ScreenHelp.CRASH_CODE, checkengine.core.ui.UiText.date(crash.when()));
        List<Card.Tab> tabs = List.of(
                new Card.Tab(new Kit.TabLabel(tr("checkengine.crash.tab.fix")), fix(crash, v)),
                new Card.Tab(new Kit.TabLabel(tr("checkengine.crash.tab.lines")), lines(crash, v, dropped != null)));
        // The bar: the fix buttons, the one to try first on the left and in copper.
        List<Card.Button> left = new ArrayList<>();
        // the kept copy first: a rename alone loses the player's settings
        boolean kept = v.broken() != null && DatapackFailScreen.keptDate(v.broken()) != null;
        if (kept) left.add(new Card.Button("copyback", tr("checkengine.config.copy")));
        if (v.broken() != null) left.add(new Card.Button("rename", tr("checkengine.config.rename")));
        if (v.rescuable()) left.add(new Card.Button("rescue", tr("checkengine.crash.rescue")));
        if (v.canGoBack()) left.add(new Card.Button("goback", tr("checkengine.crash.go_back")));
        boolean notSure = crash.confidence() == CrashTranslator.Confidence.NOT_SURE;
        // with a kept copy the cause and its fix are known, and five fix buttons don't fit the bar: no search for a bad mod here
        if (v.find() && !kept) left.add(new Card.Button("find", tr("checkengine.crash.find")));
        // Copper only for a recommended action: Rescue world or Go back when there is one; Find the Bad Mod only when
        // Check Engine has no answer of its own.
        boolean recommended = v.broken() != null || v.rescuable() || v.canGoBack() || (v.find() && notSure);
        List<Card.Button> right = new ArrayList<>();
        if (!v.slim()) right.add(new Card.Button("copy", tr("checkengine.crash.copy")));
        right.add(new Card.Button("close", tr("checkengine.screen.continue")));
        return new Card.Spec(header, tabs, tab, new Card.Bar(left, recommended, right, v.slim() ? null : "copy"));
    }

    /** Fix: the answer in one line, why, what to do, what changed, and anything else Check Engine suspects. */
    private static List<Block> fix(LastCrash crash, View v) {
        List<Block> out = new ArrayList<>();
        Finding shown = v.shown();
        // the mod the answer points at, and the mod the crash happened in (often the same one)
        String head = crash.headline();
        String name = head == null ? null : v.names().text(head, List.of(head), false);
        String inside = crash.culprit(v.names());
        // in a launcher without Find the Bad Mod: what to do by hand (0.31); with the search switched off: who to ask
        java.util.function.UnaryOperator<String> words = t -> {
            String r = checkengine.core.ui.HiddenFixes.reword(t);
            return v.find() ? r : CrashTranslator.withoutMisfire(r);
        };
        // the blamed mod is already gone: no "update it", say so instead
        String fix = v.gone() && name != null ? tr(crash.sure() ? "checkengine.crash.fix.removed" : "checkengine.crash.fix.removed_maybe", name)
                : shown.fix() == null ? null : itNotName(words.apply(crash.fixShown(v.rescuable() ? shown.fix()
                : checkengine.core.crash.WorldRescue.fixWithoutRescue(shown.fix()), BootCheck.ready())), name, head);
        // no list of changes on this page: no sentence that points at it
        if (crash.beforeInstall() || crash.changes() == null || crash.changes().isEmpty()) fix = CrashTranslator.withoutChanges(fix);
        if (v.firstTime()) {
            out.add(new Card.Para(tr("checkengine.crash.first_time"), Kit.TEXT));
            out.add(new Card.Gap(5));
        }
        // "Likely: Demo Machines", the same line the window before loading draws
        out.add(checkengine.core.ui.Answer.lamp(crash.confidence(), tr(checkengine.core.ui.Answer.key(crash.confidence())), name));
        out.add(new Card.Gap(6));
        if (crash.confidence() == CrashTranslator.Confidence.NOT_SURE) {
            if (inside != null) {
                out.add(new Card.Para(tr("checkengine.crash.inside", inside), Kit.TEXT));
                out.add(new Card.Gap(1));
            }
            out.add(new Card.Para(words.apply(CrashTranslator.findHint()), Kit.MUTED));
        } else {
            // the first line names the mod only; the answer's own sentence comes under it
            // the mod in blue here too, like the answer line (0.31 B9: it was white)
            out.add(new Card.Para(checkengine.core.ui.Answer.marked(checkengine.core.ui.Answer.sentence(shown.title(), name), name), Kit.TEXT));
            out.add(new Card.Gap(1));
            if (v.broken() != null) {
                out.add(new Card.Para(tr("checkengine.config.rename.file", v.broken().path()), Kit.TEXT));
                DatapackFailScreen.kept(out, v.broken());
                DatapackFailScreen.dovetail(out, v.broken());
                out.add(new Card.Gap(1));
            }
            // The blamed mod is among the changes: say so, and lead the fix with the button that undoes it.
            Changes.Change change = changeOf(crash);
            boolean goBack = change != null && v.canGoBack();
            // a fix that says "new since the modpack last worked" itself needs no line of its own above it
            if (change != null && (fix == null || !fix.contains("new since the modpack last worked"))) {
                out.add(new Card.Para(tr(change.type() == Changes.Type.ADDED ? "checkengine.crash.reason.added"
                        : "checkengine.crash.reason.updated"), Kit.MUTED));
                out.add(new Card.Gap(1));
            }
            if (goBack) {
                out.add(new Card.Para(change.type() == Changes.Type.ADDED || change.from() == null
                        ? tr("checkengine.crash.fix.go_back_added", checkengine.core.ui.Marks.name(change.name()))
                        : tr("checkengine.crash.fix.go_back", checkengine.core.ui.Marks.name(change.name()), change.from()), Kit.TEXT));
                if (fix != null) {
                    out.add(new Card.Gap(1));
                    out.add(new Card.Para(fix, Kit.MUTED));
                }
            } else if (fix != null) {
                out.add(new Card.Para(fix, Kit.TEXT));
            }
            if (crash.sure() && shown.detail() != null) {
                out.add(new Card.Gap(1));
                out.add(new Card.Para(String.join("\n", List.of(shown.detail().split("\n")).stream().limit(3).toList()), Kit.MUTED));
            }
        }
        // A library that wasn't ready: every installed mod that needs it, since any of them can be the one that asked.
        String needing = checkengine.core.crash.NotReady.line(v.main(), BootCheck.ready(), v.names());
        if (needing != null) {
            out.add(new Card.Gap(1));
            out.add(new Card.Para(needing, Kit.MUTED));
        }
        if (crash.beforeInstall()) {
            out.add(new Card.Gap(1));
            out.add(new Card.Para(tr("checkengine.crash.before_install_note"), Kit.MUTED));
        }
        // What changed since the modpack last worked: one row that opens the list (and Go back, when it can).
        if (!crash.beforeInstall() && crash.changes() != null && !crash.changes().isEmpty()) {
            out.add(new Card.Gap(4));
            int n = crash.changes().changes().size();
            out.add(new Card.Row("changes", n == 1 ? tr("checkengine.crash.changes.one") : tr("checkengine.crash.changes.many", n),
                    changeCounts(crash.changes())));
        }
        // Other mods the answer suspects, each with its reason: never one the lines above already name.
        for (CrashTranslator.Suspect s : crash.otherSuspects(v.names())) {
            out.add(new Card.Gap(5));
            out.add(new Card.Lamp(Card.LampKind.OFF, tr("checkengine.confidence.maybe") + ": ", Kit.MUTED,
                    v.names().text(s.id(), List.of(s.id()), false), Kit.TEXT,
                    s.reason() == null ? "" : ", " + crash.reason(s, v.names()) + ".", Kit.MUTED));
        }
        if (v.slim()) {
            out.add(new Card.Gap(5));
            out.add(new Card.Divider());
            out.add(new Card.Gap(4));
            out.add(new Card.Heading(tr("checkengine.crash.other_helper")));
            out.add(new Card.Para(tr("checkengine.crash.other_helper.note"), Kit.MUTED));
        }
        if (v.locked() != null) {
            out.add(new Card.Gap(5));
            out.add(new Card.Para(v.locked(), Kit.MUTED));
        }
        return out;
    }

    /** "remove Demo Machines or send..." -> "remove it or send...": the mod is already named in the same sentence (2026-12-01). */
    private static String itNotName(String fix, String name, String id) {
        if (fix == null) return null;
        for (String n : new String[] {name, id}) {
            if (n != null) fix = fix.replace("remove " + n + " or send", "remove it or send");
        }
        return fix;
    }

    /** The change that touched the blamed mod (added or updated since the modpack last worked), or null. */
    private static Changes.Change changeOf(LastCrash crash) {
        String head = crash.headline();
        if (head == null || crash.changes() == null) return null;
        for (Changes.Change c : crash.changes().changes()) {
            if (head.equals(c.id()) && (c.type() == Changes.Type.ADDED || c.type() == Changes.Type.UPDATED)) return c;
        }
        return null;
    }

    /** "1 new, 2 updated": the row's quiet summary. */
    private static String changeCounts(Changes changes) {
        int added = 0, updated = 0, back = 0, removed = 0, configs = 0;
        for (Changes.Change c : changes.changes()) {
            switch (c.type()) {
                case ADDED -> added++;
                case UPDATED -> {
                    if (c.downgrade()) back++; // "went back a version", like the update screen (2026-12-02)
                    else updated++;
                }
                case REMOVED -> removed++;
                default -> configs++;
            }
        }
        List<String> parts = new ArrayList<>();
        if (added > 0) parts.add(tr("checkengine.changes.new", added));
        if (updated > 0) parts.add(tr("checkengine.changes.updated", updated));
        if (back > 0) parts.add(tr("checkengine.changes.went_back", back));
        if (removed > 0) parts.add(tr("checkengine.changes.removed", removed));
        if (configs > 0) parts.add(configs == 1 ? tr("checkengine.changes.config") : tr("checkengine.changes.configs", configs));
        return String.join(", ", parts);
    }

    /**
     * Crash lines: the crash's own words (the mod at fault in amber), then the rows that open or make things. With
     * another crash helper mod installed there are no crash lines and no Copy for help: it already has both.
     */
    private static List<Block> lines(LastCrash crash, View v, boolean copyDropped) {
        List<Block> out = new ArrayList<>();
        boolean any = false;
        if (!v.slim() && !crash.keyLines().isEmpty()) {
            out.add(new Card.Heading(tr("checkengine.crash.lines.from_report")));
            for (var k : crash.keyLines()) out.add(new Card.Para(k.text(), k.culprit() ? Kit.AMBER : Kit.MUTED));
            any = true;
        }
        List<Finding> others = crash.others(v.names());
        if (!others.isEmpty()) { // with another crash helper too: it doesn't list these
            if (any) out.add(new Card.Gap(4));
            out.add(new Card.Heading(tr("checkengine.crash.lines.also")));
            for (Finding f : others) out.add(new Card.Para("- " + f.title(), Kit.TEXT));
            any = true;
        }
        if (!any) out.add(new Card.Para(tr(v.slim() ? "checkengine.crash.other_helper.logs" : "checkengine.crash.lines.none"), Kit.MUTED));
        out.add(new Card.Gap(5));
        // First the rows that make a copy with names removed, and the line that says so, right under them.
        out.add(new Card.Row("log", tr("checkengine.crash.open_log"), tr("checkengine.crash.open_log.summary")));
        out.add(new Card.Gap(2));
        out.add(new Card.Row("helpfile", tr("checkengine.crash.help"), tr("checkengine.crash.help.summary")));
        // the bar had no room for it (a narrow window, or a longer language): it moves in here
        if (copyDropped) {
            out.add(new Card.Gap(2));
            out.add(new Card.Row("copy", tr("checkengine.crash.copy"), null));
        }
        out.add(new Card.Gap(3));
        out.add(new Card.Para(tr("checkengine.crash.privacy"), Kit.MUTED));
        out.add(new Card.Gap(5));
        // Then the rows that line is NOT about. The crash report opens as the game wrote it, with nothing removed:
        // its grey words say so and are never left out.
        out.add(new Card.Row("report", tr("checkengine.crash.open_crash"), tr("checkengine.crash.open_crash.summary")).keepingSummary());
        out.add(new Card.Gap(2));
        // Check Engine has no Discord: wrong answers go to its issues page (opens in the browser, sends nothing).
        out.add(new Card.Row("issue", tr("checkengine.crash.report_wrong"), tr("checkengine.crash.report_wrong.summary")));
        return out;
    }

    // ---- side pages: the same card without tabs ----

    private static Card.Button button(String id, String key) {
        return new Card.Button(id, tr(key));
    }

    /** "?": what this screen is, in plain words. */
    private static Screen help(Screen back) {
        List<Block> body = new ArrayList<>();
        // lines 3 and 4 are Go back and Find the Bad Mod: in a launcher without them, one line instead (0.31)
        String locked = checkengine.core.scan.Launcher.lockedLine();
        for (int i = 1; i <= 5; i++) {
            if (locked != null && i == 4) continue;
            if (i > 1) body.add(new Card.Gap(4));
            body.add(new Card.Para(locked != null && i == 3 ? locked : tr("checkengine.crash.help." + i), i == 1 ? Kit.TEXT : Kit.MUTED));
        }
        return page(Kit.Icon.QUESTION, tr("checkengine.crash.help.name"), tr("checkengine.crash.help.sub"), Kit.MUTED, body,
                List.of(), false, List.of(button("close", "checkengine.screen.done")), () -> Minecraft.getInstance().setScreen(back))
                .on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    /** What changed since the modpack last worked, when there is nothing to go back to. */
    private static Screen changed(Screen back, LastCrash crash) {
        List<Block> body = new ArrayList<>();
        body.add(new Card.Para(crash.changes().onScreen(), Kit.TEXT));
        return page(Kit.Icon.AMBER_LAMP, tr("checkengine.crash.changed.name"), tr("checkengine.crash.changed.since"), Kit.MUTED,
                body, List.of(), false, List.of(button("close", "checkengine.screen.done")),
                () -> Minecraft.getInstance().setScreen(back)).on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    /** "Copy for help": the message goes on the clipboard, and the screen shows exactly what was copied. */
    private static void copyForHelp(Screen back, LastCrash crash) {
        String text = CrashHelp.message(crash, BootCheck.get(), Minecraft.getInstance().getUser().getName(),
                BootCheck.outputFolder());
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        Minecraft.getInstance().setScreen(copied(back, text));
    }

    /** Shows exactly what went on the clipboard. */
    static Screen copied(Screen back, String text) {
        List<Block> body = new ArrayList<>();
        body.add(new Card.Para(tr("checkengine.copied.how"), Kit.TEXT));
        body.add(new Card.Gap(1));
        body.add(new Card.Para(tr("checkengine.copied.privacy"), Kit.MUTED));
        body.add(new Card.Gap(5));
        body.add(new Card.Divider());
        body.add(new Card.Gap(4));
        body.add(new Card.Heading(tr("checkengine.copied.what")));
        body.add(new Card.Para(text, Kit.MUTED));
        return page(Kit.Icon.GREEN_LAMP, tr("checkengine.copied.name"), tr("checkengine.copied.sub"), Kit.GREEN, body, List.of(),
                false, List.of(button("close", "checkengine.screen.done")), () -> Minecraft.getInstance().setScreen(back))
                .on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    /** "Rescue world": what happens, what it costs, then back up and switch the setting on. */
    private static Screen rescue(Screen back, java.util.function.Supplier<Screen> next, LastCrash crash, Path world) {
        String name = world.getFileName().toString();
        List<Block> body = new ArrayList<>();
        body.add(new Card.Heading(tr("checkengine.rescue.what_happens")));
        body.add(new Card.Para(tr("checkengine.rescue.step1", name), Kit.TEXT));
        body.add(new Card.Para(tr("checkengine.rescue.step2", checkengine.core.crash.WorldRescue.what(crash.main())), Kit.TEXT));
        body.add(new Card.Para(tr("checkengine.rescue.step3"), Kit.TEXT));
        body.add(new Card.Gap(5));
        body.add(new Card.Divider());
        body.add(new Card.Gap(4));
        body.add(new Card.Heading(tr("checkengine.rescue.good_to_know")));
        body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.rescue.gone"), Kit.TEXT));
        body.add(new Card.Gap(3));
        body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.rescue.also"), Kit.TEXT));
        body.add(new Card.Gap(3));
        body.add(new Card.Lamp(Card.LampKind.WARNING, tr("checkengine.rescue.only_this"), Kit.TEXT));
        return page(Kit.Icon.AMBER_LAMP, tr("checkengine.crash.rescue").toUpperCase(Locale.ROOT), tr("checkengine.rescue.sub", name),
                Kit.MUTED, body, List.of(button("start", "checkengine.rescue.start")), true,
                List.of(button("close", "checkengine.screen.cancel")), () -> Minecraft.getInstance().setScreen(back))
                .on("close", () -> Minecraft.getInstance().setScreen(back))
                .on("start", () -> {
                    Minecraft.getInstance().setScreen(working());
                    Thread t = new Thread(() -> {
                        String text;
                        boolean ok;
                        try {
                            Path backup = checkengine.core.crash.WorldRescue.start(
                                    FMLPaths.GAMEDIR.get(), BootCheck.outputFolder(), world);
                            text = tr("checkengine.rescue.ready", backup.getFileName(), name);
                            ok = true;
                        } catch (IOException | RuntimeException e) {
                            CheckEngine.LOGGER.warn("Check Engine: world rescue failed", e);
                            text = tr("checkengine.rescue.failed", checkengine.core.ui.Problem.say(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "rescue world", e));
                            ok = false;
                        }
                        String msg = text;
                        boolean done = ok;
                        Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(page(
                                done ? Kit.Icon.GREEN_LAMP : Kit.Icon.RED_LAMP,
                                tr(done ? "checkengine.rescue.ready.name" : "checkengine.rescue.failed.name"),
                                tr(done ? "checkengine.rescue.ready.sub" : "checkengine.rescue.failed.sub"), done ? Kit.GREEN : Kit.RED,
                                List.of(new Card.Para(msg, Kit.TEXT)), List.of(), false,
                                List.of(button("close", "checkengine.screen.continue")),
                                () -> Minecraft.getInstance().setScreen(next.get()))
                                .on("close", () -> Minecraft.getInstance().setScreen(next.get()))));
                    }, "Check Engine world rescue");
                    t.setDaemon(true);
                    t.start();
                });
    }

    private static Screen working() {
        return page(Kit.Icon.AMBER_LAMP, tr("checkengine.rescue.working.name"), tr("checkengine.rescue.working.sub"), Kit.AMBER,
                List.of(new Card.Para(tr("checkengine.rescue.working"), Kit.TEXT)), List.of(), false, List.of(), () -> { });
    }

    /** From the Modpack Health Go back tab: no crash answer, so the modpack maker's default decides the copper choice. */
    static Screen goBack(Screen back, GoBack.Plan plan) {
        return goBack(back, plan, false);
    }

    /**
     * "Go back to when it worked?": everything that changes in player words, then Go back or Cancel.
     *
     * @param blamedModChanged the crash's answer blames a mod added or updated since it last worked: Mods only is copper
     */
    static Screen goBack(Screen back, GoBack.Plan plan, boolean blamedModChanged) {
        Path game = FMLPaths.GAMEDIR.get();
        List<Block> body = new ArrayList<>();
        if (checkengine.core.strip.StripMine.lockedByCurseForge(game)) {
            body.add(new Card.Lamp(Card.LampKind.CRASHED, tr("checkengine.goback.unlock"), Kit.RED));
            body.add(new Card.Gap(2));
            body.add(new Card.Para(checkengine.core.strip.StripMine.UNLOCK_STEPS, Kit.TEXT));
            body.add(new Card.Gap(5));
            body.add(new Card.Divider());
            body.add(new Card.Gap(4));
        }
        // worlds opened since it last worked hold blocks of the mods that would go: said first, and loudly (0.30)
        List<String> worlds = plan.hasMods() ? checkengine.core.scan.WorldsSince.lastGood(game, BootCheck.outputFolder()) : List.of();
        if (!worlds.isEmpty()) {
            body.add(new Card.Lamp(Card.LampKind.CRASHED, checkengine.core.intercept.LaunchIntercept.worldsPlayed(worlds), Kit.RED,
                    "\n" + checkengine.core.text.Lang.get("window.goback.worlds.why") + "\n"
                            + checkengine.core.text.Lang.get("window.goback.worlds.copy"), Kit.TEXT));
            body.add(new Card.Gap(5));
            body.add(new Card.Divider());
            body.add(new Card.Gap(4));
        }
        if (worlds.isEmpty() && plan.hasMods()) { // quiet by date is no "safe": one calm line (0.31.2)
            body.add(new Card.Lamp(Card.LampKind.WARNING, checkengine.core.text.Lang.get("window.goback.worlds.calm"), Kit.TEXT));
            body.add(new Card.Gap(5));
            body.add(new Card.Divider());
            body.add(new Card.Gap(4));
        }
        body.add(new Card.Heading(tr("checkengine.goback.what_changes")));
        body.add(new Card.Para(plan.summary() + ".", Kit.TEXT));
        // Both mods and configs changed: the player picks, so a line about configs stands under that choice (0.31.4)
        boolean choice = plan.hasMods() && !plan.configs().isEmpty();
        List<String> changes = plan.lines().stream().filter(l -> !l.contains("can't put it back"))
                .filter(l -> !choice || !GoBack.aboutConfigs(l)).toList();
        for (String l : changes.stream().limit(10).toList()) body.add(new Card.Para(checkengine.core.ui.ModLine.parts("- ", l, Kit.MUTED, Kit.NAME)));
        if (changes.size() > 10) body.add(new Card.Para(tr("checkengine.goback.more", changes.size() - 10), Kit.MUTED));
        if (!plan.notKept().isEmpty() || plan.note() != null) {
            body.add(new Card.Gap(5));
            body.add(new Card.Divider());
            body.add(new Card.Gap(4));
            body.add(new Card.Heading(tr("checkengine.goback.stays")));
            for (String n : plan.notKept().stream().limit(5).toList()) body.add(new Card.Para(tr("checkengine.goback.not_kept", n), Kit.TEXT));
            if (plan.notKept().size() > 5) body.add(new Card.Para(tr("checkengine.goback.more", plan.notKept().size() - 5), Kit.MUTED));
            if (plan.note() != null) body.add(new Card.Para(plan.note(), Kit.MUTED));
        }
        body.add(new Card.Gap(5));
        body.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.goback.safe"), Kit.TEXT));
        List<Card.Button> left = new ArrayList<>();
        if (choice) {
            // first and copper: the modpack maker's setting, else Mods only when the blamed mod changed (PackInfo.goBackConfigsFirst)
            boolean configsFirst = checkengine.core.scan.PackInfo.goBackConfigsFirst(game, blamedModChanged);
            Card.Button all = button("all", "checkengine.goback.both"), mods = button("mods", "checkengine.goback.mods_only");
            left.add(configsFirst ? all : mods);
            left.add(configsFirst ? mods : all);
            body.add(new Card.Gap(3));
            body.add(new Card.Para(tr("checkengine.goback.both.note"), Kit.MUTED));
            List<String> configLines = plan.lines().stream().filter(GoBack::aboutConfigs).toList();
            for (String l : configLines.stream().limit(6).toList()) body.add(new Card.Para("- " + l, Kit.MUTED));
            if (configLines.size() > 6) body.add(new Card.Para(tr("checkengine.goback.more", configLines.size() - 6), Kit.MUTED));
            body.add(new Card.Para(tr("checkengine.goback.mods_only.note"), Kit.MUTED));
        } else {
            left.add(button("all", "checkengine.crash.go_back"));
        }
        String sub = plan.lastWorkedShort() == null ? tr("checkengine.goback.sub") : tr("checkengine.goback.last_worked", plan.lastWorkedShort());
        return page(Kit.Icon.AMBER_LAMP, tr("checkengine.goback.name"), sub, Kit.MUTED, body, left, true,
                List.of(button("close", "checkengine.screen.cancel")), () -> Minecraft.getInstance().setScreen(back))
                .on("close", () -> Minecraft.getInstance().setScreen(back))
                .on("all", () -> applyGoBack(plan, game, true))
                .on("mods", () -> applyGoBack(plan, game, false));
    }

    /**
     * Goes back. The game is running, so configs go back at the next start (mods save theirs as the game closes); the
     * mods go now.
     */
    private static void applyGoBack(GoBack.Plan plan, Path game, boolean configs) {
        String text;
        boolean ok;
        try {
            List<String> locked = GoBack.apply(game, BootCheck.outputFolder(), plan, configs, true);
            // NeoForge 26.1 holds the jars open until the game exits: rename those on the way out, unless Put it
            // back undid this before the game closed.
            Path ce = BootCheck.outputFolder();
            if (!locked.isEmpty()) Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (GoBack.done(ce)) checkengine.core.strip.StripMine.switchOff(game.resolve("mods"), locked);
            }));
            text = tr("checkengine.goback.done.restart")
                    + (configs && !plan.configs().isEmpty() ? " " + tr("checkengine.goback.done.configs") : "");
            ok = true;
        } catch (IOException | RuntimeException e) {
            CheckEngine.LOGGER.warn("Check Engine: couldn't go back", e);
            text = tr("checkengine.goback.failed", checkengine.core.ui.Problem.say(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "go back", e));
            ok = false;
        }
        checkengine.core.strip.GoBackPlans.refresh(game, BootCheck.outputFolder());
        Minecraft.getInstance().setScreen(wentBack(ok, text));
    }

    /** After Go back: quit to load it, or put it all back. */
    private static Screen wentBack(boolean ok, String text) {
        List<Block> body = new ArrayList<>();
        body.add(new Card.Para(text, Kit.TEXT));
        if (ok) {
            body.add(new Card.Gap(1));
            body.add(new Card.Para(tr("checkengine.goback.done.curseforge"), Kit.MUTED));
        }
        body.add(new Card.Gap(4));
        body.add(new Card.Para(tr("checkengine.goback.put_back.note"), Kit.MUTED));
        body.add(new Card.Para(tr("checkengine.goback.later"), Kit.MUTED));
        return page(ok ? Kit.Icon.GREEN_LAMP : Kit.Icon.RED_LAMP, tr(ok ? "checkengine.goback.done.name" : "checkengine.goback.failed.name"),
                tr(ok ? "checkengine.goback.done.sub" : "checkengine.goback.failed.sub"), ok ? Kit.GREEN : Kit.RED, body,
                List.of(button("quit", "checkengine.screen.quit"), button("putback", "checkengine.goback.put_back")), ok, List.of(),
                () -> Minecraft.getInstance().stop())
                .on("quit", () -> Minecraft.getInstance().stop())
                .on("putback", () -> {
                    List<Block> said = new ArrayList<>();
                    boolean putOk = true;
                    boolean all = true;
                    try {
                        GoBack.PutBackResult back = GoBack.putBackNow(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder(), true);
                        checkengine.core.strip.GoBackPlans.refresh(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder());
                        said.addAll(WarningsScreen.putBackSaid(back, tr("checkengine.putback.done")));
                        all = back.complete();
                    } catch (IOException | RuntimeException e) {
                        CheckEngine.LOGGER.warn("Check Engine: couldn't put it back", e);
                        said.add(new Card.Para(tr("checkengine.putback.failed", checkengine.core.ui.Problem.say(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("checkengine"), "put it back", e)), Kit.TEXT));
                        putOk = false;
                    }
                    said.add(new Card.Gap(1));
                    said.add(new Card.Para(tr("checkengine.putback.restart"), Kit.MUTED));
                    Minecraft.getInstance().setScreen(page(!putOk ? Kit.Icon.RED_LAMP : all ? Kit.Icon.GREEN_LAMP : Kit.Icon.AMBER_LAMP, tr("checkengine.putback.name"),
                            tr(all ? "checkengine.putback.sub" : "checkengine.putback.partly.sub"), !putOk ? Kit.RED : all ? Kit.GREEN : Kit.AMBER,
                            said,
                            List.of(button("quit", "checkengine.screen.quit")), true, List.of(),
                            () -> Minecraft.getInstance().stop()).on("quit", () -> Minecraft.getInstance().stop()));
                });
    }

    // ---- things the Crash lines rows do ----

    /**
     * Opens the game log from the session that crashed, as a copy with names removed. If no log is left, a copy of
     * the crash report with names removed: this row never opens an original file.
     */
    private static void openLog(LastCrash crash) {
        // latest.log is already this launch's log: find the one from the session that crashed
        Thread t = new Thread(() -> {
            Path log;
            try {
                log = CrashDoctor.saveLog(FMLPaths.GAMEDIR.get(), crash, BootCheck.outputFolder(),
                        Minecraft.getInstance().getUser().getName());
            } catch (IOException | RuntimeException e) {
                CheckEngine.LOGGER.warn("Check Engine: couldn't save the crash's game log", e);
                log = null;
            }
            if (log == null) {
                try {
                    log = CrashDoctor.saveReportCopy(crash, BootCheck.outputFolder(), Minecraft.getInstance().getUser().getName());
                } catch (IOException | RuntimeException e) {
                    CheckEngine.LOGGER.warn("Check Engine: couldn't save a copy of the crash report", e);
                    return; // nothing opens: better than an original with names in it under this row
                }
            }
            Path open = log;
            Minecraft.getInstance().execute(() -> Util.getPlatform().openFile(open.toFile()));
        }, "Check Engine crash log");
        t.setDaemon(true);
        t.start();
    }

    /** Makes one zip to send when asking for help, then opens its folder. */
    private static void makeHelpFile() {
        // In the background: reading a big modpack's logs takes a few seconds, the screen shouldn't freeze
        Thread t = new Thread(() -> {
            try {
                HelpBundle.create(FMLPaths.GAMEDIR.get(), BootCheck.get(), Minecraft.getInstance().getUser().getName());
                Minecraft.getInstance().execute(() ->
                        Util.getPlatform().openFile(BootCheck.outputFolder().toFile()));
            } catch (IOException | RuntimeException e) {
                CheckEngine.LOGGER.warn("Check Engine: couldn't make the help file", e);
            }
        }, "Check Engine help file");
        t.setDaemon(true);
        t.start();
    }

    private static String tr(String key, Object... args) {
        // the game only takes words and numbers here: a file name or a missing error message becomes words first
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
