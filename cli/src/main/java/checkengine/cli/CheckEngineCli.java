package checkengine.cli;

import checkengine.core.CheckEngineCore;
import checkengine.core.crash.CrashDoctor;
import checkengine.core.crash.CrashTranslator;
import checkengine.core.scan.Finding;
import checkengine.core.scan.HelpBundle;
import checkengine.core.text.Lang;
import checkengine.core.model.Side;
import checkengine.core.scan.PackFolder;
import checkengine.core.scan.PackScanner;
import checkengine.core.scan.RamAdvisor;
import checkengine.core.scan.StartupTimes;
import checkengine.core.scan.Report;
import checkengine.core.scan.ScanOptions;
import checkengine.core.scan.ServerCompare;
import checkengine.core.scan.ServerPack;
import checkengine.core.strip.UndoNewMods;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** CLI entry point: pack scan, crash translator and server pack builder. */
public final class CheckEngineCli {
    private static final String USAGE = """
            Usage: java -jar checkengine-cli.jar scan <pack or mods folder> [options]
                   java -jar checkengine-cli.jar crash <crash report, or a pack folder for its newest crash> [--ids]   (--ids: mod IDs only, no names)
                   java -jar checkengine-cli.jar serverpack <modpack folder> [--out <new folder>] [--zip] [--dry-run]
                   java -jar checkengine-cli.jar compare <modpack folder> <server folder or server pack .zip>
                   java -jar checkengine-cli.jar export <modpack folder>   (one zip with reports and logs, for asking for help)
                   {findbadmod}
                   java -jar checkengine-cli.jar undo-configs <modpack folder>   (put back the configs of the last launch that worked)
                   java -jar checkengine-cli.jar newmods <modpack folder> [list|off|putback]   (switch off the mods added since it last worked)
                   java -jar checkengine-cli.jar goback <modpack folder> [list|go|go-mods|putback]   (back to when it worked: new mods off, old versions and configs back; go-mods leaves the configs)
                   java -jar checkengine-cli.jar logs <modpack folder>   (log flooding, config typos, missing textures)
                   java -jar checkengine-cli.jar journal <modpack folder>   (what changed between launches that worked)
                   java -jar checkengine-cli.jar materials <modpack folder>   (same ingot or ore from several mods)
                   java -jar checkengine-cli.jar notes <modpack folder> [done]   (update notes since your last release; done = released)
                   java -jar checkengine-cli.jar saferemove <modpack folder> <mod id> [more ids]   (what each world loses without those mods)
                   {release}
                   java -jar checkengine-cli.jar exportcheck <export .zip or .mrpack>   (before uploading a pack)
                   java -jar checkengine-cli.jar launcher <modpack folder>   (which launcher; exit 1 = Check Engine doesn't switch mods there)

              --server          check it as a dedicated server (also flags client-only mods)
              --client          check it as a player's game (default)
              --mc <version>    Minecraft version, e.g. 1.21.1 (read from CurseForge instances automatically)
              --neoforge <ver>  NeoForge version, e.g. 21.1.251 (same)
              --out <file>      also save the report to a text file

            Exit code: 0 = no problems, 1 = problems found, 2 = couldn't run, 3 = nothing to check (no mods, or a Fabric modpack).
            """.replace("{findbadmod}", Lang.get("cli.usage.findbadmod")).replace("{release}", Lang.get("cli.usage.release"));

    /** Exit code of a scan with nothing to check: never the same as "no problems" (0.31.1). */
    static final int NOTHING_CHECKED = 3;

    /** Exit code of an explained crash that was made on purpose (F3+C), for Check Pack.bat only (0.31.4). */
    static final int NOTHING_TO_FIX = 4;

    static final String ANYWAY = "--anyway";

    /** Whether this command renames or moves jars (the rest only read and report, or touch configs only). */
    static boolean switchesMods(String[] args) {
        if (args.length < 2) return false;
        String what = args.length > 2 ? args[2] : "";
        return switch (args[0]) {
            case "goback" -> List.of("go", "go-mods").contains(what);
            case "newmods" -> what.equals("off");
            // every step of the search switches mods; its status only reads, and stop only puts back
            case "findbadmod", "misfire", "stripmine" -> !what.equals("status") && !what.equals("stop");
            default -> false;
        };
    }

