package dev.halo3mc.dropship;

import dev.halo3mc.HaloSettings;
import dev.halo3mc.arms.Frame;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Calling Phantoms and Pelicans in: what they bring, where they set it down and which way they come and go. */
public final class Dropships {
    /** How far off one shows up, and how far off it is gone again. */
    private static final double FROM = 170.0, HIGH = 46.0;

    private Dropships() {
    }

    /** A machine it brings, and who sits in it: driver first, then whoever works its gun. */
    public record Cargo(String vehicle, List<String> riders) {
    }

    /**
     * What one brings.
     *
     * @param troops  who jumps off
     * @param cargo   what hangs from its hooks
     * @param gunners who mans the guns in its doorways; empty for nobody
     * @param lift    whether they go down the gravity lift rather than off the ledges
     */
    public record Load(List<HaloDropship.Trooper> troops, List<Cargo> cargo, String gunners, boolean lift) {
        public static Load of(String gunners, boolean lift, String... troops) {
            List<HaloDropship.Trooper> all = new ArrayList<>();
            for (String t : troops) {
                all.add(new HaloDropship.Trooper(t, ""));
            }
            return new Load(all, List.of(), gunners, lift);
        }

        public Load with(Cargo... more) {
            List<Cargo> all = new ArrayList<>(cargo);
            all.addAll(List.of(more));
            return new Load(troops, all, gunners, lift);
        }
    }

    /** Whether the player's own files have what it takes. */
    public static boolean ready(String id) {
        return HullLibrary.get(id) != null && Frame.of(id) != null;
    }

    /**
     * Sends one in.
     *
     * @param zone    the ground it is to unload at
     * @param bearing the way it comes in, degrees
     * @param lingers ticks it stays to cover them
     * @return the ship, or null when it cannot be done
     */
    public static HaloDropship send(ServerLevel level, String id, HaloFactions.Team side, Vec3 zone, float bearing, Load load, int lingers) {
        return send(level, id, side, zone, bearing, load, lingers, null);
    }

    /** @param briefing what everybody it brings is told, or null */
    public static HaloDropship send(ServerLevel level, String id, HaloFactions.Team side, Vec3 zone, float bearing, Load load, int lingers,
                                    java.util.function.Consumer<dev.halo3mc.entity.HaloMobEntity> briefing) {
        var type = HaloEntities.dropships().get(id);
        HaloDropship ship = type == null || !ready(id) ? null : type.create(level, EntitySpawnReason.COMMAND);
        if (ship == null) {
            return null;
        }
        double a = Math.toRadians(bearing);
        Vec3 way = new Vec3(-Math.sin(a), 0.0, Math.cos(a));
        double reach = Math.min(FROM, level.getServer().getPlayerList().getViewDistance() * 16.0 - 24.0);
        Vec3 from = zone.subtract(way.scale(reach)).add(0.0, HIGH, 0.0);
        double turn = a + (level.getRandom().nextBoolean() ? 1.0 : -1.0) * (0.9 + level.getRandom().nextDouble() * 0.7);
        Vec3 away = zone.add(-Math.sin(turn) * reach * 1.2, HIGH * 1.4, Math.cos(turn) * reach * 1.2);
        double over = id.equals("pelican") ? 1.6 : load.cargo.isEmpty() ? 4.6 : 6.4;
        ship.briefing = briefing;
        ship.send(side, from, zone.add(0.0, over, 0.0), away, lingers);
        if (!level.addFreshEntity(ship)) {
            return null;
        }
        for (HaloDropship.Trooper t : load.troops) {
            ship.bring(level, t, load.lift);
        }
        for (Cargo c : load.cargo) {
            HaloVehicleEntity v = machine(level, c.vehicle, from, ship.getYRot());
            if (v == null || !ship.sling(v)) {
                if (v != null) {
                    v.discard();
                }
                continue;
            }
            man(level, v, c.riders);
            for (int seat = 0; briefing != null && seat < c.riders.size(); seat++) {
                if (v.crew().at(seat) instanceof dev.halo3mc.entity.HaloMobEntity mob) {
                    briefing.accept(mob);
                }
            }
        }
        Frame frame = load.gunners.isEmpty() ? null : Frame.of(id);
        if (frame != null) {
            frame.stands.forEach((marker, gun) -> {
                HaloVehicleEntity v = machine(level, gun.contains("plasma_cannon") ? "plasma_turret" : "warthog_turret", from, ship.getYRot());
                if (v != null) {
                    ship.mount(v, marker);
                    man(level, v, List.of(load.gunners));
                }
            });
        }
        return ship;
    }

