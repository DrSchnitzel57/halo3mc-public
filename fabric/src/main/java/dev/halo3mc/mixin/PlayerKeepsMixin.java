package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.halo3mc.arena.Arenas;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever dies on one of Halo's maps lets go of nothing. */
@Mixin(Player.class)
abstract class PlayerKeepsMixin {
    @WrapOperation(method = {"dropEquipment", "getBaseExperienceReward"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/gamerules/GameRules;get(Lnet/minecraft/world/level/gamerules/GameRule;)Ljava/lang/Object;"))
    private Object halo3mc$keeps(GameRules rules, GameRule<?> rule, Operation<Object> original) {
        return rule == GameRules.KEEP_INVENTORY && Arenas.keeps((Player) (Object) this) ? Boolean.TRUE : original.call(rules, rule);
    }
}
