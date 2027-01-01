package dev.halo3mc.client.model;

import dev.halo3mc.client.fx.FxLights;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The light every Halo model stands in this frame: sun or moon, sky, horizon and ground, plus the
 * short-lived lamps of shots and explosions. Matches the {@code HaloFrame} block in
 * {@code halo_material.glsl}.
 */
public final class HaloLighting {
    public static final int LAMPS = 16;
    public static final int BYTES = 16 * (9 + 3 * LAMPS);

    private HaloLighting() {
    }

    /**
     * The light of a scene that is no level.
     *
     * @param sun       towards it
     * @param strength  how much of it there is
     * @param camera    from in front of the camera to the scene
     */
    public record Stage(Vector3f sun, float strength, Vector3f sunlight, Vector3f sky, Vector3f horizon, Vector3f ground, org.joml.Quaternionf camera) { }

    /** Set while such a scene is drawn. */
    public static Stage stage;

    private static void write(ByteBuffer out, Stage s) {
        vector(out, s.sun.x, s.sun.y, s.sun.z, s.strength);
        vector(out, s.sunlight.x, s.sunlight.y, s.sunlight.z, 0.0f);
        vector(out, s.sky.x, s.sky.y, s.sky.z, 0.0f);
        vector(out, s.horizon.x, s.horizon.y, s.horizon.z, 0.0f);
        vector(out, s.ground.x, s.ground.y, s.ground.z, 0.0f);
        Matrix3f turn = s.camera.get(new Matrix3f());
        vector(out, turn.m00, turn.m01, turn.m02, 0.0f);
        vector(out, turn.m10, turn.m11, turn.m12, 0.0f);
        vector(out, turn.m20, turn.m21, turn.m22, 0.0f);
        out.putInt(0).putInt(0).putInt(0).putInt(0);
        for (int i = 0; i < LAMPS * 3; i++) {
            vector(out, 0.0f, 0.0f, 0.0f, 0.0f);
        }
    }

    public static void write(ByteBuffer out) {
        if (stage != null) {
            write(out, stage);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        var camera = mc.gameRenderer.mainCamera();
        float sunAngle = 0.35f;
        Vector3f sky = new Vector3f(0.55f, 0.68f, 1.0f);
        Vector3f haze = new Vector3f(0.8f, 0.88f, 1.0f);
        Vector3f hue = new Vector3f(1.0f);
        if (level != null && camera.isInitialized()) {
            EnvironmentAttributeProbe probe = camera.attributeProbe();
            float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            sunAngle = (float) Math.toRadians(probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial));
            sky.set((Vector3fc) probe.getValue(EnvironmentAttributes.SKY_COLOR, partial));
            haze.set((Vector3fc) probe.getValue(EnvironmentAttributes.FOG_COLOR, partial));
            dev.halo3mc.client.sky.HaloSky.colours(level, sky, haze);
            hue = tint(new Vector3f((Vector3fc) probe.getValue(EnvironmentAttributes.SKY_LIGHT_COLOR, partial)),
                    level.getBrightness(net.minecraft.world.level.LightLayer.SKY, camera.blockPosition()) / 15.0f);
        }
        Vector3f sun = new Vector3f();
        float strength = sun(sunAngle, sun);
        boolean night = strength < 0.0f;
        strength = Math.abs(strength);
        float low = 1.0f - Math.clamp((sun.y - 0.05f) / 0.45f, 0.0f, 1.0f);

        Vector3f skyTint = tint(sky, 0.55f);
        Vector3f hazeTint = tint(haze, 0.35f);
        // Where Halo's sun shines on the land, it shines as hard on what stands there: see halo_day.fsh.
        float hard = night || !dev.halo3mc.client.fx.Daylight.shines() ? 0.0f
                : Math.max(0.0f, dev.halo3mc.client.fx.Daylight.force(level, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)));
        vector(out, sun.x, sun.y, sun.z, strength + (1.0f - strength) * hard);
        if (night) {
            vector(out, 0.62f, 0.72f, 0.95f, hue.x);
        } else {
            vector(out, Mth.lerp(hard, 0.92f, 1.62f + 0.55f * low), Mth.lerp(hard, 0.86f - 0.22f * low, 1.34f - 0.10f * low), Mth.lerp(hard, 0.76f - 0.42f * low, 0.95f - 0.42f * low), hue.x);
        }
        // The baked self-shadowing takes about a third off, so the open sky is a little over Minecraft's.
        float fill = (night ? 0.78f : 0.66f + 0.20f * low) * (1.0f - 0.22f * hard);
        vector(out, skyTint.x * fill, skyTint.y * fill, skyTint.z * fill, hue.y);
        vector(out, hazeTint.x * fill * 0.94f, hazeTint.y * fill * 0.94f, hazeTint.z * fill * 0.94f, hue.z);
        vector(out, 0.36f, 0.335f, 0.29f, 0.0f);

