package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.*;

import checkengine.core.intercept.LaunchIntercept;
import checkengine.core.scan.PackSnapshot;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 0.30: the other mod in a clash, read from made-up jars whose patch classes are compiled here against stand-ins for
 * the patch annotations. Only a jar that replaces the very call the broken patch holds on to, or the whole method.
 */
class ClashFinderTest {
    private static final String LINE = "Mixin apply failed demolib.mixins.json:common.ItemPatch -> demo.game.Item: "
            + "x.InvalidInjectionException Variable modifier target for demo/game/Item::demolib$tip was removed by another injector [x";
    private static final String CALL = "Ldemo/game/Attr;m_22_()I";

    @TempDir
    static Path compiled;
    @TempDir
    Path mods;

    @BeforeAll
    static void compile() throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        Map<String, String> src = new LinkedHashMap<>();
        src.put("demo.game.Item", "package demo.game; public class Item {}");
        src.put("demo.game.Block", "package demo.game; public class Block {}");
        String p = "org.spongepowered.asm.mixin";
        src.put(p + ".Mixin", "package " + p + "; public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }");
        src.put(p + ".Overwrite", "package " + p + "; public @interface Overwrite {}");
        src.put(p + ".injection.At", "package " + p + ".injection; public @interface At { String value(); String target() default \"\"; int ordinal() default -1; }");
        for (String how : List.of("Redirect", "ModifyVariable", "Inject")) {
            src.put(p + ".injection." + how, "package " + p + ".injection; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface "
                    + how + " { String[] method(); At[] at(); }");
        }
        // the broken mod writes the readable names; its refmap has the game's own
        src.put("demolib.mixin.common.ItemPatch", patch("demolib.mixin.common", "ItemPatch", "demo.game.Item.class",
                "@ModifyVariable(method = \"tooltip\", at = @At(value = \"INVOKE\", target = \"Ldemo/game/Attr;id()I\")) int demolib$tip(int a) { return a; }"));
        src.put("demotips.mixin.ItemPatch", patch("demotips.mixin", "ItemPatch", "demo.game.Item.class",
                "@Redirect(method = \"m_11_\", at = @At(value = \"INVOKE\", target = \"" + CALL + "\")) int tips(Object a) { return 1; }"));
        src.put("demoover.mixin.ItemPatch", patch("demoover.mixin", "ItemPatch", "demo.game.Item.class", "@Overwrite public Object m_11_(int a) { return null; }"));
        src.put("democall.mixin.ItemPatch", patch("democall.mixin", "ItemPatch", "demo.game.Item.class",
                "@Redirect(method = \"m_11_\", at = @At(value = \"INVOKE\", target = \"Ldemo/game/Attr;m_33_()I\")) int other(Object a) { return 1; }"));
        src.put("demoinject.mixin.ItemPatch", patch("demoinject.mixin", "ItemPatch", "demo.game.Item.class",
                "@Inject(method = \"m_11_\", at = @At(value = \"INVOKE\", target = \"" + CALL + "\")) void soft(Object a) {}"));
        src.put("demoblock.mixin.ItemPatch", patch("demoblock.mixin", "ItemPatch", "demo.game.Block.class",
                "Object not = demo.game.Item.class; @Redirect(method = \"m_11_\", at = @At(value = \"INVOKE\", target = \"" + CALL + "\")) int tips(Object a) { return 1; }"));
        List<JavaFileObject> files = new ArrayList<>();
        src.forEach((name, code) -> files.add(new SimpleJavaFileObject(URI.create("string:///" + name.replace('.', '/') + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignore) {
                return code;
            }
        }));
        assertTrue(javac.getTask(null, null, null, List.of("-d", compiled.toString(), "-proc:none"), null, files).call());
    }

    private static String patch(String pack, String name, String target, String body) {
        return "package " + pack + "; import org.spongepowered.asm.mixin.*; import org.spongepowered.asm.mixin.injection.*; @Mixin("
                + target + ") class " + name + " { " + body + " }";
    }

    private static byte[] jar(String id, String pack, String cls, boolean listed) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        write(bytes, id, pack, cls, listed, Map.of());
        return bytes.toByteArray();
    }

    private static void write(OutputStream to, String id, String pack, String cls, boolean listed, Map<String, byte[]> inner) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(to)) {
            String refmap = "{\"mappings\": {\"demolib/mixin/common/ItemPatch\": {\"tooltip\": \"Ldemo/game/Item;m_11_(I)Ljava/lang/Object;\", "
                    + "\"Ldemo/game/Attr;id()I\": \"" + CALL + "\"}}}";
            put(zip, id + ".mixins.json", ("{\"package\": \"" + pack + "\", \"refmap\": \"" + id + ".refmap.json\", \"client\": ["
                    + (listed ? "\"" + cls + "\"" : "") + "]}").getBytes(StandardCharsets.UTF_8));
            if (id.equals("demolib")) put(zip, "demolib.refmap.json", refmap.getBytes(StandardCharsets.UTF_8));
            String path = (pack + "." + cls).replace('.', '/') + ".class";
            put(zip, path, Files.readAllBytes(compiled.resolve(path)));
            for (Map.Entry<String, byte[]> e : inner.entrySet()) put(zip, e.getKey(), e.getValue());
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private void mod(String id) throws IOException {
        Files.write(mods.resolve(id + "-1.0.jar"), jar(id, id + ".mixin", "ItemPatch", true));
    }

    @BeforeEach
    void theBrokenMod() throws IOException {
        Files.write(mods.resolve("demolib-1.0.jar"), jar("demolib", "demolib.mixin", "common.ItemPatch", true));
    }

    @Test
    void namesTheJarThatReplacesTheSameCall() throws IOException {
        mod("demotips");
        assertEquals(List.of("demotips-1.0.jar"), ClashFinder.find(mods, LINE));
    }

    @Test
    void aWholeMethodReplacedCountsTooAndSeveralAreAllNamed() throws IOException {
        mod("demoover");
        mod("demotips");
        assertEquals(List.of("demoover-1.0.jar", "demotips-1.0.jar"), ClashFinder.find(mods, LINE));
    }

    @Test
    void anotherCallAnotherClassOrAPatchThatOnlyAddsIsInnocent() throws IOException {
        mod("democall");
        mod("demoinject");
        mod("demoblock");
        assertEquals(List.of(), ClashFinder.find(mods, LINE));
    }

    @Test
    void aPatchClassItsModNoLongerListsIsInnocent() throws IOException {
        Files.write(mods.resolve("demotips-1.0.jar"), jar("demotips", "demotips.mixin", "ItemPatch", false));
        assertEquals(List.of(), ClashFinder.find(mods, LINE));
    }

    @Test
    void aBundledModIsFoundUnderTheJarThePlayerHas() throws IOException {
        try (OutputStream out = Files.newOutputStream(mods.resolve("demobundle-1.0.jar"))) {
            write(out, "democall", "democall.mixin", "ItemPatch", true, Map.of("META-INF/jarjar/demotips.jar", jar("demotips", "demotips.mixin", "ItemPatch", true)));
        }
        assertEquals(List.of("demobundle-1.0.jar"), ClashFinder.find(mods, LINE));
    }

    @Test
    void anotherKindOfCrashABrokenJarAndASwitchedOffOneGiveNothing() throws IOException {
        mod("demotips");
        assertEquals(List.of(), ClashFinder.find(mods, LINE.replace("was removed by another injector", "could not be found")));
        assertEquals(List.of(), ClashFinder.find(mods, null));
        assertEquals(List.of(), ClashFinder.find(mods.resolve("no such folder"), LINE));
        Files.writeString(mods.resolve("broken.jar"), "not a jar");
        Files.move(mods.resolve("demotips-1.0.jar"), mods.resolve("demotips-1.0.jar.disabled"));
        assertEquals(List.of(), ClashFinder.find(mods, LINE));
    }

    @Test
    void theSentenceIsLikelyAndNeverSaysItIsTheCause() throws IOException {
        mod("demotips");
        PackSnapshot pack = new PackSnapshot("2026-10-28T10:00", "1.20.1", "47.4.0",
                Map.of("demotips", new PackSnapshot.Entry("Demo Tooltips", "1.0", "demotips-1.0.jar")));
        assertEquals("Likely: Demo Tooltips also changes the same game code", LaunchIntercept.alsoText(NoReportStop.alsoChanging(mods, pack, LINE)));
        assertEquals("Likely: A, B also change the same game code", LaunchIntercept.alsoText(List.of("A", "B")));
        assertNull(LaunchIntercept.alsoText(List.of()));
    }
}
