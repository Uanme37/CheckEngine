package checkengine.core.crash;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kick reasons that mods cause (0.30), read from the text on the game's own "Connection Lost" screen. Only two are
 * explained: a message that was too big, and a message the game couldn't read. A ban, a full server, a whitelist or a
 * timeout are not touched: the game's own text is clear there and no mod is behind them.
 */
public final class KickReasons {
    public enum Kind {
        /** One message was over the game's size limit. */
        TOO_BIG,
        /** A message couldn't be read: the two sides don't agree on what it looks like. */
        UNREADABLE
    }

    /**
     * @param kind which of the two
     * @param mod  the ID of the installed mod the message belongs to, when the text names it; else null
     */
    public record Result(Kind kind, String mod) {}

    private static final Pattern TOO_BIG = Pattern.compile("(?i)payload may not be larger than"
            + "|is larger than protocol maximum|tried to read nbt tag that was too big|packet too (?:big|large)"
            + "|unable to fit \\d+ into \\d+|length wider than \\d+-bit");
    private static final Pattern UNREADABLE = Pattern.compile("(?i)failed to decode packet|larger than i expected"
            + "|decoderexception|error (?:de|en)coding packet");
    /** "demomachines:sync" in the text: a message's name starts with the ID of the mod it belongs to. */
    private static final Pattern NAME = Pattern.compile("\\b([a-z][a-z0-9_]{1,63}):[a-z0-9_./-]+");
    private static final Set<String> NOT_A_MOD = Set.of("minecraft", "neoforge", "forge", "fml", "c", "java", "io", "net", "com", "org");

    private KickReasons() {}

    /**
     * What the kick text says, or null when it is none of the two.
     *
     * @param reason    everything written on the kick screen
     * @param installed the IDs of the mods in this game
     */
    public static Result of(String reason, Set<String> installed) {
        if (reason == null || reason.isBlank()) return null;
        boolean big = TOO_BIG.matcher(reason).find();
        if (!big && !UNREADABLE.matcher(reason).find()) return null;
        String mod = null;
        Matcher m = NAME.matcher(reason.toLowerCase(Locale.ROOT));
        while (mod == null && m.find()) {
            String id = m.group(1);
            if (!NOT_A_MOD.contains(id) && installed != null && installed.contains(id)) mod = id;
        }
        return new Result(big ? Kind.TOO_BIG : Kind.UNREADABLE, mod);
    }
}
