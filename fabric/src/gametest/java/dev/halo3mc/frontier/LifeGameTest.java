package dev.halo3mc.frontier;

import dev.halo3mc.HaloHealth;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.HaloSettings.Rule;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.story.Campaign;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;

/** How a Spartan lives, and where he wakes up when he has died. */
public class LifeGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** The mock player of Minecraft's own always reports Creative. */
    private static ServerPlayer somebody(ServerLevel level, Vec3 at) {
        MinecraftServer server = level.getServer();
        var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "Liver");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        ServerPlayer p = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.snapTo(at.x, at.y, at.z, 0.0f, 0.0f);
        return p;
    }

    private static void is(GameTestHelper h, boolean so, String what) {
        h.assertTrue(so, Component.literal(what));
    }

    @GameTest(structure = EMPTY, maxTicks = 500)
    public void aSpartanIsNeverHungry(GameTestHelper h) {
        ServerPlayer p = somebody(h.getLevel(), h.absoluteVec(new Vec3(4.0, 120.0, 4.0)));
        p.setNoGravity(true);
        is(h, HaloHealth.on(p), "it is on by itself");
        p.getFoodData().setFoodLevel(3);
        p.setHealth(6.0f);
        h.onEachTick(p::doTick); // whoever has no real connection is not looked after by it
        h.runAtTickTime(3, () -> {
            is(h, p.getFoodData().getFoodLevel() == HaloHealth.NEVER_HUNGRY && p.canEat(false), "not hungry, and with room for a bite");
            p.getFoodData().eat(8, 1.0f);
        });
        h.runAtTickTime(150, () -> is(h, p.getHealth() == 6.0f, "food heals nobody, he has " + p.getHealth()));
        h.runAtTickTime(400, () -> {
            is(h, p.getHealth() == p.getMaxHealth(), "left alone he mends, he has " + p.getHealth());
            HaloSettings.set(Rule.HALO_HEALTH, false);
            p.getFoodData().setFoodLevel(9);
            p.getFoodData().tick(p);
            boolean kept = p.getFoodData().getFoodLevel() == 9;
            HaloSettings.set(Rule.HALO_HEALTH, true);
            is(h, kept, "without it he has a stomach like everybody");
            p.discard();
            h.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 200)
    public void heWakesUpAtTheNearestBase(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        if (!HaloScarabGameTest.ready(h) || !Campaign.active(server)) {
            h.succeed();
            return;
        }
        BlockPos middle = HaloScarabGameTest.arena(h, 15);
        Vec3 died = Vec3.atBottomCenterOf(middle).add(50.0, 2.0, 0.0);
        Frontier f = Frontier.of(level);
        Site base = f.place(level, Kind.CAMP, "camp_1", 0, middle);
        BlockPos bed = BlockPos.containing(died.add(5.0, 0.0, 5.0));
        ServerPlayer[] now = new ServerPlayer[3];
        h.runAfterDelay(20, () -> {
            f.capture(level, base);
            now[0] = back(server, somebody(level, died), null);
            now[1] = back(server, somebody(level, died), bed);
            now[2] = back(server, somebody(level, Vec3.atBottomCenterOf(middle).add(10.0, 2.0, 0.0)), bed);
        });
        h.runAfterDelay(23, () -> {
            is(h, now[0].position().distanceTo(base.at()) < 24.0, "he is at his base, " + now[0].position().distanceTo(base.at()) + " from its middle");
            is(h, dev.halo3mc.SafeGround.stands(level, now[0].blockPosition()), "on his feet");
            is(h, now[0].getInventory().countItem(Items.DIAMOND) == 7, "with all he had");
            is(h, now[1].position().distanceTo(Vec3.atBottomCenterOf(bed)) < 4.0, "his bed is nearer, it is " + now[1].position().distanceTo(Vec3.atBottomCenterOf(bed)) + " away");
            is(h, now[2].position().distanceTo(base.at()) < 24.0, "and now the base is, he is " + now[2].position().distanceTo(base.at()) + " from it, and died at " + now[2].level() + " " + now[2].position() + " " + base.at());
            for (ServerPlayer p : now) {
                p.discard();
            }
            h.succeed();
        });
    }

    private static ServerPlayer back(MinecraftServer server, ServerPlayer p, BlockPos bed) {
        p.getInventory().setItem(4, new ItemStack(Items.DIAMOND, 7));
        if (bed != null) {
            p.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.OVERWORLD, bed, 0.0f, 0.0f), true), false);
        }
        p.setHealth(0.0f);
        p.die(p.level().damageSources().generic());
        // As his connection does it.
        p.connection.player = server.getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);
        return p.connection.player;
    }
}
