package dev.halo3mc.mixin;

import dev.halo3mc.match.Lobby;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whoever comes into the world for matches comes into the lobby, not into the middle of what he did there last. */
@Mixin(PlayerList.class)
abstract class ArrivalMixin {
    @Shadow
    @Final
    private MinecraftServer server;

    @Inject(method = "loadPlayerData", at = @At("RETURN"), cancellable = true)
    private void halo3mc$arrives(NameAndId who, CallbackInfoReturnable<Optional<CompoundTag>> cir) {
        if (Lobby.ours(server)) {
            cir.setReturnValue(cir.getReturnValue().map(Lobby::arrives));
        }
    }
}
