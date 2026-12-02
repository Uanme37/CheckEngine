package checkengine.devkit;

import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Kit;
import checkengine.core.ui.kit.Kit.Rect;
import checkengine.core.ui.kit.Kit.TabLabel;
import checkengine.ui.KitScreen;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The parts kit's test page: every part once, working. "Parts" shows the parts, "Long page" scrolls, and "Health tabs"
 * swaps the tab row for the five tabs of MODPACK HEALTH to see them fit. Made-up data only.
 * This whole package is for development games: the jar task leaves it out, so it is in no released jar.
 */
public final class KitDemoScreen extends KitScreen {
    private static final int TOP = Kit.HEADER_H + Kit.TAB_H + 7;
    private static final List<TabLabel> PARTS = List.of(new TabLabel("Parts"), new TabLabel("Long page", "40"));
    private static final List<TabLabel> HEALTH = List.of(new TabLabel("Health"), new TabLabel("Mods"),
            new TabLabel("Go back"), new TabLabel("Warnings", "1"), new TabLabel("Last crash"));
    private final Screen back;
    private boolean health;
    private int tab, clicks;
    private boolean lever = true, recommended = true;
    // filled in by layout
    private Rect card, bodyBox;
    private int contentHeight, tabPadding;
    private Kit.Bar bar;
    private int helpAt, firstTabAt, leverAt, rowAt, smallAt, firstBarAt;

    public KitDemoScreen(Screen back) {
        super(Component.literal("Parts kit"));
        this.back = back;
    }

    private List<TabLabel> tabs() {
        return health ? HEALTH : PARTS;
    }

    private List<String> left() {
        return health ? List.of("Parts") : List.of(recommended ? "Recommended" : "Not recommended", "Health tabs");
    }

    @Override
    protected void layout(Canvas m) {
        contentHeight = content(m, 0, 0, Kit.cardWidth(width) - 2 * Kit.MARGIN, -1, -1) + 6;
        card = Kit.cardFor(width, height, TOP, contentHeight);
        bodyBox = Kit.bodyBox(card, TOP);
        Kit.Body body = Kit.body(bodyBox, contentHeight, scroll);
        maxScroll = body.maxScroll();
        helpAt = click(Kit.helpBox(card), null, "What is this?", () -> clicks += 100);
        Kit.TabRow row = Kit.tabRow(m, tabs(), Kit.left(card), card.y() + Kit.HEADER_H, Kit.contentWidth(card));
        tabPadding = row.padding();
        firstTabAt = helpAt + 1;
        for (int i = 0; i < row.boxes().size(); i++) {
            int index = i;
            click(row.boxes().get(i), null, tabs().get(i).label(), () -> {
                tab = index;
                scroll = 0;
                rebuildWidgets();
            });
        }
        int x = bodyBox.x(), y = body.top(), w = bodyBox.w();
        leverAt = smallAt = rowAt = -1;
        if (!health && tab == 0) {
            leverAt = click(new Rect(x, y + 46, Kit.LEVER_W, Kit.LEVER_H), bodyBox, "Lever", () -> lever = !lever);
            rowAt = click(new Rect(x, y + 66, w, Kit.ROW_H), bodyBox, "Row", () -> clicks++);
            String label = "Show again";
            smallAt = click(new Rect(x + w - m.width(label) - 12, y + 88, m.width(label) + 12, Kit.SMALL_H), bodyBox, label,
                    () -> clicks = 0);
        }
        bar = Kit.bar(m, card, Kit.barY(card), left(), recommended && !health, List.of("Copy for help", "Done"), "Copy for help");
        firstBarAt = -1;
        for (Kit.BarButton b : bar.buttons()) {
            Runnable run = switch (b.label()) {
                case "Done" -> () -> Minecraft.getInstance().setScreen(back);
                case "Copy for help" -> () -> clicks++;
                case "Health tabs", "Parts" -> () -> {
                    health = !health;
                    tab = 0;
                    scroll = 0;
                    rebuildWidgets();
                };
                default -> () -> {
                    recommended = !recommended;
                    rebuildWidgets();
                };
            };
            int at = click(b.box(), null, b.label(), run);
            if (firstBarAt < 0) firstBarAt = at;
        }
    }

