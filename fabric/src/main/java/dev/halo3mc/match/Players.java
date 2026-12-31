package dev.halo3mc.match;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloShields;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.entity.HaloCorpse;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** What a match does to the people who play it: sets them down, takes them out, makes them fast or slow. */
final class Players {
    private static final Identifier PACE = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "match_pace");
    private static final Identifier WEIGHT = Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "match_weight");

    private Players() {
    }

    /** Takes him out: he sees everything and touches nothing until it is his turn again. */
    static void out(Match match, Seat seat, ServerPlayer p) {
        p.stopRiding();
        plain(p);
        p.setGameMode(GameType.SPECTATOR);
        p.getInventory().clearContent();
        p.inventoryMenu.broadcastChanges();
        p.setHealth(p.getMaxHealth());
        if (p.level() != match.level) {
            Vec3 at = match.mode.looks(seat);
            at = at == null ? match.middle().add(0.0, 9.0, 0.0) : at;
            p.teleportTo(match.level, at.x, at.y, at.z, Set.of(), p.getYRot(), 20.0f, true);
        }
        p.setDeltaMovement(Vec3.ZERO);
    }

    /** Takes somebody who only looks on back to where there is something to see. */
    static void lift(Match match, Seat seat, ServerPlayer p) {
        out(match, seat, p);
        Vec3 at = match.middle().add(0.0, 9.0, 0.0);
        p.teleportTo(match.level, at.x, at.y, at.z, Set.of(), p.getYRot(), 20.0f, true);
    }

    /** What stays where he died: his body, and all he had on him. */
    static void fall(Match match, Seat seat, ServerPlayer p, DamageSource source) {
        if (seat.traits.mayTake || !seat.zombie) {
            Pack.spill(match, p);
        }
        Arms.Weapon held = Guns.of(p.getMainHandItem());
        String body = Bodies.id(p);
        if (body != null) {
            HaloCorpse c = HaloCorpse.of(match.level, p, body, held == null ? "" : held.path, HaloMobEntity.PAINT + "=" + seat.colour() + ";", 0.3f, source);
            seat.corpse = c == null ? -1 : c.getId();
        }
    }

    /** Sets him down alive and well. */
    static void in(Match match, Seat seat, ServerPlayer p, Spawns.Place at) {
        p.setGameMode(GameType.SURVIVAL);
        if (!HaloSpartanMode.isOn(p)) {
            HaloSpartanMode.setOnServer(p, true);
        }
        p.teleportTo(match.level, at.at().x, at.at().y, at.at().z, Set.of(), at.yaw(), 0.0f, true);
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.clearFire();
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(20.0f);
        make(match, seat);
        HaloShields.fill(p.getUUID());
        Pack.fill(p, seat.traits);
    }

    /** Gives somebody what his traits say. Often. */
    static void make(Match match, Seat seat) {
        Traits t = seat.traits;
        LivingEntity who = seat.body;
        set(who, Attributes.MOVEMENT_SPEED, PACE, who instanceof ServerPlayer ? t.speed : 1.0f);
        set(who, Attributes.GRAVITY, WEIGHT, who instanceof ServerPlayer ? t.gravity : 1.0f);
        who.setInvulnerableTime(0);
        if (t.camo > 0.0f && match.now() % 10 == 0) {
            who.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 25, 0, false, false, false));
        }
        if (who instanceof ServerPlayer p) {
            HaloShields.tune(p.getUUID(), t.shields, t.recharge);
            if (!dev.halo3mc.HaloHealth.on(p)) {
                p.getFoodData().setFoodLevel(20);
            }
            if (t.vehicles == 0 && p.isPassenger()) {
                p.stopRiding();
            }
        }
    }

    /** As he was before anybody made anything of him. */
    static void plain(ServerPlayer p) {
        set(p, Attributes.MOVEMENT_SPEED, PACE, 1.0f);
        set(p, Attributes.GRAVITY, WEIGHT, 1.0f);
        HaloShields.tune(p.getUUID(), 1.0f, 1.0f);
        p.removeAllEffects();
        p.clearFire();
    }

    private static void set(LivingEntity who, Holder<Attribute> what, Identifier name, float times) {
        AttributeInstance a = who.getAttribute(what);
        if (a == null) {
            return;
        }
        AttributeModifier now = a.getModifier(name);
        if (times == 1.0f ? now == null : now != null && Math.abs(now.amount() - (times - 1.0f)) < 1.0e-4) {
            return;
        }
        a.removeModifier(name);
        if (times != 1.0f) {
            a.addTransientModifier(new AttributeModifier(name, times - 1.0f, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** Some of what he did to somebody comes back to him, in Halo points. */
    static void feed(Seat seat, float points) {
        if (seat.body instanceof ServerPlayer p) {
            HaloShields.State s = HaloShields.getOrCreate(p.getUUID());
            s.shield = Math.min(HaloShields.full(p.getUUID()), s.shield + points);
        } else if (seat.body instanceof HaloMobEntity m) {
            m.feedShield(points);
        }
    }
}
