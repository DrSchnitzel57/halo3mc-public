package dev.halo3mc;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;

import java.util.ArrayList;
import java.util.List;

/**
 * Halo world destruction, driven by {@link HaloSettings.Mode}.
 *
 * <ul>
 *   <li>{@link HaloSettings.Mode#FULL} (default): grenades, rockets, the Brute Shot, fuel rod,
 *       Spartan Laser and gravity-hammer slams blast real terrain and drop the items; gunfire
 *       shatters glass/foliage and chips soft-to-medium blocks under sustained fire.
 *       Indestructible blocks (bedrock, barrier, end portal frame ...) are never touched.</li>
 *   <li>{@link HaloSettings.Mode#SOFT_ONLY}: only glass, leaves, grass, flowers/foliage and
 *       torches break; terrain and builds stay intact.</li>
 * </ul>
 */
public final class HaloDestruction {
    /** Attached to the actual ServerLevel object, never shared across saves or dimensions. */
    public interface LevelOwner {
        Progress halo3mc$progress();
    }

    public static final class Progress {
        private record Partial(BlockState state, float amount, long tick) {}
        private final LinkedHashMap<BlockPos, Partial> cells = new LinkedHashMap<>();

        boolean advance(BlockPos pos, BlockState state, float amount, long tick) {
            if (!Float.isFinite(amount) || amount <= 0) return false;
            Partial old = cells.remove(pos);
            // Nobody has touched it for ten seconds.
            if (old != null && old.state == state && tick >= old.tick && tick - old.tick < 200) {
                amount += old.amount;
            }
            if (amount >= 1) return true;
            if (cells.size() >= MAX_CHIP_TRACKED) cells.pollFirstEntry();
            cells.put(pos.immutable(), new Partial(state, amount, tick));
            return false;
        }

        public void forget(BlockPos pos) {
            if (!cells.isEmpty()) cells.remove(pos);
        }
    }
    private static final int MAX_CHIP_TRACKED = 4096;
    /** Blocks harder than this never chip from gunfire, even in FULL mode. */
    private static final float CHIP_MAX_HARDNESS = 3.0f;

    private HaloDestruction() {
    }

