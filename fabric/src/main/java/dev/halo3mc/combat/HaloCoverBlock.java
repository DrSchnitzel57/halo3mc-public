package dev.halo3mc.combat;

import dev.halo3mc.Halo3Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

/** What earlier versions put up as cover. Nothing makes it any more; where a world still has some, its own clock takes it down. */
public final class HaloCoverBlock extends TintedGlassBlock {
    private static final ResourceKey<net.minecraft.world.level.block.Block> KEY = ResourceKey.create(
            Registries.BLOCK, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "temporary_cover"));
    static final HaloCoverBlock INSTANCE = new HaloCoverBlock();

    private HaloCoverBlock() {
        super(Properties.ofFullCopy(Blocks.TINTED_GLASS).setId(KEY).noLootTable()
                .pushReaction(PushReaction.IMMOVEABLE));
    }

    public static void register() {
        Registry.register(BuiltInRegistries.BLOCK, KEY, INSTANCE);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockState(pos).is(this)) level.removeBlock(pos, false);
    }
}
