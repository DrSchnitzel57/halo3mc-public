package dev.halo3mc.story;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Fit the existing hangar to a hillside without replacing any terrain. */
record LandingBay(Vec3 feet, float yaw) {
    // Converted trench_frigate, hangar05. Continuous side deck beside the three open shaft pits.
    // Local feet (86, -60.98, -12), sill at X 110.34, collision ends at X 113.84.
    static final Vec3 PIVOT = new Vec3(-86, 60.98, 12);

    static LandingBay find(ServerLevel level, BlockPos spawn) {
        LandingBay best = null;
        int least = Integer.MAX_VALUE;
        // Cache overlapping footprints. A column is sampled once for the whole landing search.
        int[][] heights = new int[209][209];
        for (Direction out : Direction.Plane.HORIZONTAL) {
            Direction right = out.getClockWise();
            for (int along = -16; along <= 16; along += 8) {
                for (int side = -16; side <= 16; side += 8) {
                    BlockPos start = spawn.relative(out, along).relative(right, side);
                    BlockPos end = start.relative(out, 29);
                    if (!level.getWorldBorder().isWithinBounds(start) || !level.getWorldBorder().isWithinBounds(end)
                            || !level.isLoaded(end)) continue;
                    int exit = level.getHeight(Heightmap.Types.WORLD_SURFACE, end.getX(), end.getZ());
                    if (exit <= level.getMinY()) continue;
                    int high = exit;
                    // Hangar mesh spans X 5.49..110.34 and Z +/-21.34 in ship space.
                    int cost = Math.abs(along) + Math.abs(side);
                    outer: for (int f = -81; f <= 29; f++) {
                        int x = start.getX() + f * out.getStepX();
                        int z = start.getZ() + f * out.getStepZ();
                        for (int w = -10; w <= 34; w++) {
                            int px = x + w * right.getStepX(), pz = z + w * right.getStepZ();
                            int[] row = heights[px - spawn.getX() + 104];
                            int col = pz - spawn.getZ() + 104;
                            if (row[col] == 0) {
                                row[col] = level.getHeight(Heightmap.Types.WORLD_SURFACE, px, pz) - level.getMinY() + 1;
                            }
                            high = Math.max(high, row[col] + level.getMinY() - 1);
                            if (cost + 40 * (high - exit) >= least) break outer;
                        }
                    }
                    cost += 40 * (high - exit);
                    if (cost >= least || high + 25 >= level.getMaxY()) continue;
                    least = cost;
                    best = new LandingBay(new Vec3(start.getX() + 0.5, high + 0.25, start.getZ() + 0.5), out.toYRot());
                }
            }
        }
        return best;
    }

    void board(ServerPlayer player) {
        player.teleportTo(player.level(), feet.x, feet.y + 0.08, feet.z, Set.of(), yaw, 0, true);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
    }
}
