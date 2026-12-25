package checkengine.core.crash;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a game log's line begins: "[10:29:28] " or "[14Oct2026 10:29:28.182] ". The loaders write the month in the
 * player's language ("14\u0434\u0435\u043a.2026", "1412\u67082026"), so anything without a space or a bracket counts as one.
 */
final class LogStamp {
    private static final Pattern START = Pattern.compile("^\\[(?:\\d{2}[^\\]\\[\\s]{1,16}\\d{4} )?(\\d{2}:\\d{2}:\\d{2})[\\].,]");

    private LogStamp() {}

    /** Whether this is the first line of a log entry; anything else belongs to the line above it. */
    static boolean starts(String line) {
        return START.matcher(line).find();
    }

    /** "10:29:28", or null when the line has no time. */
    static String time(String line) {
        Matcher m = START.matcher(line);
        return m.find() ? m.group(1) : null;
    }
}
