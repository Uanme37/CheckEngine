package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The crash report and the log hold names, folders and addresses. No sentence asks a player to send one: they all
 * point to the help file or Copy for help, whose names are removed (audit of 0.31.0, E1).
 */
class NoRawReportTest {
    private static final Pattern SEND_IT = Pattern.compile("(?i)\\b(?:send|share|post|attach|upload|give)\\b[^.;\\n]{0,60}"
            + "\\b(?:crash report|crash log|game's log|latest\\.log|the log|this report)\\b|, with the crash report");
    /** Joins sentences written over two source lines: "..." + "...". */
    private static final Pattern SPLIT = Pattern.compile("\"\\s*\\r?\\n\\s*\\+\\s*\"");

    @Test
    void noSentenceAsksForTheRawFile() throws IOException {
        List<String> found = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        for (String dir : List.of("../core/src/main", "../mod/src/main", "../mod-26/src/main", "../forge-mod/src/main", "../cli/src/main",
                "../early/src/main", "../early-26/src/main", "../early-forge/src/main")) {
            try (Stream<Path> s = Files.walk(Path.of(dir))) {
                files.addAll(s.filter(f -> f.toString().matches(".*\\.(java|json)")).toList());
            }
        }
        files.add(Path.of("../known-crashes.json"));
        files.add(Path.of("../Check Pack.bat"));
        for (Path f : files) {
            String text = SPLIT.matcher(Files.readString(f, StandardCharsets.UTF_8)).replaceAll("");
            for (String line : text.split("\\r?\\n")) {
                String t = line.strip();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.contains("Pattern.compile(")) continue;
                if (SEND_IT.matcher(t).find()) found.add(f + ": " + t);
            }
        }
        assertEquals(List.of(), found, String.join("\n", found));
    }
}
