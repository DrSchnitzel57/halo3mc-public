package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Crouching on a Scarab must not treat its deck as the edge of a cliff. */
@Mixin(Player.class)
abstract class PlayerHullEdgeMixin {
    @ModifyReturnValue(method = "canFallAtLeast", at = @At("RETURN"))
    private boolean halo3mc$hullsAreGround(boolean falls, double dx, double dz, double drop) {
        Player self = (Player) (Object) this;
        return falls && !Hulls.fills(self, self.getX() + dx, self.getY(), self.getZ() + dz, drop);
    }
}
