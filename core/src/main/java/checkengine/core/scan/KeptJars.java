package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The jars of the last launch that worked, kept as hard links in checkengine/lastgood/mods/. A hard link is a second
 * name for the same file: it takes no extra space while the mod is still in mods/, and when the launcher removes the
 * jar for an update, the old version lives on here, so "Go back" can put it back. Never a copy: if links can't be made
 * (another drive, a drive that has none, no rights), nothing is kept and one plain note says why.
 * Each kept jar's size and SHA-1 are written down: a jar changed in place (same file, new contents) no longer matches,
 * and isn't used.
 */
public final class KeptJars {
    public static final String FOLDER = "lastgood";
    static final String INDEX = "kept.properties";

    /** A kept jar's record: size, last-modified time and SHA-1 when it was kept. */
    record Kept(long size, long modified, String sha1) {}

    private KeptJars() {}

    /**
     * Links every jar in {@code modsFolder} into {@code into}/lastgood/mods (into = the pending folder, see
     * GoodLaunch). Returns null, or the note to show when nothing could be kept.
     */
    public static String keep(Path modsFolder, Path checkEngineFolder, Path into) throws IOException {
        Path store = into.resolve(FOLDER);
        Path mods = store.resolve("mods");
        GoodLaunch.clear(store);
        Files.createDirectories(mods);
        Map<String, Kept> before = index(checkEngineFolder.resolve(FOLDER));
        if (linkMarked(modsFolder.getParent())) return keepNoLinks(modsFolder, checkEngineFolder, store, before);
        Map<String, Kept> now = new TreeMap<>();
        String note = null;
        List<Path> jars;
        try (Stream<Path> s = Files.list(modsFolder)) {
            jars = s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .filter(Files::isRegularFile).sorted().toList();
        }
        for (Path jar : jars) {
            String name = jar.getFileName().toString();
            Path link = mods.resolve(name);
            Path oldLink = checkEngineFolder.resolve(FOLDER).resolve("mods").resolve(name);
            Kept old = before.get(name);
            try {
                if (jar.toFile().canWrite()) {
                    Files.createLink(link, jar);
                } else {
                    // A read-only jar (0.31.2): a second name for it would be read-only too, and Windows then never
                    // lets it go. So a copy without the mark; the copy from last time when nothing changed.
                    if (old != null && old.size() == Files.size(jar) && old.modified() == Files.getLastModifiedTime(jar).toMillis()
                            && Files.isRegularFile(oldLink) && !Files.isSameFile(oldLink, jar)) {
                        Files.createLink(link, oldLink);
                        now.put(name, old);
                        continue;
                    }
                    Files.copy(jar, link, StandardCopyOption.COPY_ATTRIBUTES);
                    link.toFile().setWritable(true);
                }
            } catch (UnsupportedOperationException e) {
                note = "Can't keep old versions here: this drive doesn't support it.";
                break;
            } catch (FileSystemException e) {
                note = why(e, jar, checkEngineFolder);
                if (note != null) break;
                continue; // just this jar (held open, odd name): the rest still get kept
            }
            long size = Files.size(jar);
            long modified = Files.getLastModifiedTime(jar).toMillis();
            // Same file as last time and untouched: no need to read it again (big packs have gigabytes of jars)
            String sha = old != null && old.size() == size && old.modified() == modified && Files.exists(oldLink)
                    && Files.isSameFile(oldLink, jar) ? old.sha1() : sha1(jar);
            now.put(name, new Kept(size, modified, sha));
        }
        if (note != null) GoodLaunch.clear(mods);
        Properties p = new Properties();
        now.forEach((n, k) -> p.setProperty(n, k.size() + "|" + k.modified() + "|" + k.sha1()));
        if (note != null) p.setProperty("#note", note);
        try (Writer out = Files.newBufferedWriter(store.resolve(INDEX), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: jars of the last launch that worked, kept as hard links in mods/");
        }
        return note;
    }

    /** The Go back tab's line in a Prism Launcher or MultiMC instance. */
    public static final String PRISM_NOTE = "In Prism Launcher, Go back can't bring back an older version of an updated mod, or a mod that was deleted.";

    /**
     * Prism Launcher and MultiMC mark every mod file that has a second name ("hard linked elsewhere"): a player saw it
     * on every mod (2026-12-14). Their instance has instance.cfg one folder above the game folder.
     */
    public static boolean linkMarked(Path gameDir) {
        if (gameDir == null) return false;
        Path up = gameDir.toAbsolutePath().normalize().getParent();
        return up != null && Files.isRegularFile(up.resolve("instance.cfg"));
    }

    /**
     * {@link #keep} where links show as a mark (Prism, MultiMC): no new links. Of the jars kept before, one that is
     * still the same file as a jar in mods/ has two names: it goes (the mod is still there, so nothing is lost). One
     * that is no longer in mods/ is the only copy of an old version: it stays (0.30).
     */
    private static String keepNoLinks(Path modsFolder, Path checkEngineFolder, Path store, Map<String, Kept> before)
            throws IOException {
        Path mods = store.resolve("mods");
        Path old = checkEngineFolder.resolve(FOLDER).resolve("mods");
        Map<String, Kept> now = new TreeMap<>();
        for (Map.Entry<String, Kept> e : before.entrySet()) {
            Path kept = old.resolve(e.getKey());
            if (!Files.isRegularFile(kept) || alsoIn(kept, modsFolder, e.getKey())) continue;
            // the only copy: it moves to the new set by a second name inside Check Engine's own folder (the old set
            // is removed once the new one is in place)
            try {
                Files.createLink(mods.resolve(e.getKey()), kept);
            } catch (IOException | UnsupportedOperationException ex) {
                Files.copy(kept, mods.resolve(e.getKey()));
            }
            now.put(e.getKey(), e.getValue());
        }
        Properties p = new Properties();
        now.forEach((n, k) -> p.setProperty(n, k.size() + "|" + k.modified() + "|" + k.sha1()));
        p.setProperty("#note", PRISM_NOTE);
        try (Writer out = Files.newBufferedWriter(store.resolve(INDEX), StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: old versions kept (Prism: no copies of mods that are in mods/)");
        }
        return PRISM_NOTE;
    }

    /** Whether {@code kept} is the same file as the jar of that name in mods/, on or switched off. */
    private static boolean alsoIn(Path kept, Path modsFolder, String name) {
        for (Path p : new Path[] {modsFolder.resolve(name), checkengine.core.strip.StripMine.offFile(modsFolder, name)}) {
            try {
                if (Files.exists(p) && Files.isSameFile(p, kept)) return true;
            } catch (IOException ignored) {
                // can't tell: treat it as the only copy and keep it
            }
        }
        return false;
    }

    /** A note when links can't be made in this folder at all, or null when it was just this one jar. */
    private static String why(FileSystemException e, Path jar, Path checkEngineFolder) {
        try {
            if (!Files.getFileStore(jar).equals(Files.getFileStore(checkEngineFolder))) {
                return "Can't keep old versions here: Check Engine's folder is on another drive.";
            }
        } catch (IOException ignored) {
            // can't tell
        }
        if (e instanceof AccessDeniedException) return null; // the game holds this jar open: skip it
        String msg = String.valueOf(e.getReason()).toLowerCase(Locale.ROOT);
        if (msg.contains("not supported") || msg.contains("incorrect function")) {
            return "Can't keep old versions here: this drive doesn't support it.";
        }
        if (msg.contains("privilege") || msg.contains("permission")) {
            return "Can't keep old versions here: no rights to make links in this folder.";
        }
        return null;
    }

    /** The note from the last keep ("Check Engine's folder is on another drive"), or null. */
    public static String note(Path checkEngineFolder) {
        Path file = checkEngineFolder.resolve(FOLDER).resolve(INDEX);
        if (!Files.isRegularFile(file)) return null;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        return p.getProperty("#note");
    }

    /**
     * The kept copy of {@code jarName}, or null when there's none or it was changed in place since it was kept (then
     * it's not the old version any more, so it must not be put back).
     */
    public static Path usable(Path checkEngineFolder, String jarName) {
        Path store = checkEngineFolder.resolve(FOLDER);
        Kept k = index(store).get(jarName);
        Path link = store.resolve("mods").resolve(jarName);
        if (k == null || !Files.isRegularFile(link)) return null;
        try {
            return Files.size(link) == k.size() && sha1(link).equals(k.sha1()) ? link : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Whether {@code file} is no longer the jar that was kept under {@code jarName} (another size or SHA-1). False
     * when that jar was never kept: there is nothing to compare it with.
     */
    public static boolean changedSinceKept(Path checkEngineFolder, String jarName, Path file) {
        Kept k = index(checkEngineFolder.resolve(FOLDER)).get(jarName);
        if (k == null) return false;
        try {
            return Files.size(file) != k.size() || !sha1(file).equals(k.sha1());
        } catch (IOException e) {
            return true; // can't be read: not known to be the old jar
        }
    }

    /** Moves the jars kept in {@code pending} in place of the old set (Check Engine's own links, not player files). */
    static void promote(Path pending, Path checkEngineFolder) throws IOException {
        Path from = pending.resolve(FOLDER);
        if (!Files.isRegularFile(from.resolve(INDEX))) return;
        Path to = checkEngineFolder.resolve(FOLDER);
        // The old kept jars go aside, the new ones move in, and only then the old ones go. A start cut short between
        // the two moves has no kept jars until the next start that worked; the pending set is then moved in.
        Path aside = checkEngineFolder.resolve(FOLDER + "-old");
        GoodLaunch.clear(aside);
        if (Files.exists(to)) Files.move(to, aside, StandardCopyOption.ATOMIC_MOVE);
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        GoodLaunch.clear(aside);
    }

    private static Map<String, Kept> index(Path store) {
        Map<String, Kept> out = new TreeMap<>();
        Path file = store.resolve(INDEX);
        if (!Files.isRegularFile(file)) return out;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return out;
        }
        for (String k : p.stringPropertyNames()) {
            if (k.startsWith("#")) continue;
            String[] parts = p.getProperty(k).split("\\|");
            if (parts.length < 3) continue;
            try {
                out.put(k, new Kept(Long.parseLong(parts[0]), Long.parseLong(parts[1]), parts[2]));
            } catch (NumberFormatException ignored) {
                // skip a broken line
            }
        }
        return out;
    }

    static String sha1(Path file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buf = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(file)) {
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
