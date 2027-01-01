package dev.halo3mc.frontier;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.story.Blink;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

/** The bunks at a base: somebody lies down in the evening and gets up in the morning, as in any bed. */
final class Rest {
    /** When somebody lay down; he waits that many ticks for the others. */
    private static final Map<UUID, Long> LIES = new HashMap<>();
    private static final int WAITS = 20 * 20, EVENING = 12500, SUNRISE = 300;

    private Rest() {
    }

    static void lie(ServerPlayer p, HaloProp bunk) {
        ServerLevel level = p.level();
        MinecraftServer server = level.getServer();
        long now = level.getGameTime();
        if (level.dimension() != Level.OVERWORLD || Math.floorMod(time(server), 24000L) < EVENING) {
            FrontierNet.happens(p, "rest_day", null);
            return;
        }
        if (dev.halo3mc.story.Saga.fights(p) || !level.getEntitiesOfClass(LivingEntity.class, bunk.getBoundingBox().inflate(24.0, 10.0, 24.0),
                e -> e.isAlive() && (e instanceof dev.halo3mc.entity.HaloMobEntity m ? m.hostileToPlayer() : e instanceof net.minecraft.world.entity.monster.Enemy)).isEmpty()) {
            FrontierNet.happens(p, "rest_foes", null);
            return;
        }
        LIES.put(p.getUUID(), now);
        List<ServerPlayer> all = level.players().stream().filter(o -> !o.isSpectator()).toList();
        if (!all.stream().allMatch(o -> now - LIES.getOrDefault(o.getUUID(), Long.MIN_VALUE / 2) < WAITS)) {
            FrontierNet.happens(p, "rest_others", null);
            return;
        }
        LIES.clear();
        for (ServerPlayer o : all) {
            ServerPlayNetworking.send(o, new Blink(60, "", false));
            o.setHealth(o.getMaxHealth());
            o.resetStat(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.TIME_SINCE_REST));
        }
        long time = time(server);
        server.clockManager().setTotalTicks(server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD), time - Math.floorMod(time, 24000L) + 24000L + SUNRISE);
        server.setWeatherParameters(24000, 0, false, false);
    }

    private static long time(MinecraftServer server) {
        return server.clockManager().getInstance(server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD)).totalTicks();
    }

    /** Somebody sees that there are any. */
    static void seen(ServerLevel level, List<ServerPlayer> all) {
        for (ServerPlayer p : all) {
            if (!p.isPassenger() && !level.getEntitiesOfClass(HaloProp.class, p.getBoundingBox().inflate(4.0), b -> b.use().equals("rest")).isEmpty()) {
                dev.halo3mc.story.Moments.does(p, "bunks");
            }
        }
    }
}
