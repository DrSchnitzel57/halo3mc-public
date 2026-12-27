package dev.halo3mc.client.render3d;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;

/**
 * Puts a posed rig on screen. Callers say where the bones are; the graphics card does the rest
 * ({@link HaloModelDrawer}).
 */
public final class Halo3MeshRenderer {
    private static final Current NOW = new Current();

    private Halo3MeshRenderer() {
    }

    /** What the next models drawn are attached to; see {@link #as}. */
    private static final class Current {
        int seed;
        HaloInputs inputs = HaloInputs.REST;
        String stateKey = "";
        Map<String, String> states;
    }

    /**
     * Draws everything {@code body} submits as parts of one particular object.
     *
     * @param seed   the object's own number: settles its shade of paint and spare armour
     * @param inputs live values its materials follow (shield, heat, rounds left); null for none
     */
    public static void as(int seed, HaloInputs inputs, Runnable body) {
        as(seed, inputs, "", null, body);
    }

    /**
     * @param states   region to damage state ("minor", "medium", "major", "destroyed", "off"), "*" for all
     * @param stateKey the same as short text
     */
    public static void as(int seed, HaloInputs inputs, String stateKey, Map<String, String> states, Runnable body) {
        int seedBefore = NOW.seed;
        HaloInputs inputsBefore = NOW.inputs;
        String keyBefore = NOW.stateKey;
        Map<String, String> statesBefore = NOW.states;
        NOW.seed = seed;
        NOW.inputs = inputs == null ? HaloInputs.REST : inputs;
        NOW.stateKey = stateKey;
        NOW.states = states;
        try {
            body.run();
        } finally {
            NOW.seed = seedBefore;
            NOW.inputs = inputsBefore;
            NOW.stateKey = keyBefore;
            NOW.states = statesBefore;
        }
    }

    /** The model with its bones at rest, moved by {@code root}, plus extra movement by bone name. */
    public static void render(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                              Matrix4f root, Map<String, Matrix4f> additions) {
        renderPosed(mesh, poseStack, collector, light, mesh.composeSkeleton(root, additions));
    }

    /** The model with every bone placed by the caller. */
    public static void renderPosed(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                                   Matrix4f[] worlds) {
        renderPosed(mesh, poseStack, collector, light, worlds, 1.0f);
    }

    /** @param fade 0 invisible, 1 solid */
    public static void renderPosed(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                                   Matrix4f[] worlds, float fade) {
        draw(mesh, poseStack, collector, light, worlds,
                HaloModelDrawer.Show.PLAIN.withFade(fade).withInputs(NOW.inputs));
    }

    /** In the player's own hands: camera space, lit like the world around the player. */
    public static void renderInHand(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                                    Matrix4f[] worlds) {
        draw(mesh, poseStack, collector, light, worlds, HaloModelDrawer.Show.PLAIN.withInputs(NOW.inputs).inHand());
    }

    /** {@link #renderInHand(Halo3Mesh, PoseStack, SubmitNodeCollector, int, Matrix4f[])} with bones at rest. */
    public static void renderInHand(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                                    Matrix4f root, Map<String, Matrix4f> additions) {
        renderInHand(mesh, poseStack, collector, light, mesh.composeSkeleton(root, additions));
    }

    private static void draw(Halo3Mesh mesh, PoseStack poseStack, SubmitNodeCollector collector, int light,
                             Matrix4f[] worlds, HaloModelDrawer.Show show) {
        HaloLook look = mesh.look(NOW.seed, NOW.stateKey, NOW.states);
        if (look != null) {
            HaloModelDrawer.submit(look, poseStack, collector, light, worlds, show);
        }
    }
}
