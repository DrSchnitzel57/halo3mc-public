package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.halo3mc.Halo3Mod;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Somebody who leaves from where the game does not know him to be is no reason to give up on closing a world: it would
 * neither be saved nor let go of, and the lobby could not be opened again before the game is started anew.
 */
@Mixin(DistanceManager.class)
public abstract class DistanceManagerMixin {
    @WrapOperation(method = "removePlayer", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;get(J)Ljava/lang/Object;", remap = false))
    private Object halo3mc$nobody(Long2ObjectMap<?> all, long chunk, Operation<Object> original, SectionPos where, ServerPlayer who) {
        Object there = original.call(all, chunk);
        if (there == null) {
            Halo3Mod.LOGGER.warn("Halo 3: {} (number {}) leaves {} and was not known to be there; he is at {} in {}, {}", who.getGameProfile().name(), who.getId(),
                    where, who.position(), who.level().dimension().identifier(), who.isRemoved() ? "gone already" : who.gameMode());
            return new ObjectOpenHashSet<ServerPlayer>();
        }
        return there;
    }
}
