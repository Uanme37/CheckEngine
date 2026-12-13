package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Finding;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The crash library: hundreds of real crash reports (public GitHub issues and our own test packs) in
 * CheckEngine/crash-library/, kept on the dev PC only (other people's logs, so never committed). Every build checks
 * that Crash Help still reads all of them and doesn't get worse at naming the mod. The folder is the one the
 * CHECKENGINE_CRASH_LIBRARY environment variable names, or else crash-library/ beside the repo. Skipped, never
 * passed, where that folder is missing (CI).
 */
class CrashLibraryTest {
    /** How many reports may end in "couldn't tell which mod" (2026-10-14: 132 of 400). Lower it as rules improve. */
    private static final double MAX_UNCLEAR_SHARE = 0.34;
    /** Where the library is on this machine; set outside the repo, so no folder path is ever committed. */
    private static final String LIBRARY_ENV = "CHECKENGINE_CRASH_LIBRARY";

    @Test
    void crashDoctorReadsTheWholeLibrary() throws Exception {
        String set = System.getenv(LIBRARY_ENV);
        Path library = set != null && !set.isBlank() ? Path.of(set.strip()) : Path.of("..", "crash-library");
        Assumptions.assumeTrue(Files.isDirectory(library), "no crash library on this machine (" + LIBRARY_ENV + ")");
        List<Path> reports;
        try (Stream<Path> files = Files.walk(library)) {
            reports = files.filter(p -> p.toString().endsWith(".txt")).toList();
        }
        Assumptions.assumeTrue(reports.size() >= 50, "library too small to judge");
        int unclear = 0;
        List<String> unreadable = new ArrayList<>();
        for (Path p : reports) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Finding main = CrashTranslator.translate(text).findings().get(0); // never throws, never empty
            if (main.code().equals("unknown-crash")) unreadable.add(p.getFileName().toString());
            if (main.title().equals("Game crashed") || main.title().equals("Mod loading problem")
                    || main.code().equals("unknown-crash")) {
                unclear++;
            }
        }
        double share = (double) unclear / reports.size();
        System.out.printf("Crash library: %d reports, %d unclear (%.0f%%), %d unreadable%n", reports.size(), unclear,
                share * 100, unreadable.size());
        assertTrue(share <= MAX_UNCLEAR_SHARE, "Crash Help got worse: " + unclear + " of " + reports.size()
                + " reports name no mod");
    }
}
