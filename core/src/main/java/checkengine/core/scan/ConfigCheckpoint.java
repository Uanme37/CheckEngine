package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.CRC32;

/**
 * The pack's settings as they were on the last launch that worked: a copy of every config file (config/,
 * defaultconfigs/, kubejs/), kept in checkengine/config-checkpoint/. One mistyped value in a config can break a whole
 * pack while every mod is fine, so this says which configs changed since it worked, and puts them back on request.
 * Only text files are kept (no images or archives), and only the ones that changed are copied again.
 */
public final class ConfigCheckpoint {
    static final String FOLDER = "config-checkpoint";
    private static final String INDEX = "index.properties";
    private static final List<String> ROOTS = List.of("config", "defaultconfigs", "kubejs");
    private static final long MAX_FILE = 2L * 1024 * 1024;

    public enum Kind { CHANGED, ADDED, REMOVED }

    /** @param path relative to the game folder, with forward slashes ("config/create-server.toml") */
    public record Change(Kind kind, String path, long modified) {
        public String describe() {
            return switch (kind) {
                case CHANGED -> "changed " + path;
                case ADDED -> "added " + path;
                case REMOVED -> "removed " + path;
            };
        }
    }

    private ConfigCheckpoint() {}

    /** Remembers every config file as it is now, straight in the checkpoint (the CLI, tests). */
    public static void save(Path gameDir, Path checkEngineFolder) throws IOException {
        save(gameDir, checkEngineFolder, checkEngineFolder);
    }

