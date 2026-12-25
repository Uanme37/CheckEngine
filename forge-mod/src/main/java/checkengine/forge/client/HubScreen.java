package checkengine.forge.client;

import checkengine.forge.BootCheck;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashDoctor.LastCrash;
import checkengine.core.scan.LaunchHistory;
import checkengine.core.scan.ModNames;
import checkengine.core.scan.ModRows;
import checkengine.core.scan.Report;
import checkengine.core.scan.StartupTimes;
import checkengine.core.scan.WarningLog;
import checkengine.core.strip.GoBack;
import checkengine.core.ui.SortableList;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Card.Block;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.CardScreen;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * MODPACK HEALTH, opened from Check Engine's title screen button. Tabs: Health (start time, the last launches, what
 * changed, open warnings), Mods (every mod with its blocks, items and size), Go back, Warnings (still there or fixed)
 * and, when a crash is on record, Last crash (opens Crash Help again). One bottom bar, "?" top right, no copper:
 * nothing here is a recommended action.
 */
final class HubScreen {
    /** Rows shown before the list asks for a search. */
    private static final int MAX_ROWS = 120;
    private static final int HEALTH = 0, MODS = 1, GO_BACK = 2, WARNINGS = 3, LAST_CRASH = 4;
    /** Open warnings shown on the Health tab before one row leads to the rest. */
    private static final int WARNINGS_ON_HEALTH = 2;

    private HubScreen() {}

    /** Everything the screen shows, read once when it opens (files and the mod list: not on every scroll). */
    private record Data(StartupTimes.Data start, List<LaunchHistory.Launch> launches, LaunchHistory.Slower slower,
                        GoBack.Plan plan, boolean planWorking, String undo, List<WarningLog.Entry> warnings,
                        LastCrash crash, boolean crashedSince, boolean crashFineSince, SortableList<ModRows> mods, boolean scanned, int modCount,
                        ModNames names, String modpack, checkengine.core.scan.TitleButtonState state,
                        java.util.Set<String> hidden, boolean newSinceGoBack,
                        checkengine.core.crash.NoReportStop.Shown stop,
                        checkengine.core.crash.StoppedSuddenly.Stop sudden,
                        List<checkengine.core.crash.StoppedSuddenly.Stop> stops,
                        List<checkengine.core.scan.StartLog.Box> lamps) {
        /** Still there and not hidden with Don't show again: what the Health tab and the tab's number count. */
        List<WarningLog.Entry> openWarnings() {
            return warnings.stream().filter(e -> e.stillThere() && !hidden.contains(e.key())).toList();
        }

        long open() {
            return openWarnings().size();
        }

        boolean canGoBack() {
            // after a Go back: only when something new changed since (the plan still sees what that one undoes)
            return plan != null && !plan.isEmpty() && newSinceGoBack && checkengine.core.scan.Launcher.jarsAllowed();
        }
    }

    static Screen open(Screen back) {
        Data d = load(FMLPaths.GAMEDIR.get(), BootCheck.outputFolder());
        CardScreen[] self = new CardScreen[1];
        CardScreen screen = new CardScreen(tr("checkengine.health.name"),
                (tab, dropped) -> spec(d, tab, self[0] == null ? "" : self[0].query()),
                () -> Minecraft.getInstance().setScreen(back));
        self[0] = screen;
        screen.on("close", () -> Minecraft.getInstance().setScreen(back));
        screen.on("help", () -> Minecraft.getInstance().setScreen(help(screen)));
        screen.on("settings", () -> Minecraft.getInstance().setScreen(WarningsScreen.of(screen, true)));
        screen.on("changes", () -> screen.showTab(GO_BACK));
        screen.on("warnings", () -> screen.showTab(WARNINGS));
        for (int i = 0; i < WARNINGS_ON_HEALTH; i++) screen.on("warning:" + i, () -> screen.showTab(WARNINGS));
        screen.on("sort", () -> {
            List<String> names = d.mods().sortNames();
            d.mods().sort(names.get((names.indexOf(d.mods().sort()) + 1) % names.size()));
            screen.refresh();
        });
        screen.on("goback", () -> Minecraft.getInstance().setScreen(CrashDoctorScreen.goBack(screen, d.plan())));
        screen.on("putback", () -> Minecraft.getInstance().setScreen(WarningsScreen.putBack(screen, d.undo())));
        // (Put it back comes back to this screen when it is cancelled or done)
        screen.on("crash", () -> Minecraft.getInstance().setScreen(new CrashDoctorScreen(screen, d.crash())));
        // Don't show again, as on WARNINGS: hides the warnings still open here; the tab then shows them as hidden
        screen.on("hide", () -> {
            Report report = BootCheck.ready();
            if (report != null) {
                java.util.Set<String> openKeys = new java.util.HashSet<>();
                d.openWarnings().forEach(e -> openKeys.add(e.key()));
                checkengine.core.scan.Quiet.gotIt(BootCheck.outputFolder(), BootCheck.worthShowing(report).stream()
                        .filter(f -> openKeys.contains(f.key())).toList());
            }
            CardScreen again = (CardScreen) open(back);
            Minecraft.getInstance().setScreen(again);
            again.showTab(WARNINGS);
        });
        return screen;
    }