    /** Whether this command only puts back what Check Engine changed earlier (allowed on every launcher). */
    static boolean undoes(String[] args) {
        if (args.length < 3) return false;
        return switch (args[0]) {
            case "goback", "newmods" -> args[2].equals("putback");
            case "findbadmod", "misfire", "stripmine" -> args[2].equals("stop");
            default -> false;
        };
    }

    /**
     * launcher <pack>: which launcher runs it, by its own files, and whether Check Engine switches mods there (exit 0)
     * or not (exit 1, with the line that says so). Only reads. Check Pack.bat asks this before it offers a fix.
     */
    static int launcher(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        String locked = lockedHere(args[1]);
        System.out.println(locked != null ? locked : "Launcher: " + launcherOf(args[1]) + ". Check Engine can switch mods on and off here.");
        return locked == null ? 0 : 1;
    }

    /** The game folder's launcher, by its own files. */
    private static checkengine.core.scan.Launcher launcherAt(String folder) {
        try {
            return checkengine.core.scan.Launcher.detect(PackFolder.locate(Path.of(folder), Side.CLIENT).modsFolder().getParent()).launcher();
        } catch (RuntimeException | java.io.IOException e) {
            return checkengine.core.scan.Launcher.detect(Path.of(folder)).launcher();
        }
    }

    private static String launcherOf(String folder) {
        checkengine.core.scan.Launcher l = launcherAt(folder);
        return l.shown() == null ? "This launcher" : l.shown();
    }

