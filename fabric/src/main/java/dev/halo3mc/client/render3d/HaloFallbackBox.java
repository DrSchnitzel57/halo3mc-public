package dev.halo3mc.client.render3d;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.halo3mc.Halo3Mod;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** A grey box as large as whoever it stands for, for a game without the player's own Halo files. */
public final class HaloFallbackBox {
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "textures/effect/fallback_box.png");

    private HaloFallbackBox() {
    }

    /** Draws it standing on the ground. */
    public static void submit(PoseStack poseStack, SubmitNodeCollector collector,
                              float width, float height, float depth, int colour) {
        float hx = Math.max(0.01f, width) * 0.5f;
        float hz = Math.max(0.01f, depth) * 0.5f;
        float y0 = 0.0f;
        float y1 = Math.max(0.05f, height);
        RenderType type = RenderTypes.entityCutout(TEXTURE);
        poseStack.pushPose();
        collector.submitCustomGeometry(poseStack, type, (pose, consumer) -> {
            Matrix4f matrix = pose.pose();
            Vector4f out = new Vector4f();
            // front (-Z), back (+Z)
            quad(consumer, matrix, out, colour, -hx, y0, -hz, hx, y0, -hz, hx, y1, -hz, -hx, y1, -hz);
            quad(consumer, matrix, out, colour, hx, y0, hz, -hx, y0, hz, -hx, y1, hz, hx, y1, hz);
            // right (+X), left (-X)
            quad(consumer, matrix, out, colour, hx, y0, -hz, hx, y0, hz, hx, y1, hz, hx, y1, -hz);
            quad(consumer, matrix, out, colour, -hx, y0, hz, -hx, y0, -hz, -hx, y1, -hz, -hx, y1, hz);
            // top (+Y)
            quad(consumer, matrix, out, colour, -hx, y1, -hz, hx, y1, -hz, hx, y1, hz, -hx, y1, hz);
        });
        poseStack.popPose();
    }

    /** One quad A B C D with full UV coverage. */
    private static void quad(VertexConsumer consumer, Matrix4f matrix, Vector4f out, int colour,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz) {
        vertex(consumer, matrix, out, colour, ax, ay, az, 0.0f, 1.0f);
        vertex(consumer, matrix, out, colour, bx, by, bz, 1.0f, 1.0f);
        vertex(consumer, matrix, out, colour, cx, cy, cz, 1.0f, 0.0f);
        vertex(consumer, matrix, out, colour, dx, dy, dz, 0.0f, 0.0f);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix, Vector4f out, int colour,
                               float x, float y, float z, float u, float v) {
        matrix.transform(out.set(x, y, z, 1.0f));
        consumer.addVertex(out.x, out.y, out.z, colour, u, v,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LightCoordsUtil.FULL_BRIGHT, 0.0f, 1.0f, 0.0f);
    }
}
