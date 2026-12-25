package checkengine.cli;

import checkengine.core.model.Side;
import checkengine.core.scan.PackFolder;
import checkengine.core.strip.ConfigStrip;
import checkengine.core.strip.StripMine;
import checkengine.core.strip.StripMine.Outcome;
import checkengine.core.strip.StripMine.State;
import checkengine.core.strip.StripMine.Status;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.List;

/**
 * {@code stripmine <pack folder> [stop]}: walks the player through a Misfire search, one launch per round. Runs
 * while the game is closed, so it can switch mods off straight away.
 */
final class StripMineCli {
    private final BufferedReader in = new BufferedReader(new InputStreamReader(System.in));

    private StripMineCli() {}

    static int run(String[] args) {
        if (args.length < 2) {
            System.err.println(checkengine.core.text.Lang.get("cli.find.usage"));
            return 2;
        }
        try {
            PackFolder pack = PackFolder.locate(Path.of(args[1]), Side.CLIENT);
            Path mods = pack.modsFolder();
            Path game = mods.getParent();
            Path folder = game.resolve("checkengine");
            if ((args.length < 3 || !args[2].equals("status")) && CheckEngineCli.gameRunning(folder)) return 2;
            if (args.length > 2 && args[2].equals("start")) {
                // Scripted start: the game is closed and the crash happens while loading.
                List<String> configs = ConfigStrip.suspects(game, folder);
                if (!configs.isEmpty()) {
                    State s = ConfigStrip.start(game, folder, configs, StripMine.crashTitle(game, 0) == null
                            ? "the crash" : StripMine.crashTitle(game, 0), true, true);
                    System.out.println(checkengine.core.text.Lang.get("cli.find.started_configs", configs.size(),
                            s.disabled().size()));
                    return 0;
                }
                State s = StripMine.start(mods, folder, StripMine.crashTitle(game, 0) == null ? "the crash"
                        : StripMine.crashTitle(game, 0), true, true);
                System.out.println(checkengine.core.text.Lang.get("cli.find.started", s.disabled().size(),
                        s.suspects().size()));
                worlds();
                return 0;
            }
            if (args.length > 2 && args[2].equals("replan")) {
                State s = StripMine.replan(mods, folder);
                System.out.println(s == null ? "No search." : "Round " + s.round() + ": " + s.disabled().size()
                        + " mods switched off, " + s.suspects().size() + " suspects.");
                return 0;
            }
            if (args.length > 2 && args[2].equals("status")) {
                State s = StripMine.load(folder);
                System.out.println(s == null ? "No search." : s.status() + " round " + s.round() + ", suspects "
                        + s.suspects() + ", off " + s.disabled() + (s.found() != null ? ", FOUND " + s.found() : ""));
                return 0;
            }
            if (args.length > 2 && args[2].equals("stop")) {
                State s = StripMine.stop(mods, folder);
                if (s == null) {
                    var damaged = StripMine.damagedNotes(game);
                    System.out.println(damaged.isEmpty() ? checkengine.core.text.Lang.get("cli.find.not_running")
                            : damaged.get(0).title() + ". " + damaged.get(0).fix());
                }
                else stopped(s);
                return 0;
            }
            return new StripMineCli().walk(game, mods, folder);
        } catch (IOException e) {
            System.err.println(checkengine.core.text.Lang.get("cli.find.couldnt_run", e.getMessage()));
            return 2;
        }
    }

    private int walk(Path game, Path mods, Path folder) throws IOException {
        State s = StripMine.load(folder);
        if (s != null && s.active()) {
            System.out.println(checkengine.core.text.Lang.get("cli.find.carrying_on", s.round()));
            s = StripMine.advance(game, mods, folder, null); // puts a pending round in place, or reads the last one
        } else {
            s = begin(game, mods, folder);
            if (s == null) return 0;
        }
        while (s.active()) {
            System.out.println();
            System.out.println("=== Round " + s.round() + " (about " + s.roundsLeft() + " to go) ===");
            System.out.println(offLine(s.disabled().size(), s.suspects().size(), s.configs()));
            if (!s.configs()) worlds();
            System.out.println(s.startup()
                    ? "Launch the modpack now. If it crashes, or once it reaches the title screen, close it and come back."
                    : "Launch the modpack and do what made it crash before. Then close it and come back.");
            String answer = ask("Press Enter when you're done (or type stop to put everything back): ");
            if (answer.equals("stop")) {
                stopped(StripMine.stop(mods, folder));
                return 0;
            }
            // the round is read, and the next one set up, only once that game is really gone (0.31.2)
            if (CheckEngineCli.gameRunning(folder)) continue;
            State before = s;
            s = StripMine.advance(game, mods, folder, null);
            if (s.active() && s.round() == before.round()) {
                String c = ask("Did it crash? (y = it crashed, n = no crash, stop = put everything back): ");
                if (c.equals("stop")) {
                    stopped(StripMine.stop(mods, folder));
                    return 0;
                }
                if (c.equals("y") || c.equals("n")) {
                    s = StripMine.advance(game, mods, folder, c.equals("y") ? Outcome.CRASHED : Outcome.WORKED);
                }
            }
        }
        report(s);
        StripMine.clear(folder);
        return s.status() == Status.FOUND ? 1 : 0;
    }

