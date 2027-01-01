package dev.halo3mc.story;

import dev.halo3mc.HaloStarterKit;
import dev.halo3mc.frontier.Frontier;
import dev.halo3mc.frontier.Site;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps those who play the campaign together in one place. Whoever died wakes up at the nearest of his bases, or in his bed when that is nearer.
 * Whoever is new in the world, or has neither, comes to one of the others as soon as that one is safe, the way Halo does it. Until then he
 * is where Minecraft puts him.
 */
final class Together {
    /** Ticks without a blow after which somebody is safe, and after which nobody is waited for any longer. */
    private static final int SAFE = 100, GIVES_UP = 20 * 60;
    private static final Map<UUID, Integer> COMING = new HashMap<>();
    /** Where those who have just come back to life wake up. */
    private static final Map<UUID, GlobalPos> WAKING = new HashMap<>();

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
            if (!alive && Inside.again(old, now)) {
                return;
            }
            BlockPos story = alive ? null : Saga.wakes(now, old.position(), (ServerLevel) old.level());
            Site base = alive || story != null ? null : base(now);
            if (base != null || story != null) {
                ServerLevel where = story != null ? (ServerLevel) old.level() : server.overworld();
                BlockPos at = floor(where, story != null ? story : base.middle, now);
                if (at != null) {
                    WAKING.put(now.getUUID(), GlobalPos.of(where.dimension(), at)); // his connection still belongs to the dead one
                    return;
                }
            }
            if (!alive && now.getRespawnConfig() == null && Campaign.active(server) && !dev.halo3mc.match.Matches.plays(now)) {
                COMING.put(now.getUUID(), server.getTickCount());
            }
        });
        ServerPlayerEvents.LEAVE.register(p -> COMING.remove(p.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            COMING.clear();
            WAKING.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            WAKING.forEach((id, at) -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null && p.isAlive()) {
                    p.teleportTo(server.getLevel(at.dimension()), at.pos().getX() + 0.5, at.pos().getY(), at.pos().getZ() + 0.5, Set.of(), p.getYRot(), 0.0f, true);
                    p.resetFallDistance();
                }
            });
            WAKING.clear();
            if (!COMING.isEmpty() && server.getTickCount() % 10 == 0) {
                gather(server);
            }
        });
    }

    /** The base he wakes up at: the nearest to where he died, if his bed is not nearer; or null. */
    static Site base(ServerPlayer now) {
        MinecraftServer server = now.level().getServer();
        // The dead one himself has been moved to where the living one is by now.
        GlobalPos where = now.getLastDeathLocation().orElse(null);
        ServerLevel over = server.overworld(), there = where == null ? null : server.getLevel(where.dimension());
        if (there == null || !Campaign.active(server) || dev.halo3mc.match.Matches.plays(now) || dev.halo3mc.arena.Arenas.apart(there)) {
            return null;
        }
        boolean bed = now.getRespawnConfig() != null;
        if (bed && there == now.level() && there != over) {
            return null; // he has a bed or an anchor where he was
        }
        // The Nether's blocks are eight of ours. The End is nowhere; what counts there is where he would wake up anyway.
        double times = DimensionType.getTeleportationScale(there.dimensionType(), over.dimensionType());
        Vec3 died = there.dimension() == Level.END ? now.position() : Vec3.atBottomCenterOf(where.pos()).multiply(times, 1.0, times);
        Site base = Frontier.of(over).nearest(died, Double.MAX_VALUE, Site::ours);
        return base != null && bed && now.level() == over && now.position().subtract(died).horizontalDistance() < base.far(died) ? null : base;
    }

    /** Where there is room for him near the middle of a base. */
    private static BlockPos floor(ServerLevel level, BlockPos middle, ServerPlayer who) {
        for (int x = middle.getX() - 16 >> 4; x <= middle.getX() + 16 >> 4; x++) {
            for (int z = middle.getZ() - 16 >> 4; z <= middle.getZ() + 16 >> 4; z++) {
                level.getChunk(x, z);
            }
        }
        for (int ring = 2; ring <= 16; ring++) {
            for (int n = 0; n < ring * 4; n++) {
                double a = Math.PI * 2.0 * n / (ring * 4);
                BlockPos at = middle.offset((int) Math.round(Math.cos(a) * ring), 0, (int) Math.round(Math.sin(a) * ring));
                for (int up = 0; up <= 8; up++) {
                    for (int side = -1; side <= 1; side += 2) {
                        if ((up > 0 || side > 0) && dev.halo3mc.SafeGround.free(level, at.above(up * side), who)) {
                            return at.above(up * side);
                        }
                    }
                }
            }
        }
        return null;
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
