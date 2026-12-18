package checkengine.ui;

import checkengine.core.ui.kit.Canvas;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/**
 * A Check Engine screen described as a {@link Card.Spec}: what is on it, and what each click does. The kit lays it
 * out and draws it. Tabs switch by themselves; everything else that can be clicked needs an action given with
 * {@link #on}.
 */
public class CardScreen extends KitScreen {
    /** Builds the screen for the open tab. {@code dropped} is the id of a bar button that didn't fit, or null. */
    public interface Build {
        Card.Spec spec(int tab, String dropped);
    }

    private final Build build;
    private final Map<String, Runnable> actions = new HashMap<>();
    private final Runnable onEscape;
    private Runnable copy;
    private String query = "";
    private int top = -1, topFor = -1;
    private int tab;
    private Card.Laid laid;
    // the hover tip: which one is under the mouse, and since when
    private String tipNow;
    private long tipSince;

    /**
     * Hover tips for bar buttons, found by the button's words: the label's lang key, then its tip's. Continue, Done,
     * Cancel and Quit have none: they say what they do.
     */
    private static final String[][] TIPS = {
            {"checkengine.settings.name", "checkengine.tip.settings"},
            {"checkengine.warnings.hide", "checkengine.tip.hide"},
            {"checkengine.warnings.report", "checkengine.tip.report"},
            {"checkengine.crash.go_back", "checkengine.tip.go_back"},
            {"checkengine.health.go_back", "checkengine.tip.go_back"},
            {"checkengine.goback.put_back", "checkengine.tip.put_back"},
            {"checkengine.crash.find", "checkengine.tip.find"},
            {"checkengine.crash.copy", "checkengine.tip.copy"},
            {"checkengine.crash.rescue", "checkengine.tip.rescue"},
            {"checkengine.health.open_crash", "checkengine.tip.open_crash"},
            {"checkengine.settings.open_health", "checkengine.tip.open_health"},
            {"checkengine.saferemove.backup", "checkengine.tip.backup"},
            {"checkengine.downgrade.backup", "checkengine.tip.backup"},
            {"checkengine.join.fix", "checkengine.tip.join_fix"},
            {"checkengine.join.undo", "checkengine.tip.join_undo"}};

    /** @param onEscape what Esc does: the same as the screen's closing button */
    public CardScreen(String title, Build build, Runnable onEscape) {
        super(Component.literal(title));
        this.build = build;
        this.onEscape = onEscape;
    }

    /**
     * A side page: the same card without tabs and without a "?" of its own (only a screen itself has one).
     * {@code left} are its actions (the first is copper when {@code recommended}), {@code right} ends with the
     * closing word.
     */
    public static CardScreen page(Kit.Icon icon, String title, String sub, int subColour, List<Card.Block> body,
                                  List<Card.Button> left, boolean recommended, List<Card.Button> right, Runnable onEscape) {
        Card.Header header = new Card.Header(icon, title, sub, subColour, null, null).withoutHelp();
        return new CardScreen(title, (tab, dropped) -> new Card.Spec(header, List.of(new Card.Tab(null, body)), 0,
                new Card.Bar(left, recommended, right, null)), onEscape);
    }

    /** What a click on the part with this id does ("help", a row's id, a bar button's id). */
    public CardScreen on(String id, Runnable run) {
        actions.put(id, run);
        return this;
    }

    /** What Ctrl+C does on this screen (Copy for help). Without it the key does nothing. */
    public CardScreen onCopy(Runnable run) {
        copy = run;
        return this;
    }

    @Override
    protected boolean copyKey() {
        if (copy == null) return false;
        copy.run();
        return true;
    }

    /** What was typed into the open tab's search box (a {@link Card.Search} with the id "search"). */
    public String query() {
        return query;
    }

    /** Opens a tab, as a click on it would. */
    public void showTab(int to) {
        if (to == tab) return;
        tab = to;
        scroll = 0;
        rebuildWidgets();
    }

