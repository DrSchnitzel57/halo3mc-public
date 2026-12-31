package dev.halo3mc.grapple;

import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.scarab.Scarabs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What a hook does to him who throws it and to what it takes hold of. */
public class GrappleGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final Vec3 IDLE = Vec3.ZERO;

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.teleportTo(at.x, at.y, at.z);
        p.setPermanentlyInvulnerable(true);
        return p;
    }

    /** A wall of stone, and somebody far enough in front of it. */
    private static BlockPos wall(GameTestHelper helper, int lane, int high) {
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, lane);
        for (int x = -4; x <= 4; x++) {
            for (int y = 0; y < high; y++) {
                for (int z = 0; z < 5; z++) {
                    level.setBlock(at.offset(x, y, z), Blocks.STONE.defaultBlockState(), 2);
                }
            }
        }
        for (int z = -24; z < 0; z++) {
            level.setBlock(at.offset(0, 0, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return at;
    }

    @GameTest(structure = EMPTY)
    public void itPullsHimUpAndOverTheEdge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = wall(helper, 14, 12);
        ServerPlayer p = player(helper, new Vec3(at.getX() + 0.5, at.getY(), at.getZ() - 16.0));
        Vec3 eye = p.getEyePosition(), aim = new Vec3(at.getX() + 0.5, at.getY() + 10.9, at.getZ());
        Flight.Contact hit = Paths.of(level, p).meet(null, eye, eye.add(aim.subtract(eye).normalize().scale(Grapple.REELS.getFirst().reach())));
        helper.assertTrue(hit != null && hit.entity() == null && hit.normal().z < -0.9, "it hits the wall: " + (hit == null ? "nothing" : hit.entity() + " " + hit.normal() + " " + hit.at().subtract(Vec3.atLowerCornerOf(at)) + " " + level.getBlockState(BlockPos.containing(hit.at()))));
        Grapple.Pull pull = new Grapple.Pull(p, null, hit.at(), hit.normal());
        int ticks = 0;
        double fastest = 0.0;
        while (pull.over() == null && ticks < 200) {
            pull.travel(IDLE);
            fastest = Math.max(fastest, p.getDeltaMovement().length());
            ticks++;
        }
        helper.assertTrue(ticks > 8 && ticks < 60, "a second or two, not " + ticks + " ticks");
        // Other tests take bases meanwhile, and the winch gets better with those.
        helper.assertTrue(fastest > 1.0 && fastest < Grapple.reel(p).most() + 0.2, "fast, but no cannonball: " + fastest);
        helper.assertTrue(p.getY() > at.getY() + 11.9 && p.getZ() > at.getZ() - 0.2, "he stands on top: " + pull.over() + " " + p.position().subtract(Vec3.atLowerCornerOf(at)));
        level.getServer().getPlayerList().remove(p);
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void whoeverLeapsOffKeepsHisSpeed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = wall(helper, 15, 20);
        ServerPlayer p = player(helper, new Vec3(at.getX() + 0.5, at.getY(), at.getZ() - 20.0));
        Grapple.Pull pull = new Grapple.Pull(p, null, new Vec3(at.getX() + 0.5, at.getY() + 15.0, at.getZ()), new Vec3(0.0, 0.0, -1.0));
        for (int i = 0; i < 12; i++) {
            pull.travel(new Vec3(1.0, 0.0, 0.0));
        }
        helper.assertTrue(pull.over() == null, "still on the cable");
        helper.assertTrue(p.getX() > at.getX() + 0.7, "leaning on it swings him aside, " + (p.getX() - at.getX()));
        double before = p.getDeltaMovement().horizontalDistance();
        pull.end("leapt");
        Grapple.leap(p);
        helper.assertTrue(p.getDeltaMovement().y > 0.4 && Math.abs(p.getDeltaMovement().horizontalDistance() - before) < 1.0e-6, "up and on he goes " + p.getDeltaMovement());
        level.getServer().getPlayerList().remove(p);
        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 200)
    public void itBringsWhatLiesAbout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, 16);
        ServerPlayer p = player(helper, Vec3.atBottomCenterOf(at).add(0.0, 1.0, 0.0));
        ItemEntity gold = new ItemEntity(level, at.getX() + 14.5, at.getY() + 1.2, at.getZ() + 0.5, new ItemStack(Items.GOLD_INGOT, 3));
        level.addFreshEntity(gold);
        Grapples.heard(p, new Grapples.Cable(p.getId(), Grapples.HOLDS, gold.getId(), Vec3.ZERO));
        HaloMobEntity jackal = HaloWeapons.spawnFaction(level, "jackal", Vec3.atBottomCenterOf(at).add(-12.0, 1.0, 0.0));
        helper.succeedWhen(() -> {
            helper.assertTrue(p.getInventory().countItem(Items.GOLD_INGOT) == 3, "it ends up in his hands");
            helper.assertTrue(helper.getTick() < 60, "soon");
            jackal.discard();
            level.getServer().getPlayerList().remove(p);
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 500)
    public void itReachesAWalkingScarab(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, 17);
        String refused = Scarabs.drop(level, Vec3.atBottomCenterOf(at), 0.0f);
        helper.assertTrue(refused.isEmpty(), refused);
        HaloScarab scarab = Scarabs.in(level).getLast();
        ServerPlayer p = player(helper, Vec3.atBottomCenterOf(at).add(40.0, 1.0, 0.0));
        p.setGameMode(GameType.CREATIVE);
        Grapple.Pull[] pull = new Grapple.Pull[1];
        helper.onEachTick(() -> {
            if (scarab.stage() == HaloScarab.Stage.WALKING && pull[0] == null) {
                Vec3 deck = scarab.place(0.0f, 17.2f, 4.0f), from = deck.add(scarab.getForward().multiply(1.0, 0.0, 1.0).normalize().yRot(1.4f).scale(22.0)).add(0.0, -6.0, 0.0);
                p.teleportTo(from.x, from.y, from.z);
                Vec3 eye = p.getEyePosition();
                Flight.Contact hit = Paths.of(level, p).meet(null, eye, eye.add(deck.subtract(eye).normalize().scale(Grapple.REELS.getFirst().reach())));
                helper.assertTrue(hit != null && hit.entity() == scarab, "the hook bites into the Scarab: " + (hit == null ? null : hit.entity()));
                pull[0] = new Grapple.Pull(p, scarab, hit.at(), hit.normal());
            } else if (pull[0] != null && pull[0].over() == null) {
                pull[0].travel(IDLE);
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(pull[0] != null && pull[0].over() != null, "he gets there, " + scarab.stage());
            helper.assertTrue(pull[0].over().equals("there") || pull[0].over().equals("stuck"), pull[0].over());
            helper.assertTrue(pull[0].place(1.0f).distanceTo(p.position()) < 5.0, "right to where it holds, " + pull[0].place(1.0f).distanceTo(p.position()));
            HaloScarabGameTest.clear(level, scarab);
            level.getServer().getPlayerList().remove(p);
        });
    }
}
