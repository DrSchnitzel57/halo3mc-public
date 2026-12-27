package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.HaloShields;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.ShotEvents;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Vigour;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.entity.HaloMobEntity;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A Spartan's shield stands between him and whatever Minecraft wants to do to his health. This wraps the one call
 * that finally hurts a player, after the game has decided that he can be hurt at all: the shield pays first, and only
 * what it could not pay goes on, once, into Minecraft's own rules.
 */
@Mixin(Player.class)
public abstract class PlayerShieldOverflowMixin {
    @WrapOperation(method = "hurtServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Avatar;hurtServer("
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean halo3mc$absorbIntoShield(Player self, ServerLevel level, DamageSource source, float amount,
                                             Operation<Boolean> original) {
        if (!(self instanceof ServerPlayer player) || player.isCreative() || player.isSpectator()) {
            return original.call(self, level, source, amount);
        }
        boolean spartan = HaloSpartanMode.isOn(player);
        if (source.is(DamageTypes.FALL) && spartan) {
            return false; // the armour takes the landing
        }
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return original.call(self, level, source, amount);
        }
        if (amount <= 0f || !spartan) {
            return original.call(self, level, source, amount);
        }
        float before = HaloShields.raw(player.getUUID());
        float through;
        Hurt hurt = null;
        Body body = Bodies.of(player);
        if (source instanceof Blow blow && body != null) {
            hurt = blow.hurt;
            float scale = blow.points <= 0f ? 1f : amount / (blow.points * Arms.HEALTH);
            Wounds.Harm harm = new Wounds(body, body.vitality).take(blow, before, blow.behind ? 1f : scale);
            HaloShields.pay(player.getUUID(), harm.shield);
            through = blow.behind || harm.kills ? player.getHealth() + player.getAbsorptionAmount() + 1000f
                    : harm.body * Arms.HEALTH;
            if (harm.shieldBroke && !body.shieldGone.isEmpty()) {
                Shots.of(level).wear(body.shieldGone, player, "", null);
            }
        } else {
            through = HaloShields.absorbMinecraftDamage(player.getUUID(), amount);
        }
        Entity direct = source.getDirectEntity();
        Entity attacker = source.getEntity();
        Vec3 at = source instanceof Blow blow ? blow.at : direct != null ? direct.position() : player.position();
        int by = attacker != null ? attacker.getId() : -1;
        float paid = before - HaloShields.raw(player.getUUID());
        if ((paid > 0f || through > 0f) && attacker instanceof HaloMobEntity) {
            dev.halo3mc.frontier.Patrols.fought(player);
        }
        dev.halo3mc.match.Matches.hurt(player, attacker, Math.max(0f, paid) + Math.min(Math.max(0f, through), player.getHealth()) / Arms.HEALTH);
        HaloShields.recordImpact(player.getUUID(), by, at.x, at.y, at.z);
        ServerPlayNetworking.send(player, new HaloNetworking.ShieldSyncPayload(HaloShields.raw(player.getUUID()),
                Vigour.player().shield(), by, at.x, at.y, at.z));
        Vec3 way = source instanceof Blow blow ? blow.way : player.getEyePosition().subtract(at);
        Shots.of(level).tell(player, new ShotEvents.Felt(hurt, at, way, Math.max(0f, paid), Math.max(0f, through), by));
        return through > 0f ? original.call(self, level, source, through) : paid > 0f;
    }
}
