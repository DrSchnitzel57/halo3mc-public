package dev.halo3mc.arena;

import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Building with Halo's blocks in an ordinary world. */
public class BlockItemsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY)
    public void everyBlockCanBeMade(GameTestHelper helper) {
        Set<String> made = new HashSet<>();
        for (var r : helper.getLevel().getServer().getRecipeManager().getRecipes()) {
            String id = r.id().identifier().getPath();
            if (id.startsWith("blocks/")) {
                made.add(id.substring(7).split("_from_")[0]);
            }
        }
        for (HaloBlock b : HaloBlock.ALL) {
            helper.assertTrue(made.contains(b.name), "nothing makes " + b.name);
        }
        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 60)
    public void aShapeIsPutDownAndTakenBack(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos floor = new BlockPos(3, 1, 3), at = floor.above();
        helper.setBlock(floor, Blocks.STONE);
        HaloBlock metal = HaloBlock.ALL.getFirst();
        use(helper, player, HaloBlockItem.of(metal, Shape.SLAB, 5), floor, 1.0);
        helper.assertTrue(HaloBlock.form(helper.getBlockState(at)) == Form.lean(0, 2, 2, 2, 2), "no slab");
        use(helper, player, HaloBlockItem.of(metal, Shape.SLAB, 5), at, 0.5);
        helper.assertTrue(HaloBlock.form(helper.getBlockState(at)) == Form.FULL, "two slabs are not one block");
        helper.assertBlockPresent(Blocks.AIR, at.above());

        BlockPos next = floor.east(2);
        helper.setBlock(next, Blocks.STONE);
        use(helper, player, HaloBlockItem.of(metal, Shape.SLOPE, 1), next, 1.0);
        helper.assertTrue(Shape.of(HaloBlock.form(helper.getBlockState(next.above()))) == Shape.SLOPE, "no slope");
        BlockPos slope = helper.absolutePos(next.above());
        Block.dropResources(helper.getBlockState(next.above()), helper.getLevel(), slope, null, player, new ItemStack(Items.IRON_PICKAXE));
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(slope).inflate(3.0)).stream()
                    .anyMatch(e -> e.getItem().getItem() instanceof HaloBlockItem i && i.block == metal && Shape.of(e.getItem()) == Shape.SLOPE), "a broken slope is not a slope any more");
            helper.succeed();
        });
    }

    private static void use(GameTestHelper helper, Player player, ItemStack stack, BlockPos on, double up) {
        BlockPos p = helper.absolutePos(on);
        player.snapTo(p.getX() + 0.5, p.getY() + 1.0, p.getZ() - 2.0, 0.0f, 45.0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(new Vec3(p.getX() + 0.4, p.getY() + up, p.getZ() + 0.4), Direction.UP, p, false)));
    }
}
