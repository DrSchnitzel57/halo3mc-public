package dev.halo3mc.arena;

import dev.halo3mc.HaloComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A Halo block to build with, in whichever {@link Shape} it has been given. */
public final class HaloBlockItem extends BlockItem {
    public final HaloBlock block;

    HaloBlockItem(HaloBlock block, Properties properties) {
        super(block, properties);
        this.block = block;
    }

    @Override
    public Component getName(ItemStack stack) {
        String shape = Shape.of(stack).title;
        return shape.isEmpty() ? super.getName(stack) : super.getName(stack).copy().append(" ").append(Component.translatableWithFallback(
                "shape.halo3mc." + Shape.of(stack).id(), shape));
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> lines, net.minecraft.world.item.TooltipFlag flag) {
        lines.accept(Component.translatable("shape.halo3mc.turn", Component.keybind("key.halo3mc.reload")).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** A slab put onto the other half of its like makes it whole. */
    @Override
    public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
        BlockPos on = context.getClickedPos().relative(context.getClickedFace().getOpposite());
        BlockState there = context.getLevel().getBlockState(on);
        if (Shape.of(context.getItemInHand()) == Shape.SLAB && there.is(block) && !context.isSecondaryUseActive()) {
            Form f = HaloBlock.form(there);
            boolean low = f == Form.lean(0, 2, 2, 2, 2), high = f == Form.lean(1, 2, 2, 2, 2);
            if (low && context.getClickedFace() == Direction.UP || high && context.getClickedFace() == Direction.DOWN) {
                return new Merge(context, on);
            }
        }
        return super.updatePlacementContext(context);
    }

    private static final class Merge extends BlockPlaceContext {
        private final BlockPos on;

        Merge(BlockPlaceContext from, BlockPos on) {
            super(from.getLevel(), from.getPlayer(), from.getHand(), from.getItemInHand(),
                    new net.minecraft.world.phys.BlockHitResult(from.getClickLocation(), from.getClickedFace(), on, false));
            this.on = on;
        }

        @Override
        public BlockPos getClickedPos() {
            return on;
        }

        @Override
        public boolean canPlace() {
            return true;
        }
    }

    @Override
    protected BlockState getPlacementState(BlockPlaceContext context) {
        BlockState state;
        if (context instanceof Merge) {
            state = block.with(Form.FULL);
        } else {
            BlockPos at = context.getClickedPos();
            Vec3 p = context.getClickLocation().subtract(at.getX(), at.getY(), at.getZ());
            state = block.with(Shape.of(context.getItemInHand()).form(context.getClickedFace(), p.x, p.y, p.z, context.getRotation()));
        }
        return canPlace(context, state) ? state : null;
    }

    /** One more, or one back. */
    public static void turn(ItemStack stack, int by) {
        Shape[] all = Shape.values();
        all[Math.floorMod(Shape.of(stack).ordinal() + by, all.length)].on(stack);
    }

    static ItemStack of(HaloBlock block, Shape shape, int count) {
        ItemStack stack = new ItemStack(block, count);
        return shape.on(stack);
    }
}
