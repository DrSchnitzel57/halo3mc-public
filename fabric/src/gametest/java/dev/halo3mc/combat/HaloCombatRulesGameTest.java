package dev.halo3mc.combat;

import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

public class HaloCombatRulesGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY)
    public void overflowingShieldHitStillAppliesRechargeStun(GameTestHelper helper) {
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var elite = helper.spawnWithNoFreeWill(HaloEntities.mob("elite"), new Vec3(4, 3, 4));
        float shield = elite.shieldFraction();
        elite.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 32);
        helper.assertTrue(shield > 0 && elite.shieldFraction() == 0 && elite.isAlive(),
                "fixture must break shield with an overflowing hit");
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(elite.shieldFraction() == 0,
                    "broken shield must stay stunned rather than immediately recharge");
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void rejectedFieldRegistrationDoesNotConsumeOrCooldown(GameTestHelper helper) {
        var p = helper.makeMockPlayer(GameType.SURVIVAL);
        var stack = new net.minecraft.world.item.ItemStack(HaloWeapons.get("bubble_shield"), 1);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        boolean result = HaloEquipmentItem.useRegistered(p, net.minecraft.world.InteractionHand.MAIN_HAND, () -> false);
        helper.assertTrue(!result && stack.getCount() == 1 && !p.getCooldowns().isOnCooldown(stack),
                "rejected registration must not consume or start cooldown");
        helper.succeed();
    }

    /**
     * The gametest {@code empty} structure is a pure-air 8x8x8 box; equipment that stands on or
     * sticks to ground needs a floor laid into the cell (a falling victim would otherwise leave
     * a mine's reach, and a thrown flare would never stick).
     */
    private static void floorCell(GameTestHelper helper) {
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }

    @GameTest(structure = EMPTY)
    public void turretRespectsHaloFactionsBeforeMonsterType(GameTestHelper helper) {        var owner = helper.makeMockPlayer(GameType.SURVIVAL);
        var marine = helper.spawn(HaloEntities.mob("marine"), 1, 2, 1);
        var grunt = helper.spawn(HaloEntities.mob("grunt"), 2, 2, 1);
        var skeleton = helper.spawn(EntityTypes.SKELETON, 3, 2, 1);
        helper.assertTrue(marine instanceof net.minecraft.world.entity.monster.Enemy,
                "regression requires a Halo ally that is also a vanilla Enemy");
        helper.assertTrue(!HaloEquipment.turretHostile(marine, owner), "allied Marine must not be targeted");
        helper.assertTrue(HaloEquipment.turretHostile(grunt, owner), "hostile Grunt must be targeted");
        helper.assertTrue(HaloEquipment.turretHostile(skeleton, owner), "vanilla hostile must be targeted");
        helper.succeed();
    }

    private static Skeleton victim(GameTestHelper helper, double x) {
        return helper.spawnWithNoFreeWill(EntityTypes.SKELETON, new Vec3(x, 2, 1.5));
    }
}
