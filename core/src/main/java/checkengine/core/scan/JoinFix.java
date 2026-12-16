package checkengine.core.scan;

import checkengine.core.scan.JoinMismatch.Failure;
import checkengine.core.scan.JoinMismatch.Kind;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The "Fix" button on the can't-join screen. Mods the server doesn't have are switched off (renamed to .disabled,
 * nothing deleted). For mods the server has in another version, or that the player lacks, the player gets the CurseForge
 * search page for the mod, with the version the server wants (2026-12-02: CurseForge, no Modrinth links). Check Engine never goes online and never downloads mods
 * (mod sites don't allow mods that install other mods): the player's browser does the rest.
 */
public final class JoinFix {
    /** Lists what the last fix changed, so it can be undone. */
    public static final String UNDO_FILE = "join-fix-undo.txt";

    /** After the mod's name: the game holds the jar open, so it goes off when the game starts again. */
    static final String LATER = " is switched off the next time the game starts";

    /** A switch-off that didn't work, in player words. */
    static final String CANT = "Couldn't switch off %s. Switch it off in your launcher.";

    /** CurseForge's mod search; the mod's name goes at the end. */
    static final String SEARCH = "https://www.curseforge.com/minecraft/search?class=mc-mods&search=";

    private JoinFix() {}

    public enum Action { SWITCH_OFF, OPEN_PAGE }

    /**
     * One thing the fix will do.
     *
     * @param jar the player's jar to switch off (SWITCH_OFF), else null
     * @param url the page to open (OPEN_PAGE)
     */
    public record Step(Action action, String modId, String name, String version, Path jar, String url) {
        public String describe() {
            return switch (action) {
                case SWITCH_OFF -> "Switch off " + name + " (the server doesn't have it)";
                case OPEN_PAGE -> get(name, version);
            };
        }
    }

    /** No address in it: "Open mod pages" under the list opens the page (2026-12-14). */
    private static String get(String name, String version) {
        return "Get " + name + (version != null ? " " + version : "") + " yourself";
    }

    /**
     * Works out the steps. Offline: nothing is looked up.
     *
     * @param jars the player's mod jars by mod id
     */
    public static List<Step> plan(List<Failure> failures, Map<String, Path> jars, Map<String, String> names) {
        Map<String, Failure> byMod = new LinkedHashMap<>();
        for (Failure f : failures) byMod.putIfAbsent(f.namespace(), f);
        List<Step> steps = new ArrayList<>();
        byMod.forEach((id, f) -> {
            if (id.isEmpty() || List.of("minecraft", "neoforge", "forge", "fml", "c").contains(id)) return;
            Path jar = jars.get(id);
            String name = names.getOrDefault(id, f.modName() != null && !f.modName().isBlank() ? f.modName() : ModNames.NONE.shown(id));
            String serverVersion = f.serverVersion() == null || f.serverVersion().isBlank() ? null : f.serverVersion();
            Kind kind = f.kind() == Kind.MISSING_ON_PLAYER && jar != null ? Kind.DIFFERENT : f.kind();
            if (kind == Kind.MISSING_ON_SERVER) {
                if (jar != null) steps.add(new Step(Action.SWITCH_OFF, id, name, null, jar, null));
                return;
            }
            if (kind != Kind.MISSING_ON_PLAYER && kind != Kind.DIFFERENT) return;
            // CurseForge's search for the mod: it's usually the first result.
            String page = SEARCH + URLEncoder.encode(name, StandardCharsets.UTF_8);
            steps.add(new Step(Action.OPEN_PAGE, id, name, serverVersion, null, page));
        });
        return steps;
    }

    /**
     * Does the steps that need no player: switch-offs. Writes an undo list.
     *
     * @return one line per step: what was done, or why not
     */
    public static List<String> apply(List<Step> steps, Path modsDir, Path checkEngineFolder) throws IOException {
        if (!steps.isEmpty()) GoodLaunch.changedOnDisk(checkEngineFolder);
        List<String> done = new ArrayList<>();
        List<String> undo = new ArrayList<>();
        for (Step s : steps) {
            try {
                switch (s.action()) {
                    case SWITCH_OFF -> {
                        String file = s.jar().getFileName().toString();
                        Path folder = s.jar().getParent();
                        // Never overwrites, and a jar the game holds open (NeoForge 26.1 holds them all) is switched
                        // off at the next start instead, like Go back does (2026-12-02)
                        List<String> locked = checkengine.core.strip.StripMine.switchOff(folder, List.of(file));
                        if (!locked.isEmpty()) {
                            undo.add("pending\t" + file);
                            done.add(s.name() + LATER);
                        } else if (Files.exists(s.jar())) {
                            checkengine.core.ui.Problem.record(checkEngineFolder, "join fix",
                                    new IllegalStateException(file + ": a switched-off copy is already there"));
                            done.add(String.format(CANT, s.name()));
                        } else {
                            undo.add("enable\t" + file + ".disabled");
                            done.add("Switched off " + s.name());
                        }
                    }
                    case OPEN_PAGE -> done.add(s.describe());
                }
            } catch (RuntimeException e) {
                // the player sees plain words; the system's own message (it can hold a folder path) goes to our log
                checkengine.core.ui.Problem.record(checkEngineFolder, "join fix " + s.name(), e);
                done.add(String.format(CANT, s.name()));
            }
        }
        if (!undo.isEmpty()) {
            Files.createDirectories(checkEngineFolder);
            Files.write(checkEngineFolder.resolve(UNDO_FILE), undo, StandardCharsets.UTF_8);
        }
        return done;
    }

    /** Whether a line {@link #apply} returned is a change (so the page says MODS FIXED and offers Undo). */
    public static boolean isChange(String line) {
        return line.startsWith("Installed") || line.startsWith("Switched off") || line.endsWith(LATER);
    }

    /**
     * Whether the last fix can still be undone: at least one mod it switched off is still off, and none of those mods
     * is in the modpack again from another file (two copies of one mod stop the game from loading). Settings shows
     * "Undo the last join fix" only then: the list of what was changed can be weeks old.
     *
     * @param jars the mods folder as it was when the game started
     */
    public static boolean canUndo(Path modsDir, Path checkEngineFolder, List<checkengine.core.model.ModJar> jars) {
        Path file = checkEngineFolder.resolve(UNDO_FILE);
        if (!Files.isRegularFile(file)) return false;
        boolean some = false;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", 2);
                if (p.length < 2 || p[0].equals("remove")) continue;
                String name = p[1].endsWith(".disabled") ? p[1].substring(0, p[1].length() - ".disabled".length()) : p[1];
                Path off = modsDir.resolve(name + ".disabled");
                if (p[0].equals("pending") && Files.isRegularFile(modsDir.resolve(name))) {
                    if (checkengine.core.strip.StripMine.isPending(modsDir, name)) some = true;
                    continue;
                }
                if (!Files.isRegularFile(off) || Files.exists(modsDir.resolve(name))) continue;
                List<String> ids = JarReader.read(off).mods().stream().map(checkengine.core.model.ModInfo::modId).toList();
                for (checkengine.core.model.ModJar j : jars) {
                    if (!j.fileName().equals(name) && j.mods().stream().anyMatch(m -> ids.contains(m.modId()))) return false;
                }
                some = true;
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
        return some;
    }

    /** Puts back what the last fix changed: re-enables switched-off jars (and switches off jars older versions downloaded). */
    public static int undo(Path modsDir, Path checkEngineFolder) throws IOException {
        Path file = checkEngineFolder.resolve(UNDO_FILE);
        if (!Files.isRegularFile(file)) return 0;
        GoodLaunch.changedOnDisk(checkEngineFolder);
        int n = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] p = line.split("\t", 2);
            if (p.length < 2) continue;
            Path jar = modsDir.resolve(p[1]);
            if (p[0].equals("pending")) {
                // not switched off yet (the game held it open): take it off the list, or switch it back on if a
                // start in between already did it
                checkengine.core.strip.StripMine.removePending(modsDir, List.of(p[1]));
                Path off = modsDir.resolve(p[1] + ".disabled");
                if (Files.isRegularFile(off) && !Files.exists(modsDir.resolve(p[1]))) Files.move(off, modsDir.resolve(p[1]));
                n++;
            } else if (p[0].equals("enable") && Files.isRegularFile(jar)) {
                String name = p[1].endsWith(".disabled") ? p[1].substring(0, p[1].length() - ".disabled".length()) : p[1];
                if (Files.exists(modsDir.resolve(name))) continue; // it is back already: never write over the player's file
                Files.move(jar, modsDir.resolve(name));
                n++;
            } else if (p[0].equals("remove") && Files.isRegularFile(jar)) {
                switchOff(jar);
                n++;
            }
        }
        Files.delete(file);
        return n;
    }

    /** Never deletes a player's file: renames it to .disabled. */
    private static Path switchOff(Path jar) throws IOException {
        Path off = jar.resolveSibling(jar.getFileName() + ".disabled");
        return Files.move(jar, off, StandardCopyOption.REPLACE_EXISTING);
    }
}
