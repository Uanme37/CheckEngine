package checkengine.core.scan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The modpack's own name and version, for the one line "Modpack: Demo Realms 2.3" in a file made to be shared. Only
 * from a file the modpack itself brings (its maker's Check Engine file, or the manifest a launcher keeps of the
 * modpack it installed). Never from the folder's name or the name typed into a launcher: a player may have named
 * those after themselves. No such file, no line.
 */
public final class ModpackId {
    private static final int MAX_NAME = 60, MAX_VERSION = 30;

    private ModpackId() {}

    /** "Modpack: Demo Realms 2.3" (or without the version when the file has none), or null. */
    public static String line(Path gameDir) {
        String[] id = read(gameDir);
        return id == null ? null : "Modpack: " + id[0] + (id[1] == null ? "" : " " + id[1]);
    }

    /** The modpack's name from its own info file, or null: for every headline and sentence that names it. */
    public static String name(Path gameDir) {
        String[] id = read(gameDir);
        return id == null ? null : id[0];
    }

    /** {name, version or null}, or null when the modpack has no info file of its own. */
    static String[] read(Path gameDir) {
        if (gameDir == null) return null;
        String name = null, version = null;
        // CurseForge: the "manifest" part of minecraftinstance.json is the installed modpack's own. A profile the
        // player made themselves has none; its top-level "name" is what the player typed and is not used.
        String instance = text(gameDir.resolve("minecraftinstance.json"));
        String manifest = instance == null ? null : object(instance, "manifest");
        if (manifest != null) {
            name = PackInfo.topLevelString(manifest, "name");
            version = PackInfo.topLevelString(manifest, "version");
        }
        // an exported modpack's manifest.json, or Modrinth's modrinth.index.json, left in the folder
        if (name == null) {
            String file = text(gameDir.resolve("manifest.json"));
            if (file != null) {
                name = PackInfo.topLevelString(file, "name");
                version = name == null ? null : PackInfo.topLevelString(file, "version");
            }
        }
        if (name == null) {
            String file = text(gameDir.resolve("modrinth.index.json"));
            if (file != null) {
                name = PackInfo.topLevelString(file, "name");
                version = name == null ? null : PackInfo.topLevelString(file, "versionId");
            }
        }
        // the modpack maker's own name for it wins over a manifest's
        String made = PackInfo.settings(gameDir).getProperty("pack_name");
        if (made != null && !made.isBlank()) name = made.strip();
        name = clean(name, MAX_NAME);
        return name == null ? null : new String[] {name, clean(version, MAX_VERSION)};
    }

    private static String clean(String s, int max) {
        if (s == null) return null;
        String t = s.replaceAll("[\\r\\n\\t]+", " ").strip();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String text(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The text of the object that is the value of {@code key} directly inside the outermost object, or null. */
    static String object(String json, String key) {
        int depth = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
            else if (c == '"') {
                int end = stringEnd(json, i);
                String text = json.substring(i + 1, Math.min(end, json.length()));
                i = end;
                if (depth != 1 || !text.equals(key)) continue;
                int j = i + 1;
                while (j < json.length() && (Character.isWhitespace(json.charAt(j)) || json.charAt(j) == ':')) j++;
                if (j >= json.length() || json.charAt(j) != '{') continue; // null, or a key that is a value elsewhere
                int open = 0;
                for (int k = j; k < json.length(); k++) {
                    char d = json.charAt(k);
                    if (d == '"') k = stringEnd(json, k);
                    else if (d == '{') open++;
                    else if (d == '}' && --open == 0) return json.substring(j, k + 1);
                }
                return null;
            }
        }
        return null;
    }

    private static int stringEnd(String s, int open) {
        for (int i = open + 1; i < s.length(); i++) {
            if (s.charAt(i) == '\\') i++;
            else if (s.charAt(i) == '"') return i;
        }
        return s.length();
    }
}
