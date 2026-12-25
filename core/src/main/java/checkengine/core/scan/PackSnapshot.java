package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.version.ModVersion;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

/**
 * A fingerprint of a pack that worked: every mod's id, version and file, plus the Minecraft and loader versions.
 * The mod saves one after each successful launch (checkengine/last-good-launch.properties); when the pack later
 * breaks, comparing against it shows what changed ("it worked yesterday").
 *
 * @param time      when it was taken, e.g. "2026-10-08T12:30"
 * @param minecraft Minecraft version, or null
 * @param loader    NeoForge or Forge version, or null
 * @param mods      mod id -> what was installed
 */
public record PackSnapshot(String time, String minecraft, String loader, Map<String, Entry> mods) {
    public static final String FILE = "last-good-launch.properties";

    /**
     * Inside the file: when that launch reached the title screen (milliseconds). Compared instead of the file's
     * modified date, which a copy or restore of the file changes (2026-12-01).
     */
    public static final String STARTED = "started";

    /**
     * Inside the file: how many mods it lists (0.31.2). Another number of them, or no time (the last line), means the
     * file was cut off or damaged: then there is no list, or every mod it lost would look newly added.
     */
    private static final String COUNT = "count";

    public record Entry(String name, String version, String file) {
        public Entry {
            name = checkengine.core.model.Clean.line(name, checkengine.core.model.Clean.NAME);
            version = checkengine.core.model.Clean.line(version, checkengine.core.model.Clean.VERSION);
        }
    }

    /** The pack as it is on disk now (top-level mods only; when a mod is there twice, the newest counts). */
    public static PackSnapshot of(List<ModJar> jars, ScanOptions options) {
        Map<String, Entry> mods = new TreeMap<>();
        for (ModJar jar : jars) {
            for (ModInfo mod : jar.mods()) {
                Entry e = new Entry(mod.name(), mod.version(), jar.fileName());
                mods.merge(mod.modId(), e, (a, b) ->
                        ModVersion.parse(a.version()).compareTo(ModVersion.parse(b.version())) >= 0 ? a : b);
            }
        }
        return new PackSnapshot(LocalDateTime.now().withNano(0).withSecond(0).toString(), options.minecraftVersion(),
                options.neoforgeVersion(), mods);
    }

    public void save(Path checkEngineFolder) throws IOException {
        save(checkEngineFolder, FILE);
    }

    /** Saves under another name, e.g. the mods of the latest launch, whether it worked or not. */
    public void save(Path checkEngineFolder, String fileName) throws IOException {
        save(checkEngineFolder, fileName, -1);
    }

    /** The same with the start time ({@link #STARTED}) inside the file, when {@code startedMillis} is 0 or more. */
    public void save(Path checkEngineFolder, String fileName, long startedMillis) throws IOException {
        Properties p = new Properties();
        p.setProperty("time", time);
        if (startedMillis >= 0) p.setProperty(STARTED, Long.toString(startedMillis));
        if (minecraft != null) p.setProperty("minecraft", minecraft);
        if (loader != null) p.setProperty("loader", loader);
        p.setProperty(COUNT, Integer.toString(mods.size()));
        mods.forEach((id, e) -> p.setProperty("mod." + id, e.version() + "|" + e.file() + "|" + e.name()));
        Files.createDirectories(checkEngineFolder);
        Path tmp = checkEngineFolder.resolve(fileName + ".tmp");
        try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            PropertiesFile.store(p, out, "Check Engine: the mods of the last launch that worked");
        }
        Files.move(tmp, checkEngineFolder.resolve(fileName), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** The last good launch saved in this folder, or null if there isn't one (or it can't be read). */
    public static PackSnapshot load(Path checkEngineFolder) {
        return load(checkEngineFolder, FILE);
    }

    public static PackSnapshot load(Path checkEngineFolder, String fileName) {
        Path file = checkEngineFolder.resolve(fileName);
        if (!Files.isRegularFile(file)) return null;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        Map<String, Entry> mods = new TreeMap<>();
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith("mod.")) continue;
            String[] parts = p.getProperty(key).split("\\|", 3);
            if (parts.length < 3) continue;
            mods.put(key.substring(4), new Entry(parts[2], parts[0], parts[1]));
        }
        String count = p.getProperty(COUNT);
        if (p.getProperty("time") == null || count != null && !count.strip().equals(Integer.toString(mods.size()))) return null;
        return new PackSnapshot(p.getProperty("time"), p.getProperty("minecraft"), p.getProperty("loader"), mods);
    }

    /**
     * When the last start that worked was, if an older version wrote it: one that keeps no start time in the file and
     * knows nothing of a save that waits for the next start. -1 when this version wrote it, or there is none.
     */
    static long writtenByOlder(Path checkEngineFolder) {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(checkEngineFolder.resolve(FILE), StandardCharsets.UTF_8)) {
            p.load(in);
            return p.getProperty(STARTED) != null ? -1 : LocalDateTime.parse(p.getProperty("time"))
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /**
     * When the launch saved in {@code file} reached the title screen: the time stored inside it; for older files
     * without one, the file's modified date. -1 when there is no such file.
     */
    public static long startedAt(Path file) {
        if (!Files.isRegularFile(file)) return -1;
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
            String started = p.getProperty(STARTED);
            if (started != null) return Long.parseLong(started.strip());
        } catch (IOException | RuntimeException e) {
            // no stored time we can read: the file's date
        }
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return -1;
        }
    }

    /** What's different in {@code now} compared to this (older) snapshot. */
    public Changes changesTo(PackSnapshot now) {
        List<Changes.Change> list = new ArrayList<>();
        if (minecraft != null && now.minecraft != null && !minecraft.equals(now.minecraft)) {
            list.add(new Changes.Change(Changes.Type.UPDATED, "minecraft", "Minecraft", minecraft, now.minecraft, null));
        }
        if (loader != null && now.loader != null && !loader.equals(now.loader)) {
            list.add(new Changes.Change(Changes.Type.UPDATED, "loader", "the mod loader", loader, now.loader, null));
        }
        now.mods.forEach((id, e) -> {
            if (id.equals("checkengine")) return; // Check Engine updating itself is never the cause
            Entry old = mods.get(id);
            if (old == null) {
                list.add(new Changes.Change(Changes.Type.ADDED, id, e.name(), null, e.version(), e.file()));
            } else if (!Objects.equals(old.version(), e.version())) {
                list.add(new Changes.Change(Changes.Type.UPDATED, id, e.name(), old.version(), e.version(), e.file()));
            }
        });
        mods.forEach((id, old) -> {
            if (id.equals("checkengine")) return;
            if (!now.mods.containsKey(id)) {
                list.add(new Changes.Change(Changes.Type.REMOVED, id, old.name(), old.version(), null, old.file()));
            }
        });
        return new Changes(time, List.copyOf(list));
    }
}
