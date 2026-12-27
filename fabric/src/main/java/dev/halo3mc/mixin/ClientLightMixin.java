package dev.halo3mc.mixin;

import dev.halo3mc.client.map.Maps;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Halo blocks keep the light around them with their faces, so they have to know when it changes. */
@Mixin(ClientChunkCache.class)
abstract class ClientLightMixin {
    @Shadow @Final private ClientLevel level;

    @Inject(method = "onLightUpdate", at = @At("HEAD"))
    private void halo3mc$lit(LightLayer layer, SectionPos pos, CallbackInfo ci) {
        Maps.lit(level, pos.x(), pos.y(), pos.z());
    }
}
