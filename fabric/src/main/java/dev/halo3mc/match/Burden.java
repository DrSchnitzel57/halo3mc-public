package dev.halo3mc.match;

import dev.halo3mc.arena.Roads;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** A flag, a skull or a bomb: at home, in somebody's arms, or somewhere on the ground. */
final class Burden {
    enum State { NONE, HOME, CARRIED, DOWN, PLANTED }

    final Match match;
    final String id;
    /** Whose it is, less than 0 for nobody's. */
    final int team;
    State state = State.NONE;
    Seat holder;
    Vec3 at;
    private HaloGroundWeaponEntity body;
    private long since;
    private Seat last;

    Burden(Match match, String id, int team) {
        this.match = match;
        this.id = id;
        this.team = team;
    }

    /** Sets it where it belongs. */
    void place(Vec3 where, Quaternionf turn) {
        clear();
        body = HaloGroundWeaponEntity.create(match.level, where.x, where.y, where.z, stack(), HaloGroundWeaponEntity.MODE_LOOT, null, 0.0f);
        body.setNoGravity(turn != null);
        if (turn != null) {
            body.lie(turn);
        }
        body.paint(team);
        match.level.addFreshEntity(body);
        at = where;
        state = turn == null ? State.DOWN : State.HOME;
        since = match.now();
        last = null;
    }

    private ItemStack stack() {
        return new ItemStack(HaloWeapons.get(id));
    }

    /** How long it has been where it is, in ticks. */
    long lies() {
        return match.now() - since;
    }

    boolean mine(HaloGroundWeaponEntity e) {
        return e == body;
    }

    /** Whether somebody stands close enough to take it. */
    boolean near(Seat s, double within) {
        return (state == State.HOME || state == State.DOWN) && s.alive() && s.body.getBoundingBox().inflate(within, 0.4, within).intersects(
                new AABB(at.x - 0.25, at.y - 0.3, at.z - 0.25, at.x + 0.25, at.y + 1.3, at.z + 0.25))
                && !(last == s && state == State.DOWN && lies() < 20);
    }

    /** Sets it down for good: nobody takes it up again until it is somewhere else. */
    void plant(Vec3 where) {
        place(where.add(0.0, 0.1, 0.0), null);
        state = State.PLANTED;
    }

    void take(Seat s) {
        clear();
        holder = s;
        state = State.CARRIED;
        since = match.now();
        at = s.body.position();
        if (s.body instanceof ServerPlayer p) {
            Pack.letGoLeft(match, p);
            p.getInventory().setItem(Pack.BURDEN, stack());
            Pack.hold(p, Pack.BURDEN);
        } else if (s.body instanceof Rival r) {
            r.burden(id);
        }
    }

    /** Whoever has it does not have it any more. */
    void drop() {
        Seat s = holder;
        if (s == null) {
            return;
        }
        let();
        Vec3 from = s.body != null ? s.body.position() : at;
        Vec3 speed = s.body != null ? s.body.getDeltaMovement().add(s.body.getLookAngle().multiply(0.12, 0.0, 0.12)).add(0.0, 0.12, 0.0) : Vec3.ZERO;
        body = HaloGroundWeaponEntity.create(match.level, from.x, from.y + 0.9, from.z, stack(), HaloGroundWeaponEntity.MODE_LOOT, null, match.random.nextFloat() * 360.0f);
        body.setDeltaMovement(speed);
        body.paint(team);
        match.level.addFreshEntity(body);
        at = from;
        state = State.DOWN;
        since = match.now();
        last = s;
    }

    /** Takes it out of somebody's arms without putting it anywhere. */
    void let() {
        Seat s = holder;
        holder = null;
        state = State.NONE;
        if (s == null) {
            return;
        }
        if (s.body instanceof ServerPlayer p) {
            p.getInventory().setItem(Pack.BURDEN, ItemStack.EMPTY);
            if (p.getInventory().getSelectedSlot() == Pack.BURDEN) {
                Pack.hold(p, 0);
            }
            p.inventoryMenu.broadcastChanges();
        } else if (s.body instanceof Rival r) {
            r.burden(null);
        }
    }

    /** @return false when it has got lost where nobody can fetch it */
    boolean tick() {
        if (state == State.CARRIED) {
            if (holder == null || !holder.alive()) {
                drop();
                return true;
            }
            at = holder.body.position();
            if (holder.body instanceof ServerPlayer p) {
                if (p.getInventory().getSelectedSlot() != Pack.BURDEN || !Pack.burden(p.getMainHandItem())) {
                    match.mode.drop(holder); // he wants his gun
                }
            }
            return true;
        }
        if (body == null || state == State.NONE) {
            return state == State.NONE;
        }
        if (body.isRemoved()) {
            return false;
        }
        at = body.position();
        if (state == State.PLANTED) {
            return true;
        }
        if (match.now() % 20 == 0 && state == State.DOWN && body.onGround()) {
            Roads roads = Roads.of(match.level);
            // On top of a rock nobody gets to, it might as well have fallen off the map.
            if (roads != null && roads.reached(at, 3.0) < 0) {
                return false;
            }
        }
        for (AABB pit : match.things.falls) {
            if (pit.contains(at)) {
                return false;
            }
        }
        return at.y > match.level.getMinY();
    }

    void clear() {
        let();
        if (body != null) {
            body.discard();
            body = null;
        }
        state = State.NONE;
    }

}
