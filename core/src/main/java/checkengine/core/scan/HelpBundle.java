package checkengine.core.scan;

import checkengine.core.PropertiesFile;
import checkengine.core.model.ModInfo;
import checkengine.core.model.ModJar;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * One zip with everything a helper needs: Check Engine's reports, the mod list, the latest log and the newest crash
 * report. Personal bits are blanked out first: the Windows user folder, player names, server addresses and IP addresses.
 * Saved as checkengine/CheckEngine-help-<date>.zip, ready to share wherever the player asks for help.
 */
public final class HelpBundle {
    /** The tail of a log is what matters; very long logs are cut from the front. */
    static final int MAX_LOG_CHARS = 4_000_000;
    /**
     * An IP address, but not a version number: inside a file name like "mod-1.20.1.2.jar" or "v2.0.1.4", after a mod id
     * in a mod list like "[jei 19.21.0.247]", in a crash report's mod table "|jei |19.21.0.247 |", in version ranges
     * "versions: 15.20.0.106 in [15.0.0.0,)", update checks "Current: 1.0.0.57 Target: 1.0.0.60" and folder names
     * ".../neoforge/26.1.2.121/".
     */
    private static final Pattern IPV4 = Pattern.compile("(?m)(?=\\d{1,3}\\.\\d)(?<![\\w.+-])(?<!(?:[Vv]ersions?|Current|Target):? )"
            + "(?<!\\|\\s{0,3})(?<![\\[(,])(?<!\\[[A-Za-z][\\w.-]{0,63} )"
            // Check Engine's own history ("mod.jei=15.20.0.134") and loader / Java versions ("NeoForge: 26.1.2.121")
            + "(?<!^(?:mod\\.[\\w.-]{1,64}|loader)=)(?<!\\b(?:NeoForge|Forge|Minecraft|Java):? )"
            // 0.31.4: "version=1.0.0.57", "Actual version: '1.0.0.57'", "1.0.0.57 or above, and below 1.0.0.60"
            + "(?<![Vv]ersion[=:]{1,2} {0,1}['\"]{0,1})(?<! and below )"
            // the loader's mod tree: "\t- insanelib 1.23.4.6", "\t\t|-- architectury 9.2.14", and a mod's own
            // libraries under it, which some loaders indent with spaces and bars: "\t   |-- demo_lib 0.1.5.1"
            + "(?<!^\\t{1,4}[ |]{0,24}(?:- |\\|-- |\\\\-- )[a-z][a-z0-9_.-]{0,63} )"
            // what changed in the modpack: "New: Demo Lib 1.0.0.57" (0.31.4), before that "+ Demo Lib 1.0.0.57", "~ Demo Lib 1.0.0.57 \u2192 1.0.0.60" (never a line about connecting)
            + "(?!(?<=^(?:[+~]|New:|Updated:|Older version:) (?![^\\r\\n]{0,96}\\b(?:to|at|from|ip|server|host|address|connect\\w{0,8}|ping\\w{0,4})\\b)[A-Za-z][^\\r\\n]{0,96} )"
            + "[\\d.]{7,15}(?: \u2192 |\\r?$))(?<!^(?:~|Updated:|Older version:) [A-Za-z][^\\r\\n]{0,96} \u2192 )"
            + "(?!127\\.0\\.0\\.1\\b)(?!0\\.0\\.0\\.0\\b)"
            + "(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}"
            // not part of a longer version ("1.2.3.4.5", "-forge"); a full stop at the end of a sentence still counts
            + "(?!\\.\\w)(?![\\w/-])"
            // the mod list in logs and crash reports: "\t\tFTB Chunks 2601.1.2.4 (ftbchunks)", "1.2.3.4+neoforge"
            // (only on tab-indented list lines, so "Pinging 1.2.3.4 (server)" in a log still goes)
            + "(?! or (?:above|newer|later|higher|below|older)\\b)"
            + "(?!\\+)(?!(?<=^\\t{1,4}[^\\t\\n]{1,96})\\s\\([a-z][a-z0-9_]{1,63}\\)$)");
    private static final Pattern PLAYER = Pattern.compile("(Setting user: |username=|--username,? ?)([A-Za-z0-9_]{2,16})");
    /** A launch command in a JVM crash file (hs_err) can hold the login: "--accessToken abc", "--uuid abc" and the like. */
    private static final Pattern LOGIN_ARG = Pattern.compile(
            "(--(?:accessToken|uuid|xuid|clientId)[\"']?[ ,=]+[\"']?)[^\\s,\"']+", Pattern.CASE_INSENSITIVE);
    /** A login token on its own, wherever it's written: "token:abc:def" or the form starting "eyJ". */
    private static final Pattern TOKEN = Pattern.compile("token:[\\w.-]{20,}(?::[0-9a-fA-F]{32})?|\\beyJ[\\w.-]{30,}");
    /** Who and which PC, in the environment list of a JVM crash file. */
    private static final Pattern ENV = Pattern.compile("(?im)^(\\s*(?:USERNAME|USER|LOGNAME|COMPUTERNAME|HOSTNAME|"
            + "USERDOMAIN(?:_ROAMINGPROFILE)?|LOGONSERVER)\\s*=\\s*).*$");
    /** Any user folder, also from another PC or another system: C:\Users\x, /Users/x, /home/x. Not "assets/home/x". */
    private static final Pattern USER_FOLDER = Pattern.compile("(?<![\\w.-])([\\\\/]{1,8}(?:Users|home)[\\\\/]+)"
            // a name of more than one word only where a folder follows, so it's clear where it ends (0.31.1)
            + "(?:[^\\\\/\\s,;:\"'<>]+(?: [^\\\\/\\s,;:\"'<>]+){1,3}(?=[\\\\/])|[^\\\\/\\s,;:\"'<>]+)",
            Pattern.CASE_INSENSITIVE);
    /** The time zone in the date a map mod logs: "Online mod data expired! Date: Thu Nov 26 22:14:01 CET 2026". */
    private static final Pattern MAP_MOD_ZONE = Pattern.compile(
            "(Online mod data expired! Date: [A-Za-z]{3} [A-Za-z]{3} \\d{1,2} \\d{2}:\\d{2}:\\d{2} )[A-Za-z0-9:+-]{1,12}( \\d{4})");
    /** The sound device the game names when it starts: "OpenAL initialized on device OpenAL Soft on Speakers (Demo)". */
    private static final Pattern AUDIO_DEVICE = Pattern.compile("(OpenAL initialized on device ).+");
    private static final Pattern SERVER_UUID =Pattern.compile("(UUID of player )\\S+( is )\\S+");
    /** An IPv6 address, full or with "::" (and "%eth0" after it). Not times like 12:34:56 or "Foo::add" in code. */
    private static final Pattern IPV6 = Pattern.compile("(?i)(?<![\\w:.%])(?!::1(?![\\w:]))(?:(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}"
            + "|(?:[0-9a-f]{1,4}:){1,7}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?|::(?:[0-9a-f]{1,4}:){0,5}[0-9a-f]{1,4})"
            + "(?:%[\\w.]+)?(?![\\w:])");
    /** A server's host name where the game or Check Engine writes the address: "Connecting to play.x.net, 25565". */
    private static final Pattern HOST = Pattern.compile("(?i)((?:Connecting to |server address[:=]? ?|serverAddress[:=] ?"
            + "|server[_-]?ip[:=] ?|--quickPlayMultiplayer[ ,=]+[\"']?|--server[ ,=]+[\"']?|couldn't join ))"
            + "(?!localhost\\b)([a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)++|[a-z0-9][a-z0-9-]*(?=, ?\\d))");
    /** A host name in front of its address in network logs: "play.x.net/203.0.113.7:25565". */
    private static final Pattern HOST_BEFORE_IP = Pattern.compile("(?i)(?<![\\w.-])[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)++(?=/<ip>)");
    /** Where logs write a player's name, so it can be blanked on every other line too. */
    private static final Pattern NAME_SOURCE = Pattern.compile("(?:Setting user: |username=|--username,? ?|UUID of player )"
            + "([A-Za-z0-9_]{3,16})\\b|(?<![\\w])([A-Za-z0-9_]{3,16})\\[/[^\\]\\s]*\\] logged in");

