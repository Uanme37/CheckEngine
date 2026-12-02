package checkengine.client;

import checkengine.BootCheck;
import checkengine.CheckEngine;
import checkengine.core.scan.Finding;
import checkengine.core.scan.LaunchHistory;
import checkengine.core.scan.PackInfo;
import checkengine.core.scan.Quiet;
import checkengine.core.scan.Report;
import checkengine.core.scan.StartupTimes;
import checkengine.core.scan.TitleButtonState;
import checkengine.core.strip.StripMine;
import checkengine.core.ui.Placement;
import checkengine.ui.FadeButton;
import checkengine.ui.TitleButton;
import checkengine.ui.UanColors;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Check Engine's button on the title screen: the lamp, the last start time under it ("2:41", "4:06 ↑" when clearly
 * slower than usual) and "!" while something waits to be looked at. Opens the Pit Stop hub.
 */
public final class TitleButtons {
    /** The vanilla buttons to sit beside: Accessibility first, else Language (1.21+ names, then 1.20.1 names). */
    private static final List<String> ANCHORS = List.of("options.accessibility", "narrator.button.accessibility",
            "options.language", "narrator.button.language");
    private static FadeButton button;
    private static TitleButtonState state;
    /** A crash since the pack last worked: the lamp stays red until a launch works again. */
    private static boolean crashed;
    /**
     * A crash another crash mod catches while the title screen shows (the game carries on) must turn the button red:
     * once a second the crash-reports folder's date is read, and only when it changed is {@link #crashed} read again.
     */
    private static long crashedReadAt, crashStamp;
    /** Whether there was room for the start time beside the button. */
    private static boolean caption = true;
    /**
     * The vanilla button ours was placed beside, and where ours went: a menu mod (FancyMenu) marks the buttons it hides
     * only after the screen is built, so the first frames check once whether that button got hidden.
     */
    private static net.minecraft.client.gui.components.AbstractWidget anchor;
    private static int placedX, placedY, anchorX, anchorY, checks;
    /** Frames to watch for a menu mod hiding the anchor (a second or so). */
    private static final int CHECK_FRAMES = 60;

    private TitleButtons() {}

    /** On the title screen's init: adds the button, unless the player or pack maker hid it, or Misfire runs. */
    public static void init(Screen screen, List<?> widgets, Consumer<AbstractWidget> add, boolean crashUnseen) {
        // nothing kept from an earlier screen (no old widgets held on to)
        button = null;
        anchor = null;
        state = null;
        if (!(screen instanceof TitleScreen)) return;
        Path ce = BootCheck.outputFolder();
        if (!Quiet.titleButton(ce, ce.getParent()) || StripMine.running(ce) != null) return;
        state = state(crashUnseen);
        crashStamp = checkengine.core.crash.CrashDoctor.crashFolderStamp(ce.getParent());
        crashed = checkengine.core.crash.CrashDoctor.crashedSinceItWorked(ce.getParent(), ce);
        crashedReadAt = System.currentTimeMillis();
        // Placed once, when the screen is built (like Create's and Quark's buttons), so a menu mod's layout
        // (FancyMenu) can move or hide it afterwards and keep it that way.
        Placement.Box spot = spot(screen, widgets, ce.getParent());
        CheckEngine.LOGGER.info("Check Engine: title button ({}x{} screen): {}", screen.width, screen.height,
                TitleButton.note());
        if (spot == null) return;
        caption = TitleButton.caption();
        button = new FadeButton(spot.x(), spot.y(), TitleButton.SIZE, TitleButton.SIZE, Component.literal(""),
                b -> Minecraft.getInstance().setScreen(HubScreen.open(screen)));
        button.setTooltip(Tooltip.create(Component.literal(tooltip(state, crashed))));
        TitleButton.identify(button, "checkengine_title_button");
        anchor = TitleButton.anchor();
        if (anchor != null) {
            anchorX = anchor.getX();
            anchorY = anchor.getY();
        }
        placedX = spot.x();
        placedY = spot.y();
        checks = 0;
        add.accept(button);
    }

    /**
     * The pack maker's title_button_pos, else beside Accessibility when it shows on this screen. When a menu mod
     * (FancyMenu) hides the vanilla buttons, the bottom-left corner, right after the last corner button that shows.
     */
    private static Placement.Box spot(Screen screen, List<?> widgets, Path game) {
        String pos = PackInfo.titleButtonPos(game);
        if (!pos.equalsIgnoreCase("auto")) return TitleButton.corner(widgets, pos, screen.width, screen.height);
        Placement.Box spot = TitleButton.place(widgets, ANCHORS, screen.width, screen.height);
        return spot != null ? spot : TitleButton.corner(widgets, "bottom_left", screen.width, screen.height);
    }

