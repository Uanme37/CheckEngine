package checkengine.ui;

import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A screen built from the parts kit. The kit draws everything; each clickable part gets an unseen button of the game
 * over it, so the mouse, the keyboard (Tab, Enter) and the narrator work the way they do on any game screen.
 * A screen lays itself out in {@link #layout} and draws in {@link #draw}; when its body scrolls it is laid out again.
 */
public abstract class KitScreen extends Screen {
    private final List<Button> targets = new ArrayList<>();
    /** How far the body is scrolled; a screen passes it to {@link Kit#body}, which keeps it in range. */
    protected int scroll;
    /** Set by the screen in layout when its body scrolls, so the wheel has a limit. */
    protected int maxScroll;
    // whether the keyboard was used since the mouse last moved (a tip then shows at once on the focused part)
    private boolean keys;
    private int lastMouseX = -1, lastMouseY = -1;

    protected KitScreen(Component title) {
        super(title);
    }

    @Override
    protected void init() {
        // core text (crash answers, warnings) follows the language picked in the game
        checkengine.core.text.Lang.use(Minecraft.getInstance().getLanguageManager().getSelected());
        targets.clear();
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        layout(GuiCanvas.measuring(font));
        scroll = Math.max(0, Math.min(maxScroll, scroll));
    }

    /** Work out where every part goes and call {@link #click} for each one that can be clicked. */
    protected abstract void layout(Canvas measure);

    /** Draw the screen with the kit. Ask {@link #hot} whether a clickable part is under the mouse or focused. */
    protected abstract void draw(Canvas c, int mouseX, int mouseY);

    /**
     * Makes {@code box} clickable. {@code says} is what the narrator reads. Returns its number for {@link #hot}.
     * A part of a scrolling body is only clickable where it shows: pass the body's box as {@code within}, else null.
     */
    protected final int click(Kit.Rect box, Kit.Rect within, String says, Runnable run) {
        int x0 = box.x(), y0 = box.y(), x1 = box.right(), y1 = box.bottom();
        if (within != null) {
            x0 = Math.max(x0, within.x());
            y0 = Math.max(y0, within.y());
            x1 = Math.min(x1, within.right());
            y1 = Math.min(y1, within.bottom());
        }
        Button b = Button.builder(Component.literal(says == null ? "" : says), x -> run.run())
                .bounds(x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0)).build();
        b.active = x1 > x0 && y1 > y0;
        b.visible = b.active;
        targets.add(b);
        addWidget(b);
        return targets.size() - 1;
    }

    /** Whether clickable part {@code index} is under the mouse or has the keyboard focus. */
    protected final boolean hot(int index, int mouseX, int mouseY) {
        if (index < 0 || index >= targets.size()) return false;
        Button b = targets.get(index);
        return b.active && (b.isFocused() || (mouseX >= b.getX() && mouseY >= b.getY() && mouseX < b.getX() + b.getWidth()
                && mouseY < b.getY() + b.getHeight()));
    }

    /** Whether clickable part {@code index} has the focus and was reached with the keyboard (Tab), not the mouse. */
    protected final boolean focusedByKeys(int index) {
        return keys && index >= 0 && index < targets.size() && targets.get(index).active && targets.get(index).isFocused();
    }

    /** Call when drawing: a mouse that moved hands the tips back to the mouse. */
    protected final void noteMouse(int mouseX, int mouseY) {
        if (mouseX == lastMouseX && mouseY == lastMouseY) return;
        if (lastMouseX >= 0) keys = false;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    /** Scrolls the body and lays the screen out again, so the clickable parts follow what is drawn. */
    protected final void scrollBy(int pixels) {
        int next = Math.max(0, Math.min(maxScroll, scroll + pixels));
        if (next == scroll) return;
        scroll = next;
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (maxScroll == 0) return super.mouseScrolled(mouseX, mouseY, scrollY);
        scrollBy((int) (-scrollY * Kit.LINE * 2));
        return true;
    }

    /** Ctrl+C (Cmd+C on a Mac) was pressed. Return true when the screen did something with it. */
    protected boolean copyKey() {
        return false;
    }

    /** Something was typed. Return true when the screen took it (a search box). */
    protected boolean typed(String text) {
        return false;
    }

    /** Backspace was pressed. Return true when the screen took it. */
    protected boolean erase() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        keys = true;
        if (Screen.isCopy(keyCode) && copyKey()) return true;
        if (keyCode == 259 && erase()) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (typed(String.valueOf(codePoint))) return true;
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xB0000000 | Kit.VOID); // the game behind, dimmed
        draw(new GuiCanvas(g, font), mouseX, mouseY);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }
}
