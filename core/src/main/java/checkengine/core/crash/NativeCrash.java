package checkengine.core.crash;

import checkengine.core.scan.Finding;
import checkengine.core.scan.Finding.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Silent crashes: the game just closes ("exit code -1073741819") with no crash report, because it died outside Java
 * (a graphics driver, the window layer, a mod's native code...). Java leaves an hs_err_pid*.log in the game folder
 * instead, and its "Problematic frame" names the file that crashed. This turns that into a plain explanation.
 */
public final class NativeCrash {
    static final String OUTSIDE_JAVA = "outside-java";
    /** The kind of "a mod's native code": Likely, and Sure once the file is found inside a mod's jar. */
    static final String MOD_FILE = "mod-native";

    /** The first line of every hs_err_pid file. */
    public static final String MARKER = "A fatal error has been detected by the Java Runtime Environment";
    public static final String CODE = "native-crash";

    private static final Pattern FRAME = Pattern.compile("#\\s+([CJjVv])\\s+(?:\\[([^\\]+]+)[^\\]]*\\]|\\d+ \\S+ (\\S+)|(\\S+))");
    /** "#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=..." / "#  SIGSEGV (0xb) at pc=..." */
    private static final Pattern SIGNAL = Pattern.compile("#\\s+(EXCEPTION_\\w+|SIG[A-Z]+)");
    /** A Java method in the Java frames: "J 77366 c1 top.leonx.irisflw.vertex.X.getNX(I)F" or "j  a.b.C.m()V+5". */
    private static final Pattern JAVA_FRAME = Pattern.compile("^[Jj]\\s+(?:\\d+\\s+\\S+\\s+)?([a-zA-Z_$][\\w$]*(?:\\.[\\w$]+)+)\\.[\\w$<>]+\\(");

    private NativeCrash() {}

    public static boolean isNativeCrash(String text) {
        return text.contains(MARKER);
    }

    public static CrashTranslator.Explanation explain(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        String frame = problematicFile(text);
        String lib = frame == null ? "" : frame.toLowerCase(Locale.ROOT);
        Matcher sig = SIGNAL.matcher(text);
        String signal = sig.find() ? sig.group(1) : "a native crash";
        String modCode = modFromJavaFrames(text);
        String where = frame == null ? "" : " (it crashed in " + frame + ")";
        String noReport = "The game closed without a normal crash report, because it died outside Java" + where + ".";
        List<Finding> out = new ArrayList<>();
        boolean notSure = false, likely = false;

        if (lower.contains("insufficient memory for the java runtime") || lower.contains("native memory allocation")
                || lower.contains("out of memory error")) {
            out.add(new Finding(Severity.ERROR, CODE, "The PC ran out of memory",
                    "The computer couldn't give the game the memory it asked for, so it closed. The game's memory setting "
                            + "is higher than this PC can spare right now.",
                    "Lower the game's memory a little (leave at least 3-4 GB for the system) and close other programs. On "
                            + "Windows, also make sure the page file is on (Automatic).", List.of()));
        } else if (overlay(lib) != null) { // before the drivers: NVIDIA's overlay is an "nv" file too (0.31.3)
            out.add(new Finding(Severity.ERROR, CODE, "An overlay program crashed the game (" + overlay(lib) + ")",
                    noReport + " " + frame + " belongs to " + overlay(lib) + ", which draws on top of games.",
                    "Turn off " + overlay(lib) + "'s in-game overlay for Minecraft, or close it while playing.",
                    List.of()));
        } else if (gpu(lib) != null) {
            String vendor = gpu(lib);
            out.add(new Finding(Severity.ERROR, CODE, "Graphics driver crash (" + vendor + ")",
                    noReport + " That file is the " + vendor + " graphics driver." + shaders(lower),
                    driverFix(vendor), List.of()));
        } else if (lib.contains("openglon12")) {
            out.add(new Finding(Severity.ERROR, CODE, "Crash in Windows' OpenGL compatibility layer",
                    noReport + " That's Microsoft's \"OpenCL and OpenGL Compatibility Pack\", which stands in for a "
                            + "real graphics driver.",
                    "Install the real driver for your graphics card (AMD, NVIDIA, Intel or Qualcomm), and remove the "
                            + "OpenCL and OpenGL Compatibility Pack from Windows' apps.", List.of()));
        } else if (lib.startsWith("lwjgl_stb")) {
            out.add(new Finding(Severity.ERROR, CODE, "Crash while loading an image",
                    noReport + " " + frame + " reads images (textures, fonts, the modpack icon), so one of them is "
                            + "probably broken or far too big.",
                    "Try without your resource packs first. If it still happens, a mod's textures are the cause: "
                            + CrashTranslator.findHint(), List.of()));
        } else if (lib.contains("glfw") || lib.startsWith("libx11") || lib.startsWith("libxcb")) {
            // The window and keyboard layer: the driver is one cause of many (input methods, overlays, Wayland, old
            // Java), so no driver-first advice and no "sure".
            notSure = true;
            out.add(new Finding(Severity.ERROR, CODE, "Crash in the game's window layer (" + frame + ")",
                    noReport + " " + frame + " opens the game's window and reads the keyboard and mouse. From this "
                            + "file alone Check Engine can't tell what upset it.",
                    "Things that cause this: an input method or chat mod (typing in other languages), an overlay "
                            + "program (Discord, MSI Afterburner, OBS), Wayland on Linux (try an X11 session), an old "
                            + "Java, or the graphics driver. " + CrashTranslator.findHint(), List.of()));
        } else if (gameLibrary(lib)) {
            // Comes with Minecraft itself (LWJGL's memory allocator, the old Twitch SDK): not a mod's native code.
            notSure = true;
            out.add(new Finding(Severity.ERROR, CODE, "Crash in a library that comes with Minecraft (" + frame + ")",
                    noReport + " " + frame + " ships with Minecraft itself, not with a mod. Something handed it bad "
                            + "data, often a rendering or performance mod, sometimes the Java version."
                            + (modCode == null ? "" : " The last Java code running was " + modCode + "."),
                    "Try the Java the launcher picks. If it keeps happening: " + CrashTranslator.findHint(),
                    List.of()));
        } else if (lib.startsWith("lwjgl") || lib.startsWith("liblwjgl") || lib.contains("libegl")
                || lib.contains("libgldispatch")) {
            out.add(new Finding(Severity.ERROR, CODE, "Crash in the game's window and graphics layer",
                    noReport + " " + frame + " is the part of the game that talks to the graphics driver, so the "
                            + "driver is the usual cause." + shaders(lower),
                    "Update your graphics driver. If it still happens, try without shaders and any overlay programs "
                            + "(Discord, MSI Afterburner, OBS).", List.of()));
        } else if (lib.contains("asyncprofiler")) {
            out.add(new Finding(Severity.ERROR, CODE, "spark's profiler crashed the game",
                    noReport + " spark (the performance profiler mod) uses a native helper that some PCs don't like.",
                    "In config/spark/config.json set \"backgroundProfiler\" to false, or remove spark.", List.of()));
        } else if (lib.contains("openal")) {
            out.add(new Finding(Severity.ERROR, CODE, "Sound system crash",
                    noReport + " That file plays the game's sound.",
                    "Update your sound driver, unplug and replug the headset, or change the default audio device. "
                            + "Sound mods (Sound Physics, voice chat) can cause it too.", List.of()));
        } else if (lib.contains("libcef")) {
            out.add(new Finding(Severity.ERROR, CODE, "A web browser mod crashed the game",
                    noReport + " " + frame + " is a built-in web browser (used by mods like MCEF or WebDisplays).",
                    "Update or remove the mod that shows web pages in game.", List.of()));
        } else if (lib.contains("jvm") || lib.startsWith("msvcr") || lib.startsWith("vcruntime")
                || lib.startsWith("libzip") || lib.startsWith("zip.dll") || lib.startsWith("awt.dll")
                || lib.startsWith("jdwp") || lib.startsWith("msvcp")) {
            String mod = modCode == null ? "" : " The last code running was " + modCode + ", so that mod may be the cause.";
            out.add(new Finding(Severity.ERROR, CODE, "Java itself crashed",
                    noReport + " " + frame + " is Java itself." + mod,
                    (modCode != null ? "Update or remove the mod that " + modCode + " belongs to. " : "")
                            + "Otherwise: lower the game's memory a little, turn off any CPU or RAM overclock, and use "
                            + "the Java the launcher picks.", List.of()));
        } else if (antivirus(lib)) {
            notSure = true;
            out.add(new Finding(Severity.ERROR, CODE, "Crash in a security program's file (" + frame + ")",
                    noReport + " " + frame + " looks like part of an antivirus, which looks into running programs.",
                    "Update the antivirus, or add the game's folder and its Java to its exceptions. If that changes "
                            + "nothing: " + CrashTranslator.findHint(), List.of()));
        } else if (systemFile(lib) || fromSystemFolder(text, lib)) {
            notSure = true;
            out.add(new Finding(Severity.ERROR, CODE, "Crash in a file of the system or Java (" + frame + ")",
                    noReport + " " + frame + " belongs to the system or to Java itself. Something handed it bad data; this "
                            + "file alone doesn't say what." + (modCode == null ? "" : " The last Java code running was "
                            + modCode + "."),
                    "Update the graphics and sound drivers and the system, and close overlay programs. If it comes back: "
                            + CrashTranslator.findHint(), List.of()));
        } else if (!lib.isEmpty() && !lib.matches("ntdll.*|kernel.*|ucrtbase.*|libc[.-].*|libc|libpthread.*"
                + "|libsystem_.*|libdl.*|libm[.-].*|appkit|corefoundation|libobjc.*|libdispatch.*|ld-linux.*|libgtk.*")) {
            likely = true;
            out.add(new Finding(Severity.ERROR, CODE, "A mod's native code crashed the game (" + frame + ")",
                    noReport + " " + frame + " isn't part of Minecraft or Java, so it's most likely a mod's own "
                            + "native code (physics, video, sound or performance mods ship these)."
                            + (modCode == null ? "" : " The last Java code running was " + modCode + "."),
                    "Update or remove the mod that comes with " + frame + ". "
                            + CrashTranslator.findHint(), List.of()).kind(MOD_FILE));
        } else {
            out.add(new Finding(Severity.ERROR, CODE, "The game crashed outside Java (" + signal + ")",
                    noReport + (modCode == null ? "" : " The last Java code running was " + modCode + "."),
                    "From this file alone Check Engine can't tell what did it: the graphics driver, an overlay program "
                            + "and a mod's native code are the usual causes. " + CrashTranslator.findHint(),
                    List.of()).kind(OUTSIDE_JAVA));
        }
        CrashTranslator.Explanation e = new CrashTranslator.Explanation("The game closed: " + signal, frame, out);
        return notSure ? e.with(CrashTranslator.Confidence.NOT_SURE, List.of())
                : likely ? e.with(CrashTranslator.Confidence.LIKELY, List.of()) : e;
    }

    /**
     * The same answer when the modpack is known (0.31.3): the file that crashed is looked for inside the mods' jars.
     * Found: Sure, and the fix names the jar. Only for a crash in a file nobody else owns, so it costs nothing else.
     */
    static CrashTranslator.Explanation inModpack(CrashTranslator.Explanation e, java.nio.file.Path modsFolder) {
        if (e.findings().isEmpty() || !e.findings().get(0).is(MOD_FILE) || e.exception() == null) return e;
        String jar = jarWith(modsFolder, e.exception());
        if (jar == null) return e;
        Finding f = e.findings().get(0);
        List<Finding> all = new ArrayList<>(e.findings());
        all.set(0, new Finding(f.severity(), f.code(), f.title(), f.detail() + " It is inside " + jar + ".",
                "Update the mod in " + jar + ", or remove it if that doesn't help.", List.of(jar)).kind(MOD_FILE));
        return new CrashTranslator.Explanation(e.description(), e.exception(), all, CrashTranslator.Confidence.SURE, List.of());
    }

    /** The jar in the mods folder that holds this native file, itself or in a jar packed inside it; null when none does. */
    private static String jarWith(java.nio.file.Path modsFolder, String file) {
        String end = file.toLowerCase(Locale.ROOT);
        List<java.nio.file.Path> jars;
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.list(modsFolder)) {
            jars = s.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList();
        } catch (java.io.IOException e) {
            return null;
        }
        for (java.nio.file.Path jar : jars) {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
                for (java.util.zip.ZipEntry z : java.util.Collections.list(zip.entries())) {
                    if (isFile(z.getName(), end)) return jar.getFileName().toString();
                    if (!z.getName().startsWith("META-INF/") || !z.getName().endsWith(".jar")) continue;
                    try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(zip.getInputStream(z))) {
                        for (java.util.zip.ZipEntry n; (n = in.getNextEntry()) != null; ) {
                            if (isFile(n.getName(), end)) return jar.getFileName().toString();
                        }
                    }
                }
            } catch (java.io.IOException | RuntimeException ignored) {
                // a jar that can't be read is reported elsewhere
            }
        }
        return null;
    }

    private static boolean isFile(String entry, String file) {
        return entry.substring(entry.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT).equals(file);
    }

    /** Files of Windows, of the C runtime or of Java itself: something handed them bad data. */
    private static boolean systemFile(String lib) {
        return lib.matches("(user32|gdi32|gdi32full|win32u|gdiplus|d3d\\w*|dxgi|dxcore|dcomp|dwmapi|opengl32|glu32|combase|ole32"
                + "|oleaut32|rpcrt4|shell32|shlwapi|shcore|advapi32|sechost|bcrypt\\w*|crypt32|ws2_32|mswsock|dnsapi|iphlpapi"
                + "|winhttp|wininet|mfplat|mf|mfreadwrite|mmdevapi|audioses|winmm|dsound|xaudio2\\w*|xinput\\w*|hid|setupapi"
                + "|cfgmgr32|imm32|msctf|uxtheme|comctl32|comdlg32|propsys|powrprof|dbghelp|version|clbcatq|textinputframework"
                + "|coremessaging|coreuicomponents|windows\\..*|java|net|nio|verify|zip|jli|jimage|instrument|management\\w*"
                + "|extnet|jsvml|fontmanager|freetype|javajpeg|mlib_image|lcms|prefs|sunmscapi|jawt)\\.dll|.*\\.drv"
                + "|lib(java|net|nio|verify|jli|jimage|instrument|awt\\w*|fontmanager)\\.(so|dylib)");
    }

    /** Known antivirus and security files that load themselves into other programs. */
    private static boolean antivirus(String lib) {
        return lib.matches("(asw|avg|snxhk|bdhkm|atcuf|mbae|sbiedll|klhk|ehook|umppc|ctiuser|hmpalert|tmmon|nahimic).*");
    }

    /** Whether the log's own list of loaded files has this one in a folder of the system. */
    private static boolean fromSystemFolder(String text, String lib) {
        if (lib.isEmpty()) return false;
        for (String l : text.split("\n")) {
            String s = l.strip().toLowerCase(Locale.ROOT).replace('\\', '/');
            if (s.endsWith("/" + lib) && s.matches(".*(:/windows/|\\s/usr/lib|\\s/lib|\\s/system/library/).*")) return true;
        }
        return false;
    }

    /** The file named in "# Problematic frame:", e.g. "atio6axx.dll", or null. */
    static String problematicFile(String text) {
        int i = text.indexOf("Problematic frame:");
        if (i < 0) return null;
        String rest = text.substring(i + "Problematic frame:".length()).strip();
        String line = rest.lines().findFirst().orElse("");
        Matcher m = FRAME.matcher(line);
        if (m.find() && m.group(2) != null) return m.group(2).strip();
        // It jumped to an empty address ("C  0x0000000000000000") or was in Java: the first native file further down
        // the stack is the one that called it.
        int stack = text.indexOf("Native frames:");
        if (stack < 0) return null;
        Matcher c = Pattern.compile("(?m)^\\s*#?\\s*C\\s+\\[([^\\]+]+)").matcher(text.substring(stack));
        while (c.find()) {
            String lib = c.group(1).strip();
            if (!lib.toLowerCase(Locale.ROOT).matches("ntdll.*|kernel.*|ucrtbase.*|libc[.-].*|libpthread.*")) return lib;
        }
        return null;
    }

    /** The first Java frame that isn't Java, Minecraft, the loader or LWJGL: probably the mod that was running. */
    static String modFromJavaFrames(String text) {
        for (String raw : text.split("\n")) {
            Matcher m = JAVA_FRAME.matcher(raw.replaceFirst("^#\\s*", "").strip());
            if (!m.find()) continue;
            String cls = m.group(1);
            if (cls.matches("(java|javax|jdk|sun|com\\.sun|org\\.lwjgl|net\\.minecraft|com\\.mojang|net\\.neoforged|"
                    + "net\\.minecraftforge|cpw|org\\.spongepowered|it\\.unimi|com\\.google|io\\.netty|org\\.joml|org\\.apache"
                    + "|org\\.slf4j|com\\.ibm\\.icu|oshi|net\\.java|com\\.sun\\.jna)\\..*")) continue;
            String[] parts = cls.split("\\.");
            return String.join(".", java.util.Arrays.copyOf(parts, Math.min(3, parts.length - 1)));
        }
        return null;
    }

    private static String gpu(String lib) {
        if (lib.matches("ati[ogc].*|amd.*|radeon.*|.*amdgpu.*|aticfx.*|libvulkan_radeon.*")) return "AMD";
        if (lib.matches("nv.*|.*nvidia.*")) return "NVIDIA";
        if (lib.matches("ig[0-9a-z]*icd(32|64)\\.dll|igc(32|64)\\.dll|igvk(32|64)\\.dll|iris_dri.*|i965_dri.*|igd.*"
                + "|libvulkan_intel.*")) {
            return "Intel";
        }
        if (lib.matches(".*(mesa|osmesa|_dri\\.so|libgallium|libllvm).*")) return "Linux (Mesa)";
        if (lib.contains("moltenvk") || lib.contains("applegpu") || lib.equals("glengine") || lib.startsWith("libgl.dylib")
                || lib.startsWith("libglprogrammability")) {
            return "macOS";
        }
        if (lib.matches(".*(gl4es|mobileglues|mali|adreno|libgles).*")) return "phone or tablet";
        return null;
    }

    /** Native files Minecraft itself ships: LWJGL's memory allocator, the old Twitch and video libraries. */
    static boolean gameLibrary(String lib) {
        return lib.matches("(lib)?jemalloc.*|twitchsdk.*|avutil.*|avformat.*|avcodec.*|swresample.*|libmp3lame.*"
                + "|lwjgl_tinyfd.*");
    }

    private static String overlay(String lib) {
        if (lib.startsWith("rtsshooks")) return "RivaTuner / MSI Afterburner";
        if (lib.startsWith("discordhook")) return "Discord";
        if (lib.startsWith("gameoverlayrenderer")) return "Steam";
        if (lib.startsWith("nvspcap")) return "NVIDIA's overlay (ShadowPlay)";
        if (lib.matches("graphics-hook.*|obs|obs[-_.\\d].*|libobs.*")) return "OBS";
        if (lib.startsWith("renderdoc")) return "RenderDoc";
        return null;
    }

    private static String shaders(String lower) {
        return lower.contains("iris") || lower.contains("oculus") || lower.contains("optifine")
                ? " Shaders were running, and they push the driver hardest." : "";
    }

    private static String driverFix(String vendor) {
        return switch (vendor) {
            case "AMD" -> "Update the AMD driver from amd.com (choose a clean install). If it keeps happening, try "
                    + "without shaders, or an older AMD driver: some versions crash Minecraft.";
            case "NVIDIA" -> "Update the NVIDIA driver from nvidia.com (choose \"clean installation\"). If it keeps "
                    + "happening, try without shaders and turn off NVIDIA's overlay.";
            case "Intel" -> "Update the Intel graphics driver from intel.com. Laptops with two graphics chips: make "
                    + "Java use the stronger one (Windows Settings > Display > Graphics).";
            default -> "Update your graphics driver. If it keeps happening, try without shaders.";
        };
    }
}