    // ---- other people, other servers and the player's own accounts (0.31.1) ----

    /** A line of chat, in the player's log ("[CHAT] ...") and in a server's ("]: <Name> ..."). It goes as a whole. */
    private static final Pattern CHAT_LINE = Pattern.compile("(?m)^(?:[^\\r\\n]*\\[CHAT\\][^\\r\\n]*"
            + "|\\[[^\\r\\n]{0,200}?/INFO\\][^\\r\\n]{0,200}?: (?:\\[Not Secure\\] )?<(?!(?:cl)?init>)[A-Za-z0-9_]{2,16}> [^\\r\\n]*)(\\r?\\n|\\z)");
    /** Where the game writes another player's name: chat, joining and leaving, a login profile, a list of players. */
    private static final Pattern OTHERS = Pattern.compile("(?:\\]: |\\[CHAT\\] |\\[Not Secure\\] )(?:<(?!(?:cl)?init>)([A-Za-z0-9_]{3,16})> "
            + "|([A-Za-z0-9_]{3,16}) (?:(?:joined|left) the game|lost connection:|has made the advancement|has completed the challenge"
            + "|has reached the goal))"
            + "|GameProfile[^\\n]{0,100}?\\bname=([A-Za-z0-9_]{3,16})\\b|(?<!Fake)Player\\['([A-Za-z0-9_]{3,16})'/");
    /** The game's own death messages, on the lines it writes them on. */
    private static final Pattern DEATH = Pattern.compile("(?:\\[CHAT\\] |\\[Server thread/INFO\\][^\\r\\n]{0,80}?: )([A-Za-z0-9_]{3,16}) "
            + "(?:was (?:slain|shot|blown up|killed|pummeled|fireballed|pricked|squashed|impaled|struck by|burn(?:ed|t)|doomed to fall|poked"
            + "|stung|skewered|frozen|obliterated|roasted|squished)|drowned|blew up|hit the ground|fell (?:from|off|out|into|while)"
            + "|tried to swim in lava|went up in flames|burned to death|walked into|suffocated in|starved to death|experienced kinetic"
            + "|withered away|froze to death|didn't want to live|discovered the floor|went off with a bang|left the confines)");
    /** Words that stand where a name can, but are nobody's: blanking them everywhere would make the log unreadable. */
    private static final Set<String> NOT_NAMES = Set.of("server", "client", "player", "players", "minecraft", "world", "render", "thread",
            "zombie", "villager", "creeper", "skeleton", "spider", "enderman", "wolf", "cat", "horse", "someone", "nobody", "user", "null", "unknown");
    private static final Pattern PLAYER_LIST = Pattern.compile("((?<!Fake)Player\\[')[^'\\r\\n]*(')");
    /** A dimension made for one player, with their name in it: "ftbteambases:private_for_steve99_...". */
    private static final Pattern OWN_DIMENSION = Pattern.compile("(\\bprivate_for_)[a-z0-9_-]+");
    private static final Pattern WORLD = Pattern.compile("\\b((?:Server|Client)?Level\\[)[^\\]\\r\\n]*(\\])");
    private static final Pattern LEVEL_NAME = Pattern.compile("(?m)(\\bLevel name: ).+$");
    private static final Pattern SAVES = Pattern.compile("((?<![\\w.-])saves[\\\\/]+)[^\\\\/\\r\\n\"':*?<>|]+(?=[\\\\/])");
    private static final String HOST_NAME = "[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*+", DOTTED = "[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)++";
    /** A server that couldn't be reached: "Can't ping play.x.net: Timed out", "UnknownHostException: play.x.net". */
    private static final Pattern HOST_FAILED = Pattern.compile("(?i)((?:\\bCan't ping |UnknownHostException: |\\bUnknown host:? )(?=" + HOST_NAME
            + "(?:[:,]|\\s*$|\\.?\\s))|\\bFailed to resolve '(?=[^'\\r\\n]+' \\[)|\\b(?:Couldn't|Could not|Can't|Cannot|Failed to) (?:connect to|reach) (?="
            + DOTTED + "))(" + HOST_NAME + ")", Pattern.MULTILINE);
    /** Addresses every game talks to: which one couldn't be reached is what a helper needs to see. */
    private static final Pattern PUBLIC_HOST = Pattern.compile("(?i)(?:.+\\.)?(?:mojang\\.com|minecraft\\.net|minecraftservices\\.com|microsoft\\.com"
            + "|live\\.com|xboxlive\\.com|curseforge\\.com|forgecdn\\.net|modrinth\\.com|github\\.com|githubusercontent\\.com|github\\.io"
            + "|neoforged\\.net|minecraftforge\\.net|fabricmc\\.net)");
    private static final Pattern EMAIL = Pattern.compile("(?<![\\w.+-])[\\w.+-]+@[a-z][a-z0-9-]*(?:\\.(?![a-z]{2,12}(?![\\w.-]))[a-z0-9-]+)*+"
            + "\\.(?!(?:jar|zip|json|toml|class|java|js|txt|cfg|tick)\\b)[a-z]{2,12}(?![\\w(/.-])");
    /** A PC's name: at the start of a network folder (\\\\NAME\\share, also with every \\ doubled), or the one Windows makes up. */
    private static final Pattern NETWORK_FOLDER = Pattern.compile("(?<![\\\\:\\w])(\\\\\\\\)[A-Za-z0-9][\\w.-]*(?=\\\\[^\\\\])"
            + "|(?<![\\\\:\\w])(\\\\{4})[A-Za-z0-9][\\w.-]*(?=\\\\\\\\[^\\\\])");
    private static final Pattern PC_NAME = Pattern.compile("\\b(?:DESKTOP|LAPTOP)-[A-Z0-9]{5,9}\\b");
    private static final String V4 = "(?!127\\.0\\.0\\.1\\b)(?!0\\.0\\.0\\.0\\b)(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}";
    private static final Pattern V4_START = Pattern.compile("\\d\\.\\d{1,3}\\.\\d{1,3}\\.\\d");
    /** With a port behind it, it's an address wherever it stands. */
    private static final Pattern IP_AND_PORT = Pattern.compile("(?=\\d{1,3}\\.\\d)(?<![\\w.])" + V4 + "(?=:\\d{2,5}(?![\\w.]))");
    /**
     * Alone in brackets it can be an address or a version: "connected to [address]", but "needs demo_lib [version]".
     * An address after a word about connections, or with no word in front of it on its line.
     */
    private static final Pattern IP_IN_BRACKETS = Pattern.compile("(?im)((?:\\b(?:connect\\w*|disconnect\\w*|ping\\w*|host|address|server|peer|client"
            + "|remote|login|logged in|from|to|at|via|ip|closed|opened)|^|\\]:?)[ \\t]*[\\[(])" + V4 + "(?=[\\])])");

