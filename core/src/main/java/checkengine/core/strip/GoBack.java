package checkengine.core.strip;

import checkengine.core.PropertiesFile;
import checkengine.core.model.ModJar;
import checkengine.core.model.Side;
import checkengine.core.scan.Changes;
import checkengine.core.scan.ConfigCheckpoint;
import checkengine.core.scan.KeptJars;
import checkengine.core.scan.PackSnapshot;
import checkengine.core.scan.ScanOptions;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * "Go back to when it worked": everything since the last launch that worked, undone in one go. New mods are switched
 * off (with what needs them), updated mods get their old jar back from the kept links (KeptJars) and the new one
 * switched off, removed mods come back from the kept links, and the configs go back (ConfigCheckpoint). Nothing is
 * deleted: jars are renamed to .disabled, changed configs move to checkengine/config-undo-&lt;date&gt;/, and
 * {@link #putBack} undoes all of it.
 */
public final class GoBack {
    /** checkengine/go-back.properties: what the last Go back did, for Put it back. */
    public static final String FILE = "go-back.properties";
    /** Old jars to put in once the new jar of the same name is out of the way (it was locked). */
    static final String PENDING_FILE = "go-back-pending.txt";
    /** Record keys "placed.<jar>": the SHA-256 of an old jar Go back placed in mods/. */
    private static final String HASH = "placed.";
    /** Where Put it back moves the old versions Go back placed: Check Engine's kept copies, never cleared. */
    public static final String KEPT_OLD = "kept-old-versions";
    /** Record key "after": the jars that are on once Go back is done (their names, hashed). */
    private static final String AFTER = "after";
    /** Record keys "config_after.<path>": what a config file says once Go back put it back ("-" = it isn't there). */
    private static final String CONFIG_AFTER = "config_after.";
    /**
     * A note the title screen leaves with what it saves: the mods are no longer as Go back left them. When that
     * launch then counts as one that worked, the record is set aside ({@link #tidy}).
     */
    public static final String MOVED_ON = "go-back-moved-on.txt";
    /** A record set aside is renamed to this plus the time: never deleted, and nothing in mods/ is touched. */
    static final String RETIRED = "go-back-retired-";

    /** An old version to put back: {@code oldJar} from the kept links, and {@code newJar} to switch off (or null). */
    public record Restore(String name, String oldJar, String newJar) {}

    /**
     * @param turnOff  new jars to switch off (with the jars that need them)
     * @param restore  old versions that can be put back (updated, or removed)
     * @param notKept  "Create 6.0.4": changed mods whose old jar wasn't kept, so they stay as they are
     * @param configs  config files that go back
     * @param note     why no old jars were kept at all ("on another drive"), or null
     * @param since    when the pack last worked ("2026-10-28T10:00"), or null
     * @param jarNames jar file -> the name of the mod in it, as the jar calls itself: lines name mods, not files
     * @param rewritten config files a mod writes back in every launch: not changes, only counted (0.30)
     */
    public record Plan(List<String> turnOff, List<Restore> restore, List<String> notKept,
                       List<ConfigCheckpoint.Change> configs, String note, String since, Map<String, String> jarNames,
                       List<String> rewritten) {
        public Plan(List<String> turnOff, List<Restore> restore, List<String> notKept,
                    List<ConfigCheckpoint.Change> configs, String note, String since, Map<String, String> jarNames) {
            this(turnOff, restore, notKept, configs, note, since, jarNames, List.of());
        }

        public Plan(List<String> turnOff, List<Restore> restore, List<String> notKept,
                    List<ConfigCheckpoint.Change> configs, String note, String since) {
            this(turnOff, restore, notKept, configs, note, since, Map.of());
        }

        /** The mod in {@code jar} by its own name, or the file name when the jar gave none. */
        public String nameOf(String jar) {
            String n = jarNames == null ? null : jarNames.get(jar);
            return n == null || n.isBlank() ? jar : n;
        }

        /** Whether there are mods to change (not only configs). */
        public boolean hasMods() {
            return !turnOff.isEmpty() || !restore.isEmpty();
        }

        /** "28 Oct 10:00" for the header, or null when that isn't known. */
        public String lastWorkedShort() {
            String s = lastWorked();
            return s == null ? null : s.substring("Last worked: ".length());
        }

        /** "Last worked: 28 Oct 10:00", or null when that isn't known. */
        public String lastWorked() {
            if (since == null) return null;
            try {
                return "Last worked: " + LocalDateTime.parse(since).format(
                        java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH));
            } catch (RuntimeException e) {
                return "Last worked: " + since.replace('T', ' ');
            }
        }

        public boolean isEmpty() {
            return turnOff.isEmpty() && restore.isEmpty() && configs.isEmpty();
        }

        /**
         * What to say when Go back has nothing to do. Never "nothing changed" while mods did change and only their old
         * jars weren't kept: those are listed.
         */
        public List<String> nothingLines() {
            if (notKept.isEmpty()) {
                return List.of("Nothing changed since the modpack last worked (or it never worked with Check Engine installed).");
            }
            List<String> out = new ArrayList<>();
            out.add("Nothing Go back can undo. Changed since the modpack last worked:");
            for (String n : notKept) out.add("  " + n + ": old version not kept, can't put it back");
            return out;
        }

        /** "Turn off 2 new mods, put back the old version of 3 mods, put back 4 config files" */
        public String summary() {
            List<String> parts = new ArrayList<>();
            if (!turnOff.isEmpty()) parts.add("turn off " + count(turnOff.size(), "new mod"));
            long updated = restore.stream().filter(r -> r.newJar() != null).count();
            long removed = restore.size() - updated;
            // the version from when it worked can be the newer one (a mod that went back): not "old" (2026-12-02)
            if (updated > 0) parts.add("switch " + count((int) updated, "mod") + " back to the version" + (updated == 1 ? "" : "s")
                    + " that worked");
            if (removed > 0) parts.add("put back " + count((int) removed, "removed mod"));
            long added = configs.stream().filter(c -> c.kind() == ConfigCheckpoint.Kind.ADDED).count();
            if (configs.size() > added) parts.add("put back " + count((int) (configs.size() - added), "mod settings file"));
            if (added > 0) parts.add("move away " + count((int) added, "new mod settings file"));
            if (parts.isEmpty()) return "Nothing to go back to.";
            String s = String.join(", ", parts);
            return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }

        /** One line per thing that changes, in player words, then what can't be put back. */
        public List<String> lines() {
            List<String> out = new ArrayList<>();
            for (String j : turnOff) out.add("Turn off " + nameOf(j));
            for (Restore r : restore) {
                out.add(r.newJar() != null ? "Switch " + r.name() + " back to the version that worked (" + r.oldJar() + ")"
                        : "Put back " + r.name() + " (" + r.oldJar() + ")");
            }
            for (String n : notKept) out.add(n + ": old version not kept, can't put it back");
            for (ConfigCheckpoint.Change c : configs) {
                out.add(switch (c.kind()) {
                    case CHANGED -> "Put back " + c.path();
                    case REMOVED -> "Bring back " + c.path();
                    case ADDED -> "Move away " + c.path() + " (new since it worked)";
                });
            }
            return out;
        }
    }

    private GoBack() {}

    /** A line of the plan ({@link Plan#lines}) that only counts when the configs go back too. */
    public static boolean aboutConfigs(String line) {
        return line.startsWith("Can't keep your edit") || line.matches("(Put back|Bring back|Move away) (config|defaultconfigs|kubejs)/.*");
    }

    /** What Go back would do now. Empty when there's no last good launch. */
    public static Plan plan(Path gameDir, Path checkEngineFolder) throws IOException {
        Path mods = gameDir.resolve("mods");
        PackSnapshot last = PackSnapshot.load(checkEngineFolder);
        String note = KeptJars.note(checkEngineFolder);
        if (last == null || !Files.isDirectory(mods)) {
            return new Plan(List.of(), List.of(), List.of(), List.of(), note, last == null ? null : last.time());
        }
        List<String> turnOff = UndoNewMods.plan(mods, checkEngineFolder);
        Map<String, ModJar> jars = StripMine.readJars(mods, List.of());
        PackSnapshot now = PackSnapshot.of(new ArrayList<>(jars.values()),
                new ScanOptions(Side.CLIENT, last.minecraft(), last.loader(),
                        Set.of()));
        List<Restore> restore = new ArrayList<>();
        List<String> notKept = new ArrayList<>();
        Set<String> seenOld = new LinkedHashSet<>();
        for (var c : last.changesTo(now).changes()) {
            if (c.type() != Changes.Type.UPDATED
                    && c.type() != Changes.Type.REMOVED) continue;
            PackSnapshot.Entry old = last.mods().get(c.id());
            if (old == null) continue; // Minecraft or the loader: not something Go back can change
            // Never Check Engine itself: going back must not put an older Check Engine in charge of the pack
            if (c.id().equals("checkengine") || old.file().toLowerCase(java.util.Locale.ROOT).startsWith("checkengine")) continue;
            if (!seenOld.add(old.file())) continue; // one jar with several mods
            String newJar = c.type() == Changes.Type.UPDATED ? c.file() : null;
            // Same jar as when it worked, only its version read differently ("${version}" in one reader): unchanged
            if (old.file().equals(newJar) && unchanged(checkEngineFolder, mods.resolve(newJar), old.version(),
                    c.to())) continue;
            // A switched-off jar is only "the old version" while it is still the file that worked: one changed in
            // place since then (another size or SHA-1 than was kept) is never switched back on (0.27).
            Path offJar = StripMine.offFile(mods, old.file());
            boolean switchedOff = newJar == null && Files.isRegularFile(offJar)
                    && !KeptJars.changedSinceKept(checkEngineFolder, old.file(), offJar);
            if (KeptJars.usable(checkEngineFolder, old.file()) != null || switchedOff) {
                restore.add(new Restore(old.name(), old.file(), newJar));
            } else {
                notKept.add(old.name() + " " + old.version());
            }
        }
        List<String> rewritten = new ArrayList<>();
        List<ConfigCheckpoint.Change> configs = new ArrayList<>();
        for (ConfigCheckpoint.Change c : ConfigCheckpoint.changes(gameDir, checkEngineFolder, rewritten)) {
            if (ConfigCheckpoint.canGoBack(checkEngineFolder, c)) configs.add(c);
            else notKept.add(c.path()); // its kept copy is damaged or gone (0.31.2)
        }
        Map<String, String> names = new java.util.HashMap<>();
        for (String j : turnOff) {
            ModJar jar = jars.get(j);
            String n = jar == null || jar.mods().isEmpty() ? null : jar.mods().get(0).displayName();
            if (n != null && !n.isBlank() && !n.contains("$")) names.put(j, n.strip());
        }
        return new Plan(turnOff, restore, notKept, configs, note, last.time(), Map.copyOf(names), rewritten);
    }

    /** Whether {@code live} is still the jar that was kept (or its version is just a placeholder that wasn't read). */
    private static boolean unchanged(Path checkEngineFolder, Path live, String oldVersion, String newVersion) {
        if (String.valueOf(oldVersion).contains("${") || String.valueOf(newVersion).contains("${")) return true;
        Path kept = KeptJars.usable(checkEngineFolder, live.getFileName().toString());
        try {
            return kept != null && Files.isRegularFile(live) && (Files.isSameFile(kept, live)
                    || Files.size(kept) == Files.size(live) && Files.mismatch(kept, live) == -1);
        } catch (IOException e) {
            return false;
        }
    }

    /** Mods and configs, now (the CLI, the window before the game loads). */
    public static List<String> apply(Path gameDir, Path checkEngineFolder, Plan plan) throws IOException {
        return apply(gameDir, checkEngineFolder, plan, true, false);
    }

    /**
     * Does the plan. The record for Put it back is written first and kept up to date, so a Go back cut short can still
     * be put back. Returns the jars the game holds open (NeoForge 26.1): those are switched off, and their old versions
     * put in, at the next start.
     *
     * @param configs      false: "Mods only", the configs stay as they are
     * @param configsLater true when the game is running: mods save their configs as the game closes, so the configs
     *                     go back at the next start instead (applyPending)
     */
    public static List<String> apply(Path gameDir, Path checkEngineFolder, Plan plan, boolean configs,
                                     boolean configsLater) throws IOException {
        Path mods = gameDir.resolve("mods");
        List<String> off = new ArrayList<>(plan.turnOff());
        for (Restore r : plan.restore()) if (r.newJar() != null && !off.contains(r.newJar())) off.add(r.newJar());
        List<String> putIn = new ArrayList<>();
        List<String> on = new ArrayList<>();
        for (Restore r : plan.restore()) {
            Path offJar = StripMine.offFile(mods, r.oldJar());
            boolean switchedOff = r.newJar() == null && Files.isRegularFile(offJar)
                    && !Files.exists(mods.resolve(r.oldJar()))
                    && !KeptJars.changedSinceKept(checkEngineFolder, r.oldJar(), offJar);
            if (switchedOff) on.add(r.oldJar());
            else if (KeptJars.usable(checkEngineFolder, r.oldJar()) != null) putIn.add(r.oldJar());
        }
        // A Go back that was never put back: this one adds to its record, so Put it back still undoes both. (A second
        // record used to replace the first, and the first Go back's mods could no longer be put back.) Its configs
        // already went back to when it worked: this time only the mods do.
        if (damaged(checkEngineFolder)) retire(checkEngineFolder); // kept under another name
        Properties earlier = load(checkEngineFolder.resolve(FILE));
        boolean earlierConfigs = earlier != null && earlier.getProperty("configs") != null;
        boolean withConfigs = configs && !plan.configs().isEmpty() && !earlierConfigs;
        Path undo = withConfigs ? ConfigCheckpoint.undoFolder(checkEngineFolder) : null;
        Properties p = new Properties();
        p.setProperty("time", LocalDateTime.now().withNano(0).toString());
        // Put it back says "including what made it crash" only when something crashed (0.30 round, F12)
        if (crashedSince(checkEngineFolder, plan.since()) || (earlier != null && earlier.getProperty("crashed") != null)) {
            p.setProperty("crashed", "true");
        }
        p.setProperty("off", joined(earlier, "off", off));
        p.setProperty("in", joined(earlier, "in", putIn));
        p.setProperty("on", joined(earlier, "on", on));
        // what each old jar placed in mods/ holds: Put it back moves only a file that still matches
        if (earlier != null) {
            for (String k : earlier.stringPropertyNames()) if (k.startsWith(HASH)) p.setProperty(k, earlier.getProperty(k));
        }
        for (String f : putIn) {
            Path kept = KeptJars.usable(checkEngineFolder, f);
            if (kept != null) p.setProperty(HASH + f, sha256(kept));
        }
        if (earlierConfigs) {
            for (String k : List.of("configs", "added_configs", "configs_pending")) {
                if (earlier.getProperty(k) != null) p.setProperty(k, earlier.getProperty(k));
            }
            for (String k : earlier.stringPropertyNames()) if (k.startsWith(CONFIG_AFTER)) p.setProperty(k, earlier.getProperty(k));
        }
        // the jars that are on once this is done: a later start with other jars means the player has moved on
        Set<String> after = liveJars(mods);
        after.removeAll(off);
        after.addAll(putIn);
        after.addAll(on);
        p.setProperty(AFTER, namesHash(after));
        if (undo != null) {
            p.setProperty("configs", gameDir.relativize(undo).toString().replace('\\', '/'));
            p.setProperty("added_configs", String.join("|", plan.configs().stream()
                    .filter(c -> c.kind() == ConfigCheckpoint.Kind.REMOVED).map(ConfigCheckpoint.Change::path).toList()));
            if (configsLater) p.setProperty("configs_pending", "true");
            // what each of them says once it is back: the only thing a Go back without mods can be compared with (0.30)
            for (ConfigCheckpoint.Change c : plan.configs()) {
                p.setProperty(CONFIG_AFTER + c.path(), c.kind() == ConfigCheckpoint.Kind.ADDED ? "-"
                        : ConfigCheckpoint.fingerprint(ConfigCheckpoint.savedCopy(checkEngineFolder, c.path())));
            }
        }
        // The record first: whatever happens next, Put it back knows everything Go back may have touched
        store(checkEngineFolder.resolve(FILE), p);
        // The pack this session saved as "worked" isn't the pack on disk any more
        checkengine.core.scan.GoodLaunch.discardPending(checkEngineFolder);

        List<String> locked = StripMine.switchOff(mods, off);
        List<String> later = new ArrayList<>();
        for (String f : on) StripMine.switchOn(mods, f);
        for (String f : putIn) {
            Path kept = KeptJars.usable(checkEngineFolder, f);
            if (kept == null) continue;
            if (Files.exists(mods.resolve(f))) later.add(f); // the new jar has the same name and is still locked
            else putIn(kept, mods.resolve(f));
        }
        if (!later.isEmpty()) {
            Files.createDirectories(checkEngineFolder);
            Files.write(checkEngineFolder.resolve(PENDING_FILE), later, StandardCharsets.UTF_8);
        }
        if (undo != null && !configsLater) ConfigCheckpoint.restore(gameDir, checkEngineFolder, undo);
        return locked;
    }

    /** The earlier record's list {@code key} with {@code now} added, each name once. */
    private static String joined(Properties earlier, String key, List<String> now) {
        Set<String> all = new LinkedHashSet<>(earlier == null ? List.of() : split(earlier.getProperty(key)));
        all.addAll(now);
        return String.join("|", all);
    }

    /**
     * Whether {@code plan} would do something the Go back on record doesn't already cover: true without a record.
     * Right after a Go back in the game the plan still sees what it is undoing (jars the game holds open, configs that
     * go back at the next start), so Go back is offered again only once something new changed.
     */
    public static boolean newSince(Path checkEngineFolder, Plan plan) {
        if (plan == null || plan.isEmpty()) return false;
        Properties p = load(checkEngineFolder.resolve(FILE));
        if (p == null) return true;
        Set<String> off = new HashSet<>(split(p.getProperty("off")));
        Set<String> back = new HashSet<>(split(p.getProperty("in")));
        back.addAll(split(p.getProperty("on")));
        for (String j : plan.turnOff()) if (!off.contains(j)) return true;
        for (Restore r : plan.restore()) {
            if (!back.contains(r.oldJar()) || r.newJar() != null && !off.contains(r.newJar())) return true;
        }
        return !plan.configs().isEmpty() && p.getProperty("configs") == null;
    }

    /** Whether Put it back would switch old versions off again (not only switch mods back on). */
    public static boolean putBackTurnsOff(Path checkEngineFolder) {
        PutBackPlan plan = putBackPlan(gameOf(checkEngineFolder), checkEngineFolder);
        return plan != null && !plan.off().isEmpty();
    }

    /**
     * Whether Put it back would move an old version Go back placed into the kept copies (0.31): only then does the page
     * say "the old versions go back into Check Engine's kept copies". Mods Go back only switched back on are not old
     * versions.
     */
    public static boolean putBackMovesOldVersions(Path checkEngineFolder) {
        Path gameDir = gameOf(checkEngineFolder);
        PutBackPlan plan = putBackPlan(gameDir, checkEngineFolder);
        Properties p = load(checkEngineFolder.resolve(FILE));
        if (plan == null || p == null) return false;
        for (String f : names(gameDir.resolve("mods"), p.getProperty("in"))) if (plan.off().contains(f)) return true;
        return false;
    }

    /** Properties written to a temporary file first, then moved over the real one in one step. */
    static void store(Path file, Properties p) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: what Go back did (Put it back undoes it)");
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * A kept jar back into mods/: a second hard link (no space), or a copy of that one jar when links don't work
     * (copied next to it first, then moved in, so a cut-short copy is never a broken jar in mods/).
     */
    private static void putIn(Path kept, Path target) throws IOException {
        try {
            // Prism and MultiMC mark a mod with a second name as linked: there it is a copy
            if (KeptJars.linkMarked(target.getParent() == null ? null : target.getParent().getParent())) {
                throw new IOException("a copy in Prism");
            }
            Files.createLink(target, kept);
        } catch (IOException | UnsupportedOperationException e) {
            Path part = target.resolveSibling(target.getFileName() + ".part");
            Files.copy(kept, part, StandardCopyOption.REPLACE_EXISTING);
            Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    /**
     * Call before the loader opens the mods folder (after StripMine.applyPending): puts in the old jars that had to
     * wait for a locked jar of the same name.
     */
    public static void applyPending(Path modsFolder, Path checkEngineFolder) {
        applyPendingConfigs(modsFolder.getParent(), checkEngineFolder);
        Path file = checkEngineFolder.resolve(PENDING_FILE);
        if (!Files.isRegularFile(file)) return;
        try {
            List<String> still = new ArrayList<>();
            for (String f : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (f.isBlank()) continue;
                Path kept = KeptJars.usable(checkEngineFolder, f);
                if (kept == null) continue;
                if (Files.exists(modsFolder.resolve(f))) still.add(f);
                else putIn(kept, modsFolder.resolve(f));
            }
            if (still.isEmpty()) Files.deleteIfExists(file); // our own note, done
            else Files.write(file, still, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // try again next start
        }
    }

    /** A Go back from inside the game: its configs go back now, before any mod reads them. */
    public static void applyPendingConfigs(Path gameDir, Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(FILE);
        Properties p = load(file);
        if (p == null) return;
        if (p.getProperty(CONFIGS_BACK) != null) {
            // Put it back, pressed in the last game: the player's configs, before any mod reads them
            try {
                Path undo = inside(gameDir, p.getProperty("configs"));
                if (undo != null && configsBack(gameDir, checkEngineFolder, p, undo, new ArrayList<>())) return; // the rest next start
                for (String k : List.of("configs", "added_configs", CONFIGS_BACK)) p.remove(k);
                if (noMods(p)) Files.deleteIfExists(file); // our own record, done
                else store(file, p);
            } catch (IOException | RuntimeException ignored) {
                // tried again next start
            }
            return;
        }
        if (!"true".equals(p.getProperty("configs_pending"))) return;
        try {
            Path undo = inside(gameDir, p.getProperty("configs"));
            if (undo != null) ConfigCheckpoint.restore(gameDir, checkEngineFolder, undo);
            p.remove("configs_pending");
            store(file, p);
        } catch (IOException | RuntimeException ignored) {
            // tried again next start
        }
    }

    private static Properties load(Path file) {
        if (!Files.isRegularFile(file)) return null;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
            return p;
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    /** A path from one of Check Engine's own files, only when it stays inside {@code dir} (never "../.."). */
    public static Path inside(Path dir, String name) {
        if (name == null || name.isBlank()) return null;
        Path base = dir.toAbsolutePath().normalize();
        Path p = base.resolve(name).normalize();
        return p.startsWith(base) && !p.equals(base) ? p : null;
    }

    /** Whether there's a Go back to put back. */
    public static boolean done(Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(FILE);
        if (!Files.isRegularFile(file)) return false;
        Properties p = load(file);
        return p == null || p.getProperty(CONFIGS_BACK) == null || !noMods(p); // put back already, only the configs wait
    }

    /** Record key: Put it back was pressed while the game ran, the configs go back at the next start (0.31.2). */
    private static final String CONFIGS_BACK = "configs_put_back";

    private static boolean noMods(Properties p) {
        for (String k : List.of("off", "in", "on")) if (!split(p.getProperty(k)).isEmpty()) return false;
        return true;
    }

    /** Whether the record is there but says nothing (emptied, cut off): what is off can only be listed (0.31.2). */
    public static boolean damaged(Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(FILE);
        if (!Files.isRegularFile(file)) return false;
        Properties p = load(file);
        return p == null || p.getProperty("time") == null && p.getProperty("configs") == null && noMods(p);
    }

    /**
     * What Put it back would do, in player words ("Switch 3 mods back on, switch off the 2 mods Go back brought back, put back your
     * configs"), with when Go back ran ("2026-10-28 16:40"); null when there's nothing to put back.
     */
    public static String undoSummary(Path checkEngineFolder) {
        PutBackPlan plan = putBackPlan(gameOf(checkEngineFolder), checkEngineFolder);
        if (plan == null || plan.isEmpty()) return null;
        List<String> parts = new ArrayList<>();
        int on = plan.on().size();
        int old = plan.off().size();
        // "switch", like the rest of the game; what Go back put in can be an old version or a removed mod (2026-12-02)
        if (on > 0) parts.add("switch " + count(on, "mod") + " back on");
        if (old > 0) parts.add("switch off the " + count(old, "mod") + " Go back brought back");
        if (plan.configs()) parts.add("put back your mod settings");
        String s = String.join(", ", parts);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1) + " (Go back ran "
                + checkengine.core.ui.UiText.date(plan.time() == null ? "?" : plan.time()) + ")";
    }

    /**
     * What Put it back would really do now, read from the mods folder as it is, not from the record alone: a jar that
     * is gone, or is no longer the file Go back placed, is not in it.
     *
     * @param on      jars that would be switched back on
     * @param off     jars that would be switched off again (the old versions and removed mods Go back brought back)
     * @param configs whether configs would be put back
     * @param time    when Go back ran, as the record has it
     */
    public record PutBackPlan(List<String> on, List<String> off, boolean configs, String time) {
        public boolean isEmpty() {
            return on.isEmpty() && off.isEmpty() && !configs;
        }
    }

    /** The plan for Put it back, or null when there is no Go back on record. */
    public static PutBackPlan putBackPlan(Path gameDir, Path checkEngineFolder) {
        Properties p = load(checkEngineFolder.resolve(FILE));
        if (p == null || gameDir == null) return null;
        Path mods = gameDir.resolve("mods");
        // jars the game still holds open: Go back's work on them waits for the next start, and Put it back cancels it
        Set<String> offLater = new HashSet<>(lines(checkEngineFolder.resolve(StripMine.PENDING_FILE)));
        Set<String> inLater = new HashSet<>(lines(checkEngineFolder.resolve(PENDING_FILE)));
        List<String> on = new ArrayList<>(), off = new ArrayList<>();
        for (String f : names(mods, p.getProperty("off"))) {
            boolean isOff = Files.isRegularFile(StripMine.offFile(mods, f)) && !Files.exists(mods.resolve(f));
            if (isOff || offLater.contains(f)) on.add(f);
        }
        for (String f : names(mods, p.getProperty("in"))) {
            String hash = p.getProperty(HASH + f);
            Path jar = mods.resolve(f);
            // only the file Go back placed: anything else of that name is never touched
            boolean placed = Files.isRegularFile(jar) && (hash == null || hash.equals(sha256Cached(jar)));
            if (placed || inLater.contains(f)) off.add(f);
        }
        for (String f : names(mods, p.getProperty("on"))) {
            if (Files.isRegularFile(mods.resolve(f)) && !off.contains(f)) off.add(f);
        }
        Path undo = inside(gameDir, p.getProperty("configs"));
        boolean configs = undo != null && p.getProperty(CONFIGS_BACK) == null && ("true".equals(p.getProperty("configs_pending")) || Files.isDirectory(undo));
        return new PutBackPlan(List.copyOf(on), List.copyOf(off), configs, p.getProperty("time"));
    }

    /** Whether a start crashed or failed after the modpack last worked ({@code since}, ISO time; null = unknown: no). */
    static boolean crashedSince(Path checkEngineFolder, String since) {
        if (since == null) return false;
        long from;
        try {
            from = LocalDateTime.parse(since).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return false;
        }
        for (checkengine.core.scan.StartLog.Entry e : checkengine.core.scan.StartLog.load(checkEngineFolder)) {
            if (e.started() > from && (e.end() == checkengine.core.scan.StartLog.End.FAILED
                    || e.end() == checkengine.core.scan.StartLog.End.CRASHED)) return true;
        }
        return false;
    }

    /** Whether the Go back that Put it back would undo came after a crash (see {@link #crashedSince}). */
    public static boolean putBackAfterCrash(Path checkEngineFolder) {
        Properties p = load(checkEngineFolder.resolve(FILE));
        return p != null && p.getProperty("crashed") != null;
    }

    /**
     * The same plan in lines a player reads before pressing Put it back, one per mod, by the mod's own name
     * ("Switch off: Demo Machines"). Empty when there is nothing to put back.
     */
    public static List<String> putBackLines(Path gameDir, Path checkEngineFolder) {
        PutBackPlan plan = putBackPlan(gameDir, checkEngineFolder);
        if (plan == null) return List.of();
        Path mods = gameDir.resolve("mods");
        List<String> out = new ArrayList<>();
        for (String f : plan.off()) out.add("Switch off: " + nameIn(mods, f));
        for (String f : plan.on()) out.add("Switch back on: " + nameIn(mods, f));
        if (plan.configs()) out.add("Put back your mod settings");
        return out;
    }

    /**
     * The mod in a jar that is on or switched off, by its own name; the jar's file name when it gives none. Reads
     * that one jar only (a screen asks), in either metadata file: the name is what is wanted, not the version.
     */
    private static String nameIn(Path mods, String f) {
        Path jar = Files.isRegularFile(mods.resolve(f)) ? mods.resolve(f) : StripMine.offFile(mods, f);
        if (!Files.isRegularFile(jar)) return f;
        try {
            for (boolean legacy : new boolean[] {true, false}) {
                for (checkengine.core.model.ModInfo m : checkengine.core.scan.JarReader.read(jar, legacy).mods()) {
                    String n = m.displayName();
                    if (n != null && !n.isBlank() && !n.contains("$")) return n.strip();
                }
            }
        } catch (RuntimeException e) {
            // the file name it is
        }
        return f;
    }

    /** The game folder a checkengine folder belongs to. */
    private static Path gameOf(Path checkEngineFolder) {
        return checkEngineFolder.toAbsolutePath().getParent();
    }

    private static List<String> lines(Path file) {
        if (!Files.isRegularFile(file)) return List.of();
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).stream().filter(l -> !l.isBlank()).toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** The jars the loader would load: plain files in mods/ whose name ends in .jar. */
    private static Set<String> liveJars(Path mods) {
        Set<String> out = new java.util.TreeSet<>();
        if (!Files.isDirectory(mods)) return out;
        try (var s = Files.list(mods)) {
            for (Path f : s.toList()) {
                String n = f.getFileName().toString();
                if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".jar") && Files.isRegularFile(f)) out.add(n);
            }
        } catch (IOException | RuntimeException e) {
            // an unreadable folder has no jars to compare
        }
        return out;
    }

    private static String namesHash(Set<String> names) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            for (String n : new java.util.TreeSet<>(names)) md.update((n + "\n").getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            return String.join("|", new java.util.TreeSet<>(names));
        }
    }

    /**
     * Whether the mods are no longer as the Go back on record left them: the player added, removed, updated or
     * switched a jar since. False without a record, and while Go back's own work still waits for a locked jar.
     * A record from before 0.27 has no list of jars: there, only the jars it names are looked at.
     */
    public static boolean movedOn(Path gameDir, Path checkEngineFolder) {
        Properties p = load(checkEngineFolder.resolve(FILE));
        if (p == null) return false;
        if (!lines(checkEngineFolder.resolve(PENDING_FILE)).isEmpty()) return false;
        Path mods = gameDir.resolve("mods");
        List<String> off = names(mods, p.getProperty("off"));
        for (String f : lines(checkEngineFolder.resolve(StripMine.PENDING_FILE))) if (off.contains(f)) return false;
        Set<String> live = liveJars(mods);
        String after = p.getProperty(AFTER);
        if (after != null) return !after.equals(namesHash(live)) || configsMovedOn(gameDir, checkEngineFolder, p);
        for (String f : names(mods, p.getProperty("in"))) if (!live.contains(f)) return true;
        for (String f : names(mods, p.getProperty("on"))) if (!live.contains(f)) return true;
        for (String f : off) if (live.contains(f)) return true;
        return false;
    }

    /**
     * For a Go back that only put configs back (0.30): whether one of those configs says something else by now. Then
     * Put it back would no longer undo a Go back, it would put older settings over newer ones. A file a mod writes
     * back by itself in every launch doesn't count, and neither does a record from before 0.30, which doesn't have
     * what they said.
     */
    private static boolean configsMovedOn(Path gameDir, Path checkEngineFolder, Properties p) {
        for (String k : List.of("off", "in", "on")) if (!split(p.getProperty(k)).isEmpty()) return false;
        if (p.getProperty("configs") == null || "true".equals(p.getProperty("configs_pending"))) return false;
        List<String> rewritten = null;
        for (String k : p.stringPropertyNames()) {
            if (!k.startsWith(CONFIG_AFTER)) continue;
            String path = k.substring(CONFIG_AFTER.length());
            Path live = inside(gameDir, path);
            if (live == null || p.getProperty(k).equals(ConfigCheckpoint.fingerprint(live))) continue;
            if (rewritten == null) ConfigCheckpoint.changes(gameDir, checkEngineFolder, rewritten = new ArrayList<>());
            if (!rewritten.contains(path)) return true;
        }
        return false;
    }

    /**
     * The one quiet line before loading (0.30) after mods changed: "3 mods changed since it last worked. Go back is
     * ready." Null when no mod changed, or when Go back couldn't undo any of it. Reads the jars: off the game's thread.
     */
    public static String readyLine(Path gameDir, Path checkEngineFolder, Changes changes) {
        if (changes == null || !checkengine.core.scan.Launcher.jarsAllowed()) return null; // no Go back in this launcher (0.31)
        long n = changes.changes().stream().filter(c -> c.type() != Changes.Type.CONFIG && !c.id().equals("minecraft")
                && !c.id().equals("loader") && !c.id().equals("checkengine")).count();
        if (n == 0) return null;
        try {
            Plan plan = plan(gameDir, checkEngineFolder);
            if (!plan.hasMods()) return null;
            return n == 1 ? checkengine.core.text.Lang.get("window.ready.one") : checkengine.core.text.Lang.get("window.ready.many", n);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Called at every start, once the last launch is settled. Sets the Go back record aside when Put it back no
     * longer means "as you had it before Go back":
     * the player changed mods after that Go back and the game then started fine ({@code startedFineAfterChange}), or
     * nothing on the record can be moved any more. The record is renamed, never deleted; mods/ is not touched.
     * Returns true when it was set aside.
     */
    public static boolean tidy(Path gameDir, Path checkEngineFolder, boolean startedFineAfterChange) {
        try {
            if (!done(checkEngineFolder) || damaged(checkEngineFolder)) return false;
            if (load(checkEngineFolder.resolve(FILE)).getProperty(CONFIGS_BACK) != null) return false; // the configs still wait
            if (startedFineAfterChange) return retire(checkEngineFolder);
            PutBackPlan plan = putBackPlan(gameDir, checkEngineFolder);
            return plan != null && plan.isEmpty() && retire(checkEngineFolder);
        } catch (IOException | RuntimeException e) {
            return false; // tried again next start
        }
    }

    /** go-back.properties becomes go-back-retired-&lt;time&gt;.properties. */
    private static boolean retire(Path checkEngineFolder) throws IOException {
        Path file = checkEngineFolder.resolve(FILE);
        if (!Files.isRegularFile(file)) return false;
        String at = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path to = checkEngineFolder.resolve(RETIRED + at + ".properties");
        for (int i = 2; Files.exists(to); i++) to = checkEngineFolder.resolve(RETIRED + at + "-" + i + ".properties");
        Files.move(file, to);
        return true;
    }

    /**
     * Undoes the last Go back: the old jars it put in go off again (.disabled), the jars it switched off come back on,
     * and the configs it moved away come back. Returns what it put back, in player words.
     */
    public static List<String> putBack(Path gameDir, Path checkEngineFolder) throws IOException {
        return putBackNow(gameDir, checkEngineFolder).said();
    }

    /**
     * What Put it back did, for a screen: one line per mod, by the mod's own name.
     *
     * @param now       what changed now ("Switched off: Demo Machines", "Switched back on: Demo Rails")
     * @param nextStart mods the game holds open (NeoForge 26.1): they are switched off at the next start
     * @param left      what could not be changed and stays on the record
     * @param said      the same in the words the command line tool prints
     */
    public record PutBackResult(List<String> now, List<String> nextStart, List<String> left, List<String> said) {
        static final PutBackResult NOTHING = new PutBackResult(List.of(), List.of(), List.of(), List.of());

        /** Whether the modpack is now as it was before Go back: nothing waits for the next start, nothing is left. */
        public boolean complete() {
            return nextStart.isEmpty() && left.isEmpty();
        }
    }

    private enum Outcome { DONE, GONE, NOT_OURS, FAILED }

    /**
     * {@link #putBack}, saying what really happened. A jar that can't be switched off because the game holds it open
     * goes on the switch-off list for the next start, the way Go back does it (StripMine.applyPending).
     */
    public static PutBackResult putBackNow(Path gameDir, Path checkEngineFolder) throws IOException {
        return putBackNow(gameDir, checkEngineFolder, false);
    }

    /** In a running game mods save their configs as it closes: with {@code gameRunning} configs wait for the next start. */
    public static PutBackResult putBackNow(Path gameDir, Path checkEngineFolder, boolean gameRunning) throws IOException {
        Path mods = gameDir.resolve("mods");
        Path file = checkEngineFolder.resolve(FILE);
        if (damaged(checkEngineFolder)) {
            List<String> off = StripMine.allOff(mods);
            retire(checkEngineFolder); // said now; kept under another name
            List<String> say = new ArrayList<>(List.of(checkengine.core.text.Lang.get("undo.damaged") + "."));
            if (!off.isEmpty()) {
                say.add(checkengine.core.text.Lang.get("undo.damaged.off", String.join(", ", off)));
                say.add(checkengine.core.text.Lang.get("undo.damaged.fix"));
            }
            return new PutBackResult(List.of(), List.of(), say, say);
        }
        Properties p = load(file);
        if (p == null) return PutBackResult.NOTHING;
        PutBackPlan plan = putBackPlan(gameDir, checkEngineFolder);
        if (plan != null && plan.isEmpty()) {
            if (p.getProperty(CONFIGS_BACK) != null) return PutBackResult.NOTHING; // its configs still wait
            // nothing on the record can be moved: the modpack on disk stays as it is, so this start still counts
            retire(checkEngineFolder);
            return PutBackResult.NOTHING;
        }
        checkengine.core.scan.GoodLaunch.changedOnDisk(checkEngineFolder);
        List<String> out = new ArrayList<>();
        List<String> now = new ArrayList<>(), nextStart = new ArrayList<>(), left = new ArrayList<>();
        List<String> later = new ArrayList<>();
        Files.deleteIfExists(checkEngineFolder.resolve(PENDING_FILE));
        List<String> off = names(mods, p.getProperty("off"));
        // jars Go back couldn't switch off yet (locked): they must stay on now
        StripMine.removePending(mods, off);
        List<String> leftIn = new ArrayList<>(), leftOn = new ArrayList<>(), leftOff = new ArrayList<>();
        // The old jars first: an old jar can have the same name as the new one
        for (String f : names(mods, p.getProperty("in"))) {
            String hash = p.getProperty(HASH + f);
            String name = nameIn(mods, f);
            Outcome o = hash == null
                    // a record from before 0.26.0: as those versions did it (rename to .disabled)
                    ? offAgain(mods, checkEngineFolder, f, "Turned off the old " + f, out)
                    : putAway(mods, checkEngineFolder, f, hash, out);
            if (o == Outcome.DONE) now.add("Switched off: " + name);
            else if (o == Outcome.FAILED && offLater(mods, f)) later.add(f);
            else if (o != Outcome.GONE) leftIn.add(f);
            if (o == Outcome.FAILED && !later.contains(f)) left.add("Not changed: " + name);
        }
        for (String f : names(mods, p.getProperty("on"))) {
            String name = nameIn(mods, f);
            Outcome o = offAgain(mods, checkEngineFolder, f, "Turned " + f + " off again", out);
            if (o == Outcome.DONE) now.add("Switched off: " + name);
            else if (o == Outcome.FAILED && offLater(mods, f)) later.add(f);
            else if (o != Outcome.GONE) leftOn.add(f);
            if (o == Outcome.FAILED && !later.contains(f)) left.add("Not changed: " + name);
        }
        if (!later.isEmpty()) {
            // the game holds these open: off at the next start, before the loader opens the mods folder
            StripMine.addPending(mods, later);
            for (String f : later) {
                nextStart.add("Switches off at the next start: " + nameIn(mods, f));
                out.add("Will turn " + f + " off at the next start (the game is using it now)");
            }
        }
        for (String f : off) {
            Path offJar = StripMine.offFile(mods, f), live = mods.resolve(f);
            try {
                if (!Files.isRegularFile(offJar)) continue; // not off (any more): nothing to do
                String name = nameIn(mods, f);
                if (!Files.exists(live)) {
                    Files.move(offJar, live);
                    out.add("Turned " + f + " back on");
                    now.add("Switched back on: " + name);
                } else if (!same(offJar, live)) {
                    leftOff.add(f); // another file has that name now: never overwrite it
                    left.add("Not changed: " + name);
                }
            } catch (IOException e) {
                leftOff.add(f);
                left.add("Not changed: " + nameIn(mods, f));
            }
        }
        int configsBack = out.size();
        boolean configsLeft = false;
        Path undo = inside(gameDir, p.getProperty("configs"));
        // Still waiting for the next start: nothing went back yet, unless one locked file held up the rest (0.31.1)
        boolean waiting = "true".equals(p.getProperty("configs_pending"));
        boolean configsLater = gameRunning && undo != null && Files.isDirectory(undo);
        if (configsLater) {
            // mods save their settings as the game closes, over whatever is put back now (0.31.2)
            nextStart.add("Your mod settings go back at the next start");
            out.add("Will put your mod settings back at the next start (a running mod would write over them)");
        } else if (undo != null && (!waiting || Files.isDirectory(undo))) {
            configsLeft = configsBack(gameDir, checkEngineFolder, p, undo, out);
        }
        if (leftIn.isEmpty() && leftOn.isEmpty() && leftOff.isEmpty() && !configsLeft && !configsLater) {
            Files.deleteIfExists(file); // our own record, not a player file
        } else { // keep what's left, so a second Put it back can finish it
            p.setProperty("in", String.join("|", leftIn));
            p.setProperty("on", String.join("|", leftOn));
            p.setProperty("off", String.join("|", leftOff));
            if (configsLater) p.setProperty(CONFIGS_BACK, "true");
            else if (!configsLeft) p.remove("configs");
            p.remove("configs_pending"); // put back: the next start must not go back again
            store(file, p);
        }
        if (out.size() > configsBack) now.add("Put back your mod settings");
        if (configsLeft) left.add("Some mod settings could not be put back");
        return new PutBackResult(List.copyOf(now), List.copyOf(nextStart), List.copyOf(left), out);
    }

    /** The player's configs from before Go back in place again. True when some couldn't be put back. */
    private static boolean configsBack(Path gameDir, Path checkEngineFolder, Properties p, Path undo, List<String> out)
            throws IOException {
        boolean configsLeft = false;
        Path replaced = ConfigCheckpoint.undoFolder(checkEngineFolder).resolveSibling(
                ConfigCheckpoint.undoFolder(checkEngineFolder).getFileName() + "-before-put-back");
        // configs Go back brought back that the player had removed: move them aside, nothing deleted
        for (String c : split(p.getProperty("added_configs"))) {
            Path live = inside(gameDir, c);
            if (live == null || !Files.isRegularFile(live)) continue;
            moveAside(live, replaced.resolve(c));
        }
        if (Files.isDirectory(undo)) {
            try (var s = Files.walk(undo)) {
                for (Path f : s.filter(Files::isRegularFile).toList()) {
                    String rel = undo.relativize(f).toString().replace('\\', '/');
                    Path live = inside(gameDir, rel);
                    if (live == null) continue;
                    try {
                        // what's there now (changed since Go back) goes aside first: nothing is overwritten
                        if (Files.isRegularFile(live)) moveAside(live, replaced.resolve(rel));
                        Files.createDirectories(live.getParent());
                        Files.move(f, live);
                        out.add("Put back your " + rel);
                    } catch (IOException e) {
                        configsLeft = true;
                    }
                }
            }
        }
        return configsLeft;
    }

    /**
     * Whether a jar that could not be switched off now can be left to the next start: it is still there, and no
     * switched-off file of that name is in the way (the next start renames, it never overwrites).
     */
    private static boolean offLater(Path mods, String f) {
        return Files.isRegularFile(mods.resolve(f)) && !Files.exists(mods.resolve(f + StripMine.DISABLED));
    }

    /**
     * Switches {@code f} off again. A .disabled file of that name already there (an update that kept the file name,
     * or a second round trip) is never overwritten: when it's the same jar (one more link to it, or a copy), this link
     * goes; when it's another jar, this one gets a name of its own. Returns false when it couldn't be done.
     */
    private static Outcome offAgain(Path mods, Path checkEngineFolder, String f, String said, List<String> out) {
        Path jar = mods.resolve(f), disabled = mods.resolve(f + StripMine.DISABLED);
        try {
            if (!Files.isRegularFile(jar)) return Outcome.GONE; // gone already: nothing to switch off
            if (!Files.exists(disabled)) {
                Files.move(jar, disabled);
            } else if (same(jar, disabled) || keptCopy(checkEngineFolder, f, jar)) {
                Files.delete(jar); // a second link (or copy) of a jar that's still kept: nothing is lost
            } else {
                Files.move(jar, unique(mods, f));
            }
            out.add(said);
            return Outcome.DONE;
        } catch (IOException e) {
            return Outcome.FAILED;
        }
    }

    /**
     * An old jar Go back placed goes into Check Engine's kept copies (checkengine/kept-old-versions), so mods/ is
     * exactly as before Go back. Only when it is still the file Go back placed (same name, same SHA-256): anything
     * else in mods/ is never touched. Nothing is deleted: when the kept copies already hold the same bytes, the
     * file in mods/ was just a second copy of them; different bytes under that name: both are kept, and it is said.
     */
    private static Outcome putAway(Path mods, Path checkEngineFolder, String f, String hash, List<String> out) {
        Path jar = mods.resolve(f);
        try {
            if (!Files.isRegularFile(jar)) return Outcome.GONE; // gone already: nothing to move
            if (!hash.equals(sha256(jar))) return Outcome.NOT_OURS; // not the file Go back placed any more: never touched
            Path store = checkEngineFolder.resolve(KEPT_OLD), to = store.resolve(f);
            Files.createDirectories(store);
            if (!Files.exists(to)) {
                Files.move(jar, to);
                out.add("Moved the old " + f + " to Check Engine's kept copies");
            } else if (same(to, jar)) {
                Files.delete(jar); // the kept copies already hold these exact bytes: nothing is lost
                out.add("Moved the old " + f + " to Check Engine's kept copies");
            } else {
                Path both = store.resolve(f + ".go-back-1");
                for (int i = 2; Files.exists(both); i++) both = store.resolve(f + ".go-back-" + i);
                Files.move(jar, both);
                out.add("Moved the old " + f + " to Check Engine's kept copies as " + both.getFileName()
                        + ": a different file of that name was already there, both are kept");
            }
            return Outcome.DONE;
        } catch (IOException e) {
            return Outcome.FAILED;
        }
    }

    /** Hashes of jars already read, by file, size and date: screens ask again and again. */
    private static final Map<String, String> HASHES = new java.util.concurrent.ConcurrentHashMap<>();

    private static String sha256Cached(Path file) {
        try {
            String key = file.toAbsolutePath() + "|" + Files.size(file) + "|" + Files.getLastModifiedTime(file).toMillis();
            String known = HASHES.get(key);
            if (known != null) return known;
            String hash = sha256(file);
            if (HASHES.size() > 200) HASHES.clear();
            HASHES.put(key, hash);
            return hash;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static String sha256(Path file) throws IOException {
        try (var in = Files.newInputStream(file)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Whether {@code jar} is the kept jar of that name (a link to it, or the same bytes). */
    private static boolean keptCopy(Path checkEngineFolder, String f, Path jar) throws IOException {
        Path kept = KeptJars.usable(checkEngineFolder, f);
        return kept != null && same(kept, jar);
    }

    static boolean same(Path a, Path b) throws IOException {
        return Files.isSameFile(a, b) || Files.size(a) == Files.size(b) && Files.mismatch(a, b) == -1;
    }

    /** "create-6.0.3.jar.go-back-2.disabled": a free name the loader skips. */
    private static Path unique(Path mods, String f) {
        for (int i = 1; ; i++) {
            Path p = mods.resolve(f + ".go-back-" + i + StripMine.DISABLED);
            if (!Files.exists(p)) return p;
        }
    }

    /** Moves a file to {@code aside}, or next to it ("x.toml.2") when that name is taken: nothing is written over. */
    static void moveAside(Path live, Path aside) throws IOException {
        Files.createDirectories(aside.getParent());
        Path to = aside;
        for (int i = 2; Files.exists(to); i++) to = aside.resolveSibling(aside.getFileName() + "." + i);
        Files.move(live, to);
    }

    /** Jar names from the record, only plain file names in mods/ (never a path out of it). */
    private static List<String> names(Path mods, String s) {
        return split(s).stream().filter(n -> inside(mods, n) != null && !n.contains("/") && !n.contains("\\"))
                .toList();
    }

    private static List<String> split(String s) {
        return s == null || s.isBlank() ? List.of() : Arrays.asList(s.split("\\|"));
    }

    private static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }
}
