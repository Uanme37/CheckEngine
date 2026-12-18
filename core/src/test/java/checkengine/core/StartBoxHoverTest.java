package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.StartLog;
import checkengine.core.ui.kit.Card;
import checkengine.core.ui.kit.Kit;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 0.31: hovering a start's box on the Health tab says when it was and how long it took; failed starts are red boxes. */
class StartBoxHoverTest {
    @Test
    void eachStartsLampSaysWhenItWasAndHowLongItTook() {
        long at = LocalDateTime.of(2026, 12, 15, 19, 17).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals("15 Dec 19:17, started in 1:37", new StartLog.Box(StartLog.Lamp.WORKED, at, 97_000).tip());
        assertEquals("15 Dec 19:17, started in 1:50, slower than usual", new StartLog.Box(StartLog.Lamp.SLOWER, at, 110_000).tip());
        assertEquals("15 Dec 19:17, started in 1:37, crashed later", new StartLog.Box(StartLog.Lamp.CRASHED, at, 97_000).tip());
        assertEquals("15 Dec 19:17, failed before the title", new StartLog.Box(StartLog.Lamp.CRASHED, at, -1).tip());
    }

    @Test
    void theLampsTipsCanBeHoveredButNotClicked() {
        List<Card.Block> health = List.of(new Card.Lamps("Last 2 good starts", List.of(Card.LampKind.WORKED, Card.LampKind.WORKED),
                List.of("14 Dec 10:00, started in 1:30", "15 Dec 19:17, started in 1:37")));
        Card.Spec spec = new Card.Spec(new Card.Header(Kit.Icon.GREEN_LAMP, "MODPACK HEALTH", "Started fine", Kit.GREEN,
                null, "12 mods"), List.of(new Card.Tab(new Kit.TabLabel("Health"), health)), 0,
                new Card.Bar(List.of(), false, List.of(new Card.Button("close", "Continue")), null));
        KitTest.Paper p = new KitTest.Paper();
        Card.Laid laid = Card.layout(p, 427, 240, spec, 0);
        assertTrue(laid.hits().stream().noneMatch(h -> h.id().startsWith(Card.TIP)), "a lamp is nothing to click or tab to");
        assertEquals(2, laid.tips().size());
        assertEquals("15 Dec 19:17, started in 1:37", laid.tips().get(1).says());
        assertTrue(laid.tips().get(0).box().right() <= laid.tips().get(1).box().x(), "one box per lamp, side by side");
    }

    @Test
    void aStartBoxTipSitsRightOnTheBoxEvenOverTextAndButtonTipsKeepTheirRule() {
        List<Card.Block> health = List.of(new Card.Para("About: Mod setup 24s, Textures and models 6s, Rest 35s", Kit.MUTED),
                new Card.Lamps("Last 3 good starts", List.of(Card.LampKind.WORKED, Card.LampKind.WORKED, Card.LampKind.WORKED),
                        List.of("13 Dec 10:00, started in 1:30", "14 Dec 10:00, started in 1:31", "15 Dec 19:17, started in 1:37")),
                new Card.Para("Stopped suddenly around 18 Dec 16:19 (started 16:09), while joining a server. If you closed it yourself, ignore this.", Kit.TEXT));
        Card.Spec spec = new Card.Spec(new Card.Header(Kit.Icon.GREEN_LAMP, "MODPACK HEALTH", "Started fine", Kit.GREEN,
                null, "12 mods"), List.of(new Card.Tab(new Kit.TabLabel("Health"), health)), 0,
                new Card.Bar(List.of(new Card.Button("settings", "Settings")), false, List.of(new Card.Button("close", "Continue")), null));
        KitTest.Paper p = new KitTest.Paper();
        Kit.Rect screen = new Kit.Rect(0, 0, 427, 240);
        Card.Laid laid = Card.layout(p, 427, 240, spec, 0);
        for (Card.Hit box : laid.tips()) {
            Kit.Tip t = Card.tip(p, box.says(), laid, box, screen);
            Kit.Rect r = t.box();
            assertEquals(box.box().y() - 3, r.bottom(), "just above its box: " + box.says());
            int centre = box.box().x() + box.box().w() / 2, tipCentre = r.x() + r.w() / 2;
            assertTrue(Math.abs(centre - tipCentre) <= 1 || r.x() == 4 || r.right() == 427 - 4, "centred on its box");
        }
        // a bar button still keeps clear of text
        Card.Hit settings = laid.hits().stream().filter(h -> h.id().equals("settings")).findFirst().orElseThrow();
        Kit.Tip t = Card.tip(p, "Opens the settings", laid, settings, screen);
        for (Kit.Rect words : laid.textOutside(settings)) assertTrue(!Kit.overlaps(t.box(), words), "button tip covers no text");
    }
}
