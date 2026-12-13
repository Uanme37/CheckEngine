package checkengine.core.scan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import checkengine.core.TestJars;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.27 item 4 (Forge 1.20.1): only a plugin jar on the known list stops silencing the check. An unknown one, one that
 * can't be read and Sinytra Connector all stay on the "may add mods" side.
 */
class PluginJarsTest {
    static final String SERVICE = "META-INF/services/net.minecraftforge.forgespi.locating.IDependencyLocator";

    @TempDir
    Path mods;

    @Test
    void aKnownJarAddsNoOtherMods() throws Exception {
        Path jar = TestJars.jar().with(SERVICE, "dev.kostromdan.mods.crash_assistant.core_mod.services.CrashAssistantDependencyLocator\n")
                .with("dev/kostromdan/mods/crash_assistant/core_mod/services/CrashAssistantDependencyLocator.class", "x")
                .writeTo(mods, "demo-crash-helper-1.0.jar");
        assertTrue(PluginJars.addsNoOtherMods(jar));
    }

    @Test
    void anUnknownPluginJarStillSilences() throws Exception {
        Path jar = TestJars.jar().with(SERVICE, "demo.loader.DemoLocator\n").with("demo/loader/DemoLocator.class", "x")
                .writeTo(mods, "demo-loader-1.0.jar");
        assertFalse(PluginJars.addsNoOtherMods(jar));
    }

    @Test
    void connectorStaysOnTheSilencingSide() throws Exception {
        Path jar = TestJars.jar().with("META-INF/services/net.minecraftforge.forgespi.locating.IModLocator",
                        "org.sinytra.connector.locator.ConnectorLocator\n")
                .with("org/sinytra/connector/locator/ConnectorLocator.class", "x").writeTo(mods, "Connector-1.0.0-beta.46+1.20.1.jar");
        assertFalse(PluginJars.addsNoOtherMods(jar));
    }

    @Test
    void whatCantBeReadIsNeverCalledKnown() throws Exception {
        assertFalse(PluginJars.addsNoOtherMods(null));
        assertFalse(PluginJars.addsNoOtherMods(mods.resolve("gone.jar")));
        assertFalse(PluginJars.addsNoOtherMods(Files.writeString(mods.resolve("broken.jar"), "not a zip")));
    }
}
