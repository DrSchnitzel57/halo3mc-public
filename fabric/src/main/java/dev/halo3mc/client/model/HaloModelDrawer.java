package dev.halo3mc.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.fx.FxModels;
import net.fabricmc.fabric.api.client.rendering.v1.FabricOrderedSubmitNodeCollector;
import net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhases;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;

/** The one call that puts a Halo model on screen. */
public final class HaloModelDrawer {
    private HaloModelDrawer() {
    }

    /**
     * How a model is shown. Copy {@link #PLAIN} with the {@code with} methods.
     *
     * @param viewSpace whether it is in the player's own hands, in front of the camera
     */
    /** Whether everything drawn just now is in the player's own hands. */
    private static boolean near;

    /** Draws whatever {@code body} does as something in the player's own hands. */
    public static void inHand(Runnable body) {
        near = true;
        try {
            body.run();
        } finally {
            near = false;
        }
    }

    public record Show(float fade, boolean viewSpace, HaloInputs inputs) {
        public static final Show PLAIN = new Show(1.0f, false, HaloInputs.REST);

        public Show withFade(float fade) {
            return new Show(fade, viewSpace, inputs);
        }

        public Show withInputs(HaloInputs inputs) {
            return new Show(fade, viewSpace, inputs);
        }

        public Show inHand() {
            return new Show(fade, true, inputs);
        }
    }

    /**
     * @param worlds where each bone is, relative to the pose stack; one per model node
     * @param light  Minecraft's packed light
     */
    public static void submit(HaloLook look, PoseStack poseStack, SubmitNodeCollector collector, int light,
                              Matrix4f[] worlds, Show how) {
        submit(look, poseStack, collector, light, worlds, how, true);
    }

    /** Draws something that is only a picture of itself: nothing hangs on it. */
    public static void show(HaloLook look, PoseStack poseStack, SubmitNodeCollector collector, int light, Matrix4f[] worlds) {
        submit(look, poseStack, collector, light, worlds, Show.PLAIN, false);
    }

    private static void submit(HaloLook look, PoseStack poseStack, SubmitNodeCollector collector, int light,
                               Matrix4f[] worlds, Show how, boolean real) {
        // Iris has everybody handed in once more, placed as the sun sees them. What is drawn over a body later on (its shield, its camouflage,
        // the fire at its muzzle) goes by where it was handed in, and must never take that for the place where it is seen.
        boolean cast = dev.halo3mc.client.Compat.irisRenderingShadowPass();
        Show show = near ? how.inHand() : how;
        HaloModel model = look.model;
        int bones = Math.min(model.nodes.length, worlds.length);
        float[] palette = new float[model.nodes.length * 12];
        Matrix4f pose = poseStack.last().pose();
        Matrix4f m = new Matrix4f();
        for (int i = 0; i < bones; i++) {
            pose.mulAffine(worlds[i], m).mulAffine(model.inverseBind[i]);
            int at = i * 12;
            palette[at] = m.m00();
            palette[at + 1] = m.m10();
            palette[at + 2] = m.m20();
            palette[at + 3] = m.m30();
            palette[at + 4] = m.m01();
            palette[at + 5] = m.m11();
            palette[at + 6] = m.m21();
            palette[at + 7] = m.m31();
            palette[at + 8] = m.m02();
            palette[at + 9] = m.m12();
            palette[at + 10] = m.m22();
            palette[at + 11] = m.m32();
        }
        int block = light & 0xFFFF;
        int sky = light >>> 16 & 0xFFFF;
        if (Shadows.INSTANCE.lone()) {
            if (look.hasSolid) {
                Shadows.INSTANCE.unseen(new HaloModelFeature.Submit(look, palette, model.nodes.length, block, sky, show.fade(), show.inputs(), false));
            }
            return;
        }
        if (real && !cast) {
            FxModels.drawn(look, palette, show.viewSpace(), show.inputs());
        }
        var whole = new HaloModelFeature.Submit(look, palette, model.nodes.length, block, sky, show.fade(), show.inputs(), false);
        if (!cast) {
            Shimmer.INSTANCE.wraps(whole, show.viewSpace());
        }
        float hidden = Camo.INSTANCE.hides(cast ? null : whole, show.viewSpace());
        if (hidden >= 0.999f) {
            return;
        }
        show = show.withFade(show.fade() * (1.0f - hidden));
        var into = (FabricOrderedSubmitNodeCollector) collector;
        if (look.hasSolid) {
            into.submitCustom(SubmitRenderPhases.SOLID, new HaloModelFeature.Submit(look, palette, model.nodes.length,
                    block, sky, show.fade(), show.inputs(), false));
        }
        if (look.hasClear) {
            into.submitCustom(SubmitRenderPhases.TRANSLUCENT_CUSTOM_GEOMETRY, new HaloModelFeature.Submit(look, palette,
                    model.nodes.length, block, sky, show.fade(), show.inputs(), true));
        }
    }
}
