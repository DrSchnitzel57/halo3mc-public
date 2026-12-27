package dev.halo3mc.arms;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.mind.Trigger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** A gun in the hands of something that thinks for itself: it pulls the trigger like its file says, and reloads when it has to. */
public final class BotGun {
    public final Weapon def;
    public final Gun gun;
    public final Trigger trigger;
    private final boolean counts;
    private boolean wasPulled;
    private float reload;
    /** Shots so far. */
    public int fired;

    public BotGun(Weapon def, Minds.Mind mind, RandomSource random) {
        this(def, new Trigger(mind, def, random), random, false);
    }

    /** @param counts whether its rounds run out, as a player's do */
    public BotGun(Weapon def, Trigger trigger, RandomSource random, boolean counts) {
        this.def = def;
        this.trigger = trigger;
        this.counts = counts;
        gun = new Gun(def, random::nextInt);
    }

    /** Whether nothing is left to fire with it. */
    public boolean empty() {
        return counts && (def.magazine() != null ? gun.loaded <= 0 && gun.spare <= 0 : !def.blade() && gun.battery <= 0.0f);
    }

    public boolean reloading() {
        return reload > 0.0f;
    }

    /** Whether it is in the middle of a burst. */
    public boolean bursting() {
        return trigger.bursting();
    }

    /** What is left in it, 0 to 1. */
    public float full() {
        return def.magazine() == null || def.magazine().loaded <= 0 ? 1.0f : (float) gun.loaded / def.magazine().loaded;
    }

    /** Changes the magazine now, while there is time for it. */
    public void refill() {
        if (reload <= 0.0f && def.magazine() != null && gun.loaded < def.magazine().loaded && (!counts || gun.spare > 0)) {
            reload = Math.max(1.0f, Moves.reloadSeconds(def, true, false));
            trigger.rest();
        }
    }

    /** Fires at the middle of somebody. */
    public int tick(ServerLevel level, LivingEntity owner, HaloDifficulty tier, boolean may, LivingEntity target, Vec3 muzzle) {
        return tick(level, owner, tier, may, target, target == null ? null : target.position().add(0.0, Bodies.middle(target), 0.0), muzzle);
    }

    /**
     * One tick.
     *
     * @param may    whether it is free to fire
     * @param point  where it takes its target to be
     * @param muzzle where shots leave
     * @return shots fired in this tick
     */
    public int tick(ServerLevel level, LivingEntity owner, HaloDifficulty tier, boolean may, Entity target, Vec3 point, Vec3 muzzle) {
        float s = 0.05f;
        if (reload > 0.0f) {
            reload -= s;
            if (reload <= 0.0f) {
                int all = def.magazine() == null ? 0 : def.magazine().loaded;
                int more = counts ? Math.min(gun.spare, all - gun.loaded) : all - gun.loaded;
                gun.loaded += more;
                gun.spare -= counts ? more : 0;
            }
        } else if (def.magazine() != null && gun.loaded <= 0) {
            refill();
        }
        gun.battery = counts ? gun.battery : 1.0f;
        gun.busy = reload > 0.0f;
        boolean pull = trigger.step(s, tier, muzzle, target, point, may && !gun.hot && reload <= 0.0f);
        Vec3 way = trigger.way() == null ? owner.getLookAngle() : trigger.way();
        boolean once = !def.triggers.isEmpty() && def.triggers.getFirst().pull != Arms.Pull.SPEW;
        if (once && wasPulled && def.triggers.getFirst().pull != Arms.Pull.CHARGE) {
            pull = false; // let go to pull again
        }
        wasPulled = pull;
        int before = fired;
        Vec3 from = Paths.clear(level, owner.getEyePosition(), muzzle) ? muzzle : owner.getEyePosition();
        gun.step(s, pull, (barrel, ago, worked, run, opens) -> {
            fired++;
            trigger.shot();
            Shots.of(level).fire(owner, null, def, barrel, 0, from, trigger.stray(way), worked, ago, target, trigger.harm());
        });
        return fired - before;
    }
}
