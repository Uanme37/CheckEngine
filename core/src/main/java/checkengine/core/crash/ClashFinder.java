package checkengine.core.crash;

import checkengine.core.json.Json;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The other mod in a clash (0.30). "Mixin apply failed a.mixins.json:X -> ItemStack: ... was removed by another
 * injector" names only the mod that broke. Every mod's code patches say in plain annotations which method they change
 * and how, so the jars are read for one that replaces the very call the broken patch holds on to (Redirect), or that
 * whole method (Overwrite). Class files are read as bytes, never loaded and never run.
 *
 * <p>Only after that one kind of crash. The result is "also changes the same code", never "caused": a patch can be
 * switched off by its mod's own settings, and the jar doesn't show that. Several are listed together, none is picked.
 */
public final class ClashFinder {
    /** Group 1: the patch file, 2: its class (from the file's package), 3: the changed class, 4: the broken method. */
    private static final Pattern REMOVED = Pattern.compile("Mixin apply (?:for mod \\S+ )?failed ([A-Za-z0-9_.$-]+\\.json):(\\S+)"
            + " -> ([\\w.$]+): [^\\n]*?::([\\w$]+) was removed by another injector");
    private static final int MAX_ENTRY = 8 * 1024 * 1024;

    /** A patch on one method: how ("Redirect", "Overwrite", "Inject"...), the methods, and the calls it holds on to. */
    record Patch(String config, String handler, String how, List<String> methods, List<String> calls) {}

    private static String lastAsked;
    private static List<String> lastFound;

    private ClashFinder() {}

    /** {@link #find}, read once per launch: the window before loading asks first, the Last crash tab later. */
    static synchronized List<String> findOnce(Path mods, String line) {
        String asked = mods.toAbsolutePath() + "|" + line;
        if (!asked.equals(lastAsked)) {
            lastFound = find(mods, line);
            lastAsked = asked;
        }
        return lastFound;
    }

