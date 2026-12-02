package checkengine.devkit;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Development games only (-Dcheckengine.dev.kit=tour): from the title screen, opens every Check Engine screen it can
 * build with made-up data, one every half second, so KitDev checks each for overlaps. Screens that need data it can't
 * make are listed as skipped in checkengine-overlaps.txt. Nothing is pressed, so no screen does anything.
 */
final class DevTour {
    private static final String[] CLASSES = {"BootWarningScreen", "CrashDoctorScreen", "HubScreen", "JoinFailScreen", "JoinFixScreens",
            "JoinMismatchScreen", "JoinPages", "PackUpdatedScreen", "ReportScreen", "SafeRemoveScreen", "StripMineScreens",
            "WarningsScreen", "DowngradeScreen", "ClientEvents"};
    /** Screens that read or change a search's state when built. */
    private static final List<String> SKIP = List.of("onTitle");
    private static List<String> names;
    private static List<Supplier<Screen>> steps;
    private static int next, wait;
    private static Screen title;

    private DevTour() {
    }

    /** Call every client tick; true while the tour runs. */
    static boolean tick(Minecraft mc) {
        if (!"tour".equals(System.getProperty("checkengine.dev.kit"))) return false;
        if (steps == null) {
            // the title screen, or a Check Engine screen in front of it (Crash Help after a crash)
            if (mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen t) title = t;
            else if (mc.screen instanceof checkengine.ui.CardScreen) title = new net.minecraft.client.gui.screens.TitleScreen();
            else return false;
            build(mc);
        }
        if (next > steps.size()) return false;
        if (wait-- > 0) return true;
        wait = 10;
        if (next == steps.size()) {
            next++;
            mc.setScreen(title);
            log(mc, "tour: done");
            return false;
        }
        String name = names.get(next);
        try {
            Screen s = steps.get(next).get();
            if (s == title) {
                // skipped: already said why
            } else if (s == null) log(mc, "tour: " + name + " gave no screen with made-up data");
            else if (!(s instanceof checkengine.ui.CardScreen)) log(mc, "tour: " + name + " is not a kit screen (" + s.getClass().getSimpleName() + ")");
            else mc.setScreen(s);
        } catch (Throwable e) {
            Throwable c = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            log(mc, "tour: " + name + " couldn't be built with made-up data (" + c.getClass().getSimpleName() + ")");
        }
        next++;
        return true;
    }

    private static void build(Minecraft mc) {
        names = new ArrayList<>();
        steps = new ArrayList<>();
        Path game = mc.gameDirectory.toPath();
        Object crash = sampleCrash(game);
        for (String cn : CLASSES) {
            Class<?> k;
            // the screens live beside the kit's own package: <root>.client on NeoForge, <root>.forge.client on Forge 1.20.1
            // (worked out from a class, so no package name is written in a string)
            String ui = checkengine.ui.CardScreen.class.getPackageName(), root = ui.substring(0, ui.lastIndexOf('.'));
            k = find(root + ".client." + cn);
            if (k == null) k = find(root + ".forge.client." + cn);
            if (k == null) continue;
            for (Method m : k.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) || !Screen.class.isAssignableFrom(m.getReturnType()) || SKIP.contains(m.getName())) continue;
                String name = cn + "." + m.getName() + "(" + m.getParameterCount() + ")";
                Object[] args = new Object[m.getParameterCount()];
                String missing = null;
                Class<?>[] types = m.getParameterTypes();
                for (int i = 0; i < types.length; i++) {
                    Class<?> t = types[i];
                    if (Screen.class.isAssignableFrom(t)) args[i] = title;
                    else if (t == String.class) args[i] = "Demo Machines";
                    else if (t == boolean.class) args[i] = false;
                    else if (t == int.class) args[i] = 3;
                    else if (t == Runnable.class) args[i] = (Runnable) () -> { };
                    else if (t == List.class) args[i] = List.of();
                    else if (t == Path.class) args[i] = game.resolve("saves").resolve("Demo World");
                    else if (crash != null && t.isInstance(crash)) args[i] = crash;
                    else if (t == checkengine.core.strip.GoBack.Plan.class) args[i] = samplePlan(game);
                    else if (t == checkengine.core.scan.Changes.class) args[i] = sampleChanges();
                    else if (t == checkengine.core.strip.StripMine.State.class) args[i] = new checkengine.core.strip.StripMine.State(
                            "Crash in Demo Machines", true, checkengine.core.strip.StripMine.Status.FOUND, 3,
                            List.of("demomachines-1.0.jar"), List.of(), List.of(), 0L, 3, List.of(), List.of(), 0, List.of(), false);
                    else if (t == checkengine.core.crash.JoinFailure.Result.class) args[i] = new checkengine.core.crash.JoinFailure.Result(
                            "Steve99", "Mismatched mod channel list", "Demo Machines", null, "Demo Machines 1.0 is missing on the server");
                    if (args[i] == null && !(t == boolean.class)) missing = t.getSimpleName();
                }
                names.add(name);
                if (missing != null) {
                    String why = missing;
                    steps.add(() -> {
                        log(mc, "tour: " + name + " skipped, needs a " + why);
                        return title;
                    });
                    continue;
                }
                m.setAccessible(true);
                steps.add(() -> {
                    try {
                        return (Screen) m.invoke(null, args);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        }
        log(mc, "tour: " + steps.size() + " screens to try" + (crash == null ? ", no crash report to explain" : ""));
    }

    /** A modpack update with one of each kind of change, a downgrade among them. */
    private static checkengine.core.scan.Changes sampleChanges() {
        return new checkengine.core.scan.Changes("29 Nov 12:00", List.of(
                new checkengine.core.scan.Changes.Change(checkengine.core.scan.Changes.Type.UPDATED, "demolib", "Demo Lib", "2.1.0", "2.0.4", "demolib-2.0.4.jar"),
                new checkengine.core.scan.Changes.Change(checkengine.core.scan.Changes.Type.ADDED, "demopipes", "Demo Pipes", null, "3.2", "demopipes-3.2.jar"),
                new checkengine.core.scan.Changes.Change(checkengine.core.scan.Changes.Type.REMOVED, "demogadgets", "Demo Gadgets", "1.0", null, "demogadgets-1.0.jar"),
                new checkengine.core.scan.Changes.Change(checkengine.core.scan.Changes.Type.CONFIG, "config/demo-machines.toml", "demo-machines.toml", null, "changed", null)));
    }

    private static Class<?> find(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /** The newest crash report in the game folder, explained, for the screens about a crash. */
    private static Object sampleCrash(Path game) {
        try {
            Class<?> doctor = checkengine.core.crash.CrashDoctor.class;
            Path folder = game.resolve("crash-reports");
            if (!Files.isDirectory(folder)) return null;
            Path newest;
            try (var files = Files.list(folder)) {
                newest = files.filter(p -> p.toString().endsWith(".txt")).max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
            }
            if (newest == null) return null;
            Method explain = doctor.getDeclaredMethod("explain", Path.class, Path.class);
            explain.setAccessible(true);
            return explain.invoke(null, game, newest);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object samplePlan(Path game) {
        try {
            return checkengine.core.strip.GoBack.plan(game, game.resolve("checkengine"));
        } catch (Exception e) {
            return null;
        }
    }

    private static void log(Minecraft mc, String line) {
        try {
            Files.write(mc.gameDirectory.toPath().resolve("checkengine-overlaps.txt"), List.of(line), StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (java.io.IOException ignored) {
            // the tour is only for development games
        }
    }
}