    private HelpBundle() {}

    /**
     * @param gameDir the pack folder (the one with mods/, logs/, crash-reports/)
     * @param report  a scan of the pack, or null
     * @return the zip
     */
    public static Path create(Path gameDir, Report report) throws IOException {
        return create(gameDir, report, null);
    }

    /**
     * @param player the player's name when the game knows it, blanked out in every file; names written in the log
     *               ("Setting user", server joins) are found and blanked as well
     */
    public static Path create(Path gameDir, Report report, String player) throws IOException {
        Path out = gameDir.resolve("checkengine").resolve("CheckEngine-help-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm")) + ".zip");
        Files.createDirectories(out.getParent());
        Redactor redact = Redactor.forGame(gameDir, player);
        // Learn every name first, so the files written before the log (README, reports) lose it too.
        Path ceFolder = gameDir.resolve("checkengine");
        Path newest = newestCrash(gameDir);
        redact.learnFrom(gameDir.resolve("logs").resolve("latest.log"), ceFolder.resolve("join-report.txt"),
                ceFolder.resolve("last-crash.txt"), newest);
        try (OutputStream file = Files.newOutputStream(out); ZipOutputStream zip = new ZipOutputStream(file)) {
            put(zip, "README.txt", redact.apply(readme(gameDir, report)));
            if (report != null) {
                put(zip, "mods.txt", redact.apply(modList(report)));
                put(zip, "check-report.txt", redact.apply(report.toText()));
            }
            put(zip, IssueForm.FILE, redact.apply(IssueForm.text(gameDir, report, newest != null)));
            Path ce = gameDir.resolve("checkengine");
            for (String name : List.of("boot-report.txt", "early-report.txt", "last-crash.txt", "scan-report.txt",
                    "startup-report.txt", "join-report.txt", PackSnapshot.FILE, PackJournal.FILE,
                    // Misfire: which round did what, so a report shows where a search went wrong.
                    "strip-mine.properties", "strip-mine.log", "strip-mine-result.txt")) {
                copy(zip, ce.resolve(name), "checkengine/" + name, redact);
            }
            copy(zip, gameDir.resolve("logs").resolve("latest.log"), "logs/latest.log", redact);
            // Which mods flood the log over the last launches: often the same mods behind odd bugs.
            try {
                put(zip, "log-check.txt", redact.apply(LogSpam.check(gameDir).toText()
                        + LogProblems.check(gameDir).toText()));
            } catch (RuntimeException ignored) {
                // the help file is still useful without it
            }
            Path crash = newest;
            if (crash != null) {
                copy(zip, crash, "crash-reports/" + crash.getFileName(), redact);
                // no suggest-this-fix.txt any more (2026-12-02): it named a site to send it to, and the player
                // decides where to share
            }
            copy(zip, gameDir.resolve("config").resolve("fml.toml"), "config/fml.toml", redact);
        }
        return out;
    }

    private static String readme(Path gameDir, Report report) {
        StringBuilder sb = new StringBuilder("Check Engine help file\n");
        sb.append("Made: ").append(LocalDateTime.now().withNano(0).toString().replace('T', ' ')).append('\n');
        sb.append("Modpack folder: ").append(gameDir.toAbsolutePath()).append('\n');
        // which modpack it is, from the modpack's own info file (the folder's name is blanked: players choose it)
        String modpack = ModpackId.line(gameDir);
        if (modpack != null) sb.append(modpack).append('\n');
        // which launcher, by its own files (0.31), and whether Check Engine switches mods there
        Launcher.Found launcher = Launcher.detect(gameDir);
        sb.append("Launcher: ").append(launcher.launcher().shown() != null ? launcher.launcher().shown()
                : launcher.seen().isEmpty() ? "not known" : "not sure (files of " + launcher.seen().stream()
                .map(Launcher::shown).collect(java.util.stream.Collectors.joining(", ")) + ")")
                .append(launcher.launcher().movesJars() ? "" : " (Check Engine doesn't switch mods on or off here)").append('\n');
        sb.append("Java: ").append(System.getProperty("java.version")).append(", OS: ")
                .append(System.getProperty("os.name")).append('\n');
        if (report != null) {
            ScanOptions o = report.options();
            if (o.minecraftVersion() != null) sb.append("Minecraft: ").append(o.minecraftVersion()).append('\n');
            if (o.neoforgeVersion() != null) sb.append(o.loaderName()).append(": ").append(o.neoforgeVersion()).append('\n');
            sb.append("Modpack health: ").append(report.health()).append('\n');
            if (!report.roots().isEmpty()) {
                sb.append("\nFix these first:\n");
                for (RootProblem p : report.roots()) sb.append("- ").append(p.title()).append('\n');
            }
            if (report.changes() != null && !report.changes().isEmpty()) {
                sb.append("\nChanged since it last worked (").append(report.changes().when()).append("):\n")
                        .append(report.changes().summary()).append('\n');
            }
        }
        sb.append("""

                What's in here: issue-form.txt (answers for a bug report form), Check Engine's reports, the mod list, logs/latest.log, the newest crash report and
                config/fml.toml. No mods or worlds are included.
                Check Engine removes the player names, Windows names, server addresses and logins it recognises. Look it over before you share it.
                Nothing was sent anywhere: this zip stays on your PC until you share it.
                """);
        return sb.toString();
    }

    private static String modList(Report report) {
        StringBuilder sb = new StringBuilder("Mods folder (" + report.jars().size() + " jars)\n\n");
        report.jars().stream().sorted(Comparator.comparing(ModJar::fileName, String.CASE_INSENSITIVE_ORDER))
                .forEach(j -> {
                    sb.append(j.fileName());
                    for (ModInfo m : j.mods()) sb.append("  [").append(m.modId()).append(' ').append(m.version()).append(']');
                    if (j.kind() == ModJar.Kind.BROKEN || j.kind() == ModJar.Kind.FABRIC) sb.append("  (").append(j.kind()).append(')');
                    sb.append('\n');
                });
        return sb.toString();
    }

    /** The newest crash report, or hs_err_pid file when the game closed without one. */
    private static Path newestCrash(Path gameDir) {
        return checkengine.core.crash.CrashDoctor.crashFiles(gameDir).stream()
                .max(Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
    }

    private static void copy(ZipOutputStream zip, Path file, String name, Redactor redact) throws IOException {
        if (!Files.isRegularFile(file)) return;
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        // Files written before 0.25.2 still start with Java's date line, which has the time zone in it
        if (name.endsWith(".properties")) text = PropertiesFile.withoutDateLine(text);
        if (text.length() > MAX_LOG_CHARS) {
            text = "[... start cut off, the file was too big ...]\n" + text.substring(text.length() - MAX_LOG_CHARS);
        }
        put(zip, name, redact.apply(text));
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(checkengine.core.ui.Marks.plain(text).getBytes(StandardCharsets.UTF_8)); // Never a mark: what leaves Check Engine names mods plainly (0.31).
        zip.closeEntry();
    }

    /**
     * Blanks out the user folder (every way it gets written), player names on every line, login tokens, server
     * host names and IP addresses (v4 and v6). Player names come from the constructor and from the text itself.
     */
    public static final class Redactor {
        private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
        private final String home;
        private final String user;
        private final Set<String> names = new LinkedHashSet<>();
        private Pattern namePattern;
        /** Servers seen in the text: blanked on every other line too, like names. */
        private final Set<String> hosts = new LinkedHashSet<>();
        /** The names of the worlds in saves/. */
        private final List<Pattern> worlds = new java.util.ArrayList<>();
        /** The modpack's folder name as it can stand in a path (plain, and the ways a web-style path writes it). */
        private final List<Pattern> folders = new java.util.ArrayList<>();

        /** What a path shows in place of the modpack's folder name. */
        public static final String MODPACK_FOLDER = "<modpack folder>";

        /**
         * THE way to remove names for anything made to be shared (Copy for help, the help file, every copy of a log
         * or a report): the user folder and player names as always, and the modpack's folder name wherever it stands
         * in a path. Players name that folder themselves, sometimes after themselves.
         *
         * @param gameDir the game folder (the one with mods/ in it), or null when it isn't known
         */
        public static Redactor forGame(Path gameDir, String player) {
            Redactor r = new Redactor(System.getProperty("user.home"), player);
            if (gameDir == null) return r;
            Path dir = gameDir.toAbsolutePath().normalize();
            r.worldsIn(dir.resolve("saves"));
            String name = dir.getFileName() == null ? null : dir.getFileName().toString();
            if (name != null && (name.equals(".minecraft") || name.equals("minecraft"))) {
                // Prism / MultiMC: the folder the player named is one up, next to instance.cfg. A plain
                // .minecraft (the game's own launcher) has no folder name of the player's.
                Path up = dir.getParent();
                name = up != null && up.getFileName() != null && (Files.isRegularFile(up.resolve("instance.cfg"))
                        || Files.isRegularFile(up.resolve("mmc-pack.json"))) ? up.getFileName().toString() : null;
            }
            return r.folder(name);
        }

        /** World names are the player's own words: gone in quotes, brackets and paths, and anywhere when longer than a word. */
        private void worldsIn(Path saves) {
            if (!Files.isDirectory(saves)) return;
            try (java.util.stream.Stream<Path> s = Files.list(saves)) {
                for (Path w : s.filter(Files::isDirectory).toList()) {
                    String name = Pattern.quote(w.getFileName().toString());
                    worlds.add(Pattern.compile(w.getFileName().toString().strip().contains(" ") ? "(?<!\\w)" + name + "(?!\\w)"
                            : "(?<=[\"'\\[\\\\/])" + name + "(?=[\"'\\]\\\\/])"));
                }
            } catch (IOException | RuntimeException e) {
                // the places a world's name usually stands in are blanked all the same
            }
        }

        /** Blanks this folder name wherever it is one whole part of a path. */
        public Redactor folder(String name) {
            if (name == null || name.isBlank()) return this;
            Set<String> ways = new LinkedHashSet<>();
            ways.add(name);
            ways.add(name.replace(" ", "%20"));
            try {
                ways.add(new java.net.URI(null, null, "/" + name, null).getRawPath().substring(1));
            } catch (java.net.URISyntaxException | RuntimeException e) {
                // the plain spelling is enough
            }
            for (String w : ways) {
                // after a slash; then a slash, the end of the line, or what ends a path in a sentence
                folders.add(Pattern.compile("(?<=[\\\\/])" + Pattern.quote(w)
                        + "(?=[\\\\/]|$|[\\s\"'<>|,;:)\\]!#]|%23|\\.(?:\\s|$))",
                        Pattern.CASE_INSENSITIVE | Pattern.MULTILINE));
            }
            return this;
        }

        public Redactor(String home) {
            this(home, null);
        }

        /** @param player a player name to blank everywhere, or null */
        public Redactor(String home, String player) {
            this.home = home;
            String name = home == null ? null : Path.of(home).getFileName() == null ? null
                    : Path.of(home).getFileName().toString();
            this.user = name == null || name.length() < 3 ? null : name;
            addName(player);
        }

        /** Remembers a name to blank on every line (3 to 16 letters, digits or _, like Minecraft names). */
        public Redactor addName(String name) {
            if (name != null && VALID_NAME.matcher(name).matches() && names.add(name)) namePattern = null;
            return this;
        }

        /** Finds the names a log writes ("Setting user: X", "UUID of player X", "X[/ip] logged in") to blank later. */
        public Redactor learn(String text) {
            Matcher m = NAME_SOURCE.matcher(text);
            while (m.find()) addName(m.group(1) != null ? m.group(1) : m.group(2));
            for (Pattern p : List.of(OTHERS, DEATH)) {
                for (m = p.matcher(text); m.find(); ) {
                    for (int g = 1; g <= m.groupCount(); g++) {
                        if (m.group(g) != null && !NOT_NAMES.contains(m.group(g).toLowerCase(java.util.Locale.ROOT))) addName(m.group(g));
                    }
                }
            }
            for (Pattern p : List.of(HOST, HOST_FAILED)) {
                for (m = p.matcher(text); m.find(); ) {
                    String host = m.group(2);
                    if (host.matches("(?i).+\\.[a-z][a-z0-9-]+") && !PUBLIC_HOST.matcher(host).matches()) hosts.add(host.toLowerCase(java.util.Locale.ROOT));
                }
            }
            return this;
        }

        /** {@link #learn}s from files, read leniently: a log can hold odd bytes. One that can't be read is passed over. */
        public Redactor learnFrom(Path... files) {
            for (Path f : files) {
                try {
                    if (f != null && Files.isRegularFile(f)) learn(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException | StackOverflowError ignored) {
                    // a file that can't be read isn't copied either
                }
            }
            return this;
        }

        /** Said in place of a text that couldn't be checked for names: what isn't checked isn't passed on. */
        static final String NOT_CHECKED = "[Check Engine left this text out: it couldn't check it for names]";

        public String apply(String text) {
            try {
                return blanked(text);
            } catch (StackOverflowError e) {
                return NOT_CHECKED;
            }
        }

        /** Only the folders in it: the user folder and the modpack's folder name. For Check Engine's own report files (0.31.4). */
        public String paths(String text) {
            String t = text;
            for (Pattern f : folders) t = f.matcher(t).replaceAll(Matcher.quoteReplacement(MODPACK_FOLDER));
            if (home != null) t = t.replace(home, "<home>").replace(home.replace('\\', '/'), "<home>");
            return USER_FOLDER.matcher(t).replaceAll("$1<user>");
        }

        private String blanked(String text) {
            learn(text);
            String t = Secrets.hide(withoutChat(text));
            for (Pattern f : folders) t = f.matcher(t).replaceAll(Matcher.quoteReplacement(MODPACK_FOLDER));
            if (home != null) {
                t = t.replace(home, "<home>").replace(home.replace('\\', '/'), "<home>");
            }
            if (user != null) {
                // e.g. "/C:/Users/Alex/..." in crash reports, or the folder name on its own
                t = Pattern.compile("([\\\\/]Users[\\\\/])" + Pattern.quote(user) + "(?=[\\\\/])", Pattern.CASE_INSENSITIVE)
                        .matcher(t).replaceAll("$1<user>");
            }
            t = NETWORK_FOLDER.matcher(t).replaceAll(m -> Matcher.quoteReplacement((m.group(1) != null ? m.group(1) : m.group(2)) + "<pc>"));
            t = PC_NAME.matcher(t).replaceAll("<pc>");
            if (t.indexOf('@') >= 0) t = EMAIL.matcher(t).replaceAll("<email>");
            t = PLAYER_LIST.matcher(t).replaceAll("$1<player>$2");
            t = OWN_DIMENSION.matcher(t).replaceAll("$1<player>");
            t = WORLD.matcher(t).replaceAll("$1<world>$2");
            t = LEVEL_NAME.matcher(t).replaceAll("$1<world>");
            t = SAVES.matcher(t).replaceAll("$1<world>");
            for (Pattern w : worlds) t = w.matcher(t).replaceAll("<world>");
            t = MAP_MOD_ZONE.matcher(t).replaceAll("$1<hidden>$2");
            t = AUDIO_DEVICE.matcher(t).replaceAll("$1<hidden>");
            t = LOGIN_ARG.matcher(t).replaceAll("$1<hidden>");
            t = TOKEN.matcher(t).replaceAll("<hidden>");
            t = ENV.matcher(t).replaceAll("$1<hidden>");
            t = USER_FOLDER.matcher(t).replaceAll("$1<user>");
            t = SERVER_UUID.matcher(t).replaceAll("$1<player>$2<hidden>");
            t = PLAYER.matcher(t).replaceAll("$1<player>");
            t = HOST_FAILED.matcher(t).replaceAll(m -> Matcher.quoteReplacement(m.group(1)
                    + (PUBLIC_HOST.matcher(m.group(2)).matches() ? m.group(2) : "<server>")));
            boolean ips = V4_START.matcher(t).find(); // most logs hold none, and each search reads the whole log
            if (ips) t = IP_AND_PORT.matcher(t).replaceAll("<ip>");
            if (ips) t = IP_IN_BRACKETS.matcher(t).replaceAll("$1<ip>");
            if (ips) t = IPV4.matcher(t).replaceAll("<ip>");
            t = IPV6.matcher(t).replaceAll("<ip>");
            if (t.contains("/<ip>")) t = HOST_BEFORE_IP.matcher(t).replaceAll("<server>");
            t = HOST.matcher(t).replaceAll("$1<server>");
            for (String h : hosts) {
                t = Pattern.compile("(?<![\\w.-])" + Pattern.quote(h) + "(?![\\w-]|\\.\\w)", Pattern.CASE_INSENSITIVE).matcher(t).replaceAll("<server>");
            }
            if (!names.isEmpty()) {
                if (namePattern == null) {
                    namePattern = Pattern.compile("(?<![A-Za-z0-9_])(?:" + String.join("|", names.stream()
                            .map(Pattern::quote).toList()) + ")(?![A-Za-z0-9_])");
                }
                t = namePattern.matcher(t).replaceAll("<player>");
            }
            return t;
        }

        /** Chat holds what other people said, so it goes as a whole; one line in its place says how much it was. */
        private static String withoutChat(String text) {
            Matcher m = CHAT_LINE.matcher(text);
            StringBuilder out = new StringBuilder();
            int count = 0, first = -1, last = 0;
            String end = "";
            while (m.find()) {
                out.append(text, last, m.start());
                if (count++ == 0) {
                    first = out.length();
                    end = m.group(1);
                }
                last = m.end();
            }
            if (count == 0) return text;
            out.append(text, last, text.length());
            return out.insert(first, "[" + count + (count == 1 ? " chat line" : " chat lines") + " removed]" + end).toString();
        }
    }
}