    /**
     * The jars in {@code mods} that replace the code the broken patch in {@code line} needs: their file names, without
     * the jar of the broken mod itself. Empty when the line is another kind of crash or no jar does.
     */
    public static List<String> find(Path mods, String line) {
        Matcher m = REMOVED.matcher(line == null ? "" : line);
        if (!m.find()) return List.of();
        String config = m.group(1), target = m.group(3).replace('.', '/'), broken = m.group(4);
        Map<String, List<Patch>> byJar = new java.util.TreeMap<>();
        try (Stream<Path> s = Files.list(mods)) {
            List<Path> jars = s.filter(p -> p.getFileName().toString().endsWith(".jar")).toList();
            jars.parallelStream().forEach(p -> {
                List<Patch> patches = new ArrayList<>();
                try (InputStream in = new java.io.BufferedInputStream(Files.newInputStream(p), 1 << 16)) {
                    readJar(in, target, patches, 0);
                } catch (IOException | RuntimeException e) {
                    // a jar that can't be read is not an answer
                }
                if (!patches.isEmpty()) synchronized (byJar) {
                    byJar.put(p.getFileName().toString(), patches);
                }
            });
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        List<Patch> victims = new ArrayList<>();
        Set<String> victimJars = new LinkedHashSet<>();
        byJar.forEach((jar, patches) -> {
            for (Patch p : patches) {
                if (!p.config().equals(config)) continue;
                victimJars.add(jar);
                if (p.handler().equals(broken)) victims.add(p);
            }
        });
        Set<String> out = new LinkedHashSet<>();
        byJar.forEach((jar, patches) -> {
            if (!victimJars.contains(jar) && patches.stream().anyMatch(p -> victims.stream().anyMatch(v -> replaces(p, v)))) out.add(jar);
        });
        return List.copyOf(out);
    }

    private static boolean replaces(Patch other, Patch victim) {
        if (other.methods().stream().noneMatch(a -> victim.methods().stream().anyMatch(b -> same(a, b)))) return false;
        if (other.how().equals("Overwrite")) return true;
        return other.how().equals("Redirect") && other.calls().stream().anyMatch(a -> victim.calls().stream().anyMatch(b -> same(a, b)));
    }

    /** "Lowner;name(args)ret" against another: the parts both have must agree, and both need the name. */
    static boolean same(String a, String b) {
        String[] x = parts(a), y = parts(b);
        for (int i = 0; i < 3; i++) {
            if (i == 1 ? !x[i].equals(y[i]) : !x[i].isEmpty() && !y[i].isEmpty() && !x[i].equals(y[i])) return false;
        }
        return !x[1].isEmpty();
    }

    private static String[] parts(String ref) {
        int args = ref.indexOf('(');
        String head = args < 0 ? ref : ref.substring(0, args);
        int owner = head.startsWith("L") ? head.indexOf(';') : -1;
        return new String[] {owner < 0 ? "" : head.substring(0, owner + 1), head.substring(owner + 1), args < 0 ? "" : ref.substring(args)};
    }

    private static void readJar(InputStream in, String target, List<Patch> out, int depth) throws IOException {
        Map<String, byte[]> classes = new HashMap<>();
        Map<String, String> texts = new HashMap<>();
        List<byte[]> inner = new ArrayList<>();
        byte[] needle = target.getBytes(StandardCharsets.UTF_8);
        ZipInputStream zip = new ZipInputStream(in);
        for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
            String n = e.getName();
            if (n.endsWith(".class")) {
                // patch classes live in a package called mixin (or mixins): everything else is skipped unread
                if (!n.toLowerCase(java.util.Locale.ROOT).contains("mixin")) continue;
                byte[] b = zip.readNBytes(MAX_ENTRY);
                if (contains(b, needle)) classes.put(n.substring(0, n.length() - 6), b);
            } else if (n.endsWith(".json") && n.indexOf('/') < 0) {
                texts.put(n, new String(zip.readNBytes(MAX_ENTRY), StandardCharsets.UTF_8));
            } else if (depth < 2 && n.endsWith(".jar")) {
                inner.add(zip.readAllBytes());
            }
        }
        if (!classes.isEmpty()) patches(classes, texts, target, out);
        for (byte[] jar : inner) readJar(new ByteArrayInputStream(jar), target, out, depth + 1);
    }

    private static boolean contains(byte[] in, byte[] what) {
        outer:
        for (int i = 0; i <= in.length - what.length; i++) {
            for (int j = 0; j < what.length; j++) if (in[i + j] != what[j]) continue outer;
            return true;
        }
        return false;
    }

    /** The patches on {@code target} that this jar's patch files list, their names turned into the game's own. */
    private static void patches(Map<String, byte[]> classes, Map<String, String> texts, String target, List<Patch> out) {
        for (Map.Entry<String, String> t : texts.entrySet()) {
            if (!t.getValue().contains("\"package\"")) continue;
            try {
                Map<String, Object> config = Json.parseObject(t.getValue());
                String pack = String.valueOf(config.get("package")).replace('.', '/');
                Map<?, ?> names = config.get("refmap") instanceof String r && texts.containsKey(r)
                        && Json.parseObject(texts.get(r)).get("mappings") instanceof Map<?, ?> all ? all : Map.of();
                for (String list : List.of("mixins", "client", "server")) {
                    if (!(config.get(list) instanceof List<?> l)) continue;
                    for (Object c : l) {
                        String cls = pack + "/" + String.valueOf(c).replace('.', '/');
                        byte[] bytes = classes.get(cls);
                        if (bytes == null) continue;
                        Map<?, ?> own = names.get(cls) instanceof Map<?, ?> o ? o : Map.of();
                        new ClassFile(bytes).read(t.getKey(), target, own, out);
                    }
                }
            } catch (IOException | RuntimeException e) {
                // one patch file that can't be read: the others still count
            }
        }
    }

    /** Just enough of a class file: its constants, its methods and the annotations on them. */
    private static final class ClassFile {
        private final DataInputStream in;
        private Object[] pool;

