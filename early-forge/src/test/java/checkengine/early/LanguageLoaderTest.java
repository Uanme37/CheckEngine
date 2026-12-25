package checkengine.early;

import static org.junit.jupiter.api.Assertions.assertEquals;

import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import checkengine.core.scan.LoadBlockers.Blocker;
import checkengine.core.scan.LoadBlockers.Kind;
import checkengine.core.scan.PackedIn;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.locating.IModFile;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;

/**
 * The check before loading, asked the way the loader asks it. A mod that names its language only in its modLoader line
 * got no window: only the scan of Check Pack.bat knew that line (0.31.4, seen in a game).
 */
class LanguageLoaderTest {
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> switch (m.getName()) {
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            case "toString" -> type.getSimpleName() + answers.keySet();
            default -> answers.get(m.getName());
        });
    }

    /** A mod without one listed requirement, written in {@code language}. */
    private static IModFile mod(String id, String language) {
        IModInfo info = fake(IModInfo.class, Map.of("getModId", id, "getDisplayName", "Demo " + id,
                "getVersion", new DefaultArtifactVersion("1.0"), "getDependencies", List.of()));
        try {
            IModFileInfo file = fake(IModFileInfo.class, Map.of("getMods", List.of(info), "requiredLanguageLoaders",
                    List.of(new IModFileInfo.LanguageSpec(language, VersionRange.createFromVersionSpec("[1,)")))));
            return fake(IModFile.class, Map.of("getModInfos", List.of(info), "getModFileInfo", file,
                    "getFileName", id + ".jar", "getFilePath", Path.of(id + ".jar")));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ModJar library(String provides) {
        return new ModJar(Path.of("language.jar"), ModJar.Kind.LIBRARY, List.of(),
                List.of(new ModInfo(provides, "3.0", provides, List.of())), null);
    }

    private static List<String> missing(List<Blocker> found) {
        return found.stream().filter(b -> b.kind() == Kind.MISSING).map(b -> b.modId() + " needs " + b.depId()).toList();
    }

    @Test
    void aLanguageNobodyBringsIsNamed() {
        for (String language : List.of("kotlinforforge", "kotori_scala", "gml", "kritter")) {
            List<ModJar> none = List.of();
            assertEquals(List.of("demomod needs " + language), missing(DependencyRules.check(List.of(mod("demomod", language)), PackedIn.versions(none.stream().flatMap(j -> j.nestedMods().stream()).toList()))));
        }
    }

    /** Scalable Cat's Force has no mod ID, and on Forge the mod inside a language jar comes later: the jars know. */
    @Test
    void aLanguageInsideAJarIsThere() {
        for (String language : List.of("kotlinforforge", "kotori_scala", "gml", "kritter")) {
            List<ModJar> there = List.of(library(language));
            assertEquals(List.of(), DependencyRules.check(List.of(mod("demomod", language)), PackedIn.versions(there.stream().flatMap(j -> j.nestedMods().stream()).toList())), language);
        }
    }

    @Test
    void aLanguageThatIsAModOfItsOwnIsThere() {
        List<ModJar> none = List.of();
        assertEquals(List.of(), DependencyRules.check(List.of(mod("demomod", "kotlinforforge"), mod("kotlinforforge", "javafml")), PackedIn.versions(none.stream().flatMap(j -> j.nestedMods().stream()).toList())));
    }

    /** The game's own loaders, and one nobody checked: never called missing. */
    @Test
    void anotherLanguageIsLeftToTheLoader() {
        List<ModJar> none = List.of();
        for (String language : List.of("javafml", "lowcodefml", "demolang")) {
            assertEquals(List.of(), DependencyRules.check(List.of(mod("demomod", language)), PackedIn.versions(none.stream().flatMap(j -> j.nestedMods().stream()).toList())), language);
        }
    }
}
