package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.scan.Finding;
import checkengine.core.scan.JoinMismatch;
import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import checkengine.core.scan.JoinMismatch.PlayerMod;
import checkengine.core.ui.Marks;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 0.31 round: the join mismatch screen showed mod names in white. On screen they now carry the blue-name mark, in the
 * title and in the grey lines; the report file and the log keep the plain names, in the same order.
 */
class JoinNamesBlueTest {
    private static final List<Failure> FAILURES = List.of(
            new Failure("demomobs:main", Kind.MISSING_ON_SERVER, null),
            new Failure("aggro:net", Kind.MISSING_ON_SERVER, null),
            new Failure("demotools:sync", Kind.DIFFERENT, null),
            new Failure("demolib:main", Kind.MISSING_ON_PLAYER, null, "Demo Lib", "2.0"),
            new Failure("nonameyet:main", Kind.MISSING_ON_PLAYER, null));
    private static final Map<String, PlayerMod> MINE = Map.of(
            "demomobs", new PlayerMod("Demo Mobs", "1.0"),
            "aggro", new PlayerMod("Aggro Indicator", "1.1"),
            "demotools", new PlayerMod("Demo Tools", "3.0"));

    @Test
    void onScreenTheNamesAreMarkedInTitleAndGreyLines() {
        List<Finding> screen = JoinMismatch.explain(FAILURES, MINE, "Forge", true);
        for (String name : List.of("Demo Mobs", "Aggro Indicator", "Demo Tools", "Demo Lib")) {
            Finding f = screen.stream().filter(x -> Marks.plain(x.title()).endsWith(name)).findFirst().orElseThrow();
            assertTrue(f.title().contains(Marks.name(name)), f.title());
            assertTrue(f.fix().contains(Marks.name(name)), f.fix());
        }
        // a mod known only by its id is said as an id, not as a name
        Finding id = screen.stream().filter(x -> x.title().endsWith("nonameyet")).findFirst().orElseThrow();
        assertFalse(Marks.has(id.title()), id.title());
    }

    @Test
    void theReportAndTheLogStayPlainAndTheOrderIsTheSame() {
        List<Finding> plain = JoinMismatch.explain(FAILURES, MINE, "Forge");
        List<Finding> screen = JoinMismatch.explain(FAILURES, MINE, "Forge", true);
        String report = JoinMismatch.toText(null, plain);
        assertFalse(Marks.has(report), "no mark in join-report.txt");
        assertTrue(report.contains("Aggro Indicator"));
        assertEquals(plain.stream().map(Finding::title).toList(), screen.stream().map(f -> Marks.plain(f.title())).toList());
        assertEquals(plain.stream().map(Finding::fix).toList(), screen.stream().map(f -> Marks.plain(f.fix())).toList());
        assertEquals(plain.stream().map(Finding::detail).toList(), screen.stream().map(f -> Marks.plain(f.detail())).toList());
    }
}
