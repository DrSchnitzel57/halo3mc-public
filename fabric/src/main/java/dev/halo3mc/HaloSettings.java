package dev.halo3mc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How Halo and Minecraft mix, kept in {@code config/halo3mc/settings.json}. A player changes it under HALO SETTINGS or
 * with {@code /halo3 settings}; a server's own file counts for everybody on it.
 */
public final class HaloSettings {
    /** What explosions and heavy fire break. */
    public enum Mode {
        /** Everything that is not made to stand it. */
        FULL,
        /** Glass, leaves, plants and torches; whatever is built stays whole. */
        SOFT_ONLY;

        public static Mode parse(String value) {
            String word = value == null ? "" : value.trim().toUpperCase(Locale.ROOT).replace('-', '_');
            return word.equals("SOFT_ONLY") || word.equals("SOFT") ? SOFT_ONLY : FULL;
        }
    }

    /** Something that is on or off. */
    public enum Rule {
        SPARTAN(true, "Spartans", "The shield, the strength, the speed and the jumps of a Spartan. Without it you are who you always were in Minecraft, with Halo's guns."),
        HALO_HEALTH(true, "Halo's health", "A shield, and a body under it that mends when nobody has hit you for a while. No hearts and no hunger: eat if you feel like it. Without this a Spartan also has Minecraft's hearts and gets hungry."),
        NATURAL_SPAWNS(true, "The war comes to you", "Patrols, dropships, Marines and the Flood come by while you are out in the world."),
        FOB_SITES(true, "Places to find", "Camps, gun positions, wrecks and outposts stand in land nobody has been to yet."),
        STORY(true, "Chief and Cortana talk", "They have something to say about what you find and do out in the world, and a story comes of it. It never asks for anything."),
        CAMPAIGN(true, "Halo 3.5 Campaign", "Turns on the 4-Act Halo 3.5 campaign story, waypoints, and set-piece encounters (works in Survival or Creative)."),
        CUTSCENES(true, "In-world cutscenes", "Plays live letterboxed camera cutscenes when campaign story beats trigger."),
        COMBAT_TERRAIN(true, "Fights leave marks", "Explosions, tanks and beams break what is around them."),
        STARTER_KIT(true, "Starter kit", "Everybody who comes into a world for the first time gets a rifle, a pistol and grenades."),
        CREATIVE_AGGRO(false, "Hunted in creative", "Halo's enemies fight you even while nothing can hurt you.");

        public final boolean usual;
        public final String title;
        public final String about;

        Rule(boolean usual, String title, String about) {
            this.usual = usual;
            this.title = title;
            this.about = about;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** One revision of all of it. Never changed, only replaced, so whoever reads it sees one state of affairs. */
    private record State(Mode destruction, Set<Rule> on) {
    }

    private static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).setPrettyPrinting().create();
    /** Files older than this wrote down that enemies hunt people in creative without anybody having asked for it. */
    private static final int VERSION = 2;
    private static volatile State state = usual();
    private static volatile Path file;

    private HaloSettings() {
    }

    private static State usual() {
        Set<Rule> on = EnumSet.noneOf(Rule.class);
        for (Rule r : Rule.values()) {
            if (r.usual) {
                on.add(r);
            }
        }
        return new State(Mode.FULL, on);
    }

    /** Reads the file, or starts one. A file that makes no sense changes nothing and is left alone. */
    public static synchronized void load(Path from) {
        if (from == null || Files.notExists(from)) {
            file = from;
            state = usual();
            save();
            return;
        }
        try (Reader reader = Files.newBufferedReader(from)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) {
                throw new IllegalArgumentException("there is nothing in it");
            }
            int version = root.has("settings_version") ? number(root) : 1;
            String word = root.has("destruction") ? root.getAsJsonPrimitive("destruction").getAsString() : Mode.FULL.name();
            Mode mode = Mode.parse(word);
            if (mode == Mode.FULL && !word.trim().equalsIgnoreCase("FULL")) {
                throw new IllegalArgumentException("it asks for destruction " + word);
            }
            Set<Rule> on = EnumSet.noneOf(Rule.class);
            for (Rule r : Rule.values()) {
                boolean is = r.usual;
                if (root.has(r.key())) {
                    var value = root.getAsJsonPrimitive(r.key());
                    if (!value.isBoolean()) {
                        throw new IllegalArgumentException(r.key() + " is neither true nor false");
                    }
                    is = value.getAsBoolean();
                }
                if (is && !(r == Rule.CREATIVE_AGGRO && version < VERSION)) {
                    on.add(r);
                }
            }
            file = from;
            state = new State(mode, on);
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Could not read {}: {}", from, e.toString());
        }
    }