        ClassFile(byte[] bytes) {
            in = new DataInputStream(new ByteArrayInputStream(bytes));
        }

        void read(String config, String target, Map<?, ?> names, List<Patch> out) throws IOException {
            in.skipNBytes(8);
            int n = in.readUnsignedShort();
            pool = new Object[n];
            for (int i = 1; i < n; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> pool[i] = in.readUTF();
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
                    case 5, 6 -> {
                        in.skipNBytes(8);
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> in.skipNBytes(2);
                    case 15 -> in.skipNBytes(3);
                    default -> throw new IOException("not a class file this reader knows");
                }
            }
            in.skipNBytes(6);
            in.skipNBytes(2L * in.readUnsignedShort());
            List<Patch> found = new ArrayList<>();
            for (int members = 0; members < 2; members++) {
                int count = in.readUnsignedShort();
                for (int i = 0; i < count; i++) {
                    in.skipNBytes(2);
                    String name = utf(), descriptor = utf();
                    for (Map<String, Object> a : annotations()) {
                        String how = String.valueOf(a.get("@")).replaceAll("^.*/|;$", "");
                        if (how.equals("Overwrite")) {
                            found.add(new Patch(config, name, how, List.of(real(name, names) + descriptor), List.of()));
                        } else if (a.containsKey("method")) {
                            List<String> calls = new ArrayList<>();
                            for (Object at : list(a.get("at"))) {
                                if (at instanceof Map<?, ?> m && m.get("target") instanceof String s) calls.add(real(s, names));
                            }
                            found.add(new Patch(config, name, how, list(a.get("method")).stream().map(x -> real(x.toString(), names)).toList(), calls));
                        }
                    }
                }
            }
            for (Map<String, Object> a : annotations()) {
                if (!String.valueOf(a.get("@")).endsWith("/Mixin;")) continue;
                Set<String> targets = new LinkedHashSet<>();
                list(a.get("value")).forEach(v -> targets.add(v.toString().replaceAll("^L|;$", "")));
                list(a.get("targets")).forEach(v -> targets.add(v.toString().replace('.', '/')));
                if (targets.contains(target)) out.addAll(found);
            }
        }

        private static String real(String ref, Map<?, ?> names) {
            return names.get(ref) instanceof String s && !s.isBlank() ? s : ref;
        }

        private static List<?> list(Object o) {
            return o == null ? List.of() : o instanceof List<?> l ? l : List.of(o);
        }

        private String utf() throws IOException {
            return String.valueOf(pool[in.readUnsignedShort()]);
        }

        private List<Map<String, Object>> annotations() throws IOException {
            List<Map<String, Object>> out = new ArrayList<>();
            int count = in.readUnsignedShort();
            for (int i = 0; i < count; i++) {
                String name = utf();
                long size = Integer.toUnsignedLong(in.readInt());
                if (!name.equals("RuntimeVisibleAnnotations") && !name.equals("RuntimeInvisibleAnnotations")) {
                    in.skipNBytes(size);
                    continue;
                }
                int n = in.readUnsignedShort();
                for (int j = 0; j < n; j++) out.add(annotation());
            }
            return out;
        }

        private Map<String, Object> annotation() throws IOException {
            Map<String, Object> out = new HashMap<>();
            out.put("@", utf());
            int n = in.readUnsignedShort();
            for (int i = 0; i < n; i++) out.put(utf(), value());
            return out;
        }

        private Object value() throws IOException {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 's', 'c' -> {
                    return utf();
                }
                case 'e' -> {
                    in.skipNBytes(4);
                    return "";
                }
                case '@' -> {
                    return annotation();
                }
                case '[' -> {
                    List<Object> l = new ArrayList<>();
                    int n = in.readUnsignedShort();
                    for (int i = 0; i < n; i++) l.add(value());
                    return l;
                }
                default -> {
                    in.skipNBytes(2);
                    return "";
                }
            }
        }
    }
}
