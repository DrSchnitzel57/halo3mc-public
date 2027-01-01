package dev.halo3mc.client.fx;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/** The lamps effects have burning this frame. */
public final class FxLights {
    public static FxLights INSTANCE = new FxLights();

    /**
     * @param soft how slowly it gets weaker with distance, in square blocks
     * @param way  the way a spotlight points; null for a bare bulb
     * @param fov  how wide the spotlight is, in degrees
     * @param gel  whether it shines through the glass of a flashlight
     */
    public record Light(double x, double y, double z, float reach, float soft, float r, float g, float b, Vector3f way, float fov, boolean gel) { }

    public final List<Light> lights = new ArrayList<>();
    /** Those that shine on figures alone and neither on the ground nor on walls, such as what is held up beside a camera. */
    public final List<Light> sheets = new ArrayList<>();

    void clear() {
        lights.clear();
        sheets.clear();
    }

    private FxLights() {
    }
}