    // Typing goes to the search box whenever the open tab has one: no click needed first.
    @Override
    protected boolean typed(String text) {
        if (laid == null || laid.hit("search") == null || (query.isEmpty() && text.isBlank())) return false;
        query += text;
        scroll = 0;
        rebuildWidgets();
        return true;
    }

    @Override
    protected boolean erase() {
        if (laid == null || laid.hit("search") == null || query.isEmpty()) return false;
        query = query.substring(0, query.offsetByCodePoints(query.length(), -1));
        scroll = 0;
        rebuildWidgets();
        return true;
    }

    /** Builds the screen again where it is (a lever was flipped, a row went away). */
    public void refresh() {
        rebuildWidgets();
    }

    /** What builds this screen, for the overlap check in development games. */
    public Build build() {
        return build;
    }

    /** The open tab, for an action that depends on it. */
    public int tab() {
        return tab;
    }

    @Override
    protected void layout(Canvas m) {
        // tabs stay put: the card keeps the top it had on the last tab (a new window size starts over)
        if (height != topFor) top = -1;
        laid = Card.layout(m, width, height, build.spec(tab, null), scroll, top);
        // a bar button that didn't fit: the screen gets to offer it somewhere else
        if (laid.dropped() != null) laid = Card.layout(m, width, height, build.spec(tab, laid.dropped()), scroll, top);
        if (laid.spec().hasTabRow()) {
            top = laid.card().y();
            topFor = height;
        }
        maxScroll = laid.body().maxScroll();
        for (Card.Hit hit : laid.hits()) click(hit.box(), hit.within(), hit.says(), action(hit.id()));
    }

    private Runnable action(String id) {
        if (id.startsWith("tab:")) {
            int to = Integer.parseInt(id.substring(4));
            return () -> showTab(to);
        }
        Runnable run = actions.get(id);
        return run != null ? run : () -> { };
    }

    @Override
    protected void draw(Canvas c, int mouseX, int mouseY) {
        noteMouse(mouseX, mouseY);
        String hot = null;
        int hotIndex = -1;
        for (int i = 0; i < laid.hits().size(); i++) {
            if (hot(i, mouseX, mouseY)) {
                hot = laid.hits().get(i).id();
                hotIndex = i;
            }
        }
        Card.draw(c, laid, hot);
        // a bar button's tip: after a short rest of the mouse, at once when Tab reached it
        boolean onBar = hotIndex >= laid.hits().size() - laid.bar().buttons().size();
        String tip = hotIndex < 0 || !onBar ? null : tipFor(laid.hits().get(hotIndex).says());
        Card.Hit tipHit = tip == null ? null : laid.hits().get(hotIndex);
        // a start's lamp on the Health tab: when it was and how long it took (mouse only, nothing to click)
        if (tip == null && hotIndex < 0) {
            for (Card.Hit h : laid.tips()) {
                if (h.box().has(mouseX, mouseY) && (h.within() == null || h.within().has(mouseX, mouseY))) {
                    tip = h.says();
                    tipHit = h;
                }
            }
        }
        if (tip == null) {
            tipNow = null;
            return;
        }
        long now = System.currentTimeMillis();
        if (!tip.equals(tipNow)) {
            tipNow = tip;
            tipSince = now;
        }
        if (focusedByKeys(hotIndex) || now - tipSince >= Kit.TIP_DELAY_MS) {
            Kit.tip(c, Card.tip(c, tip, laid, tipHit, new Kit.Rect(0, 0, width, height)));
        }
    }

    /** The tip for a bar button with these words, or null. */
    static String tipFor(String label) {
        if (label == null) return null;
        for (String[] t : TIPS) {
            if (Component.translatable(t[0]).getString().equals(label)) return Component.translatable(t[1]).getString();
        }
        return null;
    }

    @Override
    public void onClose() {
        onEscape.run();
    }
}