    /**
     * Called on the title screen: saves the configs into {@code into} (the pending folder, see GoodLaunch), copying
     * only the files that differ from the checkpoint in {@code checkEngineFolder}. {@link #promote} merges them in
     * once the launch counts as worked.
     */
    public static void save(Path gameDir, Path checkEngineFolder, Path into) throws IOException {
        Path base = checkEngineFolder.resolve(FOLDER);
        Path store = into.resolve(FOLDER);
        Map<String, String> old = index(base);
        Map<String, String> now = new TreeMap<>();
        for (Map.Entry<String, Path> e : files(gameDir).entrySet()) {
            String sum = checksum(e.getValue());
            now.put(e.getKey(), sum);
            Path copy = store.resolve("files").resolve(e.getKey());
            if (sum.equals(old.get(e.getKey())) && Files.isRegularFile(base.resolve("files").resolve(e.getKey()))) {
                continue;
            }
            copy(e.getValue(), copy);
        }
        Properties p = new Properties();
        p.putAll(now);
        p.setProperty("#saved", LocalDateTime.now().withNano(0).toString());
        Files.createDirectories(store);
        try (Writer out = Files.newBufferedWriter(store.resolve(INDEX), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: config files of the last launch that worked (copies in files/)");
        }
    }

    /** Check Engine's own copy never takes over a read-only mark: Windows would not let it be replaced (0.31.2). */
    private static void copy(Path from, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        writable(to);
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        writable(to);
    }

    private static void writable(Path ours) {
        if (Files.isRegularFile(ours) && !ours.toFile().canWrite()) ours.toFile().setWritable(true);
    }

    /**
     * Whether {@code c} can go back: a file new since it worked only moves away; for the others the saved copy has to
     * be there and still say what it said when it was saved (0.31.2).
     */
    public static boolean canGoBack(Path checkEngineFolder, Change c) {
        return c.kind() == Kind.ADDED || intact(checkEngineFolder, c.path(), index(checkEngineFolder.resolve(FOLDER)));
    }

    private static boolean intact(Path checkEngineFolder, String path, Map<String, String> index) {
        Path saved = savedCopy(checkEngineFolder, path);
        try {
            return Files.isRegularFile(saved) && checksum(saved).equals(index.get(path));
        } catch (IOException e) {
            return false;
        }
    }

    /** Moves configs saved by {@link #save(Path, Path, Path)} in {@code pending} into the checkpoint. */
    static void promote(Path pending, Path checkEngineFolder) throws IOException {
        Path from = pending.resolve(FOLDER);
        if (!Files.isRegularFile(from.resolve(INDEX))) return;
        Path store = checkEngineFolder.resolve(FOLDER);
        Path files = from.resolve("files");
        if (Files.isDirectory(files)) {
            try (Stream<Path> s = Files.walk(files)) {
                for (Path p : s.filter(Files::isRegularFile).toList()) {
                    Path to = store.resolve("files").resolve(files.relativize(p).toString());
                    Files.createDirectories(to.getParent());
                    writable(to);
                    Files.move(p, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.createDirectories(store);
        Files.move(from.resolve(INDEX), store.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Takes in the config files written between {@code from} and {@code until} (ms): what mods and the player changed
     * in game during a session that worked (map settings, shaders...). Those are part of the working pack, so Go back
     * leaves them alone. Files edited after the game closed are not touched: those may be what broke it.
     */
    static void refresh(Path gameDir, Path checkEngineFolder, long from, long until) throws IOException {
        Path store = checkEngineFolder.resolve(FOLDER);
        Map<String, String> index = index(store);
        if (index.isEmpty()) return;
        boolean changed = false;
        for (Map.Entry<String, Path> e : files(gameDir).entrySet()) {
            long m = modified(e.getValue());
            if (m < from || m > until) continue;
            String sum = checksum(e.getValue());
            if (sum.equals(index.get(e.getKey()))) continue;
            Path copy = store.resolve("files").resolve(e.getKey());
            copy(e.getValue(), copy);
            index.put(e.getKey(), sum);
            changed = true;
        }
        if (!changed) return;
        Properties p = new Properties();
        p.putAll(index);
        p.setProperty("#saved", LocalDateTime.now().withNano(0).toString());
        try (Writer out = Files.newBufferedWriter(store.resolve(INDEX), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: config files of the last launch that worked (copies in files/)");
        }
    }

    // ---- config files mods write back by themselves (0.30) ----

    /** checkengine/config-rewrites.properties: config path -> how many working launches in a row the game changed it in. */
    static final String REWRITES = "config-rewrites.properties";
    /** Changed while the game ran in this many working launches in a row: the mod rewrites it, nobody edited it. */
    static final int REWRITTEN_AFTER = 2;

    /**
     * Call when a launch is settled as one that worked, before its configs go into the checkpoint. Counts each config
     * file the running game changed between {@code from} and {@code until} (ms). A file it left alone this time starts
     * over: only a file that changes every time is the mod's own doing.
     */
    static void countRewrites(Path gameDir, Path checkEngineFolder, long from, long until) {
        try {
            Map<String, String> old = index(checkEngineFolder.resolve(FOLDER));
            if (old.isEmpty()) return;
            Properties before = rewrites(checkEngineFolder), now = new Properties();
            for (Map.Entry<String, Path> e : files(gameDir).entrySet()) {
                String was = old.get(e.getKey());
                long m = modified(e.getValue());
                if (was == null || m < from || m > until || was.equals(checksum(e.getValue()))
                        || sameButComments(e.getValue(), savedCopy(checkEngineFolder, e.getKey()))) continue;
                now.setProperty(e.getKey(), Integer.toString(count(before, e.getKey()) + 1));
            }
            if (now.equals(before)) return;
            try (Writer out = Files.newBufferedWriter(checkEngineFolder.resolve(REWRITES), StandardCharsets.UTF_8)) {
                PropertiesFile.store(now, out, "Check Engine: config files the game changed by itself in the last working launches");
            }
        } catch (IOException | RuntimeException ignored) {
            // then they are listed as changes, as before
        }
    }

    private static Properties rewrites(Path checkEngineFolder) {
        Properties p = new Properties();
        Path file = checkEngineFolder.resolve(REWRITES);
        if (!Files.isRegularFile(file)) return p;
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return new Properties();
        }
        return p;
    }

    private static int count(Properties rewrites, String path) {
        try {
            return Integer.parseInt(rewrites.getProperty(path, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * As {@link #changes(Path, Path)}; {@code rewritten} gets the changed files that are no change: a mod writes them back in every launch ({@link #REWRITTEN_AFTER}
     * working ones in a row), and this time too the game was running when the file was written. An edit made while the
     * game was closed is always a change.
     */
    public static List<Change> changes(Path gameDir, Path checkEngineFolder, List<String> rewritten) {
        return compare(gameDir, checkEngineFolder, rewritten);
    }

    /** Which config files differ from the last launch that worked, newest change first. Empty when there's no checkpoint. */
    public static List<Change> changes(Path gameDir, Path checkEngineFolder) {
        return compare(gameDir, checkEngineFolder, new ArrayList<>());
    }

    /** The changes; the files mods rewrite by themselves go into {@code rewritten} instead. */
    private static List<Change> compare(Path gameDir, Path checkEngineFolder, List<String> rewritten) {
        Map<String, String> old = index(checkEngineFolder.resolve(FOLDER));
        if (old.isEmpty()) return List.of();
        Properties rewrites = rewrites(checkEngineFolder);
        LaunchRecord.Ran ran = LaunchRecord.ran(checkEngineFolder);
        List<Change> out = new ArrayList<>();
        Map<String, Path> now = files(gameDir);
        for (Map.Entry<String, Path> e : now.entrySet()) {
            String before = old.get(e.getKey());
            if (before == null) {
                out.add(new Change(Kind.ADDED, e.getKey(), modified(e.getValue())));
            } else {
                try {
                    // Only comments changed (many mods stamp the date on every start): that never breaks a pack
                    if (!before.equals(checksum(e.getValue()))
                            && !sameButComments(e.getValue(), savedCopy(checkEngineFolder, e.getKey()))) {
                        long m = modified(e.getValue());
                        if (count(rewrites, e.getKey()) >= REWRITTEN_AFTER && ran.during(m)) rewritten.add(e.getKey());
                        else out.add(new Change(Kind.CHANGED, e.getKey(), m));
                    }
                } catch (IOException ignored) {
                    // unreadable right now: can't tell
                }
            }
        }
        for (String path : old.keySet()) {
            // a checkpoint from an older version can still list Check Engine's own settings: not a change
            if (!now.containsKey(path) && notOurs(Path.of(path))) out.add(new Change(Kind.REMOVED, path, 0));
        }
        out.sort((a, b) -> Long.compare(b.modified(), a.modified()));
        return out;
    }

    /**
     * Puts back the configs of the last launch that worked. The current versions are moved to
     * checkengine/config-undo-&lt;date&gt;/ first (nothing is deleted). Returns that folder, or null when nothing changed.
     */
    public static Path restore(Path gameDir, Path checkEngineFolder) throws IOException {
        return restore(gameDir, checkEngineFolder, undoFolder(checkEngineFolder));
    }

    /** checkengine/config-undo-&lt;now&gt;: where the configs that go away are kept. */
    public static Path undoFolder(Path checkEngineFolder) {
        return checkEngineFolder.resolve("config-undo-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss")));
    }

    /**
     * As {@link #restore(Path, Path)}, keeping the configs that go away in {@code undo}. May be called again with the
     * same folder when a file was locked: a config whose own text is already in there went back the first time, so it
     * is left alone (what's live now is what a mod wrote since, and the player's text is never written over). A locked
     * file doesn't stop the others; it's an error once they are done.
     */
    public static Path restore(Path gameDir, Path checkEngineFolder, Path undo) throws IOException {
        List<Change> changes = changes(gameDir, checkEngineFolder);
        if (changes.isEmpty()) return null;
        Path store = checkEngineFolder.resolve(FOLDER).resolve("files");
        Map<String, String> index = index(checkEngineFolder.resolve(FOLDER));
        IOException failed = null;
        for (Change c : changes) {
            try {
                Path live = checkengine.core.strip.GoBack.inside(gameDir, c.path());
                // never out of the game folder, and never a damaged or missing copy over the player's file (0.31.2)
                if (live == null || c.kind() != Kind.ADDED && !intact(checkEngineFolder, c.path(), index)) continue;
                if (Files.isRegularFile(live)) {
                    Path keep = undo.resolve(c.path());
                    if (Files.exists(keep)) continue;
                    Files.createDirectories(keep.getParent());
                    Files.move(live, keep);
                }
                Path saved = store.resolve(c.path());
                if (c.kind() != Kind.ADDED && Files.isRegularFile(saved)) {
                    Files.createDirectories(live.getParent());
                    Files.copy(saved, live);
                }
            } catch (IOException e) {
                if (failed == null) failed = e;
            }
        }
        if (failed != null) throw failed;
        return undo;
    }

    /** The saved copy of {@code path} ("config/x.toml") from the last launch that worked; may not exist. */
    public static Path savedCopy(Path checkEngineFolder, String path) {
        return checkEngineFolder.resolve(FOLDER).resolve("files").resolve(path);
    }

    /**
     * Puts back one file as it was when the pack last worked (or takes it away if it's new since then). The current
     * version goes to checkengine/config-undo-&lt;date&gt;/ first. Returns where it went, or null if there was none.
     */
    public static Path restoreOne(Path gameDir, Path checkEngineFolder, String path) throws IOException {
        Path live = checkengine.core.strip.GoBack.inside(gameDir, path);
        Map<String, String> index = index(checkEngineFolder.resolve(FOLDER));
        if (live == null || index.containsKey(path) && !intact(checkEngineFolder, path, index)) return null; // left as it is (0.31.2)
        Path kept = null;
        if (Files.isRegularFile(live)) {
            kept = checkEngineFolder.resolve("config-undo-"
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"))).resolve(path);
            Files.createDirectories(kept.getParent());
            Files.move(live, kept, StandardCopyOption.REPLACE_EXISTING);
        }
        Path saved = savedCopy(checkEngineFolder, path);
        if (Files.isRegularFile(saved)) {
            Files.createDirectories(live.getParent());
            Files.copy(saved, live, StandardCopyOption.REPLACE_EXISTING);
        }
        return kept;
    }

    /** Config text files by path relative to the game folder. */
    static Map<String, Path> files(Path gameDir) {
        Map<String, Path> out = new TreeMap<>();
        for (String root : ROOTS) {
            Path dir = gameDir.resolve(root);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.walk(dir)) {
                s.filter(Files::isRegularFile).filter(ConfigCheckpoint::isText).filter(ConfigCheckpoint::notOurs).forEach(p ->
                        out.put(gameDir.relativize(p).toString().replace('\\', '/'), p));
            } catch (IOException | RuntimeException ignored) {
                // skip what can't be read
            }
        }
        return out;
    }

    /** Check Engine's own settings: Go back must not undo a modpack maker's switches, a config search must not move them. */
    private static boolean notOurs(Path p) {
        String name = p.getFileName().toString();
        return !name.equals(PackInfo.FILE) && !name.equals(PackInfo.EXAMPLE_FILE);
    }

    /**
     * What a config file says, as one short text: the same for two files {@link #sameButComments} calls the same by
     * their lines. "-" when there is no such file.
     */
    public static String fingerprint(Path file) {
        if (!Files.isRegularFile(file)) return "-";
        try {
            List<String> lines = withoutComments(file);
            if (!file.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(js|ts|zs|mcfunction)$")) {
                java.util.Collections.sort(lines);
            }
            CRC32 crc = new CRC32();
            crc.update(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
            return Long.toHexString(crc.getValue());
        } catch (IOException | RuntimeException e) {
            return "?";
        }
    }

    /** Whether two config files differ only in comment lines ("#..." or "//..."). */
    static boolean sameButComments(Path a, Path b) {
        if (!Files.isRegularFile(b)) return false;
        try {
            List<String> la = withoutComments(a), lb = withoutComments(b);
            if (la.equals(lb)) return true;
            // The same lines in another order: a mod wrote its own file back (FTB Chunks reorders its list on every
            // start). Not for scripts, where the order of the lines is the program, and not for JSON: its keys are
            // compared below, and the order of its lists can matter.
            if (!a.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(js|ts|zs|mcfunction|json|json5)$")
                    && la.size() == lb.size()) {
                List<String> sa = new ArrayList<>(la), sb = new ArrayList<>(lb);
                java.util.Collections.sort(sa);
                java.util.Collections.sort(sb);
                if (sa.equals(sb)) return true;
            }
            // Some mods write their JSON back with the same settings in another order: nothing changed
            return a.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json") && Canonical.same(
                    Files.readString(a, StandardCharsets.UTF_8), Files.readString(b, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** JSON with the keys of every object in a fixed order. Lists keep their order: that can matter. */
    private static final class Canonical {
        private final String t;
        private int i;

        private Canonical(String t) {
            this.t = t;
        }

        static boolean same(String a, String b) {
            return new Canonical(a).whole().equals(new Canonical(b).whole());
        }

        private String whole() {
            String v = value();
            space();
            if (i != t.length()) throw new IllegalArgumentException("not JSON");
            return v;
        }

        private void space() {
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
        }

        private String value() {
            space();
            char ch = t.charAt(i);
            if (ch == '{') {
                i++;
                java.util.TreeMap<String, String> keys = new java.util.TreeMap<>();
                space();
                if (t.charAt(i) == '}') {
                    i++;
                    return "{}";
                }
                while (true) {
                    space();
                    String key = string();
                    space();
                    if (t.charAt(i++) != ':') throw new IllegalArgumentException("not JSON");
                    keys.put(key, value());
                    space();
                    char next = t.charAt(i++);
                    if (next == '}') return keys.toString();
                    if (next != ',') throw new IllegalArgumentException("not JSON");
                }
            }
            if (ch == '[') {
                i++;
                List<String> items = new ArrayList<>();
                space();
                if (t.charAt(i) == ']') {
                    i++;
                    return "[]";
                }
                while (true) {
                    items.add(value());
                    space();
                    char next = t.charAt(i++);
                    if (next == ']') return items.toString();
                    if (next != ',') throw new IllegalArgumentException("not JSON");
                }
            }
            if (ch == '"') return string();
            int start = i;
            while (i < t.length() && ",}] \t\r\n".indexOf(t.charAt(i)) < 0) i++;
            if (start == i) throw new IllegalArgumentException("not JSON");
            return t.substring(start, i);
        }

        private String string() {
            if (t.charAt(i) != '"') throw new IllegalArgumentException("not JSON");
            int start = i++;
            while (t.charAt(i) != '"') i += t.charAt(i) == '\\' ? 2 : 1;
            i++;
            return t.substring(start, i);
        }
    }

    private static List<String> withoutComments(Path p) throws IOException {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        String mark = n.matches(".*\\.(properties|toml|cfg|conf|ini|yml|yaml)$") ? "#"
                : n.matches(".*\\.(json5|js|ts|zs)$") ? "//" : null;
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            if (mark != null && line.strip().startsWith(mark)) continue;
            out.add(line.stripTrailing());
        }
        return out;
    }

    private static boolean isText(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!n.matches(".*\\.(toml|json|json5|cfg|conf|properties|txt|snbt|nbt|yml|yaml|ini|js|ts|zs|csv|mcmeta)$")) {
            return false;
        }
        try {
            return Files.size(p) <= MAX_FILE;
        } catch (IOException e) {
            return false;
        }
    }

    private static String checksum(Path p) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(Files.readAllBytes(p));
        return Long.toHexString(crc.getValue());
    }

    private static Map<String, String> index(Path store) {
        Map<String, String> out = new TreeMap<>();
        Path file = store.resolve(INDEX);
        if (!Files.isRegularFile(file)) return out;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return out;
        }
        for (String k : p.stringPropertyNames()) if (!k.startsWith("#")) out.put(k, p.getProperty(k));
        return out;
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
