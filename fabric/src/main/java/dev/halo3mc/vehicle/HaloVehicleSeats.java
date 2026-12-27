package dev.halo3mc.vehicle;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.arms.Row;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where people sit in Halo's vehicles: the seat markers of the models themselves.
 *
 * <p>A body's seat motions are made around its hips, so a seat marker is exactly where the hips go. Seats
 * are numbered in the order riders take them; number 0 drives.
 */
public final class HaloVehicleSeats {
    public static final int SEAT_DRIVER = 0;
    public static final int SEAT_GUNNER = 1;
    public static final int SEAT_PASSENGER = 2;

    /**
     * One seat.
     *
     * @param label  Halo's name for it; every body files its motions for the seat under this name
     * @param mount  the marker its gun is mounted at when the seat belongs to a turret, else empty
     * @param marker the seat marker, on the turret if there is one, else on the vehicle
     * @param x      right of the vehicle's middle, blocks
     * @param y      above the ground it stands on
     * @param z      behind its middle
     */
    public record Seat(String label, String mount, String marker, float x, float y, float z) {
        Seat(String label, String marker, float x, float y, float z) {
            this(label, "", marker, x, y, z);
        }

        /** The rider aims a gun of the vehicle rather than one in their hands. */
        public boolean turret() {
            return !mount.isEmpty();
        }
    }

    private static final Seat[] WARTHOG = {
        new Seat("warthog_d", "driver", -0.505f, 1.242f, 0.149f),
        new Seat("warthog_g", "turret", "gunner", 0.0f, 2.354f, 1.600f),
        new Seat("warthog_p", "passenger", 0.484f, 1.813f, 0.430f)};
    private static final Seat[] MONGOOSE = {
        new Seat("mongoose_d", "driver", 0.0f, 0.987f, 0.542f),
        new Seat("mongoose_p", "passenger", 0.0f, 1.205f, 1.271f)};
    private static final Seat[] GHOST = {new Seat("ghost_d", "driver", 0.0f, 0.811f, 0.229f)};
    private static final Seat[] BANSHEE = {new Seat("banshee_d", "driver", 0.0f, 2.359f, 0.278f)};
    private static final Seat[] CHOPPER = {new Seat("chopper_d", "driver", 0.0f, 1.288f, 1.790f)};
    private static final Seat[] SCORPION = {
        new Seat("scorpion_d", "scorpion_d", -0.577f, 1.621f, -0.099f),
        new Seat("scorpion_g", "anti_infantry_turret", "scorpion_g", 0.577f, 2.039f, -1.426f),
        new Seat("scorpion_p_lf", "passenger_lf", -2.586f, 1.725f, -0.981f),
        new Seat("scorpion_p_rf", "passenger_rf", 2.586f, 1.733f, -1.612f),
        new Seat("scorpion_p_lb", "passenger_lb", -2.891f, 1.739f, 2.223f),
        new Seat("scorpion_p_rb", "passenger_rb", 2.891f, 1.734f, 1.608f)};
    private static final Seat[] WRAITH = {
        new Seat("wraith_d", "driver", -0.005f, 1.329f, -0.933f),
        new Seat("wraith_g", "anti_infantry_turret", "wraith_g", 0.0f, 2.773f, 0.613f)};
    private static final Seat[] HORNET = {
        new Seat("hornet_d", "hornet_d", 0.008f, 1.468f, -2.646f),
        new Seat("hornet_p_l", "hornet_p_l", -0.762f, 1.749f, -1.588f),
        new Seat("hornet_p_r", "hornet_p_r", 0.762f, 1.749f, -1.588f)};
    private static final Seat[] PROWLER = {
        new Seat("mauler_d", "mauler_d", 0.0f, 0.923f, 3.233f),
        new Seat("mauler_g", "mauler_g", "mauler_g", 0.0f, 2.229f, -0.186f),
        new Seat("mauler_p_l", "mauler_p_l", -1.163f, 1.477f, 0.686f),
        new Seat("mauler_p_r", "mauler_p_r", 1.125f, 1.477f, 0.728f)};
    private static final Seat[] ELEPHANT = {
        new Seat("behemoth_d", "driver", -2.234f, 7.350f, -10.190f),
        new Seat("behemoth_g", "front_turret", "gunner", 3.987f, 9.549f, -8.850f)};
    private static final Seat[] SHADE = {new Seat("shade_d", "shade_d", 0.0f, 2.708f, 0.442f)};
    private static final Seat[] CHAINGUN = {new Seat("turret_g", "turret_g", -0.01f, 1.12f, 1.23f)};

    /** He stands at the screens the way one stands behind a gun. */
    private static final Seat[] HELM = {new Seat("turret_g", "", 0.0f, 0.0f, 0.0f)};

    private HaloVehicleSeats() {
    }

    /** Every seat of a vehicle, or null when it is not one of Halo's. */
    public static Seat[] seats(String vehicleId) {
        return switch (vehicleId) {
            case "warthog", "gauss_hog" -> WARTHOG;
            case "mongoose" -> MONGOOSE;
            case "ghost" -> GHOST;
            case "banshee" -> BANSHEE;
            case "chopper" -> CHOPPER;
            case "scorpion" -> SCORPION;
            case "wraith" -> WRAITH;
            case "hornet" -> HORNET;
            case "prowler" -> PROWLER;
            case "elephant" -> ELEPHANT;
            case "shade" -> SHADE;
            case "warthog_turret", "plasma_turret", "missile_turret" -> CHAINGUN;
            case Machines.HELM -> HELM;
            case "phantom", "pelican" -> hold(vehicleId);
            default -> null;
        };
    }

    private static final Map<String, Seat[]> HOLDS = new ConcurrentHashMap<>();
    private static Arms held;

