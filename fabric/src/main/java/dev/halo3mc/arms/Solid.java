package dev.halo3mc.arms;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** The faces shots can hit on one kind of body, each on its bone. */
public final class Solid {
    /** One piece on one bone: closed, and convex or not. */
    public static final class Part {
        public final String region;
        public final String permutation;
        public final String bone;
        /** For each face: normal x, y, z and how far out it lies. */
        private final float[] planes;
        /** For each corner of each face, the plane through its edge that keeps the face inside. */
        private final float[][] edges;
        private final int[] materials;
        private final float x;
        private final float y;
        private final float z;
        private final float radius;

        Part(Row r) {
            region = r.text("region");
            permutation = r.text("permutation");
            bone = r.text("bone");
            JsonArray p = r.json().getAsJsonArray("points");
            float[] at = new float[p.size()];
            for (int i = 0; i < at.length; i++) {
                at[i] = p.get(i).getAsFloat();
            }
            JsonArray f = r.json().getAsJsonArray("faces");
            planes = new float[f.size() * 4];
            edges = new float[f.size()][];
            materials = new int[f.size()];
            Vector3f normal = new Vector3f();
            Vector3f a = new Vector3f();
            Vector3f b = new Vector3f();
            Vector3f side = new Vector3f();
            for (int i = 0; i < f.size(); i++) {
                JsonArray face = f.get(i).getAsJsonArray();
                materials[i] = face.get(0).getAsInt();
                int corners = face.size() - 1;
                normal.zero();
                for (int c = 0; c < corners; c++) {
                    corner(at, face, c, corners, a);
                    corner(at, face, c + 1, corners, b);
                    normal.add(a.cross(b, side));
                }
                if (normal.lengthSquared() > 0.0f) {
                    normal.normalize();
                }
                corner(at, face, 0, corners, a);
                planes[i * 4] = normal.x;
                planes[i * 4 + 1] = normal.y;
                planes[i * 4 + 2] = normal.z;
                planes[i * 4 + 3] = normal.dot(a);
                float[] rim = new float[corners * 4];
                for (int c = 0; c < corners; c++) {
                    corner(at, face, c, corners, a);
                    corner(at, face, c + 1, corners, b);
                    b.sub(a).cross(normal, side);
                    if (side.lengthSquared() > 0.0f) {
                        side.normalize();
                    }
                    rim[c * 4] = side.x;
                    rim[c * 4 + 1] = side.y;
                    rim[c * 4 + 2] = side.z;
                    rim[c * 4 + 3] = side.dot(a);
                }
                edges[i] = rim;
            }
            float cx = 0;
            float cy = 0;
            float cz = 0;
            for (int i = 0; i < at.length; i += 3) {
                cx += at[i];
                cy += at[i + 1];
                cz += at[i + 2];
            }
            int n = Math.max(1, at.length / 3);
            x = cx / n;
            y = cy / n;
            z = cz / n;
            float far = 0;
            for (int i = 0; i < at.length; i += 3) {
                far = Math.max(far, (at[i] - x) * (at[i] - x) + (at[i + 1] - y) * (at[i + 1] - y) + (at[i + 2] - z) * (at[i + 2] - z));
            }
            radius = (float) Math.sqrt(far);
        }

        private static void corner(float[] at, JsonArray face, int c, int corners, Vector3f into) {
            int i = face.get(1 + c % corners).getAsInt() * 3;
            into.set(at[i], at[i + 1], at[i + 2]);
        }

        /** Whether a line passes close enough to be worth looking at every face. */
        boolean near(Matrix4fc bone, Vector3f from, Vector3f along, float width, Vector3f scratch) {
            bone.transformPosition(x, y, z, scratch).sub(from);
            float dd = along.lengthSquared();
            float t = dd < 1e-12f ? 0.0f : Math.clamp(scratch.dot(along) / dd, 0.0f, 1.0f);
            float reach = (radius + width) * 1.01f + 0.01f;
            float dx = scratch.x - along.x * t;
            float dy = scratch.y - along.y * t;
            float dz = scratch.z - along.z * t;
            // Creatures are sometimes drawn bigger than they were made.
            float scale = Math.max(1.0f, bone.m00() * bone.m00() + bone.m01() * bone.m01() + bone.m02() * bone.m02());
            return dx * dx + dy * dy + dz * dz <= reach * reach * scale;
        }