    /** The body. Returns the y under it. mouseX &lt; 0 while measuring. */
    private int content(Canvas c, int x, int y, int w, int mouseX, int mouseY) {
        if (health) {
            int b = Kit.text(c, x, y, w, "Open tab: ", Kit.MUTED, HEALTH.get(tab).label(), Kit.TEXT);
            b = Kit.text(c, x, b + 2, w, "Tab side padding in use: ", Kit.MUTED, tabPadding + " px", Kit.TEXT,
                    " (8 when the row fits, down to 4 when it does not).", Kit.MUTED);
            return Kit.text(c, x, b + 2, w, "Screen " + width + "x" + height + ", card " + Kit.cardWidth(width) + " wide.", Kit.MUTED);
        }
        if (tab == 1) {
            int b = y;
            for (int i = 1; i <= 40; i++) {
                b = Kit.text(c, x, b, w, "Line " + i + ": ", Kit.MUTED, "the body scrolls, header, tabs and bar stay.", Kit.TEXT);
                if (i % 5 == 0) {
                    Kit.divider(c, x, b + 2, w);
                    b += 6;
                }
            }
            return b;
        }
        Kit.lamp24(c, x, y, Kit.RED, Kit.RED_D, Kit.Glyph.BANG);
        Kit.lamp24(c, x + 28, y, Kit.AMBER, Kit.AMBER_D, Kit.Glyph.BANG);
        Kit.lamp24(c, x + 56, y, Kit.GREEN, Kit.GREEN_D, Kit.Glyph.TICK);
        Kit.lamp24(c, x + 84, y, 0, 0, Kit.Glyph.NONE);
        Kit.lever24(c, x + 112, y);
        Kit.lampWorked(c, x + 150, y + 5);
        Kit.lampCrashed(c, x + 168, y + 5);
        Kit.lampWarning(c, x + 186, y + 5);
        Kit.lampOff(c, x + 204, y + 5);
        Kit.meter(c, x, y + 30, w, 42, 45, 60);
        Kit.lever(c, x, y + 46, lever, hot(leverAt, mouseX, mouseY));
        c.text(lever ? "On" : "Off", x + Kit.LEVER_W + 4, y + 48, lever ? Kit.GREEN : Kit.MUTED);
        Kit.row(c, x, y + 66, w, clicks + " clicks on this row", "click it", hot(rowAt, mouseX, mouseY));
        int b = Kit.text(c, x, y + 91, w - 80, "Likely: ", Kit.AMBER, "Demo Machines Reforged Unlimited", Kit.TEXT,
                ", a sentence in three colours that is long enough to wrap.", Kit.MUTED);
        Kit.smallButton(c, x + w, y + 88, "Show again", hot(smallAt, mouseX, mouseY));
        Kit.divider(c, x, b + 3, w);
        return Kit.text(c, x, b + 8, w, "Click the first button below: copper shows only on a recommended action.", Kit.MUTED);
    }

    @Override
    protected void draw(Canvas c, int mouseX, int mouseY) {
        Kit.card(c, card);
        if (health) {
            Kit.header(c, card, Kit.Icon.GREEN_LAMP, "MODPACK HEALTH", "Started fine, 1 warning", Kit.GREEN, "Demo Realms 2.3",
                    "128 mods", hot(helpAt, mouseX, mouseY));
        } else {
            Kit.header(c, card, tab == 0 ? Kit.Icon.RED_LAMP : Kit.Icon.LEVER, "PARTS KIT", "Every part once, with made-up data",
                    Kit.MUTED, "CE-00", width + "x" + height, hot(helpAt, mouseX, mouseY));
        }
        int hotTab = -1;
        for (int i = 0; i < tabs().size(); i++) if (hot(firstTabAt + i, mouseX, mouseY)) hotTab = i;
        Kit.tabs(c, card, tabs(), tab, hotTab);
        Kit.Body body = Kit.body(bodyBox, contentHeight, scroll);
        Kit.beginBody(c, body);
        content(c, bodyBox.x(), body.top(), bodyBox.w(), mouseX, mouseY);
        Kit.endBody(c, body);
        int hotButton = -1;
        for (int i = 0; i < bar.buttons().size(); i++) if (hot(firstBarAt + i, mouseX, mouseY)) hotButton = i;
        Kit.bar(c, card, bar, hotButton);
    }
}
