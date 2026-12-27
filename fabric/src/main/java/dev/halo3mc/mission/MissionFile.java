package dev.halo3mc.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.phys.Vec3;

/** Who and what there is in a level for its scripts to tell of, as the converter's {@code missions.py} wrote it. */
public final class MissionFile {
    /** Somebody, as far as it is said: what is left empty is as it is for all of his team. */
    record Who(String who, String gun, String second, String vehicle, String variant, String gear, String script) {
        private static Who of(JsonObject o) {
            return new Who(text(o, "who"), text(o, "gun"), text(o, "second"), text(o, "vehicle"), text(o, "variant"), text(o, "gear"), text(o, "script"));
        }

        Who over(Who team) {
            return new Who(or(who, team.who), or(gun, team.gun), or(second, team.second), or(vehicle, team.vehicle), or(variant, team.variant), or(gear, team.gear),
                    or(script, team.script));
        }

        private static String or(String own, String other) {
            return own.isEmpty() ? other : own;
        }
    }

    /** Where one of a squad starts. @param seat where he sits then, or empty */
    record Start(String name, Vec3 at, float yaw, Who who, String seat, String act) {
    }

    record Team(Who who, int count, int major, List<Start> starts) {
    }

    record Squad(String name, int group, int objective, int task, List<Team> teams) {
    }

    /** Spots to be at. @param goal whether one is to get there rather than fight from there */
    record Area(boolean goal, List<Vec3> at) {
    }

    /** One thing a group can be doing. */
    static final class Task {
        static final int LATCH_ON = 1, LATCH_OFF = 2, GATE = 4;

        final String name;
        final int parent;
        final int priority;
        final int flags;
        final String when;
        /** Whom one goes with, or empty. */
        final String follow;
        final double leash;
        /** No more than so many at once, 0 for any number; and over once so many have died of it. */
        final int most;
        final int bodies;
        /** Whom it is for, or empty for all. */
        final String suits;
        final String script;
        final boolean walks;
        final List<Area> areas = new ArrayList<>();
        final List<Integer> children = new ArrayList<>();
        Script.Node condition;

        private Task(JsonObject o) {
            name = text(o, "name");
            parent = number(o, "parent", -1);
            priority = number(o, "priority", 0);
            flags = number(o, "flags", 0);
            when = text(o, "when");
            follow = text(o, "follow");
            leash = o.has("leash") ? o.get("leash").getAsDouble() : 0.0;
            most = number(o, "most", 0);
            bodies = number(o, "bodies", 0);
            suits = text(o, "for");
            script = text(o, "script");
            walks = o.has("walks");
            if (o.has("areas")) {
                for (JsonElement e : o.getAsJsonArray("areas")) {
                    JsonObject a = e.getAsJsonObject();
                    areas.add(new Area(a.get("goal").getAsBoolean(), a.getAsJsonArray("at").asList().stream().map(p -> place(p.getAsJsonArray())).toList()));
                }
            }
        }
    }

    record Objective(String name, List<Task> tasks, List<Integer> first) {
    }

    record Flag(Vec3 at, float yaw) {
    }

    /** A place where one set of the level's sections takes over from another. */
    record Switch(int volume, int begin, int commit) {
    }

    /**
     * Machines that only fly about in the distance.
     *
     * @param many    how many there are at a time
     * @param within  the volume they stay in, or empty
     * @param every   how many come in a second, where they go somewhere
     * @param grows   how many blocks from where they come from they are seen in full
     * @param against the name of those they fight, or empty
     * @param kills   how likely it is that one behind another brings him down
     */
    public record Flock(String name, String who, int[] many, String within, List<Vec3> from, List<Vec3> to, float every, float grows, String against, float kills) {
    }