        Matrix3f turn = camera.rotation().get(new Matrix3f());
        vector(out, turn.m00, turn.m01, turn.m02, 0.0f);
        vector(out, turn.m10, turn.m11, turn.m12, 0.0f);
        vector(out, turn.m20, turn.m21, turn.m22, 0.0f);

        Vec3 eye = camera.position();
        List<FxLights.Light> lit = lamps(eye);
        int count = lit.size();
        out.putInt(count - FxLights.INSTANCE.sheets.size()).putInt(1).putInt(dev.halo3mc.client.sky.Round.ready() ? 1 : 0).putInt(count);
        for (int part = 0; part < 3; part++) {
            for (int i = 0; i < LAMPS; i++) {
                FxLights.Light l = i < count ? lit.get(i) : null;
                if (l == null || part == 2 && l.way() == null) {
                    vector(out, 0.0f, 0.0f, 0.0f, 0.0f);
                } else if (part == 0) {
                    vector(out, (float) (l.x() - eye.x), (float) (l.y() - eye.y), (float) (l.z() - eye.z), l.reach());
                } else if (part == 1) {
                    vector(out, l.r(), l.g(), l.b(), l.soft());
                } else {
                    float open = (float) (1.0 / Math.tan(Math.toRadians(l.fov() * 0.5)));
                    vector(out, l.way().x, l.way().y, l.way().z, l.gel() ? -open : open);
                }
            }
        }
    }

    /**
     * @param to where the sun or the moon stands
     * @return how much of the daylight comes straight from it, the lightmap already dims for the hour; below 0 for the moon
     */
    private static float sun(float angle, Vector3f to) {
        to.set((float) -Math.sin(angle), (float) Math.cos(angle), 0.38f).normalize();
        boolean night = to.y < -0.06f;
        if (night) {
            to.set(-to.x, -to.y, 0.38f).normalize();
        }
        float height = Math.clamp((to.y + 0.06f) / 0.3f, 0.0f, 1.0f);
        return night ? -Math.max(0.45f * height, 1e-6f) : 0.35f + 0.65f * height;
    }

    /** How high the sun is, up to 1 where it has all its strength; below 0 it is the moon that is so high. */
    public static float height() {
        Minecraft mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.mainCamera();
        if (mc.level == null || !camera.isInitialized()) {
            return 0.0f;
        }
        float strength = sun((float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false))), new Vector3f());
        return strength < 0.0f ? strength / 0.45f : (strength - 0.35f) / 0.65f;
    }

    /** The lamps of this frame in the order they are written: when there are too many, those that matter most where the player stands. */
    public static List<FxLights.Light> lamps(Vec3 eye) {
        List<FxLights.Light> lit = new ArrayList<>(FxLights.INSTANCE.lights);
        int most = LAMPS - FxLights.INSTANCE.sheets.size();
        if (lit.size() > most) {
            lit.sort(java.util.Comparator.comparingDouble(l -> eye.distanceToSqr(l.x(), l.y(), l.z()) / (l.reach() * l.reach()
                    * Math.max(l.r() + l.g() + l.b(), 0.01f))));
        }
        lit = new ArrayList<>(lit.subList(0, Math.min(most, lit.size())));
        lit.addAll(FxLights.INSTANCE.sheets);
        return lit;
    }

    /** How dark the shadows of the sun or the moon are, 0 to 1, and where it stands. */
    static float sun(Vector3f to) {
        Minecraft mc = Minecraft.getInstance();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float strength = Math.abs(sun((float) Math.toRadians(mc.gameRenderer.mainCamera().attributeProbe()
                .getValue(EnvironmentAttributes.SUN_ANGLE, partial)), to));
        return strength * (1.0f - 0.6f * mc.level.getRainLevel(partial));
    }

    /** The hue of a colour at even brightness, softened towards white. */
    private static Vector3f tint(Vector3f colour, float strength) {
        Vector3f c = new Vector3f(light(colour.x), light(colour.y), light(colour.z));
        float grey = c.x * 0.2126f + c.y * 0.7152f + c.z * 0.0722f;
        if (grey < 1e-3f) {
            return c.set(1.0f, 1.0f, 1.0f);
        }
        c.div(grey);
        return c.set(1.0f + (Math.min(c.x, 3.0f) - 1.0f) * strength, 1.0f + (Math.min(c.y, 3.0f) - 1.0f) * strength,
                1.0f + (Math.min(c.z, 3.0f) - 1.0f) * strength);
    }

    private static float light(float shown) {
        return (float) Math.pow(Math.max(shown, 0.0f), 2.2);
    }

    private static void vector(ByteBuffer out, float x, float y, float z, float w) {
        out.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
    }
}
