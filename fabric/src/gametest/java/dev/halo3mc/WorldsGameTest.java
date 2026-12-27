package dev.halo3mc;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

/** What a world keeps, breaks and gives, and that worlds of older versions still open. */
public class WorldsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** A world can be closed even if somebody leaves it from where nobody knew him to be. */
    @GameTest(structure = EMPTY)
    public void whoeverIsNotKnownToBeThereCanLeave(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setLastSectionPos(net.minecraft.core.SectionPos.of(new BlockPos(9_000_000, 64, 9_000_000)));
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(player.isRemoved(), "he is still there");
        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 40)
    public void shieldsWaitBedrockHoldsAndTheKitIsOwedOnce(GameTestHelper helper) {
        var level = helper.getLevel();
        // A shield takes what it can and passes the rest on once; it waits before it comes back.
        UUID id = UUID.randomUUID();
        try {
            HaloShields.setShield(id, 45.0f); // exactly 20 MC HP worth of shield
            float overflow = HaloShields.absorbMinecraftDamage(id, 25.0f);
            helper.assertTrue(Math.abs(overflow - 5.0f) < 1e-3f,
                    "45pt shield absorbing 25 MC HP must overflow exactly 5.0 HP, got " + overflow);
            helper.assertTrue(HaloShields.raw(id) == 0.0f, "shield must hit 0 on break");
            HaloShields.State st = HaloShields.getOrCreate(id);
            helper.assertTrue(st.rest > 0, "hit must arm recharge delay");
            int wait = st.rest;
            for (int i = 0; i < wait; i++) HaloShields.tick(id);
            helper.assertTrue(HaloShields.raw(id) == 0.0f, "shield must not refill before recharge delay ends");
            for (int i = 0; i < 40; i++) HaloShields.tick(id);
            helper.assertTrue(HaloShields.raw(id) > 0.0f, "shield must refill after recharge delay expires");
        } finally {
            HaloShields.clear(id);
        }

        // Nothing breaks bedrock.
        BlockPos bedrock = helper.absolutePos(new BlockPos(1, 0, 1));
        level.setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), 3);
        helper.assertTrue(HaloDestruction.isIndestructible(level, bedrock, level.getBlockState(bedrock)),
                "bedrock must be marked indestructible");
        helper.assertFalse(HaloDestruction.chip(level, bedrock, 999.0f, null),
                "gunfire chip must never break bedrock");
        helper.assertTrue(level.getBlockState(bedrock).is(Blocks.BEDROCK), "bedrock must remain intact");

        // The kit is owed once, and never to someone who kept his things.
        var initial = HaloStarterKit.Owed.initial(false, true);
        helper.assertTrue(initial.equals(HaloStarterKit.Owed.KIT), "fresh eligible profile gets full kit");
        helper.assertTrue(HaloStarterKit.Owed.initial(true, true).equals(HaloStarterKit.Owed.NONE),
                "loaded profile must never re-grant starter kit");
        helper.assertTrue(HaloStarterKit.Owed.afterDeath(true, true).equals(HaloStarterKit.Owed.NONE),
                "keepInventory=true must not re-grant starter kit on death");
        var partial = initial.reconcile(1, 0, 1);
        helper.assertTrue(partial.rifle() == 0 && partial.magnum() == 1 && partial.frags() == 1,
                "reconcile must only owe missing items: " + partial);

        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 40)
    public void whatOlderVersionsLeftBehindIsSweptAway(GameTestHelper helper) {
        for (String id : OldWorlds.BLOCKS) {
            helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(ours(id)) && BuiltInRegistries.BLOCK.getValue(ours(id)) == Blocks.AIR,
                    id + " must read as nothing");
        }
        for (String id : OldWorlds.BLOCK_ENTITIES) {
            helper.assertTrue(BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(ours(id)), id + " must still be known");
        }
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2.0, 1.5));
        List<Entity> all = new ArrayList<>();
        for (String id : OldWorlds.ENTITIES) {
            helper.assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(ours(id)), id + " must still be known");
            CompoundTag tag = new CompoundTag();
            tag.putString("id", ours(id).toString());
            Entity e = EntityType.loadEntityRecursive(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), tag),
                    helper.getLevel(), EntitySpawnReason.LOAD, one -> {
                one.snapTo(at.x, at.y, at.z, 0.0f, 0.0f);
                return one;
            });
            helper.assertTrue(e != null, id + " must load");
            helper.assertTrue(helper.getLevel().addFreshEntity(e), id + " must come into the world");
            all.add(e);
        }
        helper.runAfterDelay(5, () -> {
            for (Entity e : all) {
                helper.assertTrue(e.isRemoved(), "something of an older version stays about: " + e);
            }
            helper.succeed();
        });
    }

    private static Identifier ours(String id) {
        return Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, id);
    }
}