    /** "Check Engine can't switch mods on or off in FTB App yet. ..." for that folder's launcher; null when it may. */
    static String lockedHere(String folder) {
        return checkengine.core.scan.Launcher.lockedLine(launcherAt(folder));
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        // --anyway: switch mods even in a launcher Check Engine hasn't been tried in (0.31)
        boolean anyway = java.util.Arrays.asList(args).contains(ANYWAY);
        if (anyway) args = java.util.Arrays.stream(args).filter(a -> !a.equals(ANYWAY)).toArray(String[]::new);
        if (switchesMods(args)) {
            String locked = lockedHere(args[1]);
            if (locked != null && !anyway) {
                System.err.println(locked + " To do it anyway, add " + ANYWAY + ".");
                return 2;
            }
            if (locked != null) System.out.println(launcherOf(args[1]) + " is untested: switching mods there anyway (" + ANYWAY + ").");
        } else if (undoes(args)) {
            // undoing what Check Engine changed earlier: always allowed, one line in an untested launcher (0.31)
            String line = checkengine.core.scan.Launcher.undoLine(launcherAt(args[1]));
            if (line != null) System.out.println(line);
        }
        if (args.length == 0 || args[0].equals("--help") || args[0].equals("-h")) {
            System.out.print(USAGE);
            return args.length == 0 ? 2 : 0;
        }
        if (args[0].equals("launcher")) return launcher(args);
        if (args[0].equals("crash")) return crash(args);
        if (args[0].equals("serverpack")) return serverPack(args);
        if (args[0].equals("compare")) return compare(args);
        if (args[0].equals("export")) return export(args);
        if (args[0].equals("findbadmod") || args[0].equals("misfire") || args[0].equals("stripmine")) return StripMineCli.run(args);
        if (args[0].equals("undo-configs")) return undoConfigs(args);
        if (args[0].equals("newmods")) return newMods(args);
        if (args[0].equals("goback")) return goBack(args);
        if (args[0].equals("logs")) return logs(args);
        if (args[0].equals("journal")) return journal(args);
        if (args[0].equals("materials")) return materials(args);
        if (args[0].equals("notes")) return notes(args);
        if (args[0].equals("saferemove")) return safeRemove(args);
        if (args[0].equals("exportcheck")) return exportCheck(args);
        if (args[0].equals("release")) return release(args);
        int i = 0;
        if (args[0].equals("scan")) i++;
        Path folder = null;
        Side side = Side.CLIENT;
        String mc = null;
        String neo = null;
        Path out = null;
        try {
            for (; i < args.length; i++) {
                switch (args[i]) {
                    case "--server" -> side = Side.SERVER;
                    case "--client" -> side = Side.CLIENT;
                    case "--mc" -> mc = args[++i];
                    case "--neoforge" -> neo = args[++i];
                    case "--out" -> out = Path.of(args[++i]);
                    default -> {
                        if (args[i].startsWith("--") || folder != null) {
                            System.err.println("Unknown option: " + args[i] + "\n");
                            System.err.print(USAGE);
                            return 2;
                        }
                        folder = Path.of(args[i]);
                    }
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            System.err.println(args[args.length - 1] + " needs a value.\n");
            System.err.print(USAGE);
            return 2;
        }
        if (folder == null) {
            System.err.print(USAGE);
            return 2;
        }

        try {
            PackFolder pack = PackFolder.locate(folder, side);
            ScanOptions o = pack.options();
            ScanOptions options = new ScanOptions(side,
                    mc != null ? mc : o.minecraftVersion(),
                    neo != null ? neo : o.neoforgeVersion(),
                    o.clientOnlyFiles(), o.loader());
            Report report = PackScanner.scan(pack.modsFolder(), options);
            Path root = pack.modsFolder().getFileName().toString().equalsIgnoreCase("mods")
                    ? pack.modsFolder().getParent() : pack.modsFolder();
            checkengine.core.scan.Launcher.Found launcher = checkengine.core.scan.Launcher.detect(root);
            StringBuilder memory = new StringBuilder("\nLauncher: " + (launcher.launcher().shown() != null ? launcher.launcher().shown() : "not known") + "\n")
                    .append("\nMemory (RAM)\n");
            for (Finding f : RamAdvisor.advise(RamAdvisor.facts(root, pack.modsFolder()), side == Side.SERVER)) {
                memory.append(f.title()).append("\n  ").append(f.detail().replace("\n", "\n  ")).append('\n');
                if (f.fix() != null) memory.append("  Fix: ").append(f.fix()).append('\n');
            }
            StartupTimes.Data startup = StartupTimes.load(root.resolve("checkengine"));
            if (startup != null) {
                memory.append("\nStartup (last launch with the Check Engine mod, ").append(startup.when()).append(")\n")
                        .append(StartupTimes.wasServer(root.resolve("checkengine")) ? "Server ready in " : "Title screen after ")
                        .append(StartupTimes.time(startup.totalMs())).append('\n')
                        // no slowest-mods list: per-mod times miss where most mods do their work
                        .append("  ").append(StartupTimes.breakdown(startup).replace(" · ", ", ")) // the Windows console garbles the dot
                        .append(" (rough split)\n");
                memory.append("  Full breakdown: checkengine\\").append(StartupTimes.REPORT_FILE).append('\n');
            }
            String text = report.toText() + memory;
            System.out.print(text);
            if (options.minecraftVersion() == null || options.neoforgeVersion() == null) {
                // Check Pack.bat has no such words to pass on (0.31.4)
                System.out.println(System.getenv("CHECK_PACK_BAT") != null ? "Which Minecraft and NeoForge version this modpack is for isn't in its files, so those weren't checked."
                        : "Tip: pass --mc and --neoforge to also check Minecraft and NeoForge versions.");
            }
            if (report.jars().isEmpty() || options.loader() == ScanOptions.Loader.FABRIC) return NOTHING_CHECKED;
            if (out != null) {
                if (out.toAbsolutePath().getParent() != null) Files.createDirectories(out.toAbsolutePath().getParent());
                Files.writeString(out, text, StandardCharsets.UTF_8);
                System.out.println("Saved to " + noUser(out));
            }
            return report.hasErrors() ? 1 : 0;
        } catch (IOException e) {
            System.err.println(CheckEngineCore.NAME + " couldn't scan " + noUser(folder) + ": " + noUser(e.getMessage()));
            return 2;
        }
    }

    /** A file's place without the Windows user name: this window gets shared as a picture too (0.31.4). */
    private static String noUser(Path file) {
        return noUser(file.toAbsolutePath().toString());
    }

    private static String noUser(String text) {
        return text == null ? null : new HelpBundle.Redactor(System.getProperty("user.home")).paths(text);
    }

    /** Makes the help zip (reports, mod list, latest.log, newest crash, personal bits blanked) for asking for help. */
    static int export(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            PackFolder pack = PackFolder.locate(Path.of(args[1]), Side.CLIENT);
            Report report = PackScanner.scan(pack.modsFolder(), pack.options());
            Path root = pack.modsFolder().getFileName().toString().equalsIgnoreCase("mods")
                    ? pack.modsFolder().getParent() : pack.modsFolder();
            Path zip = HelpBundle.create(root, report);
            System.out.println("Help file saved: " + noUser(zip));
            System.out.println("Share it wherever you ask for help. Check Engine removes the player names, Windows names, server addresses and logins it "
                    + "recognises. Look it over before you share it. Nothing was sent anywhere.");
            return 0;
        } catch (IOException e) {
            System.err.println(CheckEngineCore.NAME + " couldn't make a help file for " + noUser(args[1]) + ": " + noUser(e.getMessage()));
            return 2;
        }
    }

    /** release <modpack> [--export file] [--server folder] [--json]: scan, export check and server compare as one pass or fail. */
    static int release(String[] args) {
        Path modpack = null, export = null, server = null;
        boolean json = false, bad = false;
        for (int i = 1; i < args.length; i++) {
            boolean more = i + 1 < args.length;
            if (args[i].equals("--json")) json = true;
            else if (args[i].equals("--export") && more) export = Path.of(args[++i]).toAbsolutePath();
            else if (args[i].equals("--server") && more) server = Path.of(args[++i]).toAbsolutePath();
            else if (modpack == null && !args[i].startsWith("--")) modpack = Path.of(args[i]);
            else bad = true;
        }
        if (modpack == null || bad) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            var result = checkengine.core.scan.ReleaseCheck.run(modpack, export, server);
            System.out.print(json ? checkengine.core.scan.ReleaseCheck.toJson(result) : checkengine.core.scan.ReleaseCheck.toText(result));
            return result.passed() ? 0 : 1;
        } catch (IOException | RuntimeException e) {
            System.err.println("Release Check couldn't run: " + e.getMessage());
            return 2;
        }
    }

