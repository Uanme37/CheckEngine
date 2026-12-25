package checkengine.core.scan;

import checkengine.core.json.Json;
import checkengine.core.model.Dependency;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.toml.Toml;
import checkengine.core.version.VersionRange;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Reads mod metadata out of a jar: neoforge.mods.toml, mods.toml, fabric.mod.json, manifest, jar-in-jar. */
public final class JarReader {
    static final String NEO_TOML = "META-INF/neoforge.mods.toml";
    static final String FORGE_TOML = "META-INF/mods.toml";
    static final String FABRIC_JSON = "fabric.mod.json";
    static final String QUILT_JSON = "quilt.mod.json";
    static final String JARJAR = "META-INF/jarjar/metadata.json";
    static final String MANIFEST = "META-INF/MANIFEST.MF";

    /** How deep to follow jars inside jars inside jars. */
    private static final int MAX_NESTING = 3;

    private JarReader() {}

    /** Random access to a jar's files, whether it's on disk or nested inside another jar. */
    private interface Entries {
        byte[] get(String name) throws IOException;
    }

    /** Loader plug-ins (ModLauncher services): not mods, but they load fine and often matter (e.g. Connector). */
    /** Scalable Cat's Force has no mod ID anywhere in its jar: the class it registers says what it is (0.31.4). */
    private static final String SCALA = "kotori_scala", SCALA_CLASS = "com.kotori316.scala_lib.";
    private static final List<String> LANGUAGE_SERVICES = List.of(
            "META-INF/services/net.minecraftforge.forgespi.language.IModLanguageProvider",
            "META-INF/services/net.neoforged.neoforgespi.language.IModLanguageProvider",
            "META-INF/services/net.neoforged.neoforgespi.language.IModLanguageLoader");

    static final List<String> SERVICES = List.of(
            "META-INF/services/cpw.mods.modlauncher.api.ITransformationService",
            "META-INF/services/cpw.mods.modlauncher.serviceapi.ILaunchPluginService",
            "META-INF/services/net.minecraftforge.forgespi.locating.IModLocator",
            "META-INF/services/net.minecraftforge.forgespi.locating.IDependencyLocator",
            "META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider",
            "META-INF/services/net.neoforged.neoforgespi.locating.IModFileCandidateLocator",
            "META-INF/services/net.neoforged.neoforgespi.locating.IDependencyLocator",
            "META-INF/services/net.neoforged.neoforgespi.locating.IModFileReader",
            // early loading windows, e.g. Drippy Loading Screen's
            "META-INF/services/net.neoforged.neoforgespi.earlywindow.ImmediateWindowProvider",
            "META-INF/services/net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper");

    /** Reads a jar that's already in memory (e.g. inside a server pack zip). {@code file} is only for display. */
    public static ModJar read(Path file, byte[] jarBytes) {
        return read(file, jarBytes, false);
    }

    /** @param legacy true for Minecraft 1.20.4 and older (Forge, or NeoForge 1.20.1): prefer META-INF/mods.toml */
    public static ModJar read(Path file, byte[] jarBytes, boolean legacy) {
        try {
            return read(file, inMemory(jarBytes), 0, legacy);
        } catch (IOException | RuntimeException e) {
            return new ModJar(file, ModJar.Kind.BROKEN, List.of(), List.of(), describe(e));
        }
    }

    public static ModJar read(Path file) {
        return read(file, false);
    }

