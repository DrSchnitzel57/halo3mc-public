package dev.halo3mc.physics.hull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * One object's collision, as Bungie built it: convex pieces in model space (blocks), each on the
 * node it moves with. Written by {@code converter/h3ek/hulls.py}.
 *
 * @param lift how far the model origin sits above the ground the object stands on
 */
public record HullSpec(String id, float lift, List<Part> parts) {
    public enum Zone {
        /** A wall or a floor. */
        SOLID,
        /** Meets the ground only; people never feel it. */
        TERRAIN,
        /** Whatever is inside rides along. */
        CARRY,
        /** A gravity lift. */
        LIFT,
        TRIGGER
    }

    /**
     * Blocks per second (squared). The centre terms pull towards the line through {@code origin}, or away when below zero.
     *
     * @param floats whether nothing in it falls
     */
    public record Lift(boolean ignoresPeople, boolean ignoresVehicles, boolean ignoresLoose, boolean floats, float speed, float acceleration, float centreSpeed,
                       float centreAcceleration, float[] origin, float[] direction) {
    }

    public record Part(String node, String name, String region, String permutation, String material,
                       Zone zone, float[] points, float round, Lift lift, ConvexVolume volume) {
        public boolean intact() {
            // The final-level frigate labels its structural hull and every deck panel "main".
            return permutation.isEmpty() || permutation.equals("base") || permutation.equals("default")
                    || permutation.equals("active") || permutation.equals("main");
        }

        public boolean destroyed() {
            return permutation.equals("destroyed");
        }
    }

    public static HullSpec read(Reader in) {
        JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
        List<Part> parts = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray("parts")) {
            JsonObject o = element.getAsJsonObject();
            Zone zone = Zone.valueOf(o.get("zone").getAsString().toUpperCase(java.util.Locale.ROOT));
            JsonArray rows = o.getAsJsonArray("points");
            float[] points = new float[rows.size() * 3];
            for (int i = 0; i < rows.size(); i++) {
                for (int axis = 0; axis < 3; axis++) {
                    points[i * 3 + axis] = rows.get(i).getAsJsonArray().get(axis).getAsFloat();
                }
            }
            float round = o.has("round") ? o.get("round").getAsFloat() : 0f;
            Lift lift = zone == Zone.LIFT && o.has("direction") ? new Lift(
                    flag(o, "ignores_people"), flag(o, "ignores_vehicles"), flag(o, "ignores_loose"),
                    !o.has("floats") || flag(o, "floats"),
                    number(o, "speed"), number(o, "acceleration"),
                    number(o, "centre_speed"), number(o, "centre_acceleration"),
                    vector(o, "origin"), vector(o, "direction")) : null;
            parts.add(new Part(text(o, "node"), text(o, "name"), text(o, "region"), text(o, "permutation"),
                    text(o, "material"), zone, points, round, lift, ConvexVolume.of(points, round)));
        }
        return new HullSpec(root.get("id").getAsString(),
                root.has("lift") ? root.get("lift").getAsFloat() : 0f, List.copyOf(parts));
    }

    /** The pieces a whole object collides with, or a wreck: regions without a wreck of their own stay as they were. */
    /** The zones that push whatever is in them. */
    public List<Part> lifts() {
        return parts.stream().filter(p -> p.zone() == Zone.LIFT && p.lift() != null && p.intact()).toList();
    }

    public List<Part> standing(boolean wreck) {
        java.util.Set<String> gone = new java.util.HashSet<>();
        if (wreck) {
            for (Part p : parts) {
                if (p.destroyed()) gone.add(p.region());
            }
        }
        return parts.stream().filter(p -> gone.contains(p.region()) ? p.destroyed() : p.intact()).toList();
    }

    public List<Part> parts(Zone zone, Predicate<Part> which) {
        return parts.stream().filter(p -> p.zone == zone).filter(which).toList();
    }

    private static String text(JsonObject o, String key) {
        JsonElement value = o.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).getAsBoolean();
    }

    private static float number(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsFloat() : 0f;
    }

    private static float[] vector(JsonObject o, String key) {
        JsonArray a = o.getAsJsonArray(key);
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }
}
