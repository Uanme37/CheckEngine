package checkengine.core.scan;

import checkengine.core.model.ModInfo;
import checkengine.core.version.ModVersion;
import java.util.LinkedHashMap;
import java.util.Map;

/** The mods packed inside other jars, as the loader will see them (0.31.3): the newest copy of each. */
public final class PackedIn {
    /** How the loaders write "no version"; their own rule lets it fit any range. */
    public static final String NO_VERSION = "0.0NONE";

    private PackedIn() {}

    /**
     * Mod id to version. A copy whose version can't be read fits any range, whatever the other copies say: not sure is
     * no reason to say a modpack won't start.
     */
    public static Map<String, String> versions(Iterable<ModInfo> packedIn) {
        Map<String, String> out = new LinkedHashMap<>();
        for (ModInfo m : packedIn) {
            String v = m.version() == null || m.version().contains("unknown") ? NO_VERSION : m.version();
            out.merge(m.modId(), v, (a, b) -> a.equals(NO_VERSION) || b.equals(NO_VERSION) ? NO_VERSION
                    : ModVersion.parse(a).compareTo(ModVersion.parse(b)) >= 0 ? a : b);
        }
        return out;
    }
}
