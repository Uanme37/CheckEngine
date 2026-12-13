package checkengine.core.scan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Plugin jars in the mods folder (Forge 1.20.1): jars the loader runs before mods are found. One of them can add
 * mods after Check Engine's check, so the check stays quiet next to a plugin it doesn't know. The ones listed here
 * were looked at and add no mod but their own, so they no longer silence it.
 */
public final class PluginJars {
    /**
     * A class each known jar carries. Presence only: nothing is read from the jar but this name.
     * Crash Assistant (Forge 1.19 to 1.20.1): one dependency locator, and the only mod jar packed in it is its own.
     */
    private static final List<String> ADD_NO_OTHER_MODS = List.of(
            "dev/kostromdan/mods/crash_assistant/core_mod/services/CrashAssistantDependencyLocator.class");

    private PluginJars() {}

    /** True only for a jar on the list. Anything else (unknown, unreadable, Sinytra Connector) is false. */
    public static boolean addsNoOtherMods(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) return false;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String known : ADD_NO_OTHER_MODS) if (zip.getEntry(known) != null) return true;
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
