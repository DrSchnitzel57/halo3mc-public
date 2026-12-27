package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.halo3mc.client.HaloCameraOwner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Seen over the shoulder, a player reaches for what lies under the crosshair. */
@Mixin(LocalPlayer.class)
abstract class ShoulderPickMixin {
    @WrapOperation(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewVector(F)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 halo3mc$under(Entity who, float partial, Operation<Vec3> original) {
        Vec3 look = original.call(who, partial);
        return who instanceof Player p ? HaloCameraOwner.way(p, look, partial) : look;
    }

    @WrapOperation(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"))
    private static HitResult halo3mc$block(Entity who, double far, float partial, boolean fluids, Operation<HitResult> original) {
        if (!(who instanceof Player p)) {
            return original.call(who, far, partial, fluids);
        }
        Vec3 look = who.getViewVector(partial), way = HaloCameraOwner.way(p, look, partial);
        if (way == look) {
            return original.call(who, far, partial, fluids);
        }
        Vec3 eye = who.getEyePosition(partial);
        return who.level().clip(new net.minecraft.world.level.ClipContext(eye, eye.add(way.scale(far)), net.minecraft.world.level.ClipContext.Block.OUTLINE,
                fluids ? net.minecraft.world.level.ClipContext.Fluid.ANY : net.minecraft.world.level.ClipContext.Fluid.NONE, who));
    }
}
