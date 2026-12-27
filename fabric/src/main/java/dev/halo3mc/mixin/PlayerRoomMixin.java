package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.halo3mc.physics.hull.Hulls;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Nobody stands up into a ceiling that is not made of boxes. */
@Mixin(Player.class)
abstract class PlayerRoomMixin {
    @ModifyReturnValue(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("RETURN"))
    private boolean halo3mc$room(boolean fits, Pose pose) {
        Player self = (Player) (Object) this;
        var size = self.getDimensions(pose);
        return fits && !Hulls.blocked(self, size.width(), size.height());
    }
}