    private static void stopped(State s) {
        System.out.println(s.disabled().isEmpty() ? "Stopped. Every mod is back on."
                : "Stopped. " + checkengine.core.text.Lang.get("window.result.still_off", String.join(", ", s.disabled())));
        String edits = ConfigStrip.editsKeptIn(s);
        if (edits != null) System.out.println(checkengine.core.text.Lang.get("window.result.edits_kept", edits));
    }

    /** A world played in a round loses what the switched-off mods have in it, for good (0.31.1). */
    private static void worlds() {
        System.out.println(checkengine.core.text.Lang.get("window.find.world.1"));
        System.out.println(checkengine.core.text.Lang.get("window.find.world.2"));
    }

    /** "12 mods are switched off for this test, 24 are still suspects." */
    static String offLine(int off, int suspects, boolean configs) {
        return off + (configs ? off == 1 ? " mod settings file is back to its old version" : " mod settings files are back to their old versions"
                : off == 1 ? " mod is switched off" : " mods are switched off")
                + " for this test, " + suspects + (suspects == 1 ? " is still a suspect." : " are still suspects.");
    }

    private State begin(Path game, Path mods, Path folder) throws IOException {
        System.out.println(checkengine.core.text.Lang.get("cli.find.what_it_does"));
        System.out.println("You launch the modpack once per round; a 400-mod modpack takes about 9 rounds.");
        System.out.println("Nothing is deleted: mods are renamed to .disabled and switched back on at the end.");
        worlds();
        String crash = StripMine.crashTitle(game, 0);
        if (crash != null) System.out.println("The crash it's looking for: " + crash);
        String when = ask("Does it crash while loading, before the title screen? (y/n): ");
        if (!when.equals("y") && !when.equals("n")) return null;
        while (StripMine.lockedByCurseForge(game)) {
            System.out.println();
            System.out.println("CurseForge has this modpack locked, so it would put switched-off mods straight back.");
            System.out.println(StripMine.UNLOCK_STEPS);
            if (!ask("Press Enter when it's on (or type stop): ").isEmpty()) return null;
        }
        if (!ask("Make sure the game is closed, then start? (y/n): ").equals("y")) return null;
        // No mod changed since the pack last worked, but several configs did: search those instead.
        List<String> configs = ConfigStrip.suspects(game, folder);
        if (!configs.isEmpty()) {
            System.out.println("No mod changed since the modpack last worked, but " + configs.size() + " mod settings files did: "
                    + "searching those. Your versions all come back at the end.");
            return ConfigStrip.start(game, folder, configs, crash == null ? "the crash" : crash, when.equals("y"), true);
        }
        State s = StripMine.start(mods, folder, crash == null ? "the crash" : crash, when.equals("y"), true);
        System.out.println(s.suspects().size() + " mods to search.");
        return s;
    }

    private static void report(State s) {
        System.out.println();
        if (s.status() == Status.FOUND && s.configs()) {
            System.out.println("FOUND IT: " + s.found());
            System.out.println("With its version from when the modpack last worked, the modpack doesn't crash.");
            System.out.println(checkengine.core.text.Lang.get("cli.find.fix_config"));
            System.out.println("Every mod settings file is back as you had it.");
            s.notes().forEach(n -> System.out.println("  " + n));
            return;
        }
        if (s.status() == Status.FOUND) {
            System.out.println("FOUND IT: " + s.found());
            System.out.println("With it switched off the modpack doesn't crash" + (s.crash().isEmpty() ? "" : " (" + s.crash() + ")") + ".");
            System.out.println("Fix: update it, or remove it. If it's the newest version, make a help file and send that to its author.");
        } else if (s.status() == Status.STUCK) {
            System.out.println(checkengine.core.text.Lang.get("cli.find.stuck"));
            s.suspects().forEach(f -> System.out.println("  " + f));
        }
        System.out.println("Every mod is switched back on.");
        s.notes().forEach(n -> System.out.println("  " + n));
    }

    private String ask(String prompt) throws IOException {
        System.out.print(prompt);
        String line = in.readLine();
        return line == null ? "stop" : line.strip().toLowerCase();
    }
}
