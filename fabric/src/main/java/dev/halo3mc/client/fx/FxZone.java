package dev.halo3mc.client.fx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.Stake;
import dev.halo3mc.client.hud.HudMatch;
import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloMaterial;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.match.MatchView;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The low fence of light around a place that matters in a match, such as the hill, in the colour of whoever has it. */
public final class FxZone {
    /** So often Halo's picture goes around it, and so much wider than high the picture is. */
    private static final int TIMES = 20;
    private static final float WIDE = 4.0f;
    /** How the end of a field is made: so many of them one over the other, so many blocks high each. */
    private static final int RINGS = 8;
    private static final float HIGH = 9.0f;
    private static JsonObject surface;
    private static boolean read;
    private static final Map<String, HaloLook> FENCES = new HashMap<>();
    /** What colour each has just now; it changes over gently. */
    private static final Map<HaloLook, Vector3f> TONES = new HashMap<>();

    private FxZone() {
    }

    static void clear() {
        FENCES.values().forEach(l -> l.model.release());
        FENCES.clear();
        TONES.clear();
        surface = null;
        read = false;
    }

    public static void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        MatchView v = MatchClient.view();
        Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        if (v == null) {
            stakes(poseStack, collector, eye);
            return;
        }
        for (MatchView.Sign s : v.signs()) {
            if (s.kind().equals("edge")) {
                edge(s.at(), s.wide(), eye, poseStack, collector);
            }
            if (!s.kind().equals("place") || s.shape() <= 0 || s.shape() == 5) {
                continue;
            }
            if (s.shape() == 4) {
                Vec3 ring = dev.halo3mc.client.hud.HudRoyale.ring(v);
                storm(new Vec3(ring.x, s.at().y, ring.z), (float) ring.y, eye, poseStack, collector);
                continue;
            }
            HaloLook look = FENCES.computeIfAbsent((int) s.at().x + "/" + (int) s.at().z + "/" + s.shape() + "/" + s.wide() + "/" + s.deep(), k -> fence(s.shape() == 3, s.wide(), s.deep(), 1));
            if (look == null) {
                continue;
            }
            Vector3f tone = TONES.computeIfAbsent(look, k -> new Vector3f(colour(v, s)));
            tone.lerp(new Vector3f(colour(v, s)), 0.08f);
            look.tint(tone.x, tone.y, tone.z);
            Matrix4f at = new Matrix4f().translation((float) (s.at().x - eye.x), (float) (s.at().y - eye.y), (float) (s.at().z - eye.z))
                    .rotateY((float) -Math.toRadians(s.turn()));
            HaloModelDrawer.show(look, poseStack, collector, LightCoordsUtil.FULL_BRIGHT, new Matrix4f[] {at});
        }
    }

    private static java.util.List<HaloProp> stakes = java.util.List.of();
    private static long looked;

    /** How far the marks go that somebody sets for a map, for whoever may build. */
    private static void stakes(PoseStack poseStack, SubmitNodeCollector collector, Vec3 eye) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !dev.halo3mc.client.forge.ForgeList.may()) {
            stakes = java.util.List.of();
            return;
        }
        if (mc.level.getGameTime() / 10 != looked) {
            looked = mc.level.getGameTime() / 10;
            stakes = mc.level.getEntitiesOfClass(HaloProp.class, net.minecraft.world.phys.AABB.ofSize(eye, 320.0, 320.0, 320.0), p -> p.use().startsWith(Stake.USE));
        }
        for (HaloProp p : stakes) {
            Stake s = p.isRemoved() ? null : Stake.of(p);
            if (s == null || s.size() <= 0.0f) {
                continue;
            }
            if (s.kind().equals("map")) {
                edge(p.position(), s.size(), eye, poseStack, collector);
                continue;
            }
            HaloLook look = FENCES.computeIfAbsent("stake/" + s.size(), k -> fence(false, s.size(), 0.0f, 1));
            if (look != null) {
                look.tint(1.0f, 1.15f, 1.4f);
                HaloModelDrawer.show(look, poseStack, collector, LightCoordsUtil.FULL_BRIGHT, new Matrix4f[] {new Matrix4f().translation((float) (p.getX() - eye.x), (float) (p.getY() - eye.y), (float) (p.getZ() - eye.z))});
            }
        }
    }

    /** The end of the field: a wall of the same light, bright only where one comes near it. */
    private static void edge(Vec3 at, float wide, Vec3 eye, PoseStack poseStack, SubmitNodeCollector collector) {
        HaloLook look = FENCES.computeIfAbsent("edge", k -> fence(false, 1.0f, 0.0f, RINGS));
        if (look == null || wide <= 0.0f) {
            return;
        }
        float near = Math.clamp(1.0f - (float) Math.abs(wide - Math.hypot(at.x - eye.x, at.z - eye.z)) / 48.0f, 0.0f, 1.0f), light = 0.06f + 0.9f * near * near;
        look.tint(0.2f * light, 0.62f * light, light);
        Matrix4f where = new Matrix4f().translation((float) (at.x - eye.x), (float) (at.y - 6.0 - eye.y), (float) (at.z - eye.z)).scale(wide, HIGH, wide);
        HaloModelDrawer.show(look, poseStack, collector, LightCoordsUtil.FULL_BRIGHT, new Matrix4f[] {where});
    }

    /** The ring of a battle royale: high enough to be seen from everywhere, and burning. */
    private static void storm(Vec3 at, float wide, Vec3 eye, PoseStack poseStack, SubmitNodeCollector collector) {
        // Its picture is about as wide as high, however far it has closed.
        int often = Math.clamp(Integer.highestOneBit(Math.max(1, Math.round(wide * 6.28f / 45.0f))), 2, 64);
        HaloLook look = FENCES.computeIfAbsent("storm/" + often, k -> storm(often));
        if (look == null) {
            return;
        }
        float near = Math.clamp(1.0f - (float) Math.abs(wide - Math.hypot(at.x - eye.x, at.z - eye.z)) / 90.0f, 0.0f, 1.0f), light = 0.45f + 0.75f * near * near;
        look.tint(2.5f * light, 0.55f * light, 0.06f * light);
        Matrix4f where = new Matrix4f().translation((float) (at.x - eye.x), (float) (at.y - 24.0 - eye.y), (float) (at.z - eye.z)).scale(wide, 190.0f, wide);
        HaloModelDrawer.show(look, poseStack, collector, LightCoordsUtil.FULL_BRIGHT, new Matrix4f[] {where});
    }

    /** What the sign over it says about whose it is. */
    private static float[] colour(MatchView v, MatchView.Sign place) {
        double x = place.at().x, z = place.at().z;
        for (MatchView.Sign s : v.signs()) {
            if (!s.kind().equals("place") && Math.hypot(s.at().x - x, s.at().z - z) < 1.0) {
                if (s.kind().equals("contested")) {
                    return new float[] {1.0f, 0.75f, 0.1f};
                }
                if (s.team() >= 0) {
                    int c = HudMatch.colour(s.team());
                    return new float[] {line(c >> 16), line(c >> 8), line(c)};
                }
                return s.kind().equals("hill") ? new float[] {0.55f, 0.6f, 0.7f} : s.kind().equals("defend") ? new float[] {0.1f, 0.5f, 1.0f}
                        : new float[] {1.0f, 0.15f, 0.08f};
            }
        }
        if (place.team() >= 0) {
            int c = HudMatch.colour(place.team());
            return new float[] {line(c >> 16), line(c >> 8), line(c)};
        }
        return new float[] {0.55f, 0.6f, 0.7f};
    }

    private static float line(int c) {
        return (float) Math.pow((c & 255) / 255.0, 2.2);
    }

    /** A curtain of fire from the ground up into the sky, thickest at its foot. Halo has nothing like it, so its picture is painted here. */
    private static HaloLook storm(int often) {
        if (!read) {
            HaloLook usual = fence(false, 1.0f, 0.0f, 1); // has the rest of the file read
            if (usual != null) {
                usual.model.release();
            }
        }
        if (surface == null) {
            return null;
        }
        int n = 128;
        int[] curtain = new int[n * n], smoke = new int[n * n];
        java.util.Random random = new java.util.Random(7);
        float[][] coarse = grid(8, random), fine = grid(32, random), thin = grid(64, random), a = grid(8, random), b = grid(16, random);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float u = x / (float) n, v = y / (float) n, low = v * v;
                float streaks = noise(coarse, u, 0.1f) * 0.4f + noise(fine, u, 0.3f + v * 0.05f) * 0.35f + noise(thin, u, 0.7f + v * 0.03f) * 0.25f;
                float lights = Math.clamp(low * 0.5f + (float) Math.pow(streaks, 3.0) * (0.25f + 1.6f * v) + (v > 0.97f ? 0.5f : 0.0f), 0.0f, 1.0f) * Math.clamp(v * 6.0f, 0.0f, 1.0f);
                curtain[y * n + x] = dot(lights);
                smoke[y * n + x] = dot(0.35f + 0.65f * Math.clamp((noise(a, u, v) * 0.6f + noise(b, u, v) * 0.4f - 0.3f) * 2.2f, 0.0f, 1.0f));
            }
        }
        HaloTextures.make("made/storm", n, n, curtain);
        HaloTextures.make("made/storm_smoke", n, n, smoke);
        JsonObject before = surface;
        try {
            surface = JsonParser.parseString("{\"shader\":\"made/storm\",\"group\":\"rmhg\",\"opt\":{\"albedo\":\"constant_color\",\"self_illumination\":\"illum_detail\",\"blend_mode\":\"additive\","
                    + "\"misc\":\"first_person_never\",\"warp\":\"none\",\"overlay\":\"none\",\"edge_fade\":\"none\",\"distortion\":\"off\",\"soft_fade\":\"off\"},\"maps\":{"
                    + "\"self_illum_map\":{\"tex\":\"made/storm\",\"xf\":[" + often + ",12.0,0.0,0.0],\"clamp\":[0,2]},"
                    + "\"self_illum_detail_map\":{\"tex\":\"made/storm_smoke\",\"xf\":[" + often * 1.5f + ",18.0,0.0,0.0],\"clamp\":0}},"
                    + "\"vals\":{\"albedo_color\":[1.0,1.0,1.0],\"albedo_color.a\":1.0,\"self_illum_color\":[1.0,1.0,1.0],\"self_illum_intensity\":1.0},"
                    + "\"anim\":[{\"p\":\"self_illum_detail_map\",\"on\":\"ty\",\"in\":\"\",\"range\":\"\",\"period\":9.0,\"fn\":{\"lo\":0.0,\"hi\":1.0,\"f\":{\"t\":\"wave\",\"k\":6,\"w\":[1.0,0.0,0.0,1.0]},\"clamp\":1}}]}").getAsJsonObject();
            return fence(false, 1.0f, 0.0f, -1);
        } finally {
            surface = before;
        }
    }

    private static int dot(float light) {
        int c = Math.round(Math.clamp(light, 0.0f, 1.0f) * 255.0f);
        return 0xFF000000 | c << 16 | c << 8 | c;
    }

    private static float[][] grid(int n, java.util.Random random) {
        float[][] out = new float[n][n];
        for (float[] line : out) {
            for (int i = 0; i < n; i++) {
                line[i] = random.nextFloat();
            }
        }
        return out;
    }

    /** Smooth between the points of a grid, and the same again beyond its end. */
    private static float noise(float[][] grid, float u, float v) {
        int n = grid.length;
        float x = u * n, y = v * n;
        int i = (int) Math.floor(x), k = (int) Math.floor(y);
        float a = x - i, b = y - k;
        a = a * a * (3.0f - 2.0f * a);
        b = b * b * (3.0f - 2.0f * b);
        float[] top = grid[Math.floorMod(k, n)], low = grid[Math.floorMod(k + 1, n)];
        i = Math.floorMod(i, n);
        int j = (i + 1) % n;
        return (top[i] * (1.0f - a) + top[j] * a) * (1.0f - b) + (low[i] * (1.0f - a) + low[j] * a) * b;
    }

    /** @param many how many of it lie one over the other, each as high as one; -1 for one that high */
    private static HaloLook fence(boolean box, float wide, float deep, int many) {
        boolean tall = many != 1;
        int rings = Math.abs(many);
        if (!read) {
            read = true;
            try {
                byte[] file = HaloFiles.read("widgets.json");
                JsonObject all = file == null ? null : JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
                surface = all == null || !all.get("hill").isJsonObject() ? null : all.getAsJsonObject("hill");
            } catch (IOException e) {
                surface = null;
            }
        }
        if (surface == null) {
            return null;
        }
        int parts = box ? 4 : tall ? 128 : 64;
        float[] x = new float[parts + 1], z = new float[parts + 1], far = new float[parts + 1];
        for (int i = 0; i <= parts; i++) {
            if (box) {
                x[i] = (i % 4 == 0 || i % 4 == 3 ? -0.5f : 0.5f) * wide;
                z[i] = (i % 4 < 2 ? -0.5f : 0.5f) * deep;
            } else {
                double a = Math.PI * 2.0 * i / parts;
                x[i] = (float) Math.cos(a) * wide;
                z[i] = (float) Math.sin(a) * wide;
            }
            far[i] = i == 0 ? 0.0f : far[i - 1] + (float) Math.hypot(x[i] - x[i - 1], z[i] - z[i - 1]);
        }
        float round = far[parts], high = tall ? 1.0f : Math.clamp(round / TIMES / WIDE, 0.45f, 0.9f), foot = tall ? 0.0f : -0.05f;
        ByteBuffer v = ByteBuffer.allocate(rings * parts * 8 * HaloModel.VERTEX_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer t = ByteBuffer.allocate(rings * parts * 24).order(ByteOrder.LITTLE_ENDIAN);
        int first = 0;
        for (int n = 0; n < rings * parts; n++) {
            int i = n % parts, ring = n / parts;
            Vector3f along = new Vector3f(x[i + 1] - x[i], 0.0f, z[i + 1] - z[i]).normalize();
            for (int side = 0; side < 2; side++) {
                Vector3f out = new Vector3f(along.z, 0.0f, -along.x).mul(side == 0 ? 1.0f : -1.0f);
                for (int k = 0; k < 4; k++) {
                    int c = k == 0 || k == 3 ? i : i + 1;
                    // The picture's foot is on the ground; whatever of it lies higher up is black.
                    HaloModel.corner(v, new Vector3f(x[c], ring + (k < 2 ? foot : high), z[c]), far[c] / round, k < 2 ? 1.0f / 12.0f : 0.0f, out, along, side == 0, 0);
                }
                for (int k : side == 0 ? new int[] {0, 2, 1, 0, 3, 2} : new int[] {0, 1, 2, 0, 2, 3}) {
                    t.putShort((short) (first + k));
                }
                first += 4;
            }
        }
        return HaloLook.of(HaloModel.strung("hill", new HaloMaterial(surface), 1, v.flip(), t.flip()), 1.0f, 1.0f, 1.0f);
    }
}
