package dev.halo3mc.story;

import dev.halo3mc.frontier.SitePiece;
import dev.halo3mc.physics.jolt.HaloJoltChunkBridge;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Where a scene of the story takes place, and whether it may change blocks there: only on ground nobody built on.
 *
 * @param yaw  which way the scene looks from its anchor
 * @param free whether blocks may be changed; if not, the scene goes without what it would have built
 */
record Site(float yaw, boolean free) {
    /** Blocks around what is built that have to be nobody's too. */
    private static final int MARGIN = 3;
    private static final float[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};

    /** What a scene builds: how far before the anchor, how far to every side, and how high. */
    private record Plot(int ahead, int around, int high) {
    }

    private static final Map<String, Plot> PLOTS = Map.of(
            "fob_drop", new Plot(24, 7, 6),
            "spire_meeting", new Plot(15, 2, 14),
            "cartographer_secret", new Plot(15, 2, 14),
            "vault_breach", new Plot(15, 5, 6),
            "citadel_two_scarabs", new Plot(36, 13, 15),
            "draft_void_gate", new Plot(14, 3, 6));

    /** The way it was asked for if that is free and can be seen, or else the nearest that is. Where nothing can be seen well, what can be seen best. */
    static Site find(ServerLevel level, String scene, Vec3 anchor, float yaw) {
        Plot plot = PLOTS.get(scene);
        if (plot == null) {
            return new Site(yaw, true);
        }
        Site best = null;
        int least = Integer.MAX_VALUE;
        for (float turn : TURNS) {
            Vec3 middle = anchor.add(Vec3.directionFromRotation(0.0f, yaw + turn).scale(plot.ahead));
            if (nobodys(level, BlockPos.containing(middle), plot.around + MARGIN, plot.high)) {
                int hidden = hidden(level, scene, anchor, yaw + turn, plot);
                if (hidden < least) {
                    least = hidden;
                    best = new Site(yaw + turn, true);
                }
                if (hidden == 0) {
                    break;
                }
            }
        }
        return best == null ? new Site(yaw, false) : best;
    }

    /** From how many places on the camera's way something is between it and what it looks at: a tree, a hill. */
    private static int hidden(ServerLevel level, String scene, Vec3 anchor, float yaw, Plot plot) {
        CutsceneSpec.Definition def = CutsceneSpec.get(scene);
        if (def == null) {
            return 0;
        }
        Vec3 ahead = Vec3.directionFromRotation(0.0f, yaw), aside = new Vec3(-ahead.z, 0.0, ahead.x);
        Vec3 middle = anchor.add(ahead.scale(plot.ahead));
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(middle.x), (int) Math.floor(middle.z));
        Vec3 who = new Vec3(middle.x, ground + 3.2, middle.z).subtract(ahead.scale(3.5));
        int hidden = 0;
        for (CutsceneSpec.Shot shot : def.shots()) {
            for (double t = 0.0; t <= 1.0; t += 0.25) {
                Vec3 from = shot.from().lerp(shot.to(), t);
                Vec3 eye = anchor.add(aside.scale(from.x)).add(0.0, from.y, 0.0).add(ahead.scale(from.z));
                if (level.clip(new ClipContext(eye, who, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() != HitResult.Type.MISS) {
                    hidden++;
                }
            }
        }
        return hidden;
    }

    /** Whether everything from the floor up is as the world made it. Unknown blocks count as built. */
    static boolean nobodys(ServerLevel level, BlockPos middle, int around, int high) {
        if (!Scout.there(level, middle.getX() - around, middle.getZ() - around, middle.getX() + around, middle.getZ() + around)) {
            return false;
        }
        int floor = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, middle.getX(), middle.getZ()) - 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = -around; x <= around; x++) {
            for (int z = -around; z <= around; z++) {
                for (int y = floor - 1; y <= floor + high; y++) {
                    BlockState state = level.getBlockState(at.set(middle.getX() + x, y, middle.getZ() + z));
                    if (state.hasBlockEntity() || !wild(state)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static final Map<net.minecraft.world.level.block.Block, Boolean> ORES = new java.util.concurrent.ConcurrentHashMap<>();

    /** What the world has in its ground besides soil and stone. */
    private static boolean ore(net.minecraft.world.level.block.Block block) {
        String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getPath();
        return name.endsWith("_ore") || java.util.Set.of("calcite", "dripstone_block", "pointed_dripstone", "magma_block", "obsidian", "mud", "moss_block", "pale_moss_block", "infested_stone", "amethyst_block",
                "budding_amethyst", "smooth_basalt", "raw_iron_block", "raw_copper_block", "bedrock", "deepslate", "tuff", "granite", "diorite", "andesite", "mossy_cobblestone").contains(name);
    }

    /** Whether somebody has put something there: then nobody digs, fills or cuts there. Looks at what stands on the ground, and a little into it. */
    static boolean made(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top, solid = 0; y > level.getMinY() && solid < 3; y--) {
            BlockState state = level.getBlockState(at.set(x, y, z));
            if (state.hasBlockEntity() && !state.is(Blocks.BEE_NEST) || !wild(state) && !ORES.computeIfAbsent(state.getBlock(), Site::ore)) {
                return true;
            }
            solid += SitePiece.grown(state) || state.liquid() ? 0 : 1;
        }
        return false;
    }

    /** The same for all of a place, looked at here and there. @param step blocks between two looks */
    static boolean made(ServerLevel level, net.minecraft.world.phys.Vec3 middle, int reach, int step) {
        for (int x = -reach; x <= reach; x += step) {
            for (int z = -reach; z <= reach; z += step) {
                int wx = (int) Math.floor(middle.x) + x, wz = (int) Math.floor(middle.z) + z;
                if (level.getChunkSource().getChunkNow(wx >> 4, wz >> 4) != null && made(level, wx, wz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean wild(BlockState state) {
        return state.isAir() || state.liquid() || HaloJoltChunkBridge.natural(state) || SitePiece.grown(state) && !put(state);
    }

    /** Things without a body that somebody put there, which would pass for a plant. */
    private static boolean put(BlockState state) {
        return state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH) || state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.LEVER)
                || state.is(BlockTags.RAILS) || state.is(BlockTags.CROPS) || state.is(BlockTags.BUTTONS) || state.is(BlockTags.PRESSURE_PLATES)
                || state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.PORTALS);
    }
}
