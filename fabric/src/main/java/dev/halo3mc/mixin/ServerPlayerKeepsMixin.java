package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.halo3mc.arena.Arenas;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** And he has it again when he is back. */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerKeepsMixin {
    @WrapOperation(method = "restoreFrom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/gamerules/GameRules;get(Lnet/minecraft/world/level/gamerules/GameRule;)Ljava/lang/Object;"))
    private Object halo3mc$keeps(GameRules rules, GameRule<?> rule, Operation<Object> original, @Local(argsOnly = true) ServerPlayer before) {
        return rule == GameRules.KEEP_INVENTORY && Arenas.keeps(before) ? Boolean.TRUE : original.call(rules, rule);
    }
}
