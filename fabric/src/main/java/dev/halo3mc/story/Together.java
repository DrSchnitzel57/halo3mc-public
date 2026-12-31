package dev.halo3mc.story;

import dev.halo3mc.HaloStarterKit;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps those who play the campaign together in one place. Whoever is new in the world, or died and has no bed, comes back beside one of
 * the others as soon as that one is safe, the way Halo does it. Until then he is where Minecraft puts him.
 */
final class Together {
    /** Ticks without a blow after which somebody is safe, and after which nobody is waited for any longer. */
    private static final int SAFE = 100, GIVES_UP = 20 * 60;
    private static final Map<UUID, Integer> COMING = new HashMap<>();

    private Together() {
    }

    static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (Campaign.active(server) && !HaloStarterKit.returns(handler.getPlayer()) && !Story.isChief(handler.getPlayer())) {
                COMING.put(handler.getPlayer().getUUID(), server.getTickCount());
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            MinecraftServer server = now.level().getServer();
            if (!alive && now.getRespawnConfig() == null && Campaign.active(server) && !dev.halo3mc.match.Matches.plays(now)) {
                COMING.put(now.getUUID(), server.getTickCount());
            }
        });
        ServerPlayerEvents.LEAVE.register(p -> COMING.remove(p.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> COMING.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!COMING.isEmpty() && server.getTickCount() % 10 == 0) {
                gather(server);
            }
        });
    }

    private static void gather(MinecraftServer server) {
        for (var e : Map.copyOf(COMING).entrySet()) {
            ServerPlayer who = server.getPlayerList().getPlayer(e.getKey());
            if (who == null || server.getTickCount() - e.getValue() > GIVES_UP) {
                COMING.remove(e.getKey());
                continue;
            }
            if (!who.isAlive() || !who.connection.hasClientLoaded() || Cutscene.watching(who)) {
                continue;
            }
            ServerPlayer beside = null;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p != who && safe(p) && (beside == null || Story.isChief(p))) {
                    beside = p;
                }
            }
            if (beside != null) {
                COMING.remove(e.getKey());
                bring(who, beside);
            }
        }
    }

    /** Whether somebody can come to him: he stands somewhere, and nobody is shooting at him. */
    private static boolean safe(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !COMING.containsKey(p.getUUID()) && p.connection.hasClientLoaded() && !Cutscene.watching(p)
                && p.onGround() && !p.isPassenger() && !dev.halo3mc.match.Matches.plays(p)
                && (p.getLastHurtByMob() == null || p.tickCount - p.getLastHurtByMobTimestamp() > SAFE);
    }

    /** Right where the other one stands: that is the one place known to be good, on blocks as well as in a ship. */
    static void bring(ServerPlayer who, ServerPlayer beside) {
        who.teleportTo(beside.level(), beside.getX(), beside.getY() + 0.05, beside.getZ(), Set.of(), beside.getYRot(), 0.0f, true);
        who.setDeltaMovement(Vec3.ZERO);
        who.fallDistance = 0;
    }

    /** Those who were with him when he was taken somewhere else go along. */
    static void follow(ServerPlayer lead, Vec3 from) {
        for (ServerPlayer p : lead.level().players()) {
            if (p != lead && p.isAlive() && !p.isSpectator() && p.position().distanceToSqr(from) < 128.0 * 128.0) {
                COMING.remove(p.getUUID());
                bring(p, lead);
            }
        }
    }
}