        /**
         * Where a line in the bone's own space enters.
         *
         * @param width how far beside a face still counts
         * @return the share of the line, or a number above {@code best} when it does not get there first
         */
        float meet(Vector3f from, Vector3f along, float width, float best, int[] face) {
            float dx = from.x - x;
            float dy = from.y - y;
            float dz = from.z - z;
            float reach = radius + width;
            float dd = along.lengthSquared();
            float nearest = dd < 1e-12f ? 0.0f : Math.clamp(-(dx * along.x + dy * along.y + dz * along.z) / dd, 0.0f, 1.0f);
            dx += along.x * nearest;
            dy += along.y * nearest;
            dz += along.z * nearest;
            if (dx * dx + dy * dy + dz * dz > reach * reach) {
                return Float.MAX_VALUE;
            }
            float found = Float.MAX_VALUE;
            for (int i = 0; i < materials.length; i++) {
                float nx = planes[i * 4];
                float ny = planes[i * 4 + 1];
                float nz = planes[i * 4 + 2];
                float toward = nx * along.x + ny * along.y + nz * along.z;
                if (toward >= -1e-9f) {
                    continue; // from behind
                }
                float t = (planes[i * 4 + 3] + width - nx * from.x - ny * from.y - nz * from.z) / toward;
                if (t < 0.0f || t > 1.0f || t >= found || t >= best) {
                    continue;
                }
                float px = from.x + along.x * t;
                float py = from.y + along.y * t;
                float pz = from.z + along.z * t;
                boolean inside = true;
                float[] rim = edges[i];
                for (int c = 0; c < rim.length; c += 4) {
                    if (rim[c] * px + rim[c + 1] * py + rim[c + 2] * pz > rim[c + 3] + width + 1e-4f) {
                        inside = false;
                        break;
                    }
                }
                if (inside) {
                    found = t;
                    face[0] = i;
                }
            }
            return found;
        }
    }

    /** @param share how far along the line, 0 to 1 */
    public record Meeting(float share, Vector3f normal, String skin, String bone, String region) {
    }

    private final String[] materials;
    public final Part[] parts;

    private Solid(Row r) {
        JsonArray m = r.json().getAsJsonArray("materials");
        materials = new String[m.size()];
        for (int i = 0; i < materials.length; i++) {
            materials[i] = m.get(i).getAsString();
        }
        parts = r.rows("parts", Part::new).toArray(new Part[0]);
    }

    /**
     * The first face a line meets.
     *
     * @param from  where the line starts, in the space the bones are placed in
     * @param shown which permutation each region has; null when it has none
     * @param bones where each bone is; null for one that is not there
     * @return null when it passes by
     */
    public Meeting meet(Vector3f from, Vector3f along, float width, Function<String, String> shown, Function<String, Matrix4fc> bones) {
        float best = 1.0f;
        Part struck = null;
        int face = 0;
        int[] at = new int[1];
        Matrix4f back = new Matrix4f();
        Vector3f f = new Vector3f();
        Vector3f a = new Vector3f();
        for (Part p : parts) {
            if (!p.permutation.equals(shown.apply(p.region))) {
                continue;
            }
            Matrix4fc bone = bones.apply(p.bone);
            if (bone == null) {
                continue;
            }
            if (!p.near(bone, from, along, width, f)) {
                continue;
            }
            bone.invertAffine(back);
            back.transformPosition(from, f);
            back.transformDirection(along, a);
            float t = p.meet(f, a, width, best, at);
            if (t < best || t <= 1.0f && struck == null) {
                best = t;
                struck = p;
                face = at[0];
            }
        }
        if (struck == null) {
            return null;
        }
        Vector3f normal = new Vector3f(struck.planes[face * 4], struck.planes[face * 4 + 1], struck.planes[face * 4 + 2]);
        bones.apply(struck.bone).transformDirection(normal).normalize();
        return new Meeting(best, normal, materials[struck.materials[face]], struck.bone, struck.region);
    }

    private static final Map<String, Solid> LOADED = new ConcurrentHashMap<>();
    private static final Solid NONE = parse("{\"materials\":[]}");

    /** Null when there is nothing converted for it. */
    public static Solid get(String path) {
        if (path.isEmpty()) {
            return null;
        }
        Solid s = LOADED.computeIfAbsent(path, p -> {
            try {
                byte[] file = HaloFiles.read("solids/" + p + ".json");
                return file == null ? NONE : parse(new String(file, StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read what shots can hit of {}", p, e);
                return NONE;
            }
        });
        return s == NONE ? null : s;
    }

    public static Solid parse(String json) {
        return new Solid(new Row(JsonParser.parseString(json).getAsJsonObject()));
    }

    public static void clear() {
        LOADED.clear();
    }
}
