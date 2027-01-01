package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.physics.hull.HullRide;
import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Halo hulls join in the one place every walking, falling or thrown entity already collides. */
@Mixin(Entity.class)
abstract class EntityHullMixin implements HullRide.Holder {
    @Unique private HullRide halo3mc$hullRide;

    @Override
    public HullRide halo3mc$hullRide() {
        return halo3mc$hullRide;
    }

    @Override
    public void halo3mc$hullRide(HullRide ride) {
        halo3mc$hullRide = ride;
    }

    @ModifyReturnValue(method = "collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"))
    private Vec3 halo3mc$collideWithHulls(Vec3 clipped, Vec3 wanted) {
        return Hulls.collide((Entity) (Object) this, wanted, clipped);
    }

    /** A branch that goes through the cab, or a trunk a Scarab walks into, chokes nobody who is on board. */
    @ModifyReturnValue(method = "isInWall", at = @At("RETURN"))
    private boolean halo3mc$breathesOnBoard(boolean inside) {
        return inside && !Hulls.onBoard((Entity) (Object) this);
    }

    @Inject(method = "move", at = @At("TAIL"))
    private void halo3mc$keepSpeedAlongHulls(MoverType type, Vec3 movement, CallbackInfo ci) {
        if (halo3mc$hullRide != null) Hulls.afterMove((Entity) (Object) this);
    }
}