    /** Every place in a dropship's hold, the pilot's first, as its own file lists them. */
    private static Seat[] hold(String id) {
        Arms arms = Arms.get();
        if (arms != held) {
            held = arms;
            HOLDS.clear();
        }
        return HOLDS.computeIfAbsent(id, k -> {
            Arms.Body body = arms.body(k);
            List<Seat> out = new ArrayList<>();
            for (Row s : body == null ? List.<Row>of() : body.machine.in("unit").rows("seats")) {
                out.add(new Seat(s.text("label"), s.text("marker_name"), 0.0f, 2.0f, 0.0f));
            }
            return out.toArray(new Seat[0]);
        });
    }

    /** The number of the seat Halo gives a name, or -1. */
    public static int named(String vehicleId, String label) {
        Seat[] seats = seats(vehicleId);
        for (int i = 0; seats != null && i < seats.length; i++) {
            if (seats[i].label.equals(label)) {
                return i;
            }
        }
        return -1;
    }

    /** One seat or place to hang on, or null when the vehicle has none of that number. */
    public static Seat seat(String vehicleId, int seatIndex) {
        if (seatIndex >= HaloCrew.GRAB) {
            List<Grab> grabs = grabs(vehicleId);
            return seatIndex - HaloCrew.GRAB < grabs.size() ? grabs.get(seatIndex - HaloCrew.GRAB).seat() : null;
        }
        Seat[] seats = seats(vehicleId);
        return seats == null || seatIndex < 0 || seatIndex >= seats.length ? null : seats[seatIndex];
    }

    // ------------------------------------------------------------------ how one gets there

    /**
     * Where a seat is got into.
     *
     * @param marker      the marker its distance is measured from, or empty
     * @param radius      how near he has to be, blocks
     * @param aiOnly      only for creatures that think for themselves
     * @param needsDriver nobody sits there while nobody drives
     * @param quiet       Halo's creatures do not shoot from there
     */
    public record Door(String marker, float radius, boolean aiOnly, boolean needsDriver, boolean quiet) {
    }

    /**
     * A place to hang on to a machine somebody else sits in.
     *
     * @param taken  the seat whose rider is thrown out
     * @param heavy  he can only hang on there and beat at it
     * @param enters the motion that throws the other out ends in his seat
     */
    public record Grab(Seat seat, Door door, int taken, boolean heavy, boolean enters, String grenadeMarker) {
    }

    private record Ways(Door[] doors, List<Grab> grabs) {
    }

    private static final Door ANYWHERE = new Door("", 5.0f, false, false, false);
    private static final Map<String, Ways> WAYS = new ConcurrentHashMap<>();
    private static Arms from;

    private static Ways ways(String vehicleId) {
        Arms arms = Arms.get();
        if (arms != from) {
            from = arms;
            WAYS.clear();
        }
        return WAYS.computeIfAbsent(vehicleId, HaloVehicleSeats::read);
    }

    public static Door door(String vehicleId, int seat) {
        if (seat >= HaloCrew.GRAB) {
            List<Grab> grabs = grabs(vehicleId);
            return seat - HaloCrew.GRAB < grabs.size() ? grabs.get(seat - HaloCrew.GRAB).door() : ANYWHERE;
        }
        Door[] doors = ways(vehicleId).doors;
        return seat < 0 || seat >= doors.length ? ANYWHERE : doors[seat];
    }

    public static List<Grab> grabs(String vehicleId) {
        return ways(vehicleId).grabs;
    }

    private static Ways read(String id) {
        Seat[] seats = seats(id);
        Door[] doors = new Door[seats == null ? 0 : seats.length];
        Arrays.fill(doors, ANYWHERE);
        List<Grab> grabs = new ArrayList<>();
        Frame frame = seats == null ? null : Frame.of(id);
        for (Frame.Piece piece : frame == null ? List.<Frame.Piece>of() : frame.pieces) {
            for (Row s : piece.body == null ? List.<Row>of() : piece.body.machine.in("unit").rows("seats")) {
                String label = s.text("label");
                Set<String> flags = s.flags("flags");
                float radius = s.number("entry_radius");
                Door door = new Door(s.text("entry_marker_s_name"), radius > 0.0f ? radius * 3.048f : 5.0f, flags.contains("invalid_for_player"),
                        flags.contains("not_valid_without_driver"), flags.contains("disallow_ai_shooting"));
                if (!flags.contains("boarding_seat")) {
                    for (int i = 0; i < seats.length; i++) {
                        if (seats[i].label.equals(label) && seats[i].mount.equals(piece.mount)) {
                            doors[i] = door;
                        }
                    }
                    continue;
                }
                if (piece.marker(s.text("marker_name"), new Matrix4f()) == null) {
                    continue;
                }
                int taken = Math.clamp(s.whole("boarding_seat"), 0, seats.length - 1);
                for (int i = 0; i < seats.length && !piece.mount.isEmpty(); i++) {
                    taken = seats[i].mount.equals(piece.mount) ? i : taken;
                }
                grabs.add(new Grab(new Seat(label, piece.mount, s.text("marker_name"), 0.0f, 1.0f, 0.0f), door, taken,
                        !s.text("boarding_melee_string").isEmpty(), flags.contains("boarding_enters_seat"), s.text("boarding_grenade_marker")));
            }
        }
        return new Ways(doors, List.copyOf(grabs));
    }

    /** The seat whose rider points the gun mounted at a marker: its own gunner, else the driver. */
    public static int aiming(String vehicleId, String mount) {
        Seat[] seats = seats(vehicleId);
        for (int i = 0; seats != null && !mount.isEmpty() && i < seats.length; i++) {
            if (seats[i].mount().equals(mount)) {
                return i;
            }
        }
        return SEAT_DRIVER;
    }
}
