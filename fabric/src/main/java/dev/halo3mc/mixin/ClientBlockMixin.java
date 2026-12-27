package dev.halo3mc.mixin;

import dev.halo3mc.client.map.Maps;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientBlockMixin {
    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void halo3mc$changed(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
        Maps.changed((ClientLevel) (Object) this, pos, before, after);
    }
}