    private static Data load(Path game, Path ce) {
        List<LaunchHistory.Launch> launches = LaunchHistory.load(ce);
        Report report = BootCheck.ready(); // never waits: the list fills in once the check is done
        // No time per mod: building a mod (where most of its work happens) can't be timed per mod on NeoForge without
        // changing game code, and a number that points at the wrong mod is worse than none.
        List<ModRows> rows = report == null ? List.of() : ModRows.of(report.jars(), null,
                ModRows.byNamespace(BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString).toList()),
                ModRows.byNamespace(BuiltInRegistries.ITEM.keySet().stream().map(Object::toString).toList()),
                report.changes());
        SortableList<ModRows> list = new SortableList<>(rows, r -> r.name() + " " + r.id() + " " + r.tag());
        list.sortBy(tr("checkengine.health.sort.blocks"), Comparator.comparingInt(ModRows::blocksAndItems).reversed());
        list.sortBy(tr("checkengine.health.sort.size"), Comparator.comparingDouble(ModRows::mb).reversed());
        list.sortBy(tr("checkengine.health.sort.name"), Comparator.comparing(r -> r.name().toLowerCase(Locale.ROOT)));
        // Worked out in the background since the game started: reading every jar here would freeze the screen
        GoBack.Plan plan = checkengine.core.strip.GoBackPlans.now();
        LastCrash crash = BootCheck.on(checkengine.core.scan.Modules.Part.MECHANIC) ? CrashDoctor.latest(game, ce) : null; // the same latest crash as the header
        // read before the history, which it adds itself to the first time
        checkengine.core.crash.StoppedSuddenly.Stop sudden = BootCheck.on(checkengine.core.scan.Modules.Part.MECHANIC)
                ? checkengine.core.crash.StoppedSuddenly.forTab(game, ce) : null;
        return new Data(StartupTimes.load(ce), launches, LaunchHistory.slower(launches), plan,
                plan == null && checkengine.core.strip.GoBackPlans.working(), GoBack.done(ce) ? GoBack.undoSummary(ce) : null,
                WarningLog.entries(ce), crash, CrashDoctor.crashedSinceItWorked(game, ce), CrashDoctor.startedFineSince(ce, crash), list, report != null, rows.size(),
                // a mod that crashed the game and is gone now is called what the crash report calls it
                ModNames.of(report).rememberingNames(crash == null ? null : crash.reportNames()).remembering(report == null ? null : report.changes()).onScreen(), checkengine.core.scan.PackInfo.load(game).headlineName(),
                // the title screen button's own state: the header lamp is worked out from the same thing
                TitleButtons.state(false),
                report == null ? java.util.Set.of() : new java.util.HashSet<>(checkengine.core.scan.Quiet.hiddenKeys(ce,
                        BootCheck.worthShowing(report))),
                GoBack.newSince(ce, plan),
                // the launch before this one stopped while loading and left no crash report (0.27)
                BootCheck.on(checkengine.core.scan.Modules.Part.MECHANIC)
                        ? checkengine.core.crash.NoReportStop.forTab(game, ce, report == null ? null : report.jars()) : null,
                // the launch before this one stopped suddenly (0.28). Not part of stepping aside for another crash
                // helper: no crash report exists, so nothing else explains it.
                sudden, checkengine.core.crash.StoppedSuddenly.history(ce),
                checkengine.core.scan.StartLog.boxes(ce, launches, 10));
    }

    // ---- the screen ----

    private static Card.Spec spec(Data d, int tab, String query) {
        long open = d.open();
        // the one exception to the shared lamp: open warnings count here also with "Only show problems" on
        checkengine.core.scan.TitleButtonState st = d.state().forHealth((int) open);
        // The lamp is the title screen button's lamp (one rule, in TitleButtonState): red when a crash or a problem
        // waits, amber with open warnings (not hidden) or a clearly slower start, else green. The words under the
        // title take the same colour.
        checkengine.core.scan.TitleButtonState.Lamp lamp = st.lamp(d.crashedSince());
        boolean red = lamp == checkengine.core.scan.TitleButtonState.Lamp.RED;
        boolean amber = lamp == checkengine.core.scan.TitleButtonState.Lamp.AMBER;
        int shown = st.warnings(), problems = st.problems();
        // the words give the lamp's reason (TitleButtonState.says): a slower start is said, never "Started fine"
        String state = switch (st.says(d.crashedSince())) {
            case CRASHED -> checkengine.core.scan.StartLog.crashedLine(d.lamps(), checkengine.core.crash.CrashDoctor.latestCrashTime(FMLPaths.GAMEDIR.get()));
            case PROBLEMS -> problems == 1 ? tr("checkengine.health.state.problem") : tr("checkengine.health.state.problems", problems);
            case SLOWER -> tr("checkengine.health.state.slower");
            case WARNINGS -> shown == 1 ? tr("checkengine.health.state.warning") : tr("checkengine.health.state.warnings", shown);
            default -> tr("checkengine.health.state.fine");
        };
        Card.Header header = new Card.Header(red ? Kit.Icon.RED_LAMP : amber ? Kit.Icon.AMBER_LAMP : Kit.Icon.GREEN_LAMP,
                tr("checkengine.health.name"), state, red ? Kit.RED : amber ? Kit.AMBER : Kit.GREEN, d.modpack(),
                !d.scanned() ? null : d.modCount() == 1 ? tr("checkengine.health.mod") : tr("checkengine.health.mods", d.modCount()));
        // Only the open tab needs its body
        List<Card.Tab> tabs = new ArrayList<>();
        tabs.add(new Card.Tab(new Kit.TabLabel(tr("checkengine.health.tab.health")), tab == HEALTH ? health(d) : List.of()));
        tabs.add(new Card.Tab(new Kit.TabLabel(tr("checkengine.health.tab.mods")), tab == MODS ? mods(d, query) : List.of()));
        tabs.add(new Card.Tab(new Kit.TabLabel(tr("checkengine.crash.go_back")), tab == GO_BACK ? goBack(d) : List.of()));
        // the count is red when a problem is among them, as its lamp on the Health tab (0.31: it stayed amber)
        boolean problemOpen = d.openWarnings().stream().anyMatch(e -> e.severity() == checkengine.core.scan.Finding.Severity.ERROR);
        tabs.add(new Card.Tab(new Kit.TabLabel(tr("checkengine.warnings.name"), open > 0 ? Long.toString(open) : null,
                problemOpen ? Kit.RED : Kit.AMBER),
                tab == WARNINGS ? warnings(d) : List.of()));
        // Last crash only when there is one: an empty tab is one tab too many on a narrow screen
        if (d.crash() != null || d.stop() != null || d.sudden() != null) tabs.add(new Card.Tab(new Kit.TabLabel(tr("checkengine.health.tab.crash")),
                tab == LAST_CRASH ? lastCrash(d) : List.of()));
        List<Card.Button> left = new ArrayList<>();
        left.add(new Card.Button("settings", tr("checkengine.settings.name")));
        if (tab == GO_BACK && d.canGoBack()) left.add(new Card.Button("goback", tr("checkengine.crash.go_back")));
        if (tab == GO_BACK && d.undo() != null) left.add(new Card.Button("putback", tr("checkengine.goback.put_back")));
        if (tab == LAST_CRASH && d.crash() != null) left.add(new Card.Button("crash", tr("checkengine.health.open_crash")));
        if (tab == WARNINGS && d.open() > 0) left.add(new Card.Button("hide", tr("checkengine.warnings.hide")));
        return new Card.Spec(header, tabs, Math.min(tab, tabs.size() - 1), new Card.Bar(left, false,
                List.of(new Card.Button("close", tr("checkengine.screen.continue"))), null));
    }

    // ---- Health ----

    private static List<Block> health(Data d) {
        List<Block> out = new ArrayList<>();
        List<LaunchHistory.Launch> launches = d.launches();
        long usual = launches.isEmpty() ? -1 : LaunchHistory.usual(launches.subList(0, launches.size() - 1));
        StartupTimes.Data start = d.start();
        if (start == null) {
            out.add(new Card.Para(tr("checkengine.health.start.none"), Kit.MUTED));
        } else {
            out.add(new Card.Pair(tr("checkengine.health.start"), Kit.MUTED, usual > 0
                    ? tr("checkengine.health.start.last_usual", clock(start.totalMs()), clock(usual))
                    : tr("checkengine.health.start.last", clock(start.totalMs())), Kit.TEXT));
            out.add(new Card.Gap(2));
            // the bar is this start, the marker the usual one; a quarter of room so a slow start still fits
            long max = Math.max(start.totalMs(), usual) * 5 / 4;
            out.add(new Card.Meter((int) (start.totalMs() / 100), usual > 0 ? (int) (usual / 100) : -1, (int) (max / 100)));
            out.add(new Card.Gap(3));
            out.add(new Card.Para(StartupTimes.breakdown(start), Kit.MUTED));
            if (usual <= 0) out.add(new Card.Para(tr("checkengine.health.start.usual_later"), Kit.MUTED));
        }
        if (d.slower() != null) {
            out.add(new Card.Gap(3));
            out.add(new Card.Lamp(Card.LampKind.WARNING, d.slower().text(), Kit.TEXT));
        }
        if (!d.lamps().isEmpty()) {
            out.add(new Card.Gap(4));
            out.add(new Card.Divider());
            out.add(new Card.Gap(4));
            // one lamp per start, oldest first: amber for one clearly slower than usual, a red X for one that crashed
            // (0.30). With no crash among them they are all good starts, and the row says so.
            List<Card.LampKind> lamps = new ArrayList<>();
            List<String> tips = new ArrayList<>();
            for (checkengine.core.scan.StartLog.Box box : d.lamps()) {
                tips.add(box.tip());
                lamps.add(switch (box.lamp()) {
                    case CRASHED -> Card.LampKind.CRASHED;
                    case SLOWER -> Card.LampKind.WARNING;
                    case WORKED -> Card.LampKind.WORKED;
                });
            }
            out.add(new Card.Lamps(lamps.contains(Card.LampKind.CRASHED) ? tr("checkengine.health.starts", lamps.size())
                    : lamps.size() == 1 ? tr("checkengine.health.launch") : tr("checkengine.health.launches", lamps.size()), lamps, tips));
        }
        // The game stopped suddenly (0.28): one line per stop on record, newest first. They stay.
        if (!d.stops().isEmpty()) {
            out.add(new Card.Gap(4));
            for (int i = d.stops().size() - 1; i >= Math.max(0, d.stops().size() - 3); i--) {
                out.add(new Card.Lamp(Card.LampKind.WARNING, checkengine.core.intercept.LaunchIntercept.suddenRow(d.stops().get(i)), Kit.MUTED));
            }
        }
        // What changed since the modpack last worked: one row that opens the Go back tab.
        if (d.canGoBack()) {
            GoBack.Plan p = d.plan();
            int updated = (int) p.restore().stream().filter(r -> r.newJar() != null).count();
            int removed = p.restore().size() - updated, added = p.turnOff().size(), configs = p.configs().size();
            int n = added + updated + removed + configs;
            List<String> parts = new ArrayList<>();
            if (added > 0) parts.add(tr("checkengine.changes.new", added));
            if (updated > 0) parts.add(tr("checkengine.changes.updated", updated));
            // only what Go back can bring back is counted here, so the row says so (the update screen counts every
            // removed mod, 0.28)
            if (removed > 0) parts.add(tr("checkengine.changes.bring_back", removed));
            if (configs > 0) parts.add(configs == 1 ? tr("checkengine.changes.config") : tr("checkengine.changes.configs", configs));
            out.add(new Card.Gap(5));
            out.add(new Card.Row("changes", n == 1 ? tr("checkengine.crash.changes.one") : tr("checkengine.crash.changes.many", n),
                    String.join(", ", parts)));
        }
        // Warnings that are still there: each opens the Warnings tab.
        List<WarningLog.Entry> open = d.openWarnings();
        for (int i = 0; i < Math.min(WARNINGS_ON_HEALTH, open.size()); i++) {
            WarningLog.Entry e = open.get(i);
            out.add(new Card.Gap(5));
            // a problem that stops a mod loading keeps the red lamp it has on Problems found (0.30 round)
            out.add(new Card.LampRow("warning:" + i, checkengine.core.ui.HealthLamp.of(e.severity()), d.names().title(e.title()), Kit.TEXT,
                    "\n" + tr("checkengine.health.warning.since", date(e.firstSeen())), Kit.MUTED));
        }
        if (open.size() > WARNINGS_ON_HEALTH) {
            out.add(new Card.Gap(4));
            out.add(new Card.Row("warnings", tr("checkengine.health.warnings.all", open.size()), null));
        }
        return out;
    }

    // ---- Mods ----

    private static List<Block> mods(Data d, String query) {
        SortableList<ModRows> list = d.mods();
        list.query(query);
        List<Block> out = new ArrayList<>();
        out.add(new Card.Search("search", query, tr("checkengine.health.mods.search")));
        out.add(new Card.Gap(2));
        out.add(new Card.Row("sort", tr("checkengine.health.mods.sorted", list.sort()), tr("checkengine.health.mods.sort_change")));
        out.add(new Card.Gap(4));
        List<ModRows> view = list.view();
        if (view.isEmpty()) {
            out.add(new Card.Para(tr(list.size() > 0 ? "checkengine.health.mods.no_match"
                    : d.scanned() ? "checkengine.health.mods.none" : "checkengine.health.mods.not_ready"), Kit.MUTED));
        }
        if (!view.isEmpty()) {
            // names left, blocks + items and file size in columns that line up at the right
            List<Card.TableRow> rows = new ArrayList<>();
            view.stream().limit(MAX_ROWS).forEach(r -> rows.add(new Card.TableRow(r.name(), r.tag().isEmpty() ? null : r.tag(),
                    List.of(Integer.toString(r.blocksAndItems()),
                            r.mb() < 0.1 ? "<0.1 MB" : String.format(Locale.ROOT, "%.1f MB", r.mb())))));
            out.add(new Card.Table(List.of(tr("checkengine.health.sort.blocks"), tr("checkengine.health.sort.size")), rows));
        }
        if (view.size() > MAX_ROWS) out.add(new Card.Para(tr("checkengine.health.mods.more", view.size() - MAX_ROWS), Kit.MUTED));
        return out;
    }

    // ---- Go back ----

    private static List<Block> goBack(Data d) {
        List<Block> out = new ArrayList<>();
        // a launcher Check Engine may not switch mods in: one line instead of Go back (0.31)
        String locked = checkengine.core.scan.Launcher.lockedLine();
        if (locked != null) {
            out.add(new Card.Para(locked, Kit.MUTED));
            // undoing what Check Engine changed earlier is always offered, with one line saying so
            if (d.undo() != null) {
                out.add(new Card.Gap(5));
                out.add(new Card.Divider());
                out.add(new Card.Gap(4));
                out.add(new Card.Para(tr("checkengine.health.goback.went_back", d.undo()), Kit.TEXT));
                out.add(new Card.Para(checkengine.core.scan.Launcher.undoLine(), Kit.MUTED));
            }
            return out;
        }
        GoBack.Plan plan = d.plan();
        if (d.planWorking()) {
            out.add(new Card.Para(tr("checkengine.health.goback.checking"), Kit.MUTED));
        } else if (d.canGoBack()) {
            out.add(new Card.Heading(plan.lastWorkedShort() == null ? tr("checkengine.goback.what_changes")
                    : tr("checkengine.goback.last_worked", plan.lastWorkedShort())));
            out.add(new Card.Para(plan.summary() + ".", Kit.TEXT));
            plan.lines().stream().limit(10).forEach(l -> out.add(new Card.Para(checkengine.core.ui.ModLine.parts("- ", l, Kit.MUTED, Kit.NAME))));
            if (plan.lines().size() > 10) out.add(new Card.Para(tr("checkengine.goback.more", plan.lines().size() - 10), Kit.MUTED));
            out.add(new Card.Gap(5));
            out.add(new Card.Lamp(Card.LampKind.WORKED, tr("checkengine.health.goback.safe"), Kit.TEXT));
        } else if (d.undo() == null) {
            // right after Go back the line below says what happened: "nothing changed" next to Put it back read odd
            out.add(new Card.Para(tr("checkengine.health.goback.nothing"), Kit.MUTED));
        }
        // why old versions can't come back here (Prism Launcher, or a drive without links): one line (0.30)
        if (plan != null && plan.note() != null && !d.planWorking()) {
            out.add(new Card.Gap(3));
            out.add(new Card.Para(plan.note(), Kit.MUTED));
        }
        // config files a mod writes back in every launch are no changes: one line, folded to a number (0.30)
        if (plan != null && !plan.rewritten().isEmpty()) {
            out.add(new Card.Gap(3));
            int n = plan.rewritten().size();
            out.add(new Card.Para(n == 1 ? tr("checkengine.health.rewritten.one") : tr("checkengine.health.rewritten.many", n), Kit.MUTED));
        }
        if (d.undo() != null) {
            if (!out.isEmpty()) {
                out.add(new Card.Gap(5));
                out.add(new Card.Divider());
                out.add(new Card.Gap(4));
            }
            out.add(new Card.Para(tr("checkengine.health.goback.went_back", d.undo()), Kit.TEXT));
        }
        return out;
    }

    // ---- Warnings ----

    private static List<Block> warnings(Data d) {
        List<Block> out = new ArrayList<>();
        if (d.warnings().isEmpty()) {
            out.add(new Card.Para(tr("checkengine.health.warnings.none"), Kit.MUTED));
            return out;
        }
        // Names instead of IDs, for reading only: the log keeps the titles as they were saved
        boolean first = true;
        for (WarningLog.Entry e : d.warnings()) {
            if (!first) out.add(new Card.Gap(4));
            first = false;
            if (e.stillThere() && d.hidden().contains(e.key())) {
                // hidden with Don't show again: still there, but it no longer counts as open
                out.add(new Card.Lamp(Card.LampKind.OFF, d.names().title(e.title()), Kit.MUTED,
                        "\n" + tr("checkengine.health.warnings.hidden", date(e.firstSeen())), Kit.MUTED));
            } else if (e.stillThere()) {
                out.add(new Card.Lamp(checkengine.core.ui.HealthLamp.of(e.severity()), d.names().title(e.title()), Kit.TEXT,
                        "\n" + tr("checkengine.health.warnings.still", date(e.firstSeen())), Kit.MUTED));
            } else {
                out.add(new Card.Lamp(Card.LampKind.WORKED, d.names().title(e.title()), Kit.MUTED,
                        "\n" + tr("checkengine.health.warnings.fixed", date(e.fixedAt())), Kit.MUTED));
            }
        }
        out.add(new Card.Gap(5));
        out.add(new Card.Para(tr("checkengine.health.warnings.note"), Kit.MUTED));
        return out;
    }

    // ---- Last crash ----

    private static List<Block> lastCrash(Data d) {
        LastCrash crash = d.crash();
        List<Block> out = new ArrayList<>();
        checkengine.core.crash.NoReportStop.Shown stop = d.stop();
        if (stop != null) {
            // no crash report, so this is what that launch's log says: the mod that failed to load, never as the cause.
            out.add(new Card.Lamp(Card.LampKind.CRASHED, checkengine.core.intercept.LaunchIntercept.stopAnswer(stop.mod()).line(), Kit.TEXT,
                    "\n" + checkengine.core.intercept.LaunchIntercept.stopText(stop.mod(), stop.other())
                            + (stop.also().isEmpty() ? "" : "\n" + checkengine.core.intercept.LaunchIntercept.alsoText(stop.also()))
                            + "\n" + checkengine.core.text.Lang.get("window.stop.when", checkengine.core.ui.UiText.date(stop.when())), Kit.MUTED));
            out.add(new Card.Gap(4));
            out.add(new Card.Para(tr("checkengine.health.stop.note"), Kit.MUTED));
            if (crash == null) return out;
            out.add(new Card.Gap(8));
        }
        checkengine.core.crash.StoppedSuddenly.Stop sudden = d.sudden();
        if (sudden != null) {
            // no crash report and no reason in the log: where it had got to and when, nothing more
            StringBuilder more = new StringBuilder("\n").append(checkengine.core.intercept.LaunchIntercept.suddenText(sudden));
            if (sudden.frozeFirst()) more.append("\n").append(checkengine.core.intercept.LaunchIntercept.suddenAnswer().line());
            for (String line : checkengine.core.intercept.LaunchIntercept.suddenLines(sudden)) more.append("\n").append(line);
            out.add(new Card.Lamp(Card.LampKind.WARNING, checkengine.core.text.Lang.get("window.sudden.title"), Kit.TEXT, more.toString(), Kit.MUTED));
            out.add(new Card.Gap(4));
            out.add(new Card.Para(checkengine.core.text.Lang.get("window.sudden.note"), Kit.MUTED));
            // an older crash is still on record under it, said as an earlier game
            if (crash == null) return out;
            out.add(new Card.Gap(8));
        }
        // the blamed mod in blue, as on Crash Help (0.31: it was white)
        String head = crash.headline();
        String blamed = head == null ? null : d.names().text(head, List.of(head), false);
        out.add(new Card.Lamp(Card.LampKind.CRASHED, checkengine.core.ui.Answer.marked(checkengine.core.ui.Answer.sentence(crash.main(d.names()).title(), null), blamed), Kit.TEXT, // no mod ID on screen, like Crash Help (2026-12-02)
                "\n" + (d.crashFineSince() ? tr("checkengine.health.crash.since", checkengine.core.ui.UiText.date(crash.when()))
                        : checkengine.core.ui.UiText.date(crash.when())), Kit.MUTED)); // older than the last good start: said honestly (2026-12-01)
        out.add(new Card.Gap(4));
        out.add(new Card.Para(tr("checkengine.health.crash.note"), Kit.MUTED));
        return out;
    }

    /** "?": what this screen is, in plain words. */
    private static Screen help(Screen back) {
        List<Block> body = new ArrayList<>();
        // line 4 is Go back: in a launcher without it, one line instead (0.31)
        String locked = checkengine.core.scan.Launcher.lockedLine();
        for (int i = 1; i <= 5; i++) {
            if (i > 1) body.add(new Card.Gap(4));
            body.add(new Card.Para(locked != null && i == 4 ? locked : tr("checkengine.health.help." + i), i == 1 ? Kit.TEXT : Kit.MUTED));
        }
        return CardScreen.page(Kit.Icon.QUESTION, tr("checkengine.health.help.name"), tr("checkengine.health.help.sub"),
                Kit.MUTED, body, List.of(), false, List.of(new Card.Button("close", tr("checkengine.screen.done"))),
                () -> Minecraft.getInstance().setScreen(back)).on("close", () -> Minecraft.getInstance().setScreen(back));
    }

    // ---- words ----

    /** "2026-10-28T18:02" -> "28 Oct 18:02" */
    static String date(String when) {
        if (when == null) return "?";
        try {
            return LocalDateTime.parse(when).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH));
        } catch (RuntimeException e) {
            return when.replace('T', ' ');
        }
    }

    private static String clock(long ms) {
        return checkengine.core.scan.TitleButtonState.of(ms, false, 0, 0, false, false).time();
    }

    private static String tr(String key, Object... args) {
        for (int i = 0; i < args.length; i++) if (!(args[i] instanceof String) && !(args[i] instanceof Number)) args[i] = String.valueOf(args[i]);
        return Component.translatable(key, args).getString();
    }
}