    /** @param legacy true for Minecraft 1.20.4 and older (Forge, or NeoForge 1.20.1): prefer META-INF/mods.toml */
    public static ModJar read(Path file, boolean legacy) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Entries entries = name -> {
                ZipEntry e = zip.getEntry(name);
                if (e == null) return null;
                try (InputStream in = zip.getInputStream(e)) {
                    return bytes(name, in);
                }
            };
            return read(file, entries, 0, legacy).withJava(javaFor(zip));
        } catch (IOException | RuntimeException e) {
            return new ModJar(file, ModJar.Kind.BROKEN, List.of(), List.of(), describe(e));
        }
    }

    /**
     * The Java a jar's code was built for (class file version 65 = Java 21), from its first few classes; the lowest
     * of them, so one odd class doesn't count. 0 with fewer than 3 classes: a data jar with a tiny helper class
     * (never loaded) isn't a mod that needs that Java. Multi-release copies in META-INF are skipped.
     */
    static int javaFor(ZipFile zip) {
        int lowest = Integer.MAX_VALUE;
        int seen = 0;
        for (java.util.Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements() && seen < 5; ) {
            ZipEntry entry = e.nextElement();
            String name = entry.getName();
            if (!name.endsWith(".class") || name.startsWith("META-INF/") || name.endsWith("module-info.class")) continue;
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] head = in.readNBytes(8);
                if (head.length < 8 || (head[0] & 0xFF) != 0xCA || (head[1] & 0xFF) != 0xFE) continue;
                lowest = Math.min(lowest, (((head[6] & 0xFF) << 8) | (head[7] & 0xFF)) - 44);
                seen++;
            } catch (IOException | RuntimeException ex) {
                return 0;
            }
        }
        return seen < 3 ? 0 : lowest;
    }

    private static ModJar read(Path file, Entries entries, int depth, boolean legacy) throws IOException {
        Manifest manifest = manifest(entries.get(MANIFEST));
        String jarVersion = manifest == null ? null : manifest.getMainAttributes().getValue("Implementation-Version");
        String modType = manifest == null ? null : manifest.getMainAttributes().getValue("FMLModType");

        List<ModInfo> nested = depth < MAX_NESTING ? nestedMods(file, entries, depth, legacy) : List.of();
        String moduleName = manifest == null ? null : manifest.getMainAttributes().getValue("Automatic-Module-Name");
        if ("org.sinytra.connector".equals(moduleName)) {
            // Sinytra Connector: a loader plug-in that runs Fabric mods. Its own mod jar isn't listed as jar-in-jar.
            String v = jarVersion != null ? jarVersion : "unknown";
            nested = new java.util.ArrayList<>(nested);
            nested.add(new ModInfo("connector", v, "Sinytra Connector", List.of()));
            nested.add(new ModInfo("connectormod", v, "Sinytra Connector", List.of()));
            return new ModJar(file, ModJar.Kind.LIBRARY, List.of(), List.copyOf(nested), null);
        }

        for (String s : LANGUAGE_SERVICES) {
            byte[] says = entries.get(s);
            if (says == null || !text(says).contains(SCALA_CLASS)) continue;
            nested = new java.util.ArrayList<>(nested);
            nested.add(new ModInfo(SCALA, jarVersion != null ? jarVersion : "unknown", "Scalable Cat's Force", List.of()));
            return new ModJar(file, ModJar.Kind.LIBRARY, List.of(), List.copyOf(nested), null);
        }

        // Some jars carry both: mods.toml for 1.20.1 Forge and neoforge.mods.toml for 1.21 NeoForge.
        // The loader only reads its own, so read the one this pack's loader would.
        byte[] neo = entries.get(NEO_TOML);
        byte[] forge = entries.get(FORGE_TOML);
        if (legacy && forge != null) {
            return parsedToml(file, ModJar.Kind.FORGE, forge, jarVersion, nested);
        }
        if (neo != null) {
            return parsedToml(file, ModJar.Kind.NEOFORGE, neo, jarVersion, nested);
        }
        if (forge != null) {
            return parsedToml(file, ModJar.Kind.FORGE, forge, jarVersion, nested);
        }
        // Loader plug-ins that also carry fabric.mod.json (e.g. Preloading Tricks) load on (Neo)Forge as plug-ins.
        boolean service = false;
        for (String s : SERVICES) service |= entries.get(s) != null;
        if (service) return new ModJar(file, ModJar.Kind.LIBRARY, List.of(), nested, null);

        byte[] fabric = entries.get(FABRIC_JSON);
        if (fabric == null) fabric = entries.get(QUILT_JSON);
        if (fabric != null) {
            return new ModJar(file, ModJar.Kind.FABRIC, fabricMods(fabric), nested, null);
        }
        // Mods another mod loads itself: The Impossible Library's multiversion mods (Music Triggers 7)
        boolean loadedByMod = manifest != null && (manifest.getMainAttributes().getValue("TILMultiversionMods") != null
                || manifest.getMainAttributes().getValue("TILMultiversionCoreMods") != null);
        if (modType != null || loadedByMod || entries.get(JARJAR) != null) {
            return new ModJar(file, ModJar.Kind.LIBRARY, List.of(), nested, null);
        }
        return new ModJar(file, ModJar.Kind.UNKNOWN, List.of(), nested, null);
    }

    private static ModJar parsedToml(Path file, ModJar.Kind kind, byte[] toml, String jarVersion, List<ModInfo> nested) {
        try {
            return new ModJar(file, kind, modsFromToml(text(toml), jarVersion, kind == ModJar.Kind.NEOFORGE), nested, null);
        } catch (RuntimeException e) {
            return new ModJar(file, kind, List.of(), nested, "its mods.toml can't be read: " + describe(e));
        }
    }

    /**
     * The languages a mod can be written in, by the name in its modLoader line, which is also the ID of the mod that
     * teaches the game that language. Only ones seen in real jars, asked for and provided (0.31.4): Kotlin for Forge,
     * Scalable Cat's Force, GroovyModLoader, Kritter. Any other is left to the loader's own message.
     */
    private static final java.util.Set<String> LANGUAGES = java.util.Set.of("kotlinforforge", SCALA, "gml", "kritter");

    static boolean isLanguage(String modLoader) {
        return LANGUAGES.contains(modLoader);
    }

    /** Turns neoforge.mods.toml text into mods. Public so the in-game side can reuse it. */
    public static List<ModInfo> modsFromToml(String tomlText, String jarVersion) {
        return modsFromToml(tomlText, jarVersion, true);
    }

    /**
     * @param neoforgeToml true for neoforge.mods.toml, where NeoForge ignores the old "mandatory" key (a dependency
     *                     with no "type" is required); false for Forge's mods.toml, where "mandatory" still counts
     */
    @SuppressWarnings("unchecked")
    static List<ModInfo> modsFromToml(String tomlText, String jarVersion, boolean neoforgeToml) {
        Map<String, Object> toml = Toml.parse(tomlText);
        Map<String, Object> depsTable = toml.get("dependencies") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        // A mod written in Kotlin loads through Kotlin for Forge: without it the loader stops, also when the mod doesn't
        // list it as something it needs (0.31.3; the other languages 0.31.4). Any version: the loader's own message
        // covers a wrong one.
        String language = str(toml.get("modLoader"));
        List<ModInfo> mods = new ArrayList<>();
        for (Map<String, Object> mod : tables(toml.get("mods"))) {
            String id = str(mod.get("modId"));
            if (id == null) continue;
            String version = str(mod.get("version"));
            if (version == null) version = "unknown";
            if (version.contains("${file.jarVersion}")) {
                version = version.replace("${file.jarVersion}", jarVersion != null ? jarVersion : "unknown");
            }
            List<Dependency> deps = new ArrayList<>();
            for (Map<String, Object> d : tables(depsTable.get(id))) {
                String depId = str(d.get("modId"));
                if (depId == null) continue;
                Dependency.Type type;
                if (d.containsKey("type")) {
                    type = Dependency.Type.parse(str(d.get("type")));
                } else if (!neoforgeToml && d.get("mandatory") instanceof Boolean b) { // Forge format
                    type = b ? Dependency.Type.REQUIRED : Dependency.Type.OPTIONAL;
                } else {
                    type = Dependency.Type.REQUIRED;
                }
                deps.add(new Dependency(depId, type, VersionRange.parseLenient(str(d.get("versionRange"))),
                        Dependency.DepSide.parse(str(d.get("side"))), str(d.get("reason")),
                        str(d.get("referralUrl"))));
            }
            if (language != null && LANGUAGES.contains(language) && !id.equals(language)
                    && deps.stream().noneMatch(d -> d.modId().equals(language))) {
                deps.add(new Dependency(language, Dependency.Type.REQUIRED, VersionRange.parseLenient("*"),
                        Dependency.DepSide.BOTH, null, null));
            }
            String displayTest = str(mod.get("displayTest"));
            mods.add(new ModInfo(id, version, str(mod.get("displayName")), List.copyOf(deps),
                    displayTest != null ? displayTest : "MATCH_VERSION",
                    authors(mod.get("authors") != null ? mod.get("authors") : toml.get("authors"))));
        }
        return List.copyOf(mods);
    }

    /** "authors" is one text or a list of names. */
    private static String authors(Object o) {
        if (!(o instanceof List<?> list)) return str(o);
        return str(String.join(", ", list.stream().map(String::valueOf).toList()));
    }

    private static List<ModInfo> fabricMods(byte[] json) {
        try {
            Map<String, Object> obj = Json.parseObject(text(json));
            Object quilt = obj.get("quilt_loader");
            if (quilt instanceof Map<?, ?> q) obj = castMap(q);
            String id = str(obj.get("id"));
            if (id == null) return List.of();
            Object meta = obj.get("metadata");
            String name = str(obj.get("name"));
            if (name == null && meta instanceof Map<?, ?> mm) name = str(mm.get("name"));
            String version = str(obj.get("version"));
            return List.of(new ModInfo(id, version == null ? "unknown" : version, name, List.of()));
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Mods inside jar-in-jar libraries listed in META-INF/jarjar/metadata.json. */
    private static List<ModInfo> nestedMods(Path outer, Entries entries, int depth, boolean legacy) {
        List<ModInfo> found = new ArrayList<>();
        try {
            byte[] meta = entries.get(JARJAR);
            if (meta == null) return List.of();
            for (Map<String, Object> jar : tables(Json.parseObject(text(meta)).get("jars"))) {
                String path = str(jar.get("path"));
                if (path == null) continue;
                byte[] bytes = entries.get(path);
                if (bytes == null) continue;
                ModJar inner = read(outer.resolve(path), inMemory(bytes), depth + 1, legacy);
                if (inner.kind() == ModJar.Kind.NEOFORGE || inner.kind() == ModJar.Kind.FORGE) {
                    found.addAll(inner.mods());
                }
                found.addAll(inner.nestedMods());
            }
        } catch (IOException | RuntimeException ignored) {
            // A broken nested jar shouldn't sink the outer one. NeoForge would complain about it itself.
        }
        return List.copyOf(found);
    }

    /** An info file is a few KB. One far bigger is damaged or made to use up the memory (0.31.4). */
    private static final int MAX_INFO = 1024 * 1024;

    private static byte[] bytes(String name, InputStream in) throws IOException {
        if (name.endsWith(".jar")) return in.readAllBytes();
        // a signed jar lists every file it has in its manifest
        int max = name.equals(MANIFEST) ? 32 * MAX_INFO : MAX_INFO;
        byte[] b = in.readNBytes(max + 1);
        if (b.length > max) throw new IOException("its " + name.substring(name.lastIndexOf('/') + 1) + " is far too big");
        return b;
    }

    private static Entries inMemory(byte[] jarBytes) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                String n = e.getName();
                if (n.equals(NEO_TOML) || n.equals(FORGE_TOML) || n.equals(JARJAR) || n.equals(MANIFEST)
                        || n.equals(FABRIC_JSON) || n.endsWith(".jar") || SERVICES.contains(n) || LANGUAGE_SERVICES.contains(n)) {
                    files.put(n, bytes(n, in));
                }
            }
        }
        return files::get;
    }

    private static Manifest manifest(byte[] bytes) {
        if (bytes == null) return null;
        try {
            return new Manifest(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> tables(Object o) {
        if (o instanceof List<?> list) {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Object item : list) if (item instanceof Map) out.add((Map<String, Object>) item);
            return out;
        }
        if (o instanceof Map) return List.of((Map<String, Object>) o);
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    private static String str(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String text(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    /** Why a jar can't be read, for the warnings screen: no folder path and no Java error name (2026-12-02). */
    static String describe(Exception e) {
        String m = e instanceof java.nio.file.FileSystemException fs && fs.getReason() != null ? fs.getReason() : e.getMessage();
        if (m == null || m.isBlank()) return "the file is damaged";
        return m.replaceAll("(?i)[a-z]:[\\\\/][^\\s,;)]*|(?<![\\w.])/(?:Users|home)/[^\\s,;)]*", "the file").strip();
    }
}
