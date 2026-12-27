package dev.halo3mc.mixin;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Spartan's own motions make his footfalls, so Minecraft's are left out. */
@Mixin(Player.class)
public abstract class HaloFeetMixin {
    @Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true)
    private void halo3mc$ownFeet(BlockPos at, BlockState on, CallbackInfo ci) {
        Arms.Body body = HaloSpartanMode.isOn((Player) (Object) this) ? Arms.get().body("masterchief") : null;
        if (body != null && !body.surfaces.isEmpty()) {
            ci.cancel();
        }
    }
}
