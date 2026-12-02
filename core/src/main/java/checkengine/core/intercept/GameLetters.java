package checkengine.core.intercept;

import checkengine.core.json.Json;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * The game's own letters, read from the Minecraft files already on the player's PC (nothing of Minecraft is in the
 * Check Engine jar). The window draws with them so its text has the same height and shapes as the game screens, and
 * stays crisp at every whole size. Only pictures and the font list are read from the game's jar: no code.
 *
 * <p>A character the game's pictures don't have is one of the hand-drawn marks, or else drawn with the system
 * letters. The list mark "*" is always the hand-drawn one (see {@link Letters#ALWAYS_DRAWN}).
 */
final class GameLetters implements Letters {
    private static final String LIST = "assets/minecraft/font/include/default.json";

    /** One letter: its pixels (true = ink), how far above the baseline its top is, and how far the pen moves. */
    record Glyph(boolean[][] ink, int ascent, int advance) {}

    private final Map<Integer, Glyph> glyphs;
    private final Letters fallback;

    private GameLetters(Map<Integer, Glyph> glyphs, Letters fallback) {
        this.glyphs = glyphs;
        this.fallback = fallback;
    }

    /** How many characters were read from the game's pictures. */
    int count() {
        return glyphs.size();
    }

    /** The game's letters from the first Minecraft jar found, or null: then the window uses system letters. */
    static GameLetters find(Path gameDir, Letters fallback) {
        for (Path jar : candidates(gameDir)) {
            GameLetters l = load(jar, fallback);
            if (l != null) return l;
        }
        return null;
    }

    /**
     * Where the game's jar can be: on the running class or module path, under the loader's libraries
     * ({@code -DlibraryDirectory}), in the launcher's versions folder next to it, and in CurseForge's Install folder.
     * The font is the same in every version since 1.13, so any version found will do. Only files already on this PC
     * are opened, and only to read pictures and the font list; at most {@link #MOST} of them.
     */
    static List<Path> candidates(Path gameDir) {
        Set<Path> out = new LinkedHashSet<>();
        for (String prop : List.of("java.class.path", "jdk.module.path", "legacyClassPath")) {
            String v = System.getProperty(prop);
            if (v == null) continue;
            for (String part : v.split(java.io.File.pathSeparator)) {
                String n = part.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
                String file = n.substring(n.lastIndexOf('/') + 1);
                // the loader's copy of the game, a launcher's versions folder, or a jar named after the game
                if (n.endsWith(".jar") && (n.contains("/net/minecraft/client/") || n.contains("/versions/")
                        || file.contains("minecraft") || file.contains("client"))) add(out, Path.of(part));
            }
        }
        List<Path> roots = new ArrayList<>();
        String libs = System.getProperty("libraryDirectory");
        if (libs != null) roots.add(Path.of(libs).toAbsolutePath().getParent());
        if (gameDir != null) {
            Path instances = gameDir.toAbsolutePath().getParent();
            if (instances != null && instances.getParent() != null) roots.add(instances.getParent().resolve("Install"));
            roots.add(gameDir.toAbsolutePath());
        }
        for (Path root : roots) {
            if (root == null) continue;
            jars(root.resolve("libraries/net/minecraft/client"), "-extra.jar").forEach(p -> add(out, p));
            Path versions = root.resolve("versions");
            if (Files.isDirectory(versions)) {
                try (Stream<Path> dirs = Files.list(versions)) {
                    dirs.sorted(java.util.Comparator.reverseOrder())
                            .map(d -> d.resolve(d.getFileName() + ".jar")).forEach(p -> add(out, p));
                } catch (IOException | RuntimeException ignored) {
                    // no versions folder here
                }
            }
        }
        return new ArrayList<>(out).subList(0, Math.min(out.size(), MOST));
    }

    /** The most files a search opens. */
    static final int MOST = 24;

    private static void add(Set<Path> out, Path p) {
        if (Files.isRegularFile(p)) out.add(p);
    }

    private static List<Path> jars(Path dir, String ending) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.walk(dir, 2)) {
            return s.filter(p -> p.getFileName().toString().endsWith(ending)).sorted(java.util.Comparator.reverseOrder()).toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Reads the letters from one jar, or null when it has none. */
    static GameLetters load(Path jar, Letters fallback) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry list = zip.getEntry(LIST);
            if (list == null) return null;
            String json;
            try (InputStream in = zip.getInputStream(list)) {
                json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            Map<Integer, Glyph> glyphs = new HashMap<>();
            Object providers = Json.parseObject(json).get("providers");
            if (!(providers instanceof List<?> ps)) return null;
            for (Object o : ps) {
                if (!(o instanceof Map<?, ?> p) || !"bitmap".equals(p.get("type"))) continue;
                String file = String.valueOf(p.get("file"));
                if (!file.startsWith("minecraft:")) continue;
                ZipEntry png = zip.getEntry("assets/minecraft/textures/" + file.substring("minecraft:".length()));
                if (png == null || !(p.get("chars") instanceof List<?> rows) || rows.isEmpty()) continue;
                int height = p.get("height") instanceof Number h ? h.intValue() : 8;
                int ascent = p.get("ascent") instanceof Number a ? a.intValue() : 7;
                BufferedImage img;
                try (InputStream in = zip.getInputStream(png)) {
                    img = ImageIO.read(in);
                }
                if (img == null) continue;
                int cols = String.valueOf(rows.get(0)).codePointCount(0, String.valueOf(rows.get(0)).length());
                int cw = img.getWidth() / cols, ch = img.getHeight() / rows.size();
                // only pictures drawn at their own size: the window draws them pixel for pixel
                if (ch != height) continue;
                for (int r = 0; r < rows.size(); r++) {
                    int[] cps = String.valueOf(rows.get(r)).codePoints().toArray();
                    for (int c = 0; c < cps.length; c++) {
                        if (cps[c] == 0 || cps[c] == ' ' || glyphs.containsKey(cps[c])) continue;
                        Glyph g = glyph(img, c * cw, r * ch, cw, ch, ascent);
                        if (g != null) glyphs.put(cps[c], g);
                    }
                }
            }
            // the alphabet must be there, or this isn't the font we know
            return glyphs.containsKey((int) 'A') && glyphs.containsKey((int) 'z') ? new GameLetters(glyphs, fallback) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Glyph glyph(BufferedImage img, int x0, int y0, int w, int h, int ascent) {
        boolean[][] ink = new boolean[h][w];
        int right = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x0 + x, y0 + y) >>> 24) > 127) {
                    ink[y][x] = true;
                    right = Math.max(right, x);
                }
            }
        }
        if (right < 0) return null;
        // as the game does: the letter's width plus one pixel between letters
        return new Glyph(ink, ascent, right + 2);
    }

    /** True when this character is drawn as a hand-drawn mark: always for "*", else when the game has no picture of it. */
    private boolean mark(int cp) {
        return Letters.drawnWidth(cp) > 0 && (Letters.ALWAYS_DRAWN.contains(cp) || !glyphs.containsKey(cp));
    }

    /** The space and anything the pictures don't have. */
    private double advance(int cp) {
        if (cp == ' ') return 4;
        if (mark(cp)) return Letters.drawnWidth(cp);
        Glyph g = glyphs.get(cp);
        return g != null ? g.advance() : fallback.charWidth(cp);
    }

    @Override
    public int width(String text) {
        double w = 0;
        for (int cp : text.codePoints().toArray()) w += advance(cp);
        return (int) Math.ceil(w);
    }

    @Override
    public void draw(Graphics2D g, String text, int x, int y, int rgb, int scale) {
        g.setColor(new java.awt.Color(rgb & 0xFFFFFF));
        double pen = x;
        // the baseline is one kit pixel above the line's foot, as in the game
        int baseline = y + 7;
        for (int cp : text.codePoints().toArray()) {
            Glyph gl = glyphs.get(cp);
            if (mark(cp)) {
                Letters.drawMark(g, cp, (int) Math.round(pen), y, scale);
            } else if (gl == null && cp != ' ') {
                fallback.draw(g, new String(Character.toChars(cp)), (int) Math.round(pen), y, rgb, scale);
            } else if (gl != null) {
                int px = (int) Math.round(pen), top = baseline - gl.ascent();
                for (int r = 0; r < gl.ink().length; r++) {
                    boolean[] row = gl.ink()[r];
                    for (int c = 0; c < row.length; c++) {
                        if (row[c]) g.fillRect((px + c) * scale, (top + r) * scale, scale, scale);
                    }
                }
                g.setColor(new java.awt.Color(rgb & 0xFFFFFF));
            }
            pen += advance(cp);
        }
    }
}
