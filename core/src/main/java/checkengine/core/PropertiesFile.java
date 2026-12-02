package checkengine.core;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Writes a .properties file like {@link Properties#store(Writer, String)}, minus the date line Java puts
 * at the top. That line has the PC's time zone in it, and these files end up in help files people share.
 * Every Check Engine .properties file is written through here.
 */
public final class PropertiesFile {
    private PropertiesFile() {
    }

    public static void store(Properties p, Writer out, String comment) throws IOException {
        StringWriter all = new StringWriter();
        p.store(all, null);
        // With no comment, Java's first line is always "#" + the date; the entries follow.
        String s = all.toString();
        int nl = s.indexOf('\n');
        String entries = nl < 0 ? "" : s.substring(nl + 1);
        if (comment != null) out.write(comment(comment));
        out.write(entries);
        out.flush();
    }

    /** Java's date line, as Date.toString() writes it: "#Fri Nov 27 12:00:00 UTC 2026". */
    private static final Pattern DATE_LINE =
            Pattern.compile("#[A-Z][a-z]{2} [A-Z][a-z]{2} [ 0-9]?[0-9] \\d{2}:\\d{2}:\\d{2} \\S+ \\d{4}");

    /**
     * The text of a .properties file without Java's date line, for copies of files written before Check Engine
     * stopped writing it. Only the comment lines at the top are looked at; entries are never touched.
     */
    public static String withoutDateLine(String text) {
        int pos = 0;
        while (pos < text.length() && (text.charAt(pos) == '#' || text.charAt(pos) == '!')) {
            int end = text.indexOf('\n', pos);
            int next = end < 0 ? text.length() : end + 1;
            String line = text.substring(pos, end < 0 ? text.length() : end);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            if (DATE_LINE.matcher(line).matches()) return text.substring(0, pos) + text.substring(next);
            pos = next;
        }
        return text;
    }

    /** The comment as Properties.store writes it: "#" before each line, characters past Latin-1 as \\uXXXX. */
    static String comment(String comment) {
        String nl = System.lineSeparator();
        StringBuilder sb = new StringBuilder();
        for (String line : comment.split("\r\n|\r|\n", -1)) {
            sb.append('#');
            for (char c : line.toCharArray()) {
                if (c > 'ÿ') sb.append(String.format("\\u%04X", (int) c));
                else sb.append(c);
            }
            sb.append(nl);
        }
        return sb.toString();
    }
}
