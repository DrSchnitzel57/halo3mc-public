package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What it is to sit somewhere in a machine: where Halo hangs the camera behind that seat, how far one can look
 * about from it, and how the camera falls behind when the machine is thrown around.
 *
 * @param camera marker the camera counts from; empty for the middle of whatever the seat is part of
 * @param down   how far it looks down, in degrees below level, and {@code up} above
 * @param right  how far round it goes, in degrees left of the machine's nose: from here to {@code left}. NaN for all round
 * @param track  where the camera hangs, or null
 * @param sway   for forwards, left and up: how fast it follows, how far it goes, how steeply, at most, and how much of
 *               that counts along the view and across it
 */
public record Perch(String camera, float down, float up, float right, float left, Track track, float[][] sway) {
    private static final Map<String, Optional<Perch>> KNOWN = new ConcurrentHashMap<>();
    /** The path Halo follows people on foot by, and the one for whoever drags a machine gun about. */
    public static final String FOLLOW = "camera/biped_follow_camera", SUPPORT = "camera/biped_support_camera";

    /** Halo's camera path behind something: a place for every angle it looks at. In blocks, forwards, left and up. */
    public static final class Track {
        private final float[][] points;

        Track(float[][] points) {
            this.points = points;
        }

        /** Where it is while it looks so many degrees up. */
        public float[] at(float degrees) {
            float angle = (float) Math.toRadians(degrees);
            int last = points.length - 1;
            int i = 0;
            while (i < last - 1 && points[i + 1][3] < angle) {
                i++;
            }
            float[] a = points[i];
            float[] b = points[Math.min(i + 1, last)];
            float[] before = points[Math.max(0, i - 1)];
            float[] after = points[Math.min(i + 2, last)];
            float t = b[3] - a[3] < 1e-5f ? 0.0f : Math.clamp((angle - a[3]) / (b[3] - a[3]), 0.0f, 1.0f);
            float[] out = new float[3];
            for (int k = 0; k < 3; k++) {
                // Through every point without a corner at any of them.
                float in = (b[k] - before[k]) * 0.5f;
                float on = (after[k] - a[k]) * 0.5f;
                float t2 = t * t;
                float t3 = t2 * t;
                out[k] = (2 * t3 - 3 * t2 + 1) * a[k] + (t3 - 2 * t2 + t) * in + (3 * t2 - 2 * t3) * b[k] + (t3 - t2) * on;
            }
            return out;
        }
    }

    static void clear() {
        KNOWN.clear();
    }

    /** A camera path by its kit name, or null. */
    public static Track track(String path) {
        float[][] rows = Arms.get().tracks.get(path);
        return rows == null || rows.length < 2 ? null : new Track(rows);
    }

    /** What sitting in a seat is like, or null when Halo has nothing to say about it. */
    public static Perch of(String vehicle, int seat) {
        return KNOWN.computeIfAbsent(vehicle + "#" + seat, k -> Optional.ofNullable(read(vehicle, seat))).orElse(null);
    }

    private static Perch read(String vehicle, int number) {
        HaloVehicleSeats.Seat seat = HaloVehicleSeats.seat(vehicle, number);
        Body body = seat == null ? null : seat.mount().isEmpty() ? Arms.get().body(vehicle) : Frame.mounted(vehicle, seat.mount());
        if (body == null) {
            return null;
        }
        for (Row s : body.machine.in("unit").rows("seats")) {
            if (!s.text("label").equals(seat.label())) {
                continue;
            }
            Row camera = s.in("unit_camera");
            float down = (float) Math.toDegrees(camera.pair("pitch_range", 0));
            float up = (float) Math.toDegrees(camera.pair("pitch_range", 1));
            String path = "";
            for (Row t : camera.rows("camera_tracks")) {
                path = path.isEmpty() ? t.path("track") : path;
            }
            Track track = track(path.isEmpty() ? FOLLOW : path);
            float[][] sway = null;
            for (Row a : camera.rows("camera_acceleration")) {
                sway = new float[][] {sway(a.in("velocity_i")), sway(a.in("velocity_j")), sway(a.in("velocity_k"))};
            }
            float low = s.number("yaw_minimum");
            float high = s.number("yaw_maximum");
            boolean free = low == 0.0f && high == 0.0f;
            return new Perch(camera.text("camera_marker_name"),
                    down == up ? -90.0f : down, down == up ? 90.0f : up,
                    free ? Float.NaN : (float) Math.toDegrees(low), free ? Float.NaN : (float) Math.toDegrees(high), track, sway);
        }
        return null;
    }

    private static float[] sway(Row r) {
        return new float[] {r.number("k"), r.number("scale"), r.number("power"), r.number("maximum"),
            r.number("camera_scale_axial"), r.number("camera_scale_perpendicular")};
    }

    /**
     * Keeps a view within what the seat allows.
     *
     * @param yaw  degrees to the left of the machine's nose
     * @return the nearest one that is allowed
     */
    public float turned(float yaw) {
        if (Float.isNaN(right)) {
            return yaw;
        }
        float span = left - right;
        span -= 360.0f * (float) Math.floor(span / 360.0f);
        float at = yaw - right;
        at -= 360.0f * (float) Math.floor(at / 360.0f);
        if (at <= span) {
            return yaw;
        }
        return at - span < 360.0f - at ? yaw - (at - span) : yaw + (360.0f - at);
    }

    /**
     * How far the camera is left behind.
     *
     * @param axis  0 forwards, 1 left, 2 up
     * @param speed blocks a second along it
     */
    public float swing(int axis, float speed) {
        if (sway == null) {
            return 0.0f;
        }
        float[] s = sway[axis];
        float fast = Math.abs(speed) / Arms.BLOCKS * s[0];
        float far = Math.min(Math.abs(s[1]) * (float) Math.pow(fast, Math.max(0.01f, s[2])), s[3]);
        return Math.signum(s[1]) * Math.signum(speed) * far * Arms.BLOCKS;
    }
}
