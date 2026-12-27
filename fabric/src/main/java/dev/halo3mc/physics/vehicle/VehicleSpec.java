package dev.halo3mc.physics.vehicle;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import dev.halo3mc.HaloFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How one vehicle is built and driven, in blocks, kilograms, radians and seconds. Written by
 * {@code converter/h3ek/vehicles.py} from Bungie's vehicle tags; points are in model space.
 */
public final class VehicleSpec {
    private static final Logger LOG = LoggerFactory.getLogger("halo3mc.vehicle");
    private static final Map<String, Optional<VehicleSpec>> LOADED = new ConcurrentHashMap<>();

    /** A tyre or a tread wheel. */
    public static final class Wheel {
        float[] at = {0, 0, 0};
        float radius = 0.5f, share = 1;
        boolean powered, steers, ebrake;
        /** Sideways speed at which it lets go. */
        float slip = 10;
        @SerializedName("ebrake_slip") float brakeSlip;

        static Wheel of(float x, float y, float z, float radius, float slip) {
            Wheel w = new Wheel();
            w.at = new float[]{x, y, z};
            w.radius = radius;
            w.slip = slip;
            w.powered = true;
            return w;
        }
    }

    /** An anti-gravity pad. */
    public static final class Pad {
        float[] at = {0, 0, 0};
        float strength = 1, height = 1, offset, damp = 1;
    }

    static final class Ground {
        float friction = 3.35f;
    }

    String id = "";
    String kind = "";
    float mass = 1000;
    @SerializedName("centre_of_mass") float[] centre = {0, 0.6f, 0};
    float[] inertia = {1000, 1000, 1000};
    @SerializedName("angular_damping") float angularDamping = 0.5f;
    Wheel[] wheels = {};
    Pad[] pads = {};
    Ground ground = new Ground();
    @SerializedName("bank_lift") float bankLift;
    JsonObject control = new JsonObject();

    /** A number from the authored controls by path, or the fallback when the tag leaves it out. */
    float control(String path, float fallback) {
        JsonObject at = control;
        String[] keys = path.split("/");
        for (int i = 0; i < keys.length - 1; i++) {
            if (!at.has(keys[i]) || !at.get(keys[i]).isJsonObject()) return fallback;
            at = at.getAsJsonObject(keys[i]);
        }
        String last = keys[keys.length - 1];
        return at.has(last) ? at.get(last).getAsFloat() : fallback;
    }

    /** The files may have changed. */
    public static void forget() {
        LOADED.clear();
    }

    /** The authored vehicle, or a plain stand-in when the player's converted files do not have it. */
    public static VehicleSpec get(String id) {
        return LOADED.computeIfAbsent(id, VehicleSpec::load).orElseGet(() -> standIn(id));
    }

    private static Optional<VehicleSpec> load(String id) {
        try {
            byte[] file = HaloFiles.read("vehicles/" + id + ".json");
            return file == null ? Optional.empty() : Optional.of(new Gson().fromJson(new String(file, StandardCharsets.UTF_8), VehicleSpec.class));
        } catch (IOException | RuntimeException e) {
            LOG.warn("halo3mc: could not read how the {} drives", id, e);
            return Optional.empty();
        }
    }

    private static VehicleSpec standIn(String id) {
        VehicleSpec s = new VehicleSpec();
        s.id = id;
        switch (id) {
            case "warthog", "gauss_hog", "mongoose" -> {
                s.kind = "human_jeep";
                boolean small = id.equals("mongoose");
                s.mass = small ? 560 : 3300;
                float x = small ? 0.52f : 1.18f, z = small ? 1.1f : 2, r = small ? 0.5f : 0.63f;
                s.wheels = new Wheel[]{Wheel.of(-x, r, -z, r, 21), Wheel.of(x, r, -z, r, 21),
                        Wheel.of(-x, r, z, r, 5), Wheel.of(x, r, z, r, 5)};
                s.wheels[0].steers = s.wheels[1].steers = true;
                s.wheels[2].ebrake = s.wheels[3].ebrake = true;
                s.inertia = small ? new float[]{420, 440, 160} : new float[]{8900, 10000, 2400};
            }
            case "chopper" -> {
                s.kind = "chopper";
                s.mass = 6400;
                s.inertia = new float[]{15200, 14700, 5000};
                s.wheels = new Wheel[]{Wheel.of(-0.4f, 0.9f, -1.7f, 0.9f, 12), Wheel.of(0.4f, 0.9f, -1.7f, 0.9f, 12)};
                s.pads = pads(1.2f, 2, new float[][]{{-0.5f, 0.5f, 2.1f}, {0.5f, 0.5f, 2.1f}});
            }
            case "scorpion", "elephant" -> {
                s.kind = "human_tank";
                boolean huge = id.equals("elephant");
                s.mass = huge ? 80000 : 25000;
                s.centre = huge ? new float[]{0, 2.2f, 0.4f} : new float[]{0, 1.36f, 0.5f};
                s.inertia = huge ? new float[]{4.2e6f, 4.8e6f, 1.4e6f} : new float[]{163000, 203000, 62000};
                float x = huge ? 5.6f : 2.5f, z = huge ? 9.5f : 4.2f, r = huge ? 1.1f : 0.8f;
                s.wheels = new Wheel[8];
                for (int i = 0; i < 8; i++) {
                    s.wheels[i] = Wheel.of((i & 1) == 0 ? -x : x, r, -z + (i >> 1) * z * 2 / 3, r, 60);
                }
                s.ground.friction = 1.6f;
            }
            case "banshee" -> {
                s.kind = "alien_fighter";
                s.mass = 1400;
                s.centre = new float[]{0, 1.2f, 0.2f};
                s.inertia = new float[]{2600, 2500, 1200};
            }
            case "hornet" -> {
                s.kind = "vtol";
                s.mass = 5800;
                s.centre = new float[]{0, 2, -0.5f};
                s.inertia = new float[]{19500, 22300, 19400};
            }
            default -> {
                s.kind = "alien_scout";
                boolean heavy = id.equals("wraith");
                s.mass = heavy ? 9000 : 1080;
                s.inertia = heavy ? new float[]{42000, 60000, 26000} : new float[]{1020, 1100, 420};
                float x = heavy ? 2.4f : 1.2f, z = heavy ? 2.6f : 1.6f;
                s.pads = pads(heavy ? 0.9f : 2, heavy ? 2 : 1.5f, new float[][]{{-x, 0.4f, -z}, {x, 0.4f, -z}, {-x, 0.4f, z}, {x, 0.4f, z}});
            }
        }
        return s;
    }

    private static Pad[] pads(float strength, float height, float[][] at) {
        Pad[] out = new Pad[at.length];
        for (int i = 0; i < at.length; i++) {
            out[i] = new Pad();
            out[i].at = at[i];
            out[i].strength = strength;
            out[i].height = height;
        }
        return out;
    }
}
