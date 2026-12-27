package dev.halo3mc.mind;

import dev.halo3mc.HaloFloodBehaviour;
import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.entity.HaloCorpse;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * An Infection Form at its trade. A shield zaps it to pieces and pays for it; on bare skin it holds on and
 * bites; whoever the Flood can use wrestles with it until he turns into one of them. It also gets up what lies
 * dead already.
 */
public final class Feeding {
    private final HaloMobEntity form;
    private LivingEntity host;
    private int since;
    private int until;
    private int bites;
    private boolean turns;

    public Feeding(HaloMobEntity form) {
        this.form = form;
    }

    public boolean on() {
        return host != null;
    }

    public LivingEntity host() {
        return host;
    }

    private static boolean shielded(LivingEntity who) {
        return who instanceof HaloMobEntity m ? m.hasShield() : who instanceof Player p && Bodies.of(p) != null && HaloShields.raw(p.getUUID()) > 0.0f;
    }

    private Arms.Hurt hurt(String key) {
        Arms.Body body = Bodies.of(form);
        return body == null ? null : Arms.get().hurts.get(body.unit.path(key));
    }

    /** It has got hold of somebody, or ran into his shield. */
    public void touch(ServerLevel level, LivingEntity who) {
        if (host != null || !form.isAlive() || !form.foe(who)) {
            return;
        }
        Vec3 way = who.getBoundingBox().getCenter().subtract(form.position()).normalize();
        if (shielded(who)) {
            Blows.bite(level, form, who, hurt("zap"), way);
            burst(level, who);
            return;
        }
        if (who instanceof HaloMobEntity m && m.eaten()) {
            return;
        }
        // One at a time holds on to a player; the others burst on him as they would on a shield.
        if (who instanceof Player && level.getEntitiesOfClass(HaloMobEntity.class, who.getBoundingBox().inflate(1.5), m -> m != form && m.feeds() && m.feeding().host() == who).size() > 0) {
            Blows.bite(level, form, who, hurt("bite"), way);
            burst(level, who);
            return;
        }
        host = who;
        effort = who instanceof net.minecraft.server.level.ServerPlayer p ? dev.halo3mc.arms.Guns.effort(p) : 0.0;
        since = form.tickCount;
        bites = 0;
        HaloFactions as = who instanceof HaloMobEntity m ? HaloFloodBehaviour.floodReanimationFormFor(m.faction()) : null;
        turns = as != null && !form.bound();
        Minds.Swarm s = form.brain().mind.swarm;
        float time = s == null ? 2.0f : s.infectionTime().roll(form.getRandom());
        form.brain().legs.halt();
        if (turns && who instanceof HaloMobEntity m) {
            // Both play their halves of one struggle, made to the same length and round the same point.
            String kind = as == HaloFactions.FLOOD_COMBAT_ELITE ? "infection_wrestle_elite" : as == HaloFactions.FLOOD_COMBAT_BRUTE ? "infection_wrestle_brute" : "infection_wrestle";
            float took = m.seized(form);
            form.perform(false, null, kind, "infection_wrestle", "infect");
            Speech.happens(m, "infection", form, "");
            until = since + Math.round(Math.max(time, took) * 20.0f);
        } else {
            form.perform(false, null, "infect", "feeding");
            until = since + (who instanceof Player ? 24 : Math.round(time * 20.0f) + 20);
        }
    }

    /** How busy whoever it holds was the moment before. */
    private double effort;

    private void burst(ServerLevel level, LivingEntity on) {
        form.hurtServer(level, level.damageSources().mobAttack(on), form.getMaxHealth() + 100.0f);
    }

    public void drop() {
        if (host instanceof HaloMobEntity m) {
            m.released(form);
        }
        if (host != null && form.isAlive()) {
            form.perform(false, null, "eject", "land_soft");
            Vec3 back = form.getLookAngle().multiply(-0.2, 0.0, -0.2).add(0.0, 0.25, 0.0);
            form.setDeltaMovement(back);
        }
        host = null;
    }