    private static int number(JsonObject root) {
        var stamp = root.getAsJsonPrimitive("settings_version");
        int version = stamp.isNumber() ? stamp.getAsBigDecimal().intValueExact() : 0;
        if (version < 1) {
            throw new IllegalArgumentException("its version makes no sense");
        }
        return version;
    }

    public static synchronized void save() {
        if (file == null) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("settings_version", VERSION);
        root.addProperty("destruction", state.destruction.name());
        for (Rule r : Rule.values()) {
            root.addProperty(r.key(), is(r));
        }
        try {
            writeAtomically(file, temp -> Files.writeString(temp, GSON.toJson(root)));
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Could not write {}: {}", file, e.toString());
        }
    }

    @FunctionalInterface
    interface TempWriter {
        void write(Path temp) throws IOException;
    }

    /** Never leaves half a file behind, and follows a link rather than replacing it. */
    static void writeAtomically(Path path, TempWriter writer) throws IOException {
        Path target = Files.isSymbolicLink(path) ? path.toRealPath() : path.toAbsolutePath();
        Path temp = Files.createTempFile(Files.createDirectories(target.getParent()), ".settings-", ".tmp");
        try {
            writer.write(temp);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // ------------------------------------------------------------------ what counts

    public static boolean is(Rule rule) {
        return state.on.contains(rule) && !(quiet && LIVED.contains(rule));
    }

    /** What belongs to a world that somebody lives in, and not to one that is there for matches. */
    private static final Set<Rule> LIVED = EnumSet.of(Rule.NATURAL_SPAWNS, Rule.FOB_SITES, Rule.STORY, Rule.CAMPAIGN, Rule.CUTSCENES, Rule.STARTER_KIT);
    private static volatile boolean quiet;

    /** @param on whether the world that is running is only there for matches */
    public static void quiet(boolean on) {
        quiet = on;
    }

    public static synchronized void set(Rule rule, boolean on) {
        Set<Rule> now = EnumSet.copyOf(state.on.isEmpty() ? EnumSet.noneOf(Rule.class) : state.on);
        if (on) {
            now.add(rule);
        } else {
            now.remove(rule);
        }
        state = new State(state.destruction, now);
        save();
    }

    public static Mode destruction() {
        return state.destruction;
    }

    public static boolean isFullDestruction() {
        return state.destruction == Mode.FULL;
    }

    public static synchronized void setDestruction(Mode mode) {
        state = new State(mode == null ? Mode.FULL : mode, state.on);
        save();
    }

    public static boolean spartan() {
        return is(Rule.SPARTAN);
    }

    public static boolean starterKit() {
        return is(Rule.STARTER_KIT);
    }

    public static boolean naturalSpawns() {
        return is(Rule.NATURAL_SPAWNS);
    }

    public static boolean sites() {
        return is(Rule.FOB_SITES);
    }

    public static boolean creativeAggro() {
        return is(Rule.CREATIVE_AGGRO);
    }

    public static boolean combatTerrain() {
        return is(Rule.COMBAT_TERRAIN);
    }

    public static Path file() {
        return file;
    }

    /** What players are told: one revision, even while somebody is changing it. */
    static HaloNetworking.SettingsPayload payload() {
        State now = state;
        int on = 0;
        for (Rule r : now.on) {
            on |= 1 << r.ordinal();
        }
        return new HaloNetworking.SettingsPayload(now.destruction.name(), on);
    }

    /** All of it by name, for commands. */
    public static Map<String, String> status() {
        State now = state;
        Map<String, String> out = new LinkedHashMap<>();
        out.put("destruction", now.destruction.name());
        for (Rule r : Rule.values()) {
            out.put(r.key(), now.on.contains(r) ? "on" : "off");
        }
        return out;
    }
}
