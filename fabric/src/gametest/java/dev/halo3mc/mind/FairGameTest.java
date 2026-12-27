package dev.halo3mc.mind;

import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Vigour;
import dev.halo3mc.entity.HaloMobEntity;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Survival is neither a slaughter nor a stroll: who stands about gets hurt, who takes cover does not. */
public class FairGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** A real player of the world, with a full shield, who can be shot and who can die. */
    private static ServerPlayer joins(Arena arena, Vec3 at) {
        ServerPlayer player = (ServerPlayer) arena.helper.makeMockServerPlayer(GameType.SURVIVAL);
        Connection line = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(line);
        arena.level.getServer().getPlayerList().placeNewPlayer(line, player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket()); // before that nothing hurts him
        player.addTag("hall" + arena.corner.getY());
        whole(player);
        player.setPos(at);
        return player;
    }

    private static void whole(ServerPlayer player) {
        player.setHealth(player.getMaxHealth());
        HaloShields.setShield(player.getUUID(), Vigour.player().shield());
    }

    /** Runs something every tick until it says that it is done; the player leaves however that ends. */
    private static void watch(Arena arena, ServerPlayer player, Consumer<Integer> each) {
        int[] ticks = {0};
        arena.helper.onEachTick(() -> {
            if (player.isRemoved() || player.hasDisconnected()) {
                return;
            }
            try {
                each.accept(ticks[0]++);
            } catch (RuntimeException failed) {
                arena.level.getServer().getPlayerList().remove(player);
                throw failed;
            }
        });
    }

    private static void done(Arena arena, ServerPlayer player) {
        arena.level.getServer().getPlayerList().remove(player);
        arena.helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 1400)
    public void aSentinelTakesItsTime(GameTestHelper helper) {
        // Its beam comes in bursts of half a second, a good while apart. It once killed somebody in half a second.
        Arena arena = new Arena(helper, 22);
        Vec3 stand = arena.at(18.0, 20.0);
        ServerPlayer player = joins(arena, stand);
        HaloMobEntity sentinel = arena.spawn("sentinel", 22.0, 20.0, 90.0f);
        sentinel.setTarget(player);
        watch(arena, player, tick -> {
            player.setPos(stand);
            if (!player.isAlive() || player.getHealth() <= 0.0f) {
                helper.assertTrue(tick >= 60, "a Sentinel killed somebody in " + tick / 20.0f + " s");
                done(arena, player);
                return;
            }
            helper.assertTrue(tick < 1200, "after a minute next to a Sentinel somebody still stands with " + player.getHealth()
                    + " and a shield of " + HaloShields.raw(player.getUUID()));
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 800)
    public void wallsKeepASquadOut(GameTestHelper helper) {
        Arena arena = new Arena(helper, -4);
        Vec3 stand = arena.at(20.5, 20.5);
        ServerPlayer player = joins(arena, stand);
        List<HaloMobEntity> squad = List.of(arena.spawn("elite", 28.0, 20.5, 90.0f), arena.spawn("grunt", 26.0, 14.0, 45.0f),
                arena.spawn("grunt", 14.0, 26.0, -135.0f), arena.spawn("jackal", 13.0, 20.5, -90.0f));
        List<Vec3> from = squad.stream().map(HaloMobEntity::position).toList();
        int[] walled = {-1};
        watch(arena, player, tick -> {
            player.setPos(stand);
            if (walled[0] < 0) {
                squad.forEach(m -> m.setTarget(player));
                if (HaloShields.fraction(player.getUUID()) < 0.2f || player.getHealth() < player.getMaxHealth()) {
                    // Now he does what anybody in Minecraft would do.
                    walled[0] = tick;
                    for (int i = 0; i < squad.size(); i++) {
                        squad.get(i).setPos(from.get(i)); // they have come right up to him by now
                    }
                    arena.wall(18, 18, 5, 4, 2);
                    arena.wall(18, 21, 5, 4, 2);
                    arena.wall(18, 20, 2, 4, 1);
                    arena.wall(21, 20, 2, 4, 1);
                    arena.level.setBlock(arena.corner.offset(20, 3, 20), Blocks.OBSIDIAN.defaultBlockState(), 2);
                    arena.level.setBlock(arena.corner.offset(20, 4, 20), Blocks.OBSIDIAN.defaultBlockState(), 2);
                    Shots.of(arena.level).vanish(f -> new AABB(stand, stand).inflate(20.0, 6.0, 20.0).contains(f.at));
                    whole(player);
                }
                helper.assertTrue(tick < 400, "a squad left somebody in the open with " + HaloShields.fraction(player.getUUID()) + " of his shield");
                return;
            }
            helper.assertTrue(HaloShields.fraction(player.getUUID()) > 0.999f && player.getHealth() >= player.getMaxHealth(),
                    "behind two blocks of stone somebody was hurt after " + (tick - walled[0]) + " ticks: " + player.getHealth() + ", shield "
                            + HaloShields.raw(player.getUUID()));
            if (tick - walled[0] > 250) {
                done(arena, player);
            }
        });
    }
}