    /** True for the blocks SOFT_ONLY is allowed to break. */
    public static boolean isSoft(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return false;
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS) || state.is(BlockTags.SMALL_FLOWERS)
                || state.is(BlockTags.CROPS) || state.is(BlockTags.REPLACEABLE)
                || state.is(BlockTags.REPLACEABLE_BY_TREES)) {
            return true;
        }
        // torches, short grass, saplings, sugar cane, fire ... : no collision and not air
        if (state.getCollisionShape(level, pos).isEmpty() && state.getDestroySpeed(level, pos) < 0.5f) {
            return true;
        }
        return state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE) || state.is(Blocks.TORCH)
                || state.is(Blocks.WALL_TORCH) || state.is(Blocks.SOUL_TORCH)
                || state.is(Blocks.SOUL_WALL_TORCH) || state.is(Blocks.COBWEB);
    }

    /** Unbreakable in the survival sense (bedrock, barrier, portal frames, command blocks, the last blocks of a Halo map). */
    public static boolean isIndestructible(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(level, pos) < 0f
                || state.getBlock() instanceof dev.halo3mc.arena.HaloBlock && dev.halo3mc.arena.HaloBlock.holds(level, pos);
    }

    /**
     * Pure gate: does a block of this hardness fall to a blast of this power at this distance?
     * The rim of the blast only takes weaker blocks (the threshold falls off from {@code power}
     * at the centre to 35 % of it at the rim).
     */
    public static boolean blastRemoves(float hardness, float power, double distance, double radiusBlocks) {
        double reach = 1.0 - distance / radiusBlocks;
        return hardness <= power * (0.35 + 0.65 * reach);
    }

    /**
     * Explosion carve. FULL clears a sphere (respecting indestructible blocks and dropping
     * items); SOFT_ONLY only removes the soft blocks inside it.
     */
    public static int blast(ServerLevel level, Vec3 center, float radiusBlocks, float power) {
        return blast(level, center, radiusBlocks, power, null);
    }

    /**
     * As above, with the entity that caused the blast. The source is passed to
     * {@code destroyBlock} as toolUser so playerWillDestroy/toolUser-side hooks see the actor,
     * and mob-driven destruction honours the vanilla {@code mobGriefing} rule (the same
     * semantics as a Creeper); player-driven destruction does not (the same semantics as
     * player-lit TNT).
     *
     * <p><b>Compatibility limit, stated honestly:</b> Fabric API 26.3 has NO world-driven
     * block-change permission event — {@code fabric-events-interaction-v0} exposes only
     * player-driven events ({@code PlayerBlockBreakEvents}, {@code BlockEvents}, ...), verified
     * against the 0.163.0+26.3 jar. This carve goes through {@code Level#destroyBlock ->
     * Level#setBlock}, the same chokepoint vanilla explosions use, so protection mods that hook
     * that chokepoint (the common mixin target) do see and can veto it; mods that only hook
     * player-break events cannot intercept it. No claim is made that every protection mod
     * enforces here.</p>
     */
    public static int blast(ServerLevel level, Vec3 center, float radiusBlocks, float power,
                            net.minecraft.world.entity.Entity source) {
        if (radiusBlocks <= 0f || !mayChangeTerrain(level, source)) return 0;
        boolean full = HaloSettings.isFullDestruction();
        int radius = (int) Math.ceil(Math.min(radiusBlocks, 8.0f));
        int broken = 0;
        BlockPos origin = BlockPos.containing(center);
        List<ItemStack> spoils = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (distance > radiusBlocks) continue;
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (!accessible(level, pos, source)) continue;
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) continue;
                    if (isIndestructible(level, pos, state)) continue;
                    boolean soft = isSoft(level, pos, state);
                    if (!full && !soft) continue;
                    if (full && !soft) {
                        // falloff: the rim of the blast only takes weaker blocks
                        float hardness = state.getDestroySpeed(level, pos);
                        if (!blastRemoves(hardness, power, distance, radiusBlocks)) continue;
                    }
                    if (remove(level, pos, state, source, spoils)) broken++;
                }
            }
        }
        scatter(level, center, spoils);
        if (source instanceof net.minecraft.server.level.ServerPlayer p) {
            dev.halo3mc.story.Moments.blew(p, broken);
        }
        return broken;
    }

    /**
     * Takes one block out of a blast. The explosion already has its own flash, sound and debris, so
     * unlike breaking a block by hand this sends no crumble effect: a rocket used to queue hundreds
     * of them, and as many loose items, in a single tick.
     */
    private static boolean remove(ServerLevel level, BlockPos pos, BlockState state,
                                  net.minecraft.world.entity.Entity source, List<ItemStack> spoils) {
        var contents = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        List<ItemStack> drops = Block.getDrops(state, level, pos, contents, source, ItemStack.EMPTY);
        if (!level.setBlock(pos, level.getFluidState(pos).createLegacyBlock(), Block.UPDATE_ALL)) return false;
        level.gameEvent(net.minecraft.world.level.gameevent.GameEvent.BLOCK_DESTROY, pos,
                net.minecraft.world.level.gameevent.GameEvent.Context.of(source, state));
        for (ItemStack drop : drops) {
            for (ItemStack pile : spoils) {
                if (drop.isEmpty()) break;
                if (!ItemStack.isSameItemSameComponents(pile, drop)) continue;
                int moved = Math.min(drop.getCount(), pile.getMaxStackSize() - pile.getCount());
                pile.grow(moved);
                drop.shrink(moved);
            }
            if (!drop.isEmpty()) spoils.add(drop);
        }
        return true;
    }

    /** What a blast dug up, thrown out of the crater. */
    private static void scatter(ServerLevel level, Vec3 center, List<ItemStack> spoils) {
        Vec3 from = center.add(0.0, 0.3, 0.0);
        for (ItemStack pile : spoils) {
            dev.halo3mc.combat.Litter.of(level).rubble(level, from, pile);
        }
    }

    /**
     * Gunfire impact: stones chip over several hits, glass and foliage shatter immediately.
     * Returns true when a block was removed.
     */
    public static boolean chip(ServerLevel level, BlockPos pos, float damage,
                               net.minecraft.world.entity.Entity source) {
        if (!(damage > 0) || !Float.isFinite(damage) || !mayChangeTerrain(level, source)
                || !accessible(level, pos, source)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || isIndestructible(level, pos, state)) return false;
        boolean soft = isSoft(level, pos, state);
        if (!HaloSettings.isFullDestruction() && !soft) return false;
        if (soft) return dev.halo3mc.combat.Litter.smash(level, pos, state, source);
        if (!HaloSettings.isFullDestruction()) return false;
        float hardness = Math.max(0.1f, state.getDestroySpeed(level, pos));
        if (hardness > CHIP_MAX_HARDNESS) return false;
        return ((LevelOwner) level).halo3mc$progress().advance(pos, state, damage / hardness, level.getGameTime())
                && dev.halo3mc.combat.Litter.smash(level, pos, state, source);
    }

    /** Whether something other than a player may break blocks here, by the world's rules and the mod's settings. */
    public static boolean allowed(ServerLevel level, net.minecraft.world.entity.Entity source) {
        return mayChangeTerrain(level, source);
    }

    private static boolean mayChangeTerrain(ServerLevel level, net.minecraft.world.entity.Entity source) {
        if (!HaloSettings.combatTerrain() || !dev.halo3mc.match.Matches.mayBreak(level)) return false;
        if (source != null && source.level() != level) return false;
        if (source instanceof net.minecraft.world.entity.player.Player player) {
            return !player.isSpectator() && player.getAbilities().mayBuild;
        }
        // An unresolved owner must not bypass the same world rule as a known mob.
        return level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING);
    }

    private static boolean accessible(ServerLevel level, BlockPos pos, net.minecraft.world.entity.Entity source) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && (source == null || level.mayInteract(source, pos) && source.mayInteract(level, pos));
    }
}