    /** Checks a pack export for the pack maker's own files and other mistakes before it's uploaded. */
    static int exportCheck(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path zip = Path.of(args[1]).toAbsolutePath();
            var findings = checkengine.core.scan.ExportCheck.check(zip);
            System.out.print(checkengine.core.scan.ExportCheck.toText(zip, findings));
            return findings.stream().anyMatch(x -> x.severity()
                    != checkengine.core.scan.Finding.Severity.INFO) ? 1 : 0;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't read that export: " + e.getMessage());
            return 2;
        }
    }

    /** Puts back the configs of the last launch that worked; the current ones are kept in checkengine/config-undo-*. */
    /**
     * newmods <pack> [list|off|putback]: the mods added since the pack last worked. list (default) prints them and
     * exits 1 when there are some; off switches them off (with what needs them); putback switches them on again.
     */
    static int newMods(String[] args) {
        String what = args.length == 3 ? args[2] : "list";
        if (args.length < 2 || args.length > 3 || !List.of("list", "off", "putback").contains(what)) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path mods = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder();
            Path folder = mods.getParent().resolve("checkengine");
            if (!what.equals("list") && gameRunning(folder)) return 2;
            checkengine.core.scan.GoodLaunch.settle(mods.getParent(), folder);
            if (what.equals("putback")) {
                List<String> back = UndoNewMods.putBack(mods, folder);
                System.out.println(back.isEmpty() ? "Nothing to put back." : "Switched back on: " + String.join(", ", back));
                return 0;
            }
            List<String> plan = UndoNewMods.plan(mods, folder);
            if (plan.isEmpty()) {
                System.out.println("No mods added since the modpack last worked (or it never worked with Check Engine "
                        + "installed).");
                return 0;
            }
            System.out.println("Added since the modpack last worked (with the mods that need them):");
            plan.forEach(f -> System.out.println("  " + f));
            System.out.println(checkengine.core.text.Lang.get("window.goback.worlds.calm"));
            if (what.equals("list")) return 1;
            List<String> locked = UndoNewMods.apply(mods, folder, plan);
            System.out.println(locked.isEmpty() ? "Switched off (renamed to .disabled). Put them back any time: newmods "
                    + "<modpack> putback." : "Close the game first, these are in use: " + String.join(", ", locked));
            return locked.isEmpty() ? 0 : 2;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't switch the new mods: " + e.getMessage());
            return 2;
        }
    }

    /**
     * goback <pack> [list|go|go-mods|putback]: back to the last launch that worked. list (default) prints what would
     * change and exits 1 when something would; go does it; go-mods does it for the mods only (configs stay); putback
     * undoes the last go.
     */
    static int goBack(String[] args) {
        String what = args.length == 3 ? args[2] : "list";
        if (args.length < 2 || args.length > 3 || !List.of("list", "go", "go-mods", "putback").contains(what)) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path game = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder().getParent();
            Path folder = game.resolve("checkengine");
            if (!what.equals("list") && gameRunning(folder)) return 2;
            checkengine.core.scan.GoodLaunch.settle(game, folder);
            if (what.equals("putback")) {
                List<String> back = checkengine.core.strip.GoBack.putBack(game, folder);
                System.out.println(back.isEmpty() ? "Nothing to put back." : String.join(System.lineSeparator(), back));
                return 0;
            }
            var plan = checkengine.core.strip.GoBack.plan(game, folder);
            if (plan.isEmpty()) {
                plan.nothingLines().forEach(System.out::println);
                return 0;
            }
            if (plan.lastWorked() != null) System.out.println(plan.lastWorked());
            System.out.println(plan.summary() + ":");
            plan.lines().forEach(l -> System.out.println("  " + l));
            if (plan.note() != null) System.out.println(plan.note());
            if (plan.hasMods()) System.out.println(checkengine.core.text.Lang.get("window.goback.worlds.calm"));
            if (what.equals("list")) return 1;
            boolean configs = !what.equals("go-mods");
            if (!configs && !plan.configs().isEmpty()) System.out.println("Mods only: the mod settings stay as they are.");
            List<String> locked = checkengine.core.strip.GoBack.apply(game, folder, plan, configs, false);
            System.out.println(locked.isEmpty() ? "Done. Nothing was deleted. Changed your mind: goback <modpack> putback."
                    : "Close the game first, these are in use: " + String.join(", ", locked));
            return locked.isEmpty() ? 0 : 2;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't go back: " + e.getMessage());
            return 2;
        }
    }

    /** logs <pack>: which mods write the most warnings and errors over the last launches. Exit 1 if some flood it. */
    static int logs(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        Path game = Path.of(args[1]).toAbsolutePath();
        if (Files.isDirectory(game.resolve("minecraft")) && !Files.isDirectory(game.resolve("logs"))) {
            game = game.resolve("minecraft"); // Prism / MultiMC instance folder
        }
        var result = checkengine.core.scan.LogSpam.check(game);
        if (result.launches() == 0) {
            System.out.println("No game logs in " + noUser(game.resolve("logs")) + " yet.");
            return 0;
        }
        System.out.print(result.toText());
        // Config values the loader threw away, and missing textures and models
        var problems = checkengine.core.scan.LogProblems.check(game);
        System.out.print(problems.toText());
        return result.isEmpty() && problems.isEmpty() ? 0 : 1;
    }

    /** journal <pack>: the pack journal, what changed between launches that worked (newest first). */
    static int journal(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path game = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder().getParent();
            String text = checkengine.core.scan.PackJournal.read(game.resolve("checkengine"));
            System.out.print(text != null ? text : "No journal yet: it starts with the next launch that works with "
                    + "Check Engine installed.\n");
            return 0;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't read the journal: " + e.getMessage());
            return 2;
        }
    }

    /** materials <pack>: the same ingot, ore, dust... from several mods. Exit 1 if there are some. */
    static int materials(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path mods = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder();
            List<checkengine.core.model.ModJar> jars = new java.util.ArrayList<>();
            try (Stream<Path> s = Files.list(mods)) {
                for (Path p : s.filter(f -> f.getFileName().toString().toLowerCase().endsWith(".jar")).toList()) {
                    jars.add(checkengine.core.scan.JarReader.read(p));
                }
            }
            var dupes = checkengine.core.scan.Materials.find(jars);
            System.out.print(checkengine.core.scan.Materials.toText(dupes,
                    checkengine.core.scan.Materials.unifiers(jars)));
            return dupes.isEmpty() ? 0 : 1;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't read the mods: " + e.getMessage());
            return 2;
        }
    }

    /** notes <pack> [done]: update notes since the last release, saved as a .md file; "done" marks a release. */
    static int notes(String[] args) {
        if (args.length < 2 || args.length > 3 || (args.length == 3 && !args[2].equals("done"))) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path game = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder().getParent();
            Path folder = game.resolve("checkengine");
            if (args.length == 3) {
                checkengine.core.scan.UpdateNotes.markReleased(folder);
                System.out.println("Marked as released: the next notes start from the modpack as it is now.");
                return 0;
            }
            String notes = checkengine.core.scan.UpdateNotes.write(folder);
            boolean first = notes == null;
            if (first) notes = checkengine.core.scan.UpdateNotes.fromJournal(folder);
            if (notes == null) {
                System.out.println("Nothing to write yet: launch the modpack once with Check Engine installed.");
                return 0;
            }
            Path file = checkengine.core.scan.UpdateNotes.save(folder, notes);
            System.out.print(notes);
            System.out.println();
            System.out.println("Saved to " + file);
            System.out.println(first ? "First notes: this is the journal so far. Once this version is out, run "
                    + "'notes <modpack> done' and the next notes list only what changed after it."
                    : "Published it? Run 'notes <modpack> done' so the next notes start from here.");
            return 0;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't write the notes: " + e.getMessage());
            return 2;
        }
    }

    /** saferemove <pack> <mod id...>: what each world would lose without these mods. Exit 1 if a world uses them. */
    static int safeRemove(String[] args) {
        if (args.length < 3) {
            System.err.print(USAGE);
            return 2;
        }
        Path game = Path.of(args[1]).toAbsolutePath();
        if (Files.isDirectory(game.resolve("minecraft")) && !Files.isDirectory(game.resolve("saves"))) {
            game = game.resolve("minecraft"); // Prism / MultiMC instance folder
        }
        java.util.Map<String, String> mods = new java.util.LinkedHashMap<>();
        for (int i = 2; i < args.length; i++) mods.put(args[i].toLowerCase(java.util.Locale.ROOT), args[i]);
        System.out.println("Reading the worlds in " + game.resolve("saves") + " (big worlds take a while)...");
        var hits = checkengine.core.world.SafeRemove.check(game, mods);
        System.out.print(checkengine.core.world.SafeRemove.toText(hits));
        return hits.isEmpty() ? 0 : 1;
    }

    static boolean gameRunning(Path folder) {
        if (!checkengine.core.scan.GoodLaunch.gameRunning(folder)) return false;
        System.err.println(checkengine.core.text.Lang.get("cli.game_running"));
        return true;
    }

    static int undoConfigs(String[] args) {
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path game = PackFolder.locate(Path.of(args[1]), Side.CLIENT).modsFolder().getParent();
            Path folder = game.resolve("checkengine");
            if (gameRunning(folder)) return 2;
            checkengine.core.scan.GoodLaunch.settle(game, folder);
            var changes = checkengine.core.scan.ConfigCheckpoint.changes(game, folder);
            var damaged = changes.stream().filter(c -> !checkengine.core.scan.ConfigCheckpoint.canGoBack(folder, c)).toList();
            damaged.forEach(c -> System.out.println(c.path() + ": old version not kept, can't put it back"));
            changes = changes.stream().filter(c -> !damaged.contains(c)).toList();
            if (changes.isEmpty() && !damaged.isEmpty()) return 0;
            if (changes.isEmpty()) {
                System.out.println("The mod settings match the last launch that worked (or it never worked with Check Engine "
                        + "installed). Nothing to undo.");
                return 0;
            }
            changes.forEach(c -> System.out.println("  " + c.describe()));
            Path kept = checkengine.core.scan.ConfigCheckpoint.restore(game, folder);
            System.out.println("Put back " + changes.size() + (changes.size() == 1 ? " mod settings file" : " mod settings files") + ". Your changed ones are in " + noUser(kept));
            return 0;
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't put the mod settings back: " + e.getMessage());
            return 2;
        }
    }

    /** Explains a crash report. Given a folder, picks the newest report in it (or in its crash-reports folder). */
    static int crash(String[] args) {
        // --ids: plain mod IDs, as the answers were before names (for scripts that compare answers)
        boolean ids = List.of(args).contains("--ids");
        args = java.util.Arrays.stream(args).filter(a -> !a.equals("--ids")).toArray(String[]::new);
        if (args.length != 2) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            Path target = Path.of(args[1]).toAbsolutePath();
            Path file = target;
            List<Path> others = List.of();
            if (Files.isDirectory(target)) {
                Path dir = Files.isDirectory(target.resolve("crash-reports")) ? target.resolve("crash-reports") : target;
                List<Path> reports;
                // Crash reports, plus hs_err_pid files: the game closed without a report (a silent crash).
                List<Path> all = new java.util.ArrayList<>(CrashDoctor.crashFiles(target));
                if (!dir.equals(target.resolve("crash-reports"))) {
                    try (Stream<Path> s = Files.list(dir)) {
                        s.filter(p -> p.getFileName().toString().startsWith("crash-")
                                && p.getFileName().toString().endsWith(".txt")).forEach(all::add);
                    }
                }
                reports = all.stream().distinct()
                        .sorted(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed()).toList();
                // Forge 1.20.1 and older stop on missing mods without a crash report; only latest.log says why.
                Path log = target.resolve("logs").resolve("latest.log");
                if (Files.isRegularFile(log) && (reports.isEmpty()
                        || log.toFile().lastModified() > reports.get(0).toFile().lastModified())) {
                    CrashTranslator.Explanation fromLog = CrashTranslator.translateLog(
                            new String(Files.readAllBytes(log), StandardCharsets.UTF_8));
                    if (fromLog != null) {
                        System.out.println("Log: " + noUser(log));
                        System.out.print(shown(fromLog, target, ids).toText());
                        return 0;
                    }
                }
                if (reports.isEmpty()) {
                    System.out.println("No crash reports in " + noUser(dir) + ". Nice.");
                    return 0;
                }
                file = reports.get(0);
                others = reports.subList(1, reports.size());
            }
            String text = checkengine.core.crash.CrashDoctor.read(file);
            // In a pack folder the game log can name the mod that failed first (the report blames a knock-on).
            Path gameDir = file.getParent() != null && file.getParent().getFileName() != null
                    && file.getParent().getFileName().toString().equals("crash-reports") ? file.getParent().getParent()
                    : null;
            CrashTranslator.Explanation e = CrashTranslator.withLog(CrashTranslator.translate(text),
                    gameDir == null ? null : checkengine.core.crash.GameLog.forCrash(gameDir, file));
            System.out.println("Crash report: " + noUser(file));
            System.out.print(shown(e, gameDir, ids).toText());
            // A library that wasn't ready: the crash names one caller at most, the modpack's own mods say who needs it.
            if (gameDir != null && !e.findings().isEmpty() && checkengine.core.crash.NotReady.library(e.findings().get(0)) != null
                    && Files.isDirectory(gameDir.resolve("mods"))) {
                try {
                    PackFolder pack = PackFolder.locate(gameDir, Side.CLIENT);
                    String needing = checkengine.core.crash.NotReady.line(e.findings().get(0),
                            PackScanner.scan(pack.modsFolder(), pack.options()));
                    if (needing != null) System.out.println(needing);
                } catch (IOException | RuntimeException ignored) {
                    // the answer above still stands
                }
            }
            // A knock-on crash right after another crash: the earlier one is usually the real problem.
            boolean knockOn = e.findings().stream().anyMatch(f -> f.code().equals("knock-on-crash"));
            if (knockOn && !others.isEmpty()) {
                Path before = others.get(0);
                long gap = file.toFile().lastModified() - before.toFile().lastModified();
                if (gap >= 0 && gap < 10 * 60 * 1000) {
                    System.out.println("The crash just before it (" + before.getFileName()
                            + ") is probably the real cause:\n");
                    System.out.print(shown(CrashTranslator.translate(checkengine.core.crash.CrashDoctor.read(before)),
                            gameDir, ids).toText());
                }
            }
            if (!others.isEmpty() && e.exception() != null) {
                int same = 0;
                for (Path p : others) {
                    // Same problems, not just the same error line (every mod loading failure has the same one).
                    List<String> titles = e.findings().stream().map(Finding::title).toList();
                    if (titles.equals(CrashTranslator.translate(checkengine.core.crash.CrashDoctor.read(p))
                            .findings().stream().map(Finding::title).toList())) same++;
                }
                System.out.println("This is the newest of " + (others.size() + 1) + " crash reports"
                        + (same > 0 ? "; " + same + " older ones are the same crash." : "."));
            }
            // only for Check Pack.bat, which then asks nothing more about it; a script gets the 0 it always got
            return System.getenv("CHECK_PACK_BAT") != null && !e.findings().isEmpty()
                    && e.findings().get(0).code().equals("debug-crash") ? NOTHING_TO_FIX : 0;
        } catch (IOException e) {
            System.err.println(CheckEngineCore.NAME + " couldn't read " + noUser(args[1]) + ": " + noUser(e.getMessage()));
            return 2;
        }
    }

    /**
     * A crash answer as printed: "Name (id)" for the mods it names, names from the modpack's mods folder when there is
     * one (the built-in libraries list otherwise). With --ids, the answer as it is.
     */
    private static CrashTranslator.Explanation shown(CrashTranslator.Explanation e, Path gameDir, boolean ids) {
        if (ids) return e;
        checkengine.core.scan.ModNames names = checkengine.core.scan.ModNames.NONE;
        if (gameDir != null && Files.isDirectory(gameDir.resolve("mods"))) {
            try {
                PackFolder pack = PackFolder.locate(gameDir, Side.CLIENT);
                names = checkengine.core.scan.ModNames.of(PackScanner.scan(pack.modsFolder(), pack.options()));
            } catch (IOException | RuntimeException ignored) {
                // the built-in list still names missing libraries
            }
        }
        return e.named(names);
    }

    /** Copies a pack minus its client-only mods into a new folder (and optionally a zip) for a server host. */
    static int serverPack(String[] args) {
        Path pack = null;
        Path out = null;
        boolean zip = false;
        boolean dryRun = false;
        try {
            for (int i = 1; i < args.length; i++) {
                switch (args[i]) {
                    case "--out" -> out = Path.of(args[++i]);
                    case "--zip" -> zip = true;
                    case "--dry-run" -> dryRun = true;
                    default -> {
                        if (args[i].startsWith("--") || pack != null) {
                            System.err.println("Unknown option: " + args[i] + "\n");
                            System.err.print(USAGE);
                            return 2;
                        }
                        pack = Path.of(args[i]);
                    }
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            System.err.println("--out needs a folder.\n");
            return 2;
        }
        if (pack == null) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            ServerPack.Plan plan = ServerPack.plan(pack);
            if (out == null) out = Path.of(plan.root().getFileName() + " server");
            out = out.toAbsolutePath();
            List<String> secrets = ServerPack.secrets(plan);
            if (!secrets.isEmpty()) {
                System.out.println("WARNING: " + (secrets.size() == 1 ? "a file that goes along holds" : "files that go along hold")
                        + " a login key or a Discord webhook. Anyone who gets the server modpack can use it:");
                secrets.forEach(f -> System.out.println("  " + f));
                System.out.println("Take it out of the copy before you share it, unless your server needs it.\n");
            }
            if (dryRun) {
                System.out.print(ServerPack.readme(plan));
                System.out.println("\nDry run: nothing was copied. Without --dry-run it would go to " + out);
                return 0;
            }
            System.out.println("Copying to " + out + " ...");
            System.out.print(ServerPack.write(plan, out));
            if (zip) {
                Path zipFile = out.resolveSibling(out.getFileName() + ".zip");
                ServerPack.zip(out, zipFile);
                System.out.println("\nZipped to " + zipFile);
            }
            // Check the result as a server, so problems carried over from the pack show up now, not on the host.
            Report check = PackScanner.scan(out.resolve("mods"), plan.options().withSide(Side.SERVER));
            if (check.findings().isEmpty()) {
                System.out.println("\nChecked the server modpack: no problems found.");
            } else {
                System.out.println("\nChecked the server modpack: " + Report.summary(check.findings())
                        + " (these were already in the modpack):\n");
                StringBuilder sb = new StringBuilder();
                Report.appendFindings(sb, check.findings());
                System.out.print(sb.substring(sb.indexOf("\n\n") + 2));
            }
            System.out.println("\nDone: " + out);
            return 0;
        } catch (IOException e) {
            System.err.println(CheckEngineCore.NAME + " couldn't build the server modpack: " + e.getMessage());
            return 2;
        }
    }

    /** Compares a player's pack with a server (folder or zip) and lists what will stop players joining. */
    static int compare(String[] args) {
        if (args.length != 3) {
            System.err.print(USAGE);
            return 2;
        }
        try {
            List<Finding> findings = ServerCompare.compare(Path.of(args[1]), Path.of(args[2]));
            StringBuilder sb = new StringBuilder("Check Engine: modpack vs server\nPack:   " + Path.of(args[1]).toAbsolutePath()
                    + "\nServer: " + Path.of(args[2]).toAbsolutePath() + "\n\n");
            Report.appendFindings(sb, findings);
            System.out.print(sb);
            if (findings.isEmpty()) System.out.println("They match: players should be able to join.");
            return findings.stream().anyMatch(f -> f.severity() == Finding.Severity.ERROR) ? 1 : 0;
        } catch (IOException e) {
            System.err.println(CheckEngineCore.NAME + " couldn't compare: " + e.getMessage());
            return 2;
        }
    }
}