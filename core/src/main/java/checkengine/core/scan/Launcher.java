package checkengine.core.scan;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Which launcher runs this modpack, told only by files the launcher itself keeps (0.31), and whether Check Engine may
 * switch mods on or off there. The fixes that rename or move jars (Go back, Put it back, Find the Bad Mod, Fix it on
 * join and its Undo) are offered only in a launcher whose switch below is on: one that has been tried by hand. Everywhere
 * else they are left out and one plain line says so; reading and explaining stay on.
 */
public enum Launcher {
    // the switch: true once a hands-on test in that launcher passed
    CURSEFORGE("CurseForge", true),
    PRISM("Prism Launcher", true),
    MULTIMC("MultiMC", true), // shares Prism's instance format, had every fix before 0.31 (on since 0.31)
    MODRINTH("Modrinth App", false),
    FTB("FTB App", false),
    ATLAUNCHER("ATLauncher", false),
    MINECRAFT("the Minecraft Launcher", true), // never touches the mods folder (on since 0.31)
    MINECRAFT_STORE("the Minecraft Launcher from the Microsoft Store", false), // not tried by hand yet (0.31.4)
    /** No launcher's files, or the files of more than one. */
    UNKNOWN(null, false),
    /** A development game (not a player's): everything stays on, so Check Engine can be tried there. */
    DEV("a development game", true);

    /** Where the decision is kept for this game: the early part and the mod part are loaded apart and share only this. */
    public static final String PROPERTY = "checkengine.launcher";

    private final String shown;
    private final boolean movesJars;

    Launcher(String shown, boolean movesJars) {
        this.shown = shown;
        this.movesJars = movesJars;
    }

    /** The launcher's name as a player knows it; null when unknown. */
    public String shown() {
        return shown;
    }

    /** Whether Check Engine may switch mods on or off here. */
    public boolean movesJars() {
        return movesJars;
    }

    /** What was found: the launcher, and every launcher whose files were there (more than one = {@link #UNKNOWN}). */
    public record Found(Launcher launcher, List<Launcher> seen) {
    }

    /** Whether this game folder sits in a Prism Launcher or MultiMC instance, whatever else was left in it. */
    public static boolean prismLike(Path gameDir) {
        List<Launcher> seen = detect(gameDir).seen();
        return seen.contains(PRISM) || seen.contains(MULTIMC);
    }

    /** The launcher of the game in {@code gameDir}, by that launcher's own files only. */
    public static Found detect(Path gameDir) {
        List<Launcher> seen = new ArrayList<>();
        if (gameDir == null) return new Found(UNKNOWN, seen);
        Path dir = gameDir.toAbsolutePath().normalize();
        Path up = dir.getParent(), upUp = up == null ? null : up.getParent();
        // CurseForge: its own record of the instance, in the game folder
        if (Files.isRegularFile(dir.resolve("minecraftinstance.json"))) seen.add(CURSEFORGE);
        // Prism Launcher / MultiMC: instances/<name>/instance.cfg, the game in instances/<name>/minecraft (or .minecraft);
        // the launcher's own settings file two folders up tells which one
        if (up != null && Files.isRegularFile(up.resolve("instance.cfg"))) {
            Path root = upUp == null ? null : upUp.getParent();
            boolean multimc = root != null && Files.isRegularFile(root.resolve("multimc.cfg"))
                    && !Files.isRegularFile(root.resolve("prismlauncher.cfg"));
            seen.add(multimc ? MULTIMC : PRISM);
        }
        // Modrinth App: profiles/<name> is the game folder, beside the app's own database
        if (up != null && up.getFileName() != null && up.getFileName().toString().equals("profiles") && upUp != null
                && Files.isRegularFile(upUp.resolve("app.db"))) seen.add(MODRINTH);
        // FTB App: instance.json with the app's own .ftbapp folder, in the game folder
        boolean instanceJson = Files.isRegularFile(dir.resolve("instance.json"));
        if (instanceJson && Files.isDirectory(dir.resolve(".ftbapp"))) seen.add(FTB);
        // ATLauncher: instance.json in the game folder, with its disabledmods folder or its own settings two folders up
        else if (instanceJson && (Files.isDirectory(dir.resolve("disabledmods"))
                || upUp != null && Files.isRegularFile(upUp.resolve("configs").resolve("ATLauncher.json")))) seen.add(ATLAUNCHER);
        // the Minecraft Launcher: its profiles file in .minecraft. The Microsoft Store one writes its own beside it, and
        // with both there nothing says which of the two runs the game: then it counts as the Store's (0.31.4)
        if (Files.isRegularFile(dir.resolve("launcher_profiles_microsoft_store.json"))) seen.add(MINECRAFT_STORE);
        else if (Files.isRegularFile(dir.resolve("launcher_profiles.json"))) seen.add(MINECRAFT);
        return new Found(seen.size() == 1 ? seen.get(0) : UNKNOWN, List.copyOf(seen));
    }

    /**
     * Decides once for this game and keeps it where both parts of Check Engine read it. Called as the game starts;
     * {@code dev} = a development game.
     */
    public static Launcher decide(Path gameDir, boolean dev) {
        String kept = System.getProperty(PROPERTY);
        if (kept != null) return current();
        Launcher l = dev ? DEV : detect(gameDir).launcher();
        System.setProperty(PROPERTY, l.name());
        return l;
    }

    /** This game's launcher as decided at its start; null when nothing decided (a test, a tool): then all stays on. */
    public static Launcher current() {
        String kept = System.getProperty(PROPERTY);
        if (kept == null) return null;
        try {
            return valueOf(kept);
        } catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
    }

    /**
     * The line beside an undo (Put it back, Undo the join fix, putting back switched-off mods) in a launcher Check
     * Engine may not switch mods in: undoing what it changed earlier is always offered (0.31). Null where all is on.
     */
    public static String undoLine(Launcher l) {
        if (l == null || l.movesJars()) return null;
        String name = l.shown() == null ? "This launcher" : l.shown();
        return Character.toUpperCase(name.charAt(0)) + name.substring(1) + " is untested; this only puts back what Check Engine changed earlier.";
    }

    /** The same for this game. */
    public static String undoLine() {
        return undoLine(current());
    }

    /** Whether this game may have its mods switched on or off by Check Engine (new changes; undoing is always allowed). */
    public static boolean jarsAllowed() {
        Launcher l = current();
        return l == null || l.movesJars();
    }

    /** The line shown where a fix that switches mods would have been; null when those fixes are on. */
    public static String lockedLine() {
        return lockedLine(current());
    }

    /** The same line for launcher {@code l}; null when Check Engine may switch mods there (or {@code l} is null). */
    public static String lockedLine(Launcher l) {
        if (l == null || l.movesJars()) return null;
        String name = l.shown() == null ? "this launcher" : l.shown();
        return "Check Engine can't switch mods on or off in " + name + " yet. " + (l == MINECRAFT_STORE
                // it has no switch for a mod of its own
                ? "You can do it yourself in the mods folder: add .disabled to the end of the file's name."
                : "You can do it in the launcher yourself.");
    }
}
