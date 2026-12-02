package checkengine.client;

import checkengine.core.scan.StartNotice;
import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import checkengine.ui.GuiCanvas;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * The one toast, drawn with the parts kit: a small card with a lamp, "Check Engine", then what is fixed in green and
 * a slower start in amber. Each line says what kind it is; the toast never reads that off a sentence.
 */
public final class CeToast implements Toast {
    private static final int WIDTH = 220, SHOWN_MS = 7000, LEFT = 8, FIRST_LINE = 22;
    private final List<StartNotice.Line> lines;
    private final boolean slower;
    private final int height;

    public CeToast(List<StartNotice.Line> lines) {
        this.lines = List.copyOf(lines);
        this.slower = lines.stream().anyMatch(l -> l.kind() == StartNotice.Kind.SLOWER);
        // how tall it gets: the lines wrap, so they are laid out once without drawing
        this.height = lay(GuiCanvas.measuring(Minecraft.getInstance().font)) + 5;
    }

    /** One line that says something is fixed (a crash from before Check Engine whose mod is gone or updated). */
    public static CeToast fixed(String text) {
        return new CeToast(List.of(new StartNotice.Line(StartNotice.Kind.FIXED, text)));
    }

    @Override
    public int width() {
        return WIDTH;
    }

    @Override
    public int height() {
        return height;
    }

    /** Draws the lines (or only measures them) and returns the y under the last one. */
    private int lay(Canvas c) {
        int y = FIRST_LINE;
        for (StartNotice.Line l : lines) {
            y = switch (l.kind()) {
                case FIXED -> Kit.text(c, LEFT, y, WIDTH - 2 * LEFT, "✓ " + l.text(), Kit.GREEN);
                case SLOWER -> Kit.text(c, LEFT, y, WIDTH - 2 * LEFT, "↑ " + l.text(), Kit.AMBER);
                default -> Kit.text(c, LEFT, y, WIDTH - 2 * LEFT, l.text(), Kit.TEXT);
            };
        }
        return y;
    }

    private void draw(GuiGraphicsExtractor g, Font font) {
        Canvas c = new GuiCanvas(g, font);
        Kit.card(c, new Kit.Rect(0, 0, width(), height()));
        if (slower) Kit.lampWarning(c, LEFT, 5);
        else Kit.lampWorked(c, LEFT, 5);
        c.text("Check Engine", LEFT + 19, 8, Kit.TEXT);
        lay(c);
    }

    private Visibility visibility = Visibility.SHOW;

    @Override
    public Visibility getWantedVisibility() {
        return visibility;
    }

    @Override
    public void update(ToastManager toasts, long ms) {
        visibility = ms < SHOWN_MS ? Visibility.SHOW : Visibility.HIDE;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, Font font, long ms) {
        draw(g, font);
    }
}
