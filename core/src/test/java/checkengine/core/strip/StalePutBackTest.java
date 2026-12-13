package checkengine.core.strip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What Put it back does with an old Go back record, long after that Go back. The record has the shape of a real one:
 * two old versions Go back placed (gone from mods/ since), two jars it switched off (one on again, one gone), and two
 * mods it switched back on (still installed and on today).
 *
 * The first two expectations changed on 2026-12-13 with the fix (no summary and no "changed on disk" note when
 * nothing can move). The last two describe what the code still does.
 */
class StalePutBackTest {
    @TempDir
    Path game;

    private Path mods() throws Exception {
        return Files.createDirectories(game.resolve("mods"));
    }

    private Path ce() throws Exception {
        return Files.createDirectories(game.resolve("checkengine"));
    }

    private void record(String in, String off, String on) throws Exception {
        Files.writeString(ce().resolve(GoBack.FILE), String.join("\n",
                "#Check Engine: what Go back did (Put it back undoes it)",
                "in=" + in,
                "off=" + off,
                "on=" + on,
                "placed.demofiller01-0.9.0.jar=d783e6972c9b05775a2844298ad10d0181dda5596f05785a84c94d26a18847a4",
                "placed.demofiller02-1.0.0.jar=25ab89b4f47a6ff3ed274c0d1181f4b28d6ed72a3df9b59dd23c83d84113807e",
                "time=2026-12-01T21\\:46\\:59", ""));
    }

    @Test
    void theSummaryCountsJarsThatAreGone() throws Exception {
        Files.writeString(mods().resolve("demovents-2.1.1.jar"), "vents");
        record("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demofiller01-0.8.0.jar", "");
        // none of the four jars on the record can be moved: nothing is promised, so there is no button
        assertNull(GoBack.undoSummary(ce()));
    }

    @Test
    void whenEveryJarOnRecordIsGoneOrOnAgainNothingInModsChanges() throws Exception {
        Files.writeString(mods().resolve("demovents-2.1.1.jar"), "vents");
        Files.writeString(mods().resolve("other-1.0.jar"), "other");
        record("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demofiller01-0.8.0.jar", "");

        List<String> said = GoBack.putBack(game, ce());

        assertTrue(said.isEmpty(), "nothing to say: " + said);
        assertEquals(List.of("demovents-2.1.1.jar", "other-1.0.jar"), names());
        assertFalse(GoBack.done(ce()), "the record is gone, so the button is too");
        // nothing changed on disk, so nothing says it did; the record is renamed, not deleted
        assertFalse(Files.exists(ce().resolve(checkengine.core.scan.GoodLaunch.CHANGED)));
        try (var s = Files.list(ce())) {
            assertEquals(1, s.filter(p -> p.getFileName().toString().startsWith(GoBack.RETIRED)).count());
        }
    }

    @Test
    void modsGoBackSwitchedOnAreSwitchedOffHoweverOldTheRecordIs() throws Exception {
        Files.writeString(mods().resolve("demovents-2.1.1.jar"), "vents");
        Files.writeString(mods().resolve("demodelight-1.6.jar"), "delight");
        Files.writeString(mods().resolve("demomobs-2.2.2.jar"), "mobs");
        record("demofiller01-0.9.0.jar|demofiller02-1.0.0.jar", "demovents-2.1.1.jar|demofiller01-0.8.0.jar",
                "demodelight-1.6.jar|demomobs-2.2.2.jar");

        List<String> said = GoBack.putBack(game, ce());

        assertEquals(List.of("Turned demodelight-1.6.jar off again", "Turned demomobs-2.2.2.jar off again"), said);
        assertEquals(List.of("demodelight-1.6.jar.disabled", "demomobs-2.2.2.jar.disabled", "demovents-2.1.1.jar"), names());
        assertFalse(GoBack.done(ce()));
    }

    @Test
    void aJarOnTheOffListThatIsOffTodayForAnotherReasonIsSwitchedOn() throws Exception {
        // switched off long after that Go back (by the player, or by Find the Bad Mod's "Quit and fix it")
        Files.writeString(mods().resolve("demovents-2.1.1.jar.disabled"), "vents");
        record("", "demovents-2.1.1.jar", "");

        List<String> said = GoBack.putBack(game, ce());

        assertEquals(List.of("Turned demovents-2.1.1.jar back on"), said);
        assertEquals(List.of("demovents-2.1.1.jar"), names());
    }

    private List<String> names() throws Exception {
        try (var s = Files.list(mods())) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }
}