    /** After the screen draws: the lamp, the start time and the "!" on top of the plain button. */
    public static void render(Screen screen, GuiGraphics g) {
        // Only ever on the title screen, only for our own button there, and not when a menu mod hid it
        if (!(screen instanceof TitleScreen) || button == null || state == null || !screen.children().contains(button)
                || !TitleButton.shown(button)) {
            return;
        }
        settle(screen);
        // The first title screen fades its buttons in: the lamp, time and "!" come with our button, not before it
        if (button.fade() < 0.5f) return;
        // a crash another crash mod caught (the game carried on) can land after the screen was built: one folder date a
        // second, the folder itself only when that date changed
        if (System.currentTimeMillis() - crashedReadAt > 1000) {
            crashedReadAt = System.currentTimeMillis();
            long stamp = checkengine.core.crash.CrashDoctor.crashFolderStamp(BootCheck.outputFolder().getParent());
            boolean now = crashed;
            if (stamp != crashStamp) {
                crashStamp = stamp;
                now = checkengine.core.crash.CrashDoctor.crashedSinceItWorked(BootCheck.outputFolder().getParent(), BootCheck.outputFolder());
            }
            if (now != crashed) {
                crashed = now;
                button.setTooltip(Tooltip.create(Component.literal(tooltip(state, crashed))));
            }
        }
        // the same lamp rule as the header of MODPACK HEALTH
        TitleButtonState.Lamp light = state.lamp(crashed);
        boolean red = light == TitleButtonState.Lamp.RED;
        boolean amber = light == TitleButtonState.Lamp.AMBER;
        int lamp = red ? UanColors.RED : amber ? UanColors.AMBER : UanColors.GREEN;
        TitleButton.draw(g, Minecraft.getInstance().font, button.getX(), button.getY(), lamp,
                caption ? state.caption() + (state.showsAlert(crashed) ? " !" : "") : "",
                // the words beside the button in the kit's colours (the same red, amber and text as on the cards)
                0xFF000000 | (red ? checkengine.core.ui.kit.Kit.RED : amber ? checkengine.core.ui.kit.Kit.AMBER
                        : checkengine.core.ui.kit.Kit.TEXT));
    }

    /**
     * Once, in the first frames: a menu mod (FancyMenu) lays out the title screen after it's built. If it hid the
     * vanilla button ours sits beside, ours goes to the bottom-left corner, after the last corner button that shows; if
     * it moved that button, or ours now covers another button, ours is placed again beside where it went. Only while
     * ours is still where Check Engine put it: a spot the pack maker chose in FancyMenu's editor is already applied and
     * wins.
     */
    private static void settle(Screen screen) {
        if (anchor == null || checks >= CHECK_FRAMES) return;
        checks++;
        if (button.getX() != placedX || button.getY() != placedY) { // the menu mod placed it: leave it there
            checks = CHECK_FRAMES;
            return;
        }
        List<Object> others = new java.util.ArrayList<>(screen.children());
        others.remove(button);
        boolean hidden = !TitleButton.shown(anchor);
        boolean moved = anchor.getX() != anchorX || anchor.getY() != anchorY;
        if (!hidden && !moved && !covers(others)) return;
        checks = CHECK_FRAMES;
        Placement.Box spot = hidden ? null : TitleButton.place(others, ANCHORS, screen.width, screen.height);
        if (spot == null) spot = TitleButton.corner(others, "bottom_left", screen.width, screen.height);
        CheckEngine.LOGGER.info("Check Engine: title button: a menu mod {} the button beside it, {}",
                hidden ? "hid" : moved ? "moved" : "laid out widgets over", TitleButton.note());
        if (spot == null) return;
        button.setX(spot.x());
        button.setY(spot.y());
        caption = TitleButton.caption();
    }

    /** Whether our button (with its time beside it) now covers a button that shows. */
    private static boolean covers(List<Object> others) {
        int w = TitleButton.SIZE + (caption ? TitleButton.CAPTION : 0);
        for (Object o : others) {
            if (o instanceof net.minecraft.client.gui.components.AbstractWidget x && TitleButton.shown(x)
                    && x.getX() < button.getX() + w && button.getX() < x.getX() + x.getWidth()
                    && x.getY() < button.getY() + TitleButton.SIZE && button.getY() < x.getY() + x.getHeight()) {
                return true;
            }
        }
        return false;
    }

    /** The tooltip: what each mark means, in a few words. */
    private static String tooltip(TitleButtonState s, boolean crashed) {
        StringBuilder sb = new StringBuilder("Check Engine");
        // red for a crash: that comes first, before the start time (2026-12-01)
        if (crashed) sb.append('\n').append(Component.translatable("checkengine.title.crashed").getString());
        if (!s.time().isEmpty()) sb.append('\n').append(Component.translatable("checkengine.title.last_start", s.time()).getString());
        if (s.slower()) sb.append('\n').append(Component.translatable("checkengine.title.slower").getString());
        if (s.showsAlert(crashed)) sb.append('\n').append(Component.translatable("checkengine.title.alert").getString());
        return sb.append('\n').append(Component.translatable("checkengine.title.open").getString()).toString();
    }

    static TitleButtonState state(boolean crashUnseen) {
        Path ce = BootCheck.outputFolder();
        Report report = BootCheck.ready(); // never waits on the title screen
        int warnings = 0, problems = 0;
        if (report != null) {
            List<Finding> unseen = Quiet.toShow(ce, PackInfo.load(ce.getParent()).visible(BootCheck.worthShowing(report)));
            for (Finding f : unseen) {
                if (f.severity() == Finding.Severity.ERROR) problems++;
                else warnings++;
            }
        }
        StartupTimes.Data data = StartupTimes.load(ce);
        boolean slower = LaunchHistory.slower(LaunchHistory.load(ce)) != null;
        return TitleButtonState.of(data == null ? -1 : data.totalMs(), slower, warnings, problems, crashUnseen,
                Quiet.onlyWhenItBreaks(ce));
    }

    /**
     * The slower-start notice for a toast, once per slowdown: "Started 40 s slower than usual (changed since then:
     * added Create +2 more)" Null when there's none, or the player only wants to hear about breakage.
     */
    public static String slowerNotice() {
        Path ce = BootCheck.outputFolder();
        if (Quiet.onlyWhenItBreaks(ce) || StripMine.running(ce) != null || PackInfo.load(ce.getParent()).quiet()) return null;
        LaunchHistory.Slower s = LaunchHistory.noticeOnce(ce);
        return s == null ? null : s.toastText();
    }
}
