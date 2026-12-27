package dev.halo3mc.physics.hull;

import java.util.ArrayList;
import java.util.List;

/**
 * A convex solid as inward-facing planes, for the questions physics engines answer slowly and
 * bullets ask constantly: is this point inside, and where does this line enter.
 */
public final class ConvexVolume {
    /** nx, ny, nz, d per face; inside when n·p <= d. */
    private final float[] planes;
    public final float minX, minY, minZ, maxX, maxY, maxZ;
    /** The ends and the radius of a ball or a rounded bar, or null. */
    private final float[] pill;

    private ConvexVolume(float[] planes, float[] lo, float[] hi, float[] pill) {
        this.planes = planes;
        this.pill = pill;
        minX = lo[0]; minY = lo[1]; minZ = lo[2];
        maxX = hi[0]; maxY = hi[1]; maxZ = hi[2];
    }

    /** Builds the solid spanned by {@code points} (x, y, z triples), grown outwards by {@code round}. */
    public static ConvexVolume of(float[] points, float round) {
        int n = points.length / 3;
        float[] lo = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        float[] hi = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i < points.length; i++) {
            lo[i % 3] = Math.min(lo[i % 3], points[i] - round);
            hi[i % 3] = Math.max(hi[i % 3], points[i] + round);
        }
        float size = Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]));
        float slack = Math.max(1.0e-4f, size * 1.0e-4f);
        List<float[]> found = new ArrayList<>();
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                for (int c = b + 1; c < n; c++) addFace(points, n, a, b, c, slack, round, found);
            }
        }
        // The bounding box closes shapes too thin or too round to have faces of their own.
        for (int axis = 0; axis < 3; axis++) {
            float[] up = new float[4], down = new float[4];
            up[axis] = 1f; up[3] = hi[axis];
            down[axis] = -1f; down[3] = -lo[axis];
            found.add(up);
            found.add(down);
        }
        float[] planes = new float[found.size() * 4];
        for (int i = 0; i < found.size(); i++) System.arraycopy(found.get(i), 0, planes, i * 4, 4);
        float[] pill = n > 2 || round <= 0f ? null : new float[]{points[0], points[1], points[2],
                points[n * 3 - 3], points[n * 3 - 2], points[n * 3 - 1], round};
        return new ConvexVolume(planes, lo, hi, pill);
    }

    private static void addFace(float[] p, int n, int a, int b, int c, float slack, float round, List<float[]> out) {
        double ux = p[b * 3] - p[a * 3], uy = p[b * 3 + 1] - p[a * 3 + 1], uz = p[b * 3 + 2] - p[a * 3 + 2];
        double vx = p[c * 3] - p[a * 3], vy = p[c * 3 + 1] - p[a * 3 + 1], vz = p[c * 3 + 2] - p[a * 3 + 2];
        double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1.0e-6) return;
        nx /= length; ny /= length; nz /= length;
        double d = nx * p[a * 3] + ny * p[a * 3 + 1] + nz * p[a * 3 + 2];
        boolean above = false, below = false;
        for (int i = 0; i < n; i++) {
            double side = nx * p[i * 3] + ny * p[i * 3 + 1] + nz * p[i * 3 + 2] - d;
            if (side > slack) above = true;
            if (side < -slack) below = true;
            if (above && below) return;
        }
        if (above) { nx = -nx; ny = -ny; nz = -nz; d = -d; }
        d += round;
        for (float[] known : out) {
            if (known[0] * nx + known[1] * ny + known[2] * nz > 0.99999 && Math.abs(known[3] - d) < slack * 4) return;
        }
        out.add(new float[]{(float) nx, (float) ny, (float) nz, (float) d});
    }

    public boolean contains(double x, double y, double z) {
        if (x < minX || y < minY || z < minZ || x > maxX || y > maxY || z > maxZ) return false;
        if (pill != null) return distance(x, y, z) <= 0;
        for (int i = 0; i < planes.length; i += 4) {
            if (planes[i] * x + planes[i + 1] * y + planes[i + 2] * z > planes[i + 3]) return false;
        }
        return true;
    }

    /**
     * Where the line from {@code (x, y, z)} along {@code (dx, dy, dz)} enters, as a fraction of the
     * line, or -1. {@code normal} (may be null) receives the outward face normal. A start inside
     * counts as 0 with the line's own reverse as the normal.
     */
    public double clip(double x, double y, double z, double dx, double dy, double dz, float[] normal) {
        if (pill != null) return clipPill(x, y, z, dx, dy, dz, normal);
        double enter = 0, leave = 1;
        int face = -1;
        for (int i = 0; i < planes.length; i += 4) {
            double speed = planes[i] * dx + planes[i + 1] * dy + planes[i + 2] * dz;
            double gap = planes[i + 3] - (planes[i] * x + planes[i + 1] * y + planes[i + 2] * z);
            if (Math.abs(speed) < 1.0e-12) {
                if (gap < 0) return -1;
                continue;
            }
            double t = gap / speed;
            if (speed < 0) {
                if (t > enter) { enter = t; face = i; }
            } else if (t < leave) {
                leave = t;
            }
            if (enter > leave) return -1;
        }
        if (normal != null) {
            if (face >= 0) {
                System.arraycopy(planes, face, normal, 0, 3);
            } else {
                double length = Math.max(1.0e-9, Math.sqrt(dx * dx + dy * dy + dz * dz));
                normal[0] = (float) (-dx / length);
                normal[1] = (float) (-dy / length);
                normal[2] = (float) (-dz / length);
            }
        }
        return enter;
    }

    /** How far a point is from the surface; 0 inside. An estimate that is never too large for flat-sided solids. */
    public double distance(double x, double y, double z) {
        if (pill != null) {
            double ux = pill[3] - pill[0], uy = pill[4] - pill[1], uz = pill[5] - pill[2];
            double length = ux * ux + uy * uy + uz * uz;
            double t = length < 1.0e-9 ? 0 : Math.clamp(((x - pill[0]) * ux + (y - pill[1]) * uy + (z - pill[2]) * uz) / length, 0, 1);
            double ox = x - pill[0] - ux * t, oy = y - pill[1] - uy * t, oz = z - pill[2] - uz * t;
            return Math.max(0, Math.sqrt(ox * ox + oy * oy + oz * oz) - pill[6]);
        }
        double most = 0;
        for (int i = 0; i < planes.length; i += 4) {
            most = Math.max(most, planes[i] * x + planes[i + 1] * y + planes[i + 2] * z - planes[i + 3]);
        }
        double bx = Math.max(0, Math.max(minX - x, x - maxX)), by = Math.max(0, Math.max(minY - y, y - maxY));
        double bz = Math.max(0, Math.max(minZ - z, z - maxZ));
        return Math.max(most, Math.sqrt(bx * bx + by * by + bz * bz));
    }

    private double clipPill(double x, double y, double z, double dx, double dy, double dz, float[] normal) {
        double r = pill[6];
        double ux = pill[3] - pill[0], uy = pill[4] - pill[1], uz = pill[5] - pill[2];
        double ox = x - pill[0], oy = y - pill[1], oz = z - pill[2];
        double dd = dx * dx + dy * dy + dz * dz;
        if (dd < 1.0e-12) return distance(x, y, z) <= 0 ? 0 : -1;
        double best = distance(x, y, z) <= 0 ? 0 : -1;
        double uu = ux * ux + uy * uy + uz * uz;
        if (best < 0 && uu > 1.0e-9) {
            // The bar between the ends.
            double ud = ux * dx + uy * dy + uz * dz, uo = ux * ox + uy * oy + uz * oz;
            double a = uu * dd - ud * ud;
            double b = uu * (ox * dx + oy * dy + oz * dz) - uo * ud;
            double c = uu * (ox * ox + oy * oy + oz * oz) - uo * uo - r * r * uu;
            double h = b * b - a * c;
            if (a > 1.0e-12 && h >= 0) {
                double t = (-b - Math.sqrt(h)) / a;
                double along = uo + t * ud;
                if (t >= 0 && t <= 1 && along >= 0 && along <= uu) best = t;
            }
        }
        if (best < 0) {
            for (int end = 0; end < 2; end++) {
                double ex = x - pill[end * 3], ey = y - pill[end * 3 + 1], ez = z - pill[end * 3 + 2];
                double b = ex * dx + ey * dy + ez * dz;
                double h = b * b - dd * (ex * ex + ey * ey + ez * ez - r * r);
                double t = h < 0 ? -1 : (-b - Math.sqrt(h)) / dd;
                if (t >= 0 && t <= 1 && (best < 0 || t < best)) best = t;
            }
        }
        if (best >= 0 && normal != null) {
            double px = x + dx * best, py = y + dy * best, pz = z + dz * best;
            double t = uu < 1.0e-9 ? 0 : Math.clamp(((px - pill[0]) * ux + (py - pill[1]) * uy + (pz - pill[2]) * uz) / uu, 0, 1);
            double nx = px - pill[0] - ux * t, ny = py - pill[1] - uy * t, nz = pz - pill[2] - uz * t;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (best == 0 || length < 1.0e-6) {
                nx = -dx; ny = -dy; nz = -dz;
                length = Math.sqrt(dd);
            }
            normal[0] = (float) (nx / length);
            normal[1] = (float) (ny / length);
            normal[2] = (float) (nz / length);
        }
        return best;
    }
}
