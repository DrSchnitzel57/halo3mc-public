package dev.halo3mc.mixin;

import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.arms.Jolts;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Halo's over-the-shoulder framing for third-person gunplay. 26.3's {@code Camera.alignWithEntity}
 * places the third-person camera at {@code move(0, 0, -getMaxZoom)} — dead-centre behind the
 * head, collision-limited along the look ray. This TAIL shifts that resolved position to the
 * right shoulder, eased by {@link HaloCameraOwner#shoulderBlend()}.
 *
 * <p>The shift is collision-checked the same way the muzzle is: a COLLIDER clip from the
 * vanilla-resolved (already wall-safe) position toward the shoulder point, pulled back before the
 * first blocked sample — so a door frame or thin pane beside the head can never put the camera
 * POINT inside or through geometry. <b>Known limitation, stated honestly:</b> only the camera
 * point is guaranteed clear; the near-plane frustum around it can still clip a thin wall beside
 * the head (the wall becomes see-through for the camera while the shot ray stays physical).
 * Full frustum-volume safety would need near-plane adjustment or FOV clamping and stays open.
 */
@Mixin(Camera.class)
public abstract class CameraShoulderMixin {

    @org.spongepowered.asm.mixin.Shadow
    protected abstract void setPosition(Vec3 position);

    @org.spongepowered.asm.mixin.Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private org.joml.Quaternionf rotation;

    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private Vector3f forwards;

    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private Vector3f up;

    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private Vector3f left;

    /** Running up a step raises the eyes over a moment rather than at once. */
    @Inject(method = "alignWithEntity", at = @At("RETURN"), order = 900)
    private void halo3mc$step(float partialTick, CallbackInfo ci) {
        Camera self = (Camera) (Object) this;
        double off = dev.halo3mc.client.HaloFooting.offset(self.position().y);
        if (off != 0.0) {
            setPosition(self.position().add(0.0, off, 0.0));
        }
    }

    /** Shots, blows and blasts shake the view; where the player aims stays as it is. */
    @Inject(method = "alignWithEntity", at = @At("RETURN"), order = 1100)
    private void halo3mc$jolts(float partialTick, CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() instanceof dev.halo3mc.client.story.LiveCamera preview) {
            var pose = preview.camera();
            setRotation(pose.yaw(), pose.pitch());
            if (pose.turn() != null) {
                rotation.set(pose.turn());
                forwards.set(0.0f, 0.0f, -1.0f).rotate(rotation);
                up.set(0.0f, 1.0f, 0.0f).rotate(rotation);
                left.set(-1.0f, 0.0f, 0.0f).rotate(rotation);
            }
            setPosition(pose.position());
            return;
        }
        Camera self = (Camera) (Object) this;
        if (Jolts.yaw() != 0.0f || Jolts.pitch() != 0.0f) {
            setRotation(self.yRot() + Jolts.yaw(), self.xRot() + Jolts.pitch());
        }
        if (dev.halo3mc.client.story.FallView.on()) {
            var sway = dev.halo3mc.client.story.FallView.sway();
            rotation.rotateXYZ(sway.x, sway.y, sway.z);
            forwards.set(0.0f, 0.0f, -1.0f).rotate(rotation);
            up.set(0.0f, 1.0f, 0.0f).rotate(rotation);
            left.set(-1.0f, 0.0f, 0.0f).rotate(rotation);
        }
        var moved = Jolts.moved();
        if (moved.lengthSquared() > 1e-8f) {
            Vec3 from = self.position();
            Vec3 to = from.add(moved.x, moved.y, moved.z);
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null) {
                setPosition(HaloCameraOwner.shortOf(from, to, mc.level.clip(new ClipContext(from, to,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player))));
            }
        }
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void halo3mc$shoulderFrame(float partialTick, CallbackInfo ci) {
        Camera self = (Camera) (Object) this;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (dev.halo3mc.client.match.DeathCamera.on()) {
            float turn = dev.halo3mc.client.match.DeathCamera.drift();
            if (turn != 0.0f) {
                setRotation(self.yRot() + turn, self.xRot());
            }
            Vec3 over = dev.halo3mc.client.match.DeathCamera.place(mc.level, self.yRot(), self.xRot(), partialTick);
            if (over != null) {
                setRotation(self.yRot(), self.xRot() + dev.halo3mc.client.match.DeathCamera.raised());
                setPosition(over);
            }
            return;
        }
        if (mc.options.getCameraType() == net.minecraft.client.CameraType.THIRD_PERSON_BACK) {
            Vec3 hung = dev.halo3mc.client.HaloVehicleCameraController.place(mc, mc.player.getEyePosition(partialTick),
                    self.yRot(), self.xRot(), partialTick);
            if (hung != null) {
                setPosition(hung);
                return;
            }
        }
        float blend = HaloCameraOwner.shoulderBlend();
        if (!HaloCameraOwner.isShoulderWanted() && blend <= 0.001f) {
            return;
        }
        Vec3 from = self.position();
        Vector3fc left = self.leftVector();
        Vector3fc up = self.upVector();
        double lateral = HaloCameraOwner.SHOULDER_LATERAL * blend;
        double vertical = HaloCameraOwner.SHOULDER_VERTICAL * blend;
        Vec3 desired = from.add(-left.x() * lateral + 0.0,
                -left.y() * lateral + up.y() * vertical,
                -left.z() * lateral);
        if (desired.distanceToSqr(from) < 1.0e-6) {
            return;
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(from, desired,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        // The shadowed setPosition dispatches to the merged Camera method at runtime.
        setPosition(HaloCameraOwner.shortOf(from, desired, hit));
    }
}
