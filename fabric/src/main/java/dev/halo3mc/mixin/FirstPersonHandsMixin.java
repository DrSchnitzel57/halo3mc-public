package dev.halo3mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.render3d.HaloFPRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces vanilla's flat arm + 2D item sprite in first person with Halo 3's real 3D
 * rig (Master Chief FP gauntlets + the weapon's converted render model) whenever a
 * Halo weapon/grenade is held.
 *
 * <p>Cancellation happens ONLY when geometry was actually submitted: a failed mesh load
 * keeps vanilla's hands instead of leaving the player empty-handed.</p>
 *
 * <p>Without a gun the arms are Halo's too ({@code HaloGrip}): a fist that shows when it strikes, a hand
 * around grenades and gadgets. Whatever is Minecraft's keeps its ordinary look. Spartan mode off keeps
 * vanilla hands entirely.</p>
 */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonHandsMixin {

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void halo3mc$submitHaloRig(float partialTick, PoseStack poseStack,
                                       SubmitNodeCollector collector,
                                       PlayerRenderState playerState,
                                       FirstPersonHandsAndItemsRenderState state,
                                       CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (dev.halo3mc.client.story.LiveCamera.now() != null) {
            ci.cancel();
            return;
        }
        if (dev.halo3mc.client.Compat.irisOverridingPass()) {
            if (HaloFPRenderer.suppressVanillaForIris(minecraft, state)) {
                ci.cancel();
            }
            return;
        }
        if (HaloFPRenderer.render(minecraft, poseStack, collector, partialTick, playerState, state)) {
            ci.cancel();
            return;
        }
        HaloFPRenderer.renderGrip(minecraft, poseStack, collector, partialTick, playerState, state);
    }

    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void halo3mc$suppressVanillaItem(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float partialTick,
                                             float pitch, InteractionHand hand, float swing, ItemStack stack, float equip,
                                             PoseStack poseStack, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (hand == InteractionHand.MAIN_HAND && HaloFPRenderer.itemTaken() || dev.halo3mc.client.hud.SkullNews.on(dev.halo3mc.combat.Skulls.Skull.BLIND)) {
            ci.cancel();
        }
    }

    @Inject(method = "submitPlayerArm", at = @At("HEAD"), cancellable = true)
    private void halo3mc$suppressVanillaArm(PoseStack poseStack, SubmitNodeCollector collector,
                                            int light, float swingProgress, float equipProgress,
                                            InteractionHand hand, HumanoidArm arm, PlayerRenderState playerState,
                                            CallbackInfo ci) {
        if (HaloFPRenderer.armsTaken()) {
            ci.cancel();
        }
    }

    @Inject(method = "submitMapHand", at = @At("HEAD"), cancellable = true)
    private void halo3mc$suppressVanillaMapHand(PoseStack poseStack, SubmitNodeCollector collector,
                                                int light, HumanoidArm arm,
                                                PlayerRenderState playerState, CallbackInfo ci) {
        if (HaloFPRenderer.armsTaken()) {
            ci.cancel();
        }
    }
}
