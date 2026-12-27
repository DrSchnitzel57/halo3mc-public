package dev.halo3mc.physics.vehicle;

/** What is under a tyre or a pad. */
public interface VehicleGround {
    /** One look downwards. */
    final class Hit {
        public boolean found;
        public double y;
        /** Which way the surface faces. */
        public float nx, ny = 1, nz;
        /** How the surface itself moves, for driving inside an Elephant that is driving too. */
        public double vx, vy, vz;

        void clear() {
            found = false;
            nx = nz = 0;
            ny = 1;
            vx = vy = vz = 0;
        }
    }

    /**
     * Finds the surface under {@code (x, z)} between {@code top} and {@code bottom}. Block edges are
     * eased into slopes of steepness {@code ease} (rise per block), so a one-block step drives like
     * a bank of earth instead of a kerb.
     */
    void under(double x, double z, double top, double bottom, double ease, Hit out);

    /** Flat ground at one height, for tests and stand-ins. */
    static VehicleGround flat(double height) {
        return (x, z, top, bottom, ease, out) -> {
            out.clear();
            out.found = height <= top && height >= bottom;
            out.y = height;
        };
    }
}
