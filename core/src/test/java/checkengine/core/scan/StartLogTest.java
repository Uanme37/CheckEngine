package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.scan.StartLog.End;
import checkengine.core.scan.StartLog.Lamp;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.30: how each start ended, the count for Safe Start, and the red X in the launch lamps. */
class StartLogTest {
    private static final long MIN = 60_000, T0 = 1_797_000_000_000L / MIN * MIN;
    @TempDir
    Path game;
    private Path ce;
    private int n;

    @BeforeEach
    void folder() throws Exception {
        ce = Files.createDirectories(game.resolve("checkengine"));
    }

    /** One launch at minute {@code m}: how far it got, whether it left an exit note and a crash report. */
    private void launch(int m, String step, boolean exitNote, boolean report) throws Exception {
        long at = T0 + m * MIN;
        LaunchRecord.begin(ce, at);
        StartLog.settle(game, ce);
        if (step != null) LaunchRecord.reached(ce, step);
        if (exitNote) Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(at + 30_000));
        if (report) {
            Path f = Files.createDirectories(game.resolve("crash-reports")).resolve("crash-" + n++ + "-client.txt");
            Files.writeString(f, "---- Minecraft Crash Report ----\n");
            Files.setLastModifiedTime(f, FileTime.fromMillis(at + 20_000));
        }
    }

    private List<End> ends() {
        return StartLog.load(ce).stream().map(StartLog.Entry::end).toList();
    }

    @Test
    void everyLaunchIsWrittenDownAtTheNextStartWithHowItEnded() throws Exception {
        launch(0, LaunchRecord.TITLE, true, false);
        launch(10, null, true, true);
        launch(20, null, true, false);
        launch(30, null, false, false);
        launch(40, LaunchRecord.TITLE, true, true);
        assertEquals(List.of(End.WORKED, End.FAILED, End.CLOSED, End.STOPPED), ends());
        // the crash reports of later launches never count for an earlier one that is settled already
        launch(50, null, false, false);
        assertEquals(End.CRASHED, ends().get(4));
        StartLog.settle(game, ce);
        assertEquals(5, ends().size(), "a second call changes nothing");
    }

    @Test
    void twoFailedStartsInARowCountAndAClosedOneIsNeither() throws Exception {
        launch(0, null, true, true);
        launch(10, null, true, false); // Quit in the window
        launch(20, null, false, false);
        assertEquals(1, StartLog.failedInARow(ce).size());
        launch(30, null, true, false);
        assertEquals(2, StartLog.failedInARow(ce).size());
        assertTrue(StartLog.when(StartLog.failedInARow(ce).get(1)).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d"));
        LaunchRecord.reached(ce, LaunchRecord.TITLE);
        launch(40, null, false, false);
        assertEquals(0, StartLog.failedInARow(ce).size(), "a start that got in begins the count again");
    }

    private static LaunchHistory.Launch good(int m, long ms) {
        return new LaunchHistory.Launch(StartLog.when(new StartLog.Entry(T0 + m * MIN, End.WORKED)), ms, 0, "", false);
    }

    @Test
    void aCrashedLaunchIsOneRedLampInItsPlace() throws Exception {
        launch(0, LaunchRecord.TITLE, true, false);
        launch(10, null, true, true); // crashed while loading: not in the start-time history
        launch(20, LaunchRecord.TITLE, true, true); // got in, crashed later: in both
        launch(30, null, false, false); // stopped suddenly: not a crash, it has its own row
        launch(40, LaunchRecord.TITLE, true, false);
        List<LaunchHistory.Launch> history = List.of(good(1, 60_000), good(21, 60_000), good(41, 60_000));
        assertEquals(List.of(Lamp.WORKED, Lamp.CRASHED, Lamp.CRASHED, Lamp.WORKED), StartLog.lamps(ce, history, 10));
        assertEquals(List.of(Lamp.CRASHED, Lamp.WORKED), StartLog.lamps(ce, history, 2));
    }

    /** Small modpacks start twice within one minute of the clock: the red lamp still belongs to the one that crashed. */
    @Test
    void twoStartsInOneMinuteKeepTheirOwnLamps() throws Exception {
        PackSnapshot mods = new PackSnapshot("2026-12-25T17:06", null, null, new java.util.TreeMap<>());
        long[] at = {T0 + 5_000, T0 + 35_000, T0 + 70_000, T0 + 100_000};
        for (int i = 0; i < at.length; i++) {
            LaunchRecord.begin(ce, at[i]);
            StartLog.settle(game, ce);
            LaunchRecord.reached(ce, LaunchRecord.TITLE);
            LaunchHistory.record(ce, mods, 15_000, StartLog.when(new StartLog.Entry(at[i] + 15_000, End.WORKED)));
            Files.writeString(ce.resolve(GoodLaunch.SESSION_END), Long.toString(at[i] + 25_000));
            if (i != 1) continue;
            Path f = Files.createDirectories(game.resolve("crash-reports")).resolve("crash-1-client.txt");
            Files.writeString(f, "---- Minecraft Crash Report ----\n");
            Files.setLastModifiedTime(f, FileTime.fromMillis(at[i] + 24_000));
        }
        List<StartLog.Box> boxes = StartLog.boxes(ce, LaunchHistory.load(ce), 10);
        assertEquals(List.of(Lamp.WORKED, Lamp.CRASHED, Lamp.WORKED, Lamp.WORKED), boxes.stream().map(StartLog.Box::lamp).toList());
        assertTrue(StartLog.crashedLine(boxes, at[1]).startsWith("Started fine now. Crashed once on"));
    }

    @Test
    void withoutALogTheLampsAreTheHistoryAsBefore() {
        List<LaunchHistory.Launch> history = new ArrayList<>();
        for (int i = 0; i < 12; i++) history.add(good(i * 10, i == 11 ? 200_000 : 60_000));
        List<Lamp> lamps = StartLog.lamps(ce, history, 10);
        assertEquals(10, lamps.size());
        assertEquals(Lamp.SLOWER, lamps.get(9));
        assertEquals(9, lamps.stream().filter(l -> l == Lamp.WORKED).count());
    }

    @Test
    void theLaunchAfterACrashKeepsItsOwnLamp() throws Exception {
        launch(0, LaunchRecord.TITLE, true, true); // crashed, and its start time was never saved
        launch(10, LaunchRecord.TITLE, true, false);
        assertEquals(List.of(Lamp.CRASHED, Lamp.WORKED), StartLog.lamps(ce, List.of(good(11, 60_000)), 10));
    }
}
