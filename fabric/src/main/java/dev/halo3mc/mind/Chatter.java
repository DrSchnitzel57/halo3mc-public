package dev.halo3mc.mind;

import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * What soldiers have to say besides the moves of a fight itself: a greeting, a warning of what comes, a threat, thanks, a word when it is over.
 * Halo's own list of who says what when (see {@link Speech}) picks the speaker and the words; this only notices that something happened.
 */
public final class Chatter {
    /** Times of a player's last kills. */
    private static final Map<Player, int[]> KILLS = new WeakHashMap<>();

    private final HaloMobEntity mob;
    private final Brain b;
    /** When the one he fights was last in sight, and since when he fights him. */
    private LivingEntity foe;
    private int sawAt, reminds, threatens;
    /** Friends lost in this fight, and how many there were. */
    private int lost, had;
    /** When the next word after a fight is due, and which. */
    private int after, step;
    /** For how long a player has looked at him, and since when none has been near. */
    private int looked, alone = -100000, blocked;
    private boolean met;
    private HaloVehicleEntity rides;
    private int flies;

    Chatter(Brain b, HaloMobEntity mob) {
        this.b = b;
        this.mob = mob;
    }

    void tick(ServerLevel level) {
        int now = b.now();
        if ((now + mob.getId()) % 10 != 0 || Minds.get().empty()) {
            return;
        }
        fight(now);
        over(now);
        drive(level);
        if (mob.team() == Team.UNSC || mob.team() == Team.FORERUNNER) {
            company(level, now);
        }
    }

    // ------------------------------------------------------------------ with somebody to fight

    private void fight(int now) {
        LivingEntity who = b.target != null && b.target.who instanceof LivingEntity l && l.isAlive() ? l : null;
        if (who == null) {
            foe = null;
            return;
        }
        if (who != foe) {
            foe = who;
            sawAt = now;
            reminds = now + 300 + mob.getRandom().nextInt(500);
            threatens = now + 120 + mob.getRandom().nextInt(300);
            had = Math.max(had, Field.of((ServerLevel) mob.level()).friends(mob, 32.0).size());
        }
        if (b.target.seen) {
            if (now - sawAt > 100) {
                b.speech.say("found_unit", who);
            }
            sawAt = now;
            if (now > reminds) {
                reminds = now + 500 + mob.getRandom().nextInt(700);
                b.speech.say("remind", who);
            } else if (now > threatens && b.danger < 6.0f) {
                threatens = now + 260 + mob.getRandom().nextInt(420);
                b.speech.say(mob.getRandom().nextInt(4) == 0 ? "taunt" : "threaten", who);
            }
        }
    }

    /** He has just seen that one: if it is something everybody ought to know of, he says so. */
    void sees(LivingEntity who) {
        b.speech.say("anounce", who);
        if (b.followers() > 0) {
            b.speech.say("open_fire", who);
        }
    }

    /** One of his own died near him. */
    void mourns(LivingEntity by) {
        lost++;
        if (by != null && by.isAlive() && mob.foe(by) && mob.getRandom().nextInt(3) == 0) {
            b.speech.say("curse", by);
        }
    }

    /** There is nobody left to fight. */
    void won() {
        b.speech.say("postcombat_start", null);
        after = b.now() + 60 + mob.getRandom().nextInt(50);
        step = 0;
    }

    private void over(int now) {
        if (after == 0 || now < after) {
            return;
        }
        if (foe != null) {
            after = 0; // it was not over
            return;
        }
        switch (step++) {
            case 0 -> {
                b.speech.say(lost == 0 ? "postcombat_win" : lost * 2 >= had ? "postcombat_lose" : "postcombat_neutral", null);
                after = now + 90 + mob.getRandom().nextInt(80);
            }
            case 1 -> {
                if (b.followers() > 0) {
                    b.speech.say("postcombat_status", null);
                }
                lost = 0;
                had = 0;
                after = 0;
            }
            default -> after = 0;
        }
    }

    // ------------------------------------------------------------------ in a machine

    private void drive(ServerLevel level) {
        HaloVehicleEntity in = mob.getVehicle() instanceof HaloVehicleEntity v ? v : null;
        if (in != rides) {
            if (in != null && mob.tickCount > 60) {
                b.speech.say("vehicle_enter", mob);
            }
            rides = in;
            flies = 0;
        }
        if (in == null || !(in.getControllingPassenger() instanceof Player driver) || in.getFirstPassenger() == mob) {
            return;
        }
        // A good jump is something to cheer about; a wild ride is not.
        boolean up = in.getDeltaMovement().length() > 0.35 && level.noCollision(in, in.getBoundingBox().expandTowards(0.0, -1.6, 0.0));
        flies = up ? flies + 1 : 0;
        if (flies == 2) {
            Speech.happens(driver, "vehicle_woohoo", null, "");
        }
    }

    // ------------------------------------------------------------------ with one of us around

    private void company(ServerLevel level, int now) {
        Player p = level.getNearestPlayer(mob, 16.0);
        if (p == null || p.isSpectator() || p.isInvisible() || mob.foe(p)) {
            if (p == null && met) {
                met = false;
                alone = now;
            }
            looked = 0;
            return;
        }
        double far = p.distanceTo(mob);
        if (!met && far < 9.0 && mob.hasLineOfSight(p)) {
            met = true;
            if (now - alone > 1200) {
                b.speech.say("greet", p);
            }
        }
        Vec3 to = mob.getEyePosition().subtract(p.getEyePosition());
        boolean looks = far < 5.0 && p.getLookAngle().dot(to.normalize()) > 0.975 && mob.hasLineOfSight(p);
        looked = looks ? looked + 1 : 0;
        if (looked == 4) {
            b.speech.say("player_look", p);
        } else if (looked == 18) {
            b.speech.say("player_look_longtime", p);
        }
        boolean goes = b.legs.to() != null && !b.legs.there(2.0) && p.getDeltaMovement().horizontalDistanceSqr() < 0.0004;
        blocked = goes && far < 1.4 && mob.getLookAngle().dot(to.normalize()) < -0.5 ? blocked + 1 : 0;
        if (blocked == 3) {
            b.speech.say("player_blocking", p);
        }
    }

    /** Somebody was killed: whoever was helped by it, or has watched a lot of that, says so. */
    public static void fell(HaloMobEntity victim, LivingEntity by) {
        if (!(by instanceof Player killer) || !(victim.level() instanceof ServerLevel level)) {
            return;
        }
        int now = killer.tickCount;
        if (!victim.foe(killer) && victim.team() == Team.UNSC) {
            Speech.happens(victim, "betray", killer, "");
            return;
        }
        int[] last = KILLS.computeIfAbsent(killer, k -> new int[] {-1000, -1000, -1000});
        last[0] = last[1];
        last[1] = last[2];
        last[2] = now;
        if (now - last[0] < 120 && now >= last[0]) {
            last[1] = -1000; // told once
            Speech.happens(killer, "player_multi_kill", null, "");
            return;
        }
        Entity at = victim.brain().target == null ? null : victim.brain().target.who;
        if (at instanceof HaloMobEntity saved && saved.isAlive() && saved.team() == Team.UNSC && saved.distanceTo(victim) < 20.0f) {
            Speech.happens(saved, "thank", killer, "");
        } else if (Brain.scariness(victim) >= 15.0f) {
            for (HaloMobEntity m : level.getEntitiesOfClass(HaloMobEntity.class, victim.getBoundingBox().inflate(24.0), m -> m.isAlive() && m.team() == Team.UNSC)) {
                Speech.happens(m, "praise", killer, "");
                return;
            }
        }
    }
}