    public final Map<String, Flock> flocks = new HashMap<>();
    final Script script;
    final List<Squad> squads = new ArrayList<>();
    final Map<String, Integer> squad = new HashMap<>();
    /** Groups of squads: the name of each, and the group it is in or -1. */
    final List<String> groups = new ArrayList<>();
    final List<Integer> above = new ArrayList<>();
    final List<Objective> objectives = new ArrayList<>();
    final Map<String, Integer> objective = new HashMap<>();
    final Map<String, Vec3> points = new HashMap<>();
    final Map<String, Flag> flags = new HashMap<>();
    /** Groups of devices, and what each is set to at first. */
    final List<String> devices = new ArrayList<>();
    final List<Float> settings = new ArrayList<>();
    /** Which of them change only once, until a script lets them do so again. */
    final List<Boolean> once = new ArrayList<>();
    /** What the first player begins with, and what everybody else does: guns and grenades. */
    record Kit(List<String> guns, int frags, int plasmas) {
    }

    final List<Kit> kits = new ArrayList<>();
    /** What the scripts call a Scarab, and where it belongs. */
    final Map<String, Vec3> giants = new HashMap<>();
    final List<Switch> switches = new ArrayList<>();
    final List<String> volumes = new ArrayList<>();
    final List<String> sets = new ArrayList<>();

    /** Names of its chapters, what is to be done, and the sounds of what is said, by the names the scripts have for them. */
    final Map<String, String> titles = new HashMap<>();
    final List<String> aims = new ArrayList<>();
    final Map<String, Line> lines = new HashMap<>();

    /**
     * Something that is said.
     *
     * @param by   who says it, for whoever wants to read it
     * @param says the same in the voice of each who may say it
     */
    record Line(List<Say> says, String by, String text) {
        /** In the voice with these letters, or in the first there is. */
        Say in(String letters) {
            return says.stream().filter(s -> s.letters.equals(letters)).findFirst().orElse(says.getFirst());
        }

        boolean suits(String letters) {
            return says.stream().anyMatch(s -> s.letters.equals(letters));
        }
    }

    record Say(String letters, String sound, float seconds) {
    }

