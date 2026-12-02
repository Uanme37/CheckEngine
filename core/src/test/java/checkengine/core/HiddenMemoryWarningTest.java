package checkengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.scan.Finding;
import checkengine.core.scan.Finding.Severity;
import checkengine.core.scan.Quiet;
import checkengine.core.scan.RamAdvisor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A hidden "too little memory" warning stays hidden while the shortfall is what it was or smaller, and comes back when
 * the shortfall has grown by 1 GB or more. The shortfall is saved with the hidden entry.
 */
class HiddenMemoryWarningTest {
    @TempDir
    Path folder;

    /** The modpack needs 8 GB and gets {@code hasMb}. */
    private static Finding tooLittle(long hasMb) {
        return new Finding(Severity.WARNING, RamAdvisor.CODE, "Memory: too little (" + hasMb + " MB, needs about 8 GB)", "",
                "", List.of()).kind("too-little").shortBy(8192 - hasMb);
    }

    private List<String> saved() throws IOException {
        return Files.readAllLines(folder.resolve("hidden-warnings.txt"));
    }

    @Test
    void staysHiddenWhileTheShortfallIsTheSameOrSmaller() throws IOException {
        Quiet.gotIt(folder, List.of(tooLittle(4096)));
        assertEquals(List.of("memory/too-little\t4096"), saved(), "the shortfall is saved with the entry");
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(4096))), "same shortfall");
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(6144))), "smaller shortfall, other numbers in the title");
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(3584))), "half a GB more missing: still hidden");
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(3073))), "one MB under a whole GB more: still hidden");
        assertEquals(List.of("memory/too-little\t4096"), saved(), "measured from when it was hidden, not from last launch");
    }

    @Test
    void comesBackWhenTheShortfallGrowsByOneGbOrMore() throws IOException {
        Quiet.gotIt(folder, List.of(tooLittle(4096)));
        Finding worse = tooLittle(3072);
        assertEquals(List.of(worse), Quiet.toShow(folder, List.of(worse)), "exactly 1 GB more missing");
        assertEquals(List.of(), saved(), "it is no longer hidden");
        assertEquals(List.of(worse), Quiet.toShow(folder, List.of(worse)), "and keeps showing");
        // hidden again: the new shortfall is the one to beat
        Quiet.gotIt(folder, List.of(worse));
        assertEquals(List.of("memory/too-little\t5120"), saved());
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(2560))), "half a GB more than the new one");
        Finding muchWorse = tooLittle(2048);
        assertEquals(List.of(muchWorse), Quiet.toShow(folder, List.of(muchWorse)));
    }

    @Test
    void creepingUpInSmallStepsStillBringsItBack() {
        Quiet.gotIt(folder, List.of(tooLittle(4096)));
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(3696))));
        assertEquals(List.of(), Quiet.toShow(folder, List.of(tooLittle(3296))));
        Finding third = tooLittle(2896);
        assertEquals(List.of(third), Quiet.toShow(folder, List.of(third)), "1,200 MB more than when it was hidden");
    }

    @Test
    void otherWarningsAreHiddenByKeyAloneAsBefore() throws IOException {
        Finding duplicate = new Finding(Severity.WARNING, "duplicate-mod", "Duplicate mod: Demotools", "", "", List.of())
                .about("demotools");
        Quiet.gotIt(folder, List.of(duplicate, tooLittle(4096)));
        assertEquals(List.of("duplicate-mod:demotools", "memory/too-little\t4096"), saved());
        assertEquals(List.of(), Quiet.toShow(folder, List.of(duplicate, tooLittle(4096))));
    }

    @Test
    void theRealAdvisorSaysHowMuchIsMissing() {
        // 300 mods given 2 GB on a 32 GB PC: far too little, whatever the exact recommendation is
        RamAdvisor.Facts facts = new RamAdvisor.Facts(300, List.of(), 2048, "launcher setting", 0, 32768);
        Finding f = RamAdvisor.advise(facts).stream().filter(x -> x.is("too-little")).findFirst().orElseThrow();
        assertEquals(RamAdvisor.recommendedMb(facts) - 2048, f.shortfallMb());
        assertEquals("memory/too-little", f.key());
    }
}