    public void tick(ServerLevel level) {
        if (host == null) {
            if (!form.onGround()) {
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, form.getBoundingBox().inflate(0.25), e -> e != form && e.isAlive())) {
                    if (form.foe(e)) {
                        touch(level, e);
                        return;
                    }
                }
            } else if (form.tickCount % 10 == 0) {
                raise(level);
            }
            return;
        }
        if (!host.isAlive() || host.isRemoved() || !form.foe(host) || host.level() != level) {
            drop();
            return;
        }
        int now = form.tickCount;
        if (host instanceof net.minecraft.server.level.ServerPlayer p) {
            // It hangs too close to be aimed at: whatever he does, a shot, a blow or a grenade, is the end of it. By itself it does not last either.
            double does = dev.halo3mc.arms.Guns.effort(p);
            if (does != effort || p.isSwinging() || now >= until) {
                LivingEntity on = host;
                host = null;
                burst(level, on);
                return;
            }
        }
        float yaw = host.yBodyRot;
        if (turns) {
            form.setPos(host.getX(), host.getY(), host.getZ());
            form.turnTo(yaw);
        } else {
            double turn = Math.toRadians(yaw);
            double off = host.getBbWidth() * 0.5 + 0.05;
            form.setPos(host.getX() - Mth.sin((float) turn) * off, host.getY() + host.getBbHeight() * 0.62, host.getZ() + Mth.cos((float) turn) * off);
            form.turnTo(yaw + 180.0f);
            if ((now - since) % 10 == 9 && bites < 12) {
                bites++;
                Blows.bite(level, form, host, hurt("bite"), form.getLookAngle());
                form.perform(false, null, "melee_continuous", "melee");
            }
        }
        form.setDeltaMovement(Vec3.ZERO);
        if (now >= until) {
            if (turns && host instanceof HaloMobEntity m) {
                turn(level, m);
            } else {
                drop();
            }
        }
    }

    /** He is one of them now. */
    private void turn(ServerLevel level, HaloMobEntity who) {
        HaloFactions as = HaloFloodBehaviour.floodReanimationFormFor(who.faction());
        host = null;
        HaloMobEntity one = as == null ? null : risen(level, as, who.position(), who.yBodyRot);
        if (one != null) {
            one.setHealth(one.getMaxHealth());
            who.vanish();
            form.vanish();
            Speech.happens(one, "reanimate", null, "");
        } else {
            who.released(form);
        }
    }

    static HaloMobEntity risen(ServerLevel level, HaloFactions as, Vec3 at, float yaw) {
        HaloMobEntity one = HaloWeapons.spawnFaction(level, as.id(), at);
        if (one != null) {
            one.turnTo(yaw);
            one.setDeltaMovement(Vec3.ZERO);
            one.perform(false, null, "morph_arrival", "resurrect_front");
        }
        return one;
    }

    /** Crawls into a corpse and gets it up. */
    private void raise(ServerLevel level) {
        if (form.bound() || form.brain().target != null && form.brain().target.far < 10.0) {
            return;
        }
        HaloCorpse best = null;
        double least = 9.0 * 9.0;
        for (HaloCorpse c : level.getEntitiesOfClass(HaloCorpse.class, form.getBoundingBox().inflate(9.0), c -> c.floodReanimationForm() != null)) {
            double d = c.distanceToSqr(form);
            if (d < least) {
                least = d;
                best = c;
            }
        }
        if (best == null) {
            return;
        }
        if (least > 2.0 * 2.0) {
            form.brain().legs.go(best.position(), 1.0f);
            return;
        }
        HaloMobEntity one = risen(level, best.floodReanimationForm(), best.position(), form.yBodyRot);
        if (one != null) {
            best.discard();
            form.vanish();
            Speech.happens(one, "reanimate", null, "");
        }
    }
}
