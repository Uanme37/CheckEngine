package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/** The loaders write the month in the player's language: every language's log line is a log line (0.31.3). */
class LogStampTest {
    private static final List<String> LANGUAGES = List.of("en-US", "en-GB", "de-DE", "fr-FR", "es-ES", "it-IT", "pl-PL",
            "tr-TR", "ru-RU", "uk-UA", "pt-BR", "zh-CN", "ja-JP", "ko-KR", "cs-CZ", "sv-SE");

    private static String stamp(String language, int month) {
        return LocalDateTime.of(2026, month, 14, 10, 29, 28, 182_000_000)
                .format(DateTimeFormatter.ofPattern("ddMMMyyyy HH:mm:ss.SSS", Locale.forLanguageTag(language)));
    }

    /** A failed join whose own error names no mod, and another mod's error in the next log line. */
    private static String join(String stamp) {
        return "[" + stamp + "] [Server thread/ERROR] [net.minecraft.server.players.PlayerList/]: Couldn't place player in world\n"
                + "java.lang.IllegalStateException: no value\n"
                + "\tat java.base/java.util.Optional.get(Optional.java:1) ~[?:?]\n"
                + "[" + stamp + "] [Server thread/ERROR] [innocentmod/]: something of its own\n"
                + "java.lang.RuntimeException: later and unrelated\n"
                + "\tat com.innocent.Mod.tick(Mod.java:3) ~[innocentmod-1.0.jar%2312!/:?]\n";
    }

    @Test
    void everyLanguageAndMonthGivesTheEnglishAnswer() {
        String english = CrashTranslator.translateLog(join(stamp("en-US", 1))).findings().get(0).title();
        assertFalse(english.contains("innocentmod"), english);
        for (String language : LANGUAGES) {
            for (int month = 1; month <= 12; month++) {
                String s = stamp(language, month);
                assertEquals(english, CrashTranslator.translateLog(join(s)).findings().get(0).title(), language + " " + s);
                assertTrue(LogStamp.starts("[" + s + "] [main/INFO]: x"), language + " " + s);
                assertEquals("10:29:28", LogStamp.time("[" + s + "] [main/INFO]: x"), language + " " + s);
            }
        }
    }

    @Test
    void otherLinesInBracketsAreNotLogLines() {
        assertTrue(LogStamp.starts("[10:29:28] [main/INFO]: x"));
        for (String l : List.of("[main/INFO]: x", "[1.20.1] demo", "\tat a.b.C(D.java:1)", "[12] of 2026 things", "")) {
            assertFalse(LogStamp.starts(l), l);
        }
    }
}
