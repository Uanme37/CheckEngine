package checkengine.core.scan;

import checkengine.core.json.Json;
import checkengine.core.model.Side;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Works out what a user pointed us at: a pack/instance folder or a mods folder,
 * and reads anything a launcher left behind (CurseForge's minecraftinstance.json).
 *
 * @param modsFolder the folder with the jars
 * @param options    what we could learn about the pack
 * @param source     where the extra info came from, for the report header (e.g. "CurseForge instance"), or null
 */
public record PackFolder(Path modsFolder, ScanOptions options, String source) {

    public static PackFolder locate(Path path, Side side) throws IOException {
        Path root = path.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IOException("Not a folder: " + root);
        if (!Files.isDirectory(root.resolve("mods"))) {
            // a Prism instance folder: the game's own files are one folder down (0.31.1)
            for (String inner : List.of("minecraft", ".minecraft")) {
                if (Files.isDirectory(root.resolve(inner).resolve("mods"))) {
                    root = root.resolve(inner);
                    break;
                }
            }
        }
        Path mods = root;
        if (Files.isDirectory(root.resolve("mods"))) {
            mods = root.resolve("mods");
        } else if (root.getFileName() != null && root.getFileName().toString().equalsIgnoreCase("mods")
                && root.getParent() != null) {
            root = root.getParent();
        }
        Path cf = root.resolve("minecraftinstance.json");
        if (Files.isRegularFile(cf)) {
            try {
                return new PackFolder(mods, curseForge(Files.readString(cf, StandardCharsets.UTF_8), side),
                        "CurseForge instance");
            } catch (RuntimeException e) {
                // unreadable instance file: fall back to just the jars
            }
        }
        return new PackFolder(mods, ScanOptions.of(side), null);
    }

    /** Reads Minecraft/NeoForge versions and CurseForge's client-only tags from minecraftinstance.json. */
    @SuppressWarnings("unchecked")
    static ScanOptions curseForge(String json, Side side) {
        Map<String, Object> obj = Json.parseObject(json);
        String mc = obj.get("gameVersion") instanceof String s ? s : null;
        String neo = null;
        ScanOptions.Loader kind = ScanOptions.Loader.UNKNOWN;
        if (obj.get("baseModLoader") instanceof Map<?, ?> loader && loader.get("name") instanceof String name) {
            if (name.startsWith("neoforge-")) {
                neo = name.substring("neoforge-".length());
                kind = ScanOptions.Loader.NEOFORGE;
            } else if (name.startsWith("forge-")) {
                neo = name.substring("forge-".length());
                kind = ScanOptions.Loader.FORGE;
            } else if (name.startsWith("fabric-")) {
                kind = ScanOptions.Loader.FABRIC;
            }
        }
        Set<String> clientOnly = new HashSet<>();
        if (obj.get("installedAddons") instanceof List<?> addons) {
            for (Object a : addons) {
                if (!(a instanceof Map<?, ?> addon) || !(addon.get("installedFile") instanceof Map<?, ?> file)) continue;
                if (!(file.get("fileName") instanceof String fileName)) continue;
                if (file.get("gameVersion") instanceof List<?> tags
                        && tags.contains("Client") && !tags.contains("Server")) {
                    clientOnly.add(fileName.toLowerCase(Locale.ROOT));
                }
            }
        }
        return new ScanOptions(side, mc, neo, clientOnly, kind);
    }
}
