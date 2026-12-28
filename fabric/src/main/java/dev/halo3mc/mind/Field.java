package dev.halo3mc.mind;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.ShotEvents;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Volley;
import dev.halo3mc.entity.Giant;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** What everybody on a battlefield could know: who is there, what was fired, what was heard. Shared, so that a hundred fighters look once. */
public final class Field {
    /** A sound that carried. */
    public record Noise(Entity by, Vec3 at, float far, long when) { }

    /** Somebody's last shot. */
    public record Shot(Vec3 from, Vec3 way, long when) { }

    /** Whom to keep out of each other's business altogether; tests that run side by side use it. */
    public static volatile java.util.function.BiPredicate<Entity, Entity> apart;

    private static final Map<ServerLevel, Field> ALL = new WeakHashMap<>();
    private static final int EVERY = 5;
    /** Ticks a noise lasts: everybody listens every few ticks. */
    static final int HEARD = 6;

    private final ServerLevel level;
    private final List<LivingEntity> fighters = new ArrayList<>();
    private final List<Entity> giants = new ArrayList<>();
    /** The latest from everybody who makes any, oldest first; a long burst is one noise. */
    private final LinkedHashMap<Long, Noise> noises = new LinkedHashMap<>();
    private long nameless;
    private final Map<Integer, Shot> shots = new HashMap<>();
    private long looked = -1000;
    private static final int BUDGET = 8;
    /** Who was turned away, and when. */
    private final Map<Integer, Long> waiting = new HashMap<>();
    private int owed;
    private long paidAt;
    private int paid;

    private Field(ServerLevel level) {
        this.level = level;
        Shots.of(level).listen(this::heard);
    }

    public static Field of(ServerLevel level) {
        return ALL.computeIfAbsent(level, Field::new);
    }

    /** How far a gun's report or a blast carries, against how far somebody hears. */
    private static float loudness(String how) {
        return switch (how) {
            case "silent" -> 0.0f;
            case "medium" -> 0.4f;
            case "loud" -> 0.7f;
            case "shout" -> 1.0f;
            case "quiet" -> 0.15f;
            default -> 0.4f;
        };
    }

    private void heard(ShotEvents.Event event) {
        long now = level.getGameTime();
        if (event instanceof ShotEvents.Fired(Volley v)) {
            shots.put(v.owner(), new Shot(v.from(), v.way(), now));
            Arms.Barrel barrel = v.weapon() == null || v.barrel() >= v.weapon().barrels.size() ? null : v.weapon().barrels.get(v.barrel());
            noise(level.getEntity(v.owner()), v.from(), loudness(barrel == null ? "" : barrel.loudness), 1);
        } else if (event instanceof ShotEvents.Burst b && b.round() != null) {
            noise(level.getEntity(b.owner()), b.at(), loudness(b.round().loudness), 2);
        }
    }

    /** Something made a noise; {@code far} is a share of how far ears reach. */
    public void noise(Entity by, Vec3 at, float far) {
        noise(by, at, far, 0);
    }

    private void noise(Entity by, Vec3 at, float far, int kind) {
        if (far <= 0.0f) {
            return;
        }
        long now = level.getGameTime();
        long key = by == null ? -++nameless : by.getId() * 4L + kind;
        Noise was = noises.get(key);
        if (was != null && was.when == now && was.far >= far) {
            return;
        }
        noises.remove(key);
        noises.put(key, new Noise(by, at, far, now));
        noises();
    }

    /** What could be heard in the last moment. */
    public Iterable<Noise> noises() {
        long now = level.getGameTime();
        for (var all = noises.values().iterator(); all.hasNext(); ) {
            Noise first = all.next();
            if (now - first.when <= HEARD && noises.size() <= 2000) {
                break;
            }
            all.remove();
        }
        return noises.values();
    }

    /** The last shot somebody fired; null when that is longer than a second ago. */
    public Shot shot(Entity by) {
        Shot s = shots.get(by.getId());
        return s != null && level.getGameTime() - s.when <= 20 ? s : null;
    }

    /** Sample movement once per perception refresh, regardless of the number of listeners. */
    private void footsteps(Player player) {
        if (player.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity ride) {
            if (ride.getDeltaMovement().horizontalDistanceSqr() > 0.01) {
                noise(player, ride.position(), 0.55f);
            }
        } else if (!player.isPassenger() && player.onGround() && !player.isShiftKeyDown()
                && player.getKnownMovement().horizontalDistanceSqr() > 0.0025) {
            // Hearing fractions tuned by ear against the existing weapon noise scale.
            noise(player, player.position(), player.isSprinting() ? 0.35f : 0.15f);
        }
    }

    /** Everybody who fights or is fought: Halo's people, players, Minecraft's own monsters, and villagers with their golems. */
    public List<LivingEntity> fighters() {
        long now = level.getGameTime();
        if (now - looked >= EVERY || now < looked) {
            looked = now;
            fighters.clear();
            giants.clear();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof LivingEntity living && living.isAlive() && (e instanceof HaloMobEntity || e instanceof Player p && !p.isSpectator() || e instanceof Enemy
                        || e instanceof AbstractVillager || e instanceof IronGolem)) {
                    fighters.add(living);
                    if (living instanceof Player player && !player.isSpectator()) {
                        footsteps(player);
                    }
                } else if (e instanceof Giant giant && giant.fights()) {
                    giants.add(e);
                }
            }
            shots.values().removeIf(s -> now - s.when > 40);
        }
        return fighters;
    }

    /** The machines that are fought themselves. */
    public List<Entity> giants() {
        fighters();
        return giants;
    }

    /** Those on somebody's side who are near him. */
    public List<HaloMobEntity> friends(HaloMobEntity of, double within) {
        List<HaloMobEntity> out = new ArrayList<>();
        double most = within * within;
        for (LivingEntity e : fighters()) {
            if (e != of && e instanceof HaloMobEntity m && m.isAlive() && m.distanceToSqr(of) < most && of.sides(m)) {
                out.add(m);
            }
        }
        return out;
    }

    /** A grenade or the like that is about to go off near a point; null when there is none. */
    public Flight danger(Vec3 at) {
        for (Flight f : Shots.of(level).going()) {
            if (f.round.dangerRadius > 0.0f && !f.over && f.at.distanceToSqr(at) < f.round.dangerRadius * f.round.dangerRadius * 1.5) {
                return f;
            }
        }
        return null;
    }

    /**
     * Whether there is time left in this tick for something that takes long; everybody else waits for the next one.
     * Whoever had to wait comes first then, so that nobody waits for ever behind the same few.
     */
    public boolean afford(Entity who, int cost) {
        long now = level.getGameTime();
        if (now != paidAt) {
            paidAt = now;
            paid = 0;
            waiting.values().removeIf(w -> now - w > 6);
            owed = Math.min(BUDGET, waiting.size() * 2);
        }
        boolean waited = waiting.containsKey(who.getId());
        if (paid + (waited ? 0 : owed) >= BUDGET) {
            waiting.put(who.getId(), now);
            return false;
        }
        if (waited) {
            waiting.remove(who.getId());
            owed = Math.max(0, owed - 2);
        }
        paid += cost;
        return true;
    }
}
