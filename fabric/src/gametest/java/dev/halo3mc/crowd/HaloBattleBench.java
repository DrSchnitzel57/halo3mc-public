package dev.halo3mc.crowd;

import com.mojang.authlib.GameProfile;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.Scarabs;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The Phase 1 promise, measured: a Scarab, thirty fighters and four vehicles on a plain dedicated
 * server, with 95% of ticks under 25 ms. {@code ./gradlew runCrowdProfile -Phalo3mcBattle=true}
 * prints one line per scene.
 */
public final class HaloBattleBench implements DedicatedServerModInitializer {
    private static final String[] FIGHTERS = {"elite", "grunt", "grunt", "jackal", "brute", "marine", "marine",
            "grunt_major", "hunter", "marine", "drone", "elite_major"};
    private static final int WARM = 160, MEASURE = Integer.getInteger("halo3mc.battleTicks", 300);

    private ServerLevel level;
    private static EmbeddedChannel sink;
    private ServerPlayer viewer;
    private BlockPos centre;
    private int stage = -1, left;
    private long began;
    private final List<Long> samples = new ArrayList<>();
    private final List<HaloVehicleEntity> vehicles = new ArrayList<>();

    @Override
    public void onInitializeServer() {
        // This test world hosts unrelated fixtures. A mock pilot must not start a new campaign.
        dev.halo3mc.story.Campaign.prepareNextWorld(false, false);
        if (!Boolean.getBoolean("halo3mc.battleBench")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, false);
            BlockPos spawn = server.getRespawnData().pos();
            for (int x = -10; x <= 10; x++) {
                for (int z = -10; z <= 10; z++) level.setChunkForced((spawn.getX() >> 4) + x, (spawn.getZ() >> 4) + z, true);
            }
            centre = spawn;
            stage = 0;
            left = 100;
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> began = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (stage < 0) return;
        long took = System.nanoTime() - began;
        if (viewer != null) {
            sink.releaseOutbound();
            viewer.setHealth(viewer.getMaxHealth());
            for (int i = 0; i < vehicles.size(); i++) {
                // Two of them keep moving, so the terrain window and collisions stay busy.
                if (i < 2 && left % 40 == 0) vehicles.get(i).push(i == 0 ? 0.6 : 0, 0.1, i == 0 ? 0 : 0.6);
            }
        }
        if (stage > 0 && left <= MEASURE) samples.add(took);
        if (stage == 4 && left % 100 == 0) System.out.println("[battle]      " + left + " " + Scarabs.info(level));
        if (--left > 0) return;
        if (stage > 0) report();
        stage++;
        samples.clear();
        left = WARM + MEASURE;
        switch (stage) {
            case 1 -> {
                centre = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, centre);
                viewer = join(server);
                viewer.teleportTo(centre.getX() + 0.5, centre.getY(), centre.getZ() + 0.5);
                viewer.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000);
            }
            case 2 -> {
                String[] kinds = {"warthog", "ghost", "wraith", "scorpion"};
                for (int i = 0; i < kinds.length; i++) {
                    HaloVehicleEntity vehicle = HaloEntities.vehicles().get(kinds[i]).create(level, EntitySpawnReason.COMMAND);
                    vehicle.setPos(centre.getX() + 14 + i * 6, centre.getY() + 1, centre.getZ() - 12);
                    level.addFreshEntity(vehicle);
                    vehicles.add(vehicle);
                }
            }
            case 3 -> fighters(30);
            case 4 -> {
                left += Scarabs.ARRIVAL_TICKS + 200;
                String refusal = Scarabs.drop(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(centre.offset(0, 0, -44)), 0.0f);
                if (!refusal.isEmpty()) System.out.println("[battle] Scarab refused: " + refusal);
            }
            case 5 -> fighters(30);
            default -> {
                System.out.println("[battle] done " + Scarabs.info(level));
                stage = -1;
                server.halt(false);
            }
        }
    }

    /** A real server player on a pipe that leads nowhere, so tracking and packets cost what they cost. */
    private static ServerPlayer join(MinecraftServer server) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(
                UUID.fromString("00000000-0000-c0de-0000-0000d1ce0002"), "BattleViewer"), false);
        ServerPlayer player = new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        sink = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private void fighters(int count) {
        for (int i = 0; i < count; i++) {
            HaloMobEntity mob = HaloEntities.mob(FIGHTERS[i % FIGHTERS.length]).create(level, EntitySpawnReason.COMMAND);
            if (mob == null) continue;
            double turn = i * 2.4, out = 8 + i % 9;
            mob.setPos(centre.getX() + Math.cos(turn) * out, centre.getY(), centre.getZ() + Math.sin(turn) * out);
            mob.setPersistenceRequired();
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000);
            mob.setHealth(100000);
            level.addFreshEntity(mob);
        }
    }

    private void report() {
        String[] names = {"", "empty world", "+ 4 vehicles", "+ 30 fighters", "+ Scarab", "+ 30 more"};
        long[] sorted = samples.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);
        System.out.printf("[battle] %-14s p50 %6.2f  p95 %6.2f  p99 %6.2f  max %6.2f ms  (%d ticks, %d entities)%n",
                names[stage], at(sorted, 0.5), at(sorted, 0.95), at(sorted, 0.99), at(sorted, 1), sorted.length,
                java.util.stream.StreamSupport.stream(level.getAllEntities().spliterator(), false).count());
        Map<String, Integer> census = new TreeMap<>();
        for (var entity : level.getAllEntities()) census.merge(entity.getType().toShortString(), 1, Integer::sum);
        System.out.println("[battle]    " + census + " " + Scarabs.info(level));
    }

    private static double at(long[] sorted, double share) {
        return sorted[(int) Math.min(sorted.length - 1, Math.floor(share * sorted.length))] / 1.0e6;
    }
}