    /** Has one fly over a place without stopping. @param high how far above it @return the ship, or null when it cannot be done */
    public static HaloDropship pass(ServerLevel level, String id, HaloFactions.Team side, Vec3 over, double high, float bearing) {
        var type = HaloEntities.dropships().get(id);
        HaloDropship ship = type == null || !ready(id) ? null : type.create(level, EntitySpawnReason.COMMAND);
        if (ship == null) {
            return null;
        }
        double a = Math.toRadians(bearing), reach = Math.min(FROM, level.getServer().getPlayerList().getViewDistance() * 16.0 - 24.0);
        Vec3 way = new Vec3(-Math.sin(a), 0.0, Math.cos(a)), up = new Vec3(0.0, high, 0.0);
        ship.pass(side, over.subtract(way.scale(reach)).add(up), over.add(up), over.add(way.scale(reach * 1.3)).add(up.scale(1.2)));
        return level.addFreshEntity(ship) ? ship : null;
    }

    /** Puts somebody in every seat of a machine there is somebody for. */
    public static void man(ServerLevel level, HaloVehicleEntity machine, List<String> riders) {
        for (int seat = 0; seat < riders.size(); seat++) {
            HaloMobEntity mob = riders.get(seat).isEmpty() ? null
                    : dev.halo3mc.combat.HaloWeapons.spawnFaction(level, riders.get(seat), machine.position());
            if (mob != null && !machine.crew().take(mob, seat, HaloCrew.Act.SIT)) {
                mob.discard();
            }
        }
    }

    /** A machine of Halo's, already in the world; null when the game has none of that name. */
    public static HaloVehicleEntity machine(ServerLevel level, String id, Vec3 at, float yaw) {
        var type = HaloEntities.vehicles().get(id);
        HaloVehicleEntity v = type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
        if (v == null) {
            return null;
        }
        v.setPos(at);
        v.setYRot(yaw);
        return level.addFreshEntity(v) ? v : null;
    }

    /**
     * A place near a spot where a dropship can hold: fairly level, nothing over it, not in the water.
     *
     * @return the ground there, or null when there is none
     */
    public static Vec3 zone(ServerLevel level, Vec3 near, double least, double most) {
        var random = level.getRandom();
        Vec3 best = null;
        double worst = 9.0;
        for (int i = 0; i < 24; i++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double far = i == 0 ? least : least + random.nextDouble() * (most - least);
            int x = (int) Math.floor(near.x + Math.cos(a) * far), z = (int) Math.floor(near.z + Math.sin(a) * far);
            double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
            boolean there = level.getWorldBorder().isWithinBounds(x, z);
            for (int dx = -9; dx <= 9 && there; dx += 6) {
                for (int dz = -9; dz <= 9 && there; dz += 6) {
                    there = level.getChunkSource().getChunkNow(x + dx >> 4, z + dz >> 4) != null;
                    if (there) {
                        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + dx, z + dz);
                        low = Math.min(low, y);
                        high = Math.max(high, y);
                    }
                }
            }
            int y = there ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : 0;
            if (there && high - low < worst && level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty()) {
                worst = high - low;
                best = new Vec3(x + 0.5, y, z + 0.5);
                if (worst <= 2.0) {
                    break;
                }
            }
        }
        return best;
    }

}
