package dev.halo3mc.frontier;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** The Covenant want a base back: Phantoms bring them in waves, and it is lost when they stand in it and nobody of ours does. */
final class Assault {
    /** Looks of the {@link Frontier}, two a second. */
    private static final int WARNING = 2 * 18, BETWEEN = 2 * 80, LEAST = 2 * 14, HELD = 2 * 40, FORGOTTEN = 2 * 60 * 4;

    private final Site site;
    private final int waves;
    private final Set<UUID> foes = new HashSet<>();
    private final Map<UUID, Integer> missed = new HashMap<>();
    private final List<HaloDropship> ships = new ArrayList<>();
    private int sent;
    private int clock;
    private int since;
    private int held;
    private int lonely;

    Assault(ServerLevel level, Site site) {
        this.site = site;
        waves = Math.min(4, 2 + (site.level > 1 ? 1 : 0) + (HaloDifficulty.current(level.getDifficulty()).ordinal() >= HaloDifficulty.HEROIC.ordinal() ? 1 : 0));
    }

    int waves() {
        return waves;
    }

    int sent() {
        return sent;
    }

    int left() {
        return foes.size();
    }

    void gone(UUID who) {
        foes.remove(who);
    }

    /** Nobody is near enough to see it: it waits, and in the end they give up. */
    void alone(ServerLevel level) {
        if (++lonely > FORGOTTEN) {
            site.assault = null;
            site.calm = level.getGameTime() + Frontier.DAY;
            Frontier.of(level).changed();
        }
    }

    /** False once it is over. */
    boolean tick(ServerLevel level, Frontier frontier, List<ServerPlayer> all) {
        lonely = 0;
        clock++;
        since++;
        ships.removeIf(s -> s.isRemoved() || !s.fightsOn());
        foes.removeIf(id -> {
            if (level.getEntity(id) instanceof HaloMobEntity m && m.isAlive()) {
                missed.remove(id);
                return false;
            }
            return missed.merge(id, 1, Integer::sum) > 40;
        });
        if (clock < WARNING) {
            return true;
        }
        if (sent < waves && (sent == 0 || since > LEAST && ships.isEmpty() && foes.size() <= 3 || since > BETWEEN)) {
            wave(level, all);
        }
        if (sent >= waves && ships.isEmpty() && foes.isEmpty() && since > LEAST) {
            win(level, frontier);
            return false;
        }
        boolean taken = foes.stream().anyMatch(id -> level.getEntity(id) instanceof HaloMobEntity m && m.isAlive() && site.far(m.position()) < 12.0);
        boolean defended = all.stream().anyMatch(p -> site.far(p.position()) < 40.0)
                || site.friends.stream().anyMatch(id -> level.getEntity(id) instanceof HaloMobEntity m && m.isAlive() && site.far(m.position()) < 30.0);
        held = taken && !defended ? held + 1 : Math.max(0, held - 2);
        if (held > HELD) {
            frontier.lose(level, site, foes);
            return false;
        }
        return true;
    }

    private void wave(ServerLevel level, List<ServerPlayer> all) {
        int players = (int) all.stream().filter(p -> site.far(p.position()) < Frontier.MAN).count();
        int hard = HaloDifficulty.current(level.getDifficulty()).ordinal();
        String[][] loads = {{"troops", "grunts"}, {"ghosts", "brutes"}, {"troops", "hunters"}, {"wraith", "choppers"}};
        int many = 1 + (players > 1 ? 1 : 0) + (hard >= 2 && sent > 0 ? 1 : 0);
        boolean any = false;
        for (int i = 0; i < Math.min(3, many); i++) {
            Vec3 zone = Dropships.zone(level, site.at(), 26.0, 52.0);
            if (zone == null || ships.stream().anyMatch(s -> s.position().subtract(zone).horizontalDistance() < 26.0)) {
                continue;
            }
            Vec3 in = site.at().subtract(zone);
            float bearing = (float) Math.toDegrees(Math.atan2(-in.x, in.z)) + (level.getRandom().nextFloat() - 0.5f) * 70.0f;
            HaloDropship ship = Dropships.send(level, "phantom", Team.COVENANT, zone, bearing, Loads.of("phantom", loads[Math.min(sent, 3)][(i + level.getRandom().nextInt(2)) % 2]), 80,
                    mob -> {
                        foes.add(mob.getUUID());
                        mob.order(site.at());
                    });
            if (ship != null) {
                ships.add(ship);
                any = true;
            }
        }
        if (any || since > BETWEEN) {
            sent++;
            since = 0;
        }
    }

    private void win(ServerLevel level, Frontier frontier) {
        site.level = Math.min(3, site.level + 1);
        site.orders = Math.min(6, site.orders + 2);
        site.calm = level.getGameTime() + Frontier.DAY * (3 + level.getRandom().nextInt(4));
        frontier.changed();
        Bases.dress(level, site);
        for (ServerPlayer p : level.players()) {
            if (site.far(p.position()) < Frontier.BUILD) {
                FrontierNet.happens(p, "held", site);
            }
        }
    }
}
