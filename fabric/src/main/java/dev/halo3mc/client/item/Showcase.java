package dev.halo3mc.client.item;

import dev.halo3mc.client.model.HaloLighting;
import dev.halo3mc.client.model.HaloModelFeature;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The light things are shown in where there is no world around them. */
public final class Showcase {
    private static final HaloLighting.Stage LIGHT = new HaloLighting.Stage(new Vector3f(-0.45f, 0.75f, 0.6f).normalize(), 1.0f, new Vector3f(2.4f, 2.3f, 2.15f),
            new Vector3f(1.1f, 1.2f, 1.4f), new Vector3f(1.0f, 1.03f, 1.1f), new Vector3f(0.55f, 0.52f, 0.48f), new Quaternionf());

    private static int deep;

    private Showcase() {
    }

    public static void under(Runnable draw) {
        HaloLighting.Stage before = HaloLighting.stage;
        HaloLighting.stage = LIGHT;
        deep++;
        try {
            HaloModelFeature.unlit(draw);
        } finally {
            HaloLighting.stage = before;
            deep--;
        }
    }

    /** Whether a picture for a screen is being made rather than the world. */
    public static boolean on() {
        return deep > 0;
    }
}