    private MissionFile(JsonObject o) {
        o.getAsJsonObject("titles").entrySet().forEach(e -> titles.put(e.getKey(), e.getValue().getAsString()));
        o.getAsJsonObject("aims").entrySet().forEach(e -> aims.add(e.getValue().getAsString()));
        o.getAsJsonObject("lines").entrySet().forEach(e -> {
            JsonObject l = e.getValue().getAsJsonObject();
            List<Say> says = l.getAsJsonArray("says").asList().stream().map(JsonElement::getAsJsonArray)
                    .map(a -> new Say(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsFloat())).toList();
            if (!says.isEmpty()) {
                lines.put(e.getKey(), new Line(says, text(l, "by"), text(l, "text")));
            }
        });
        script = new Script(o.get("script").getAsString());
        for (JsonElement e : o.has("flocks") ? o.getAsJsonArray("flocks") : new com.google.gson.JsonArray()) {
            JsonObject f = e.getAsJsonObject();
            var many = f.getAsJsonArray("many");
            flocks.put(f.get("name").getAsString(), new Flock(f.get("name").getAsString(), f.get("who").getAsString(), new int[] {many.get(0).getAsInt(), many.get(1).getAsInt()},
                    f.get("within").getAsString(), spots(f.getAsJsonArray("from")), spots(f.getAsJsonArray("to")), f.getAsJsonArray("every").get(1).getAsFloat(), f.get("grows").getAsFloat(),
                    f.get("against").getAsString(), f.get("kills").getAsFloat()));
        }
        for (JsonElement e : o.getAsJsonArray("groups")) {
            groups.add(e.getAsJsonArray().get(0).getAsString());
            above.add(e.getAsJsonArray().get(1).getAsInt());
        }
        for (JsonElement e : o.getAsJsonArray("squads")) {
            JsonObject s = e.getAsJsonObject();
            List<Team> teams = new ArrayList<>();
            for (JsonElement f : s.getAsJsonArray("teams")) {
                JsonObject t = f.getAsJsonObject();
                List<Start> starts = new ArrayList<>();
                for (JsonElement g : t.getAsJsonArray("starts")) {
                    JsonObject p = g.getAsJsonObject();
                    starts.add(new Start(text(p, "name"), place(p.getAsJsonArray("at")), p.get("yaw").getAsFloat(), Who.of(p), text(p, "seat"), text(p, "act")));
                }
                teams.add(new Team(Who.of(t), number(t, "count", 0), number(t, "major", 0), starts));
            }
            squad.put(text(s, "name"), squads.size());
            squads.add(new Squad(text(s, "name"), number(s, "group", -1), number(s, "objective", -1), number(s, "task", -1), teams));
        }
        for (JsonElement e : o.getAsJsonArray("objectives")) {
            JsonObject s = e.getAsJsonObject();
            List<Task> tasks = new ArrayList<>();
            s.getAsJsonArray("tasks").forEach(t -> tasks.add(new Task(t.getAsJsonObject())));
            List<Integer> first = new ArrayList<>();
            for (int i = 0; i < tasks.size(); i++) {
                Task t = tasks.get(i);
                t.condition = t.when.isEmpty() ? null : script.expression(t.when);
                (t.parent >= 0 && t.parent < tasks.size() ? tasks.get(t.parent).children : first).add(i);
            }
            // What matters most is thought of first.
            java.util.Comparator<Integer> order = java.util.Comparator.comparingInt(i -> -tasks.get(i).priority);
            first.sort(order);
            tasks.forEach(t -> t.children.sort(order));
            objective.put(text(s, "name"), objectives.size());
            objectives.add(new Objective(text(s, "name"), tasks, first));
        }
        o.getAsJsonObject("points").entrySet().forEach(e -> points.put(e.getKey(), place(e.getValue().getAsJsonArray())));
        o.getAsJsonObject("flags").entrySet().forEach(e -> flags.put(e.getKey(), new Flag(place(e.getValue().getAsJsonArray()), e.getValue().getAsJsonArray().get(3).getAsFloat())));
        for (JsonElement e : o.getAsJsonArray("kits")) {
            JsonObject k = e.getAsJsonObject();
            kits.add(new Kit(k.getAsJsonArray("guns").asList().stream().map(JsonElement::getAsString).toList(), k.get("frag_grenade").getAsInt(), k.get("plasma_grenade").getAsInt()));
        }
        o.getAsJsonObject("giants").entrySet().forEach(e -> giants.put(e.getKey(), place(e.getValue().getAsJsonArray())));
        for (JsonElement e : o.getAsJsonArray("devices")) {
            devices.add(e.getAsJsonArray().get(0).getAsString());
            settings.add(e.getAsJsonArray().get(1).getAsFloat());
            once.add(e.getAsJsonArray().get(2).getAsBoolean());
        }
        for (JsonElement e : o.getAsJsonArray("switches")) {
            JsonArray a = e.getAsJsonArray();
            switches.add(new Switch(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()));
        }
        o.getAsJsonArray("volumes").forEach(e -> volumes.add(e.getAsString()));
        o.getAsJsonArray("sets").forEach(e -> sets.add(e.getAsString()));
    }

    private static Vec3 place(JsonArray a) {
        return new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }

    private static String text(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsString() : "";
    }

    private static int number(JsonObject o, String name, int otherwise) {
        return o.has(name) ? o.get(name).getAsInt() : otherwise;
    }

    private static final Map<String, Optional<MissionFile>> READ = new ConcurrentHashMap<>();

    /** Null when the player's files do not have it. */
    private static List<Vec3> spots(com.google.gson.JsonArray all) {
        return all.asList().stream().map(JsonElement::getAsJsonArray).map(a -> new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble())).toList();
    }

    public static MissionFile get(String level) {
        return READ.computeIfAbsent(level, n -> {
            try {
                byte[] file = HaloFiles.read("maps/" + n + "/mission.json");
                return file == null ? Optional.empty() : Optional.of(new MissionFile(JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject()));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read what happens in {}", n, e);
                return Optional.empty();
            }
        }).orElse(null);
    }

    static void clear() {
        READ.clear();
    }
}
