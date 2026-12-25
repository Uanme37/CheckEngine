package checkengine.core.scan;

import java.util.regex.Pattern;

/**
 * What lets someone else act as its owner: passwords, keys, login tokens, a Discord webhook's address or bot's token.
 * The export check and the server modpack name the files that hold one; everything made to be shared has them hidden.
 */
final class Secrets {
    /** A webhook's address, a Discord bot's token, a login token of the game: known by their own form. */
    static final Pattern KNOWN = Pattern.compile("discord(?:app)?\\.com/api/webhooks/\\d{5,}/[\\w-]{20,}"
            + "|(?<![\\w.-])[MNO][\\w-]{23,27}\\.[\\w-]{6}\\.[\\w-]{27,}|(?<![\\w.-])eyJ[\\w-]{20,}\\.eyJ[\\w-]{20,}\\.[\\w-]{20,}");
    /** "https://name:password@host". */
    private static final Pattern IN_ADDRESS = Pattern.compile("(://)[^\\s/:@]+:[^\\s/@]+@");
    private static final Pattern LOGIN_HEADER = Pattern.compile(
            "(?i)(\\bAuthorization[\"']?\\s*[:=]\\s*[\"']?)(?:(?:Bearer|Basic|Token|Bot)\\s+)?[^\\s\"',}<]+");
    private static final Pattern BEARER = Pattern.compile("(?i)(\\bBearer\\s+)[\\w.~+/=-]{8,}");
    /**
     * "password=...", "apiKey": "...", "access_token=...": the value goes, the name stays. Not a bare "token:", which is
     * how a broken file is reported ("Unexpected token: }"), and not an empty value.
     */
    private static final Pattern NAMED = Pattern.compile("(?i)(?=pa|ap|ac|au|re|bo|se|cl|pr)((?:password|passwd|passphrase|api[_-]?key|(?:access|auth|refresh|bot|session)"
            + "[_-]?token|client[_-]?secret|secret[_-]?key|private[_-]?key)[\"']?[ \\t]*[=:][ \\t]*)"
            + "(?:\"[^\"\\r\\n]+\"|'[^'\\r\\n]+'|(?!(?:null|none|true|false)\\b)[^\\s\"',;&}<]+)");

    private Secrets() {}

    static String hide(String text) {
        String t = KNOWN.matcher(text).replaceAll("<hidden>");
        t = IN_ADDRESS.matcher(t).replaceAll("$1<hidden>@");
        t = LOGIN_HEADER.matcher(t).replaceAll("$1<hidden>");
        t = BEARER.matcher(t).replaceAll("$1<hidden>");
        return NAMED.matcher(t).replaceAll("$1<hidden>");
    }
}
