package dev.halo3mc.story;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Looks for even, dry ground where nobody has been yet, by asking what the world will be made like. It takes its time, somewhere else. */
final class Scout {
    private Scout() {
    }

    /**
     * @param from   from where; @param yaw which way at best
     * @param round  degrees it may be off that to either side
     * @param least  blocks from there; @param most the same
     * @param reach  blocks around the middle that have to be even
     * @return the middle, on the ground; the least bad there is
     */
    static CompletableFuture<BlockPos> looks(ServerLevel level, Vec3 from, float yaw, float round, int least, int most, int reach) {
        return CompletableFuture.supplyAsync(() -> search(level, from, yaw, round, least, most, reach), net.minecraft.util.Util.backgroundExecutor());
    }

    /** The same for a hill that looks down on what is about it, and is even enough on its top. */
    static CompletableFuture<BlockPos> climbs(ServerLevel level, Vec3 from, float yaw, float round, int least, int most, int reach) {
        return CompletableFuture.supplyAsync(() -> {
            BlockPos best = null;
            double worst = Double.MAX_VALUE;
            int sea = level.getChunkSource().getGenerator().getSeaLevel();
            for (int i = 0; i < 150; i++) {
                double turn = (i % 2 == 0 ? 1 : -1) * (i / 10) / 15.0 * round, far = least + (most - least) * (i % 10) / 9.0, a = Math.toRadians(yaw + turn);
                int x = Mth.floor(from.x - Math.sin(a) * far), z = Mth.floor(from.z + Math.cos(a) * far), here = high(level, x, z);
                // Up from there, as long as it goes up.
                for (boolean up = true; up && from.subtract(x, from.y, z).horizontalDistance() > least * 0.8; ) {
                    up = false;
                    int sx = x, sz = z;
                    for (int k = 0; k < 8; k++) {
                        int nx = sx + Mth.floor(Math.cos(k * Math.PI / 4.0) * 14.0), nz = sz + Mth.floor(Math.sin(k * Math.PI / 4.0) * 14.0), h = high(level, nx, nz);
                        if (h > here + 1) {
                            here = h;
                            x = nx;
                            z = nz;
                            up = true;
                        }
                    }
                }
                int low = here, top = here, wet = here <= sea ? 1 : 0;
                double about = 0.0;
                for (int k = 0; k < 8; k++) {
                    double b = k * Math.PI / 4.0;
                    int h = high(level, x + Math.cos(b) * reach, z + Math.sin(b) * reach), down = high(level, x + Math.cos(b) * 90.0, z + Math.sin(b) * 90.0);
                    low = Math.min(low, h);
                    top = Math.max(top, h);
                    wet += h <= sea ? 1 : 0;
                    about += Math.max(down, sea) / 8.0;
                }
                double over = here - about, off = Math.max(0, top - low - 7) * 1.5 - Math.clamp(over, -20.0, 34.0) * 1.5 + (over < 8.0 ? 20.0 : 0.0) + wet * 20.0 + Math.abs(turn) * 0.04;
                if (off < worst) {
                    worst = off;
                    best = new BlockPos(x, here, z);
                }
            }
            return best;
        }, net.minecraft.util.Util.backgroundExecutor());
    }

    /** An edge with a deep drop before it: where somebody stands on it, and as the last number which way he looks down. */
    static CompletableFuture<Stand> edge(ServerLevel level, Vec3 from, float yaw, float round, int least, int most) {
        return CompletableFuture.supplyAsync(() -> {
            Stand best = null;
            double worst = Double.MAX_VALUE;
            int sea = level.getChunkSource().getGenerator().getSeaLevel();
            for (int i = 0; i < 260 && worst > 2.0; i++) {
                double turn = (i % 2 == 0 ? 1 : -1) * (i / 13) / 20.0 * round, far = least + (most - least) * (i % 13) / 12.0, a = Math.toRadians(yaw + turn);
                double x = from.x - Math.sin(a) * far, z = from.z + Math.cos(a) * far;
                int here = high(level, x, z);
                if (here <= sea + 3) {
                    continue;
                }
                for (int k = 0; k < 8; k++) {
                    double b = k * Math.PI / 4.0, dx = Math.cos(b), dz = Math.sin(b);
                    if (here - high(level, x + dx * 14.0, z + dz * 14.0) < 9) {
                        continue;
                    }
                    // To the very edge, and then see how deep it is and how even it is behind.
                    double ex = x, ez = z;
                    int top = here;
                    for (int s = 1; s < 14; s++) {
                        int h = high(level, x + dx * s, z + dz * s);
                        if (top - h > 3) {
                            break;
                        }
                        ex = x + dx * s;
                        ez = z + dz * s;
                        top = h;
                    }
                    int deep = top - high(level, ex + dx * 9.0, ez + dz * 9.0), rough = 0;
                    for (int s = 3; s <= 15; s += 4) {
                        for (int w = -6; w <= 6; w += 6) {
                            rough += Math.abs(high(level, ex - dx * s - dz * w, ez - dz * s + dx * w) - top);
                        }
                    }
                    double off = Math.max(0, 20 - deep) * 2.0 + rough * 0.5 + Math.abs(turn) * 0.03;
                    if (off < worst) {
                        worst = off;
                        best = new Stand(new Vec3(Math.floor(ex) + 0.5, top, Math.floor(ez) + 0.5), (float) Math.toDegrees(Math.atan2(-dx, dz)));
                    }
                }
            }
            return best;
        }, net.minecraft.util.Util.backgroundExecutor());
    }

    /** How high the ground was there when the world was new, whatever has been built or grown on it. */
    static int high(ServerLevel level, double x, double z) {
        var chunks = level.getChunkSource();
        return 1 + chunks.getGenerator().getFirstOccupiedHeight(Mth.floor(x), Mth.floor(z), Heightmap.Types.WORLD_SURFACE_WG, level, chunks.randomState());
    }

    /** Whether all of a piece of land is there. The game's own question for it says yes as soon as somebody has asked for the land, and whoever believes that waits for it with everybody else. */
    static boolean there(ServerLevel level, int lowX, int lowZ, int highX, int highZ) {
        for (int x = lowX >> 4; x <= highX >> 4; x++) {
            for (int z = lowZ >> 4; z <= highZ >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Where a scene is put down, and which way it looks. */
    record Stand(Vec3 at, float yaw) {
        /** A place of the scene in the world. */
        Vec3 in(double x, double z) {
            double turn = Math.toRadians(180.0 - yaw), cos = Math.cos(turn), sin = Math.sin(turn);
            return at.add(x * cos + z * sin, 0.0, z * cos - x * sin);
        }
    }

    /**
     * The evenest place near a spot for a scene, in land that is there already.
     *
     * @param low  the corner of the room it needs, to the right and behind, as the scene counts; @param high the other one
     */
    static Stand stands(ServerLevel level, Vec3 near, double reach, Vec3 low, Vec3 high) {
        Stand best = null;
        double worst = Double.MAX_VALUE;
        var random = level.getRandom();
        for (int i = 0; i < 260 && worst > 2.0; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = reach * Math.sqrt(random.nextDouble());
            double x = near.x + Math.cos(a) * far, z = near.z + Math.sin(a) * far;
            float yaw = random.nextInt(24) * 15.0f;
            double turn = Math.toRadians(180.0 - yaw), cos = Math.cos(turn), sin = Math.sin(turn);
            double least = Double.MAX_VALUE, most = -Double.MAX_VALUE, sum = 0.0, squares = 0.0, here = 0.0;
            int n = 0;
            boolean there = true;
            for (double lx = low.x; lx <= high.x && there; lx += 4.0) {
                for (double lz = low.z; lz <= high.z && there; lz += 4.0) {
                    int wx = Mth.floor(x + lx * cos + lz * sin), wz = Mth.floor(z - lx * sin + lz * cos);
                    there = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4) != null;
                    if (there) {
                        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz);
                        there = level.getFluidState(new BlockPos(wx, h - 1, wz)).isEmpty() && !Site.made(level, wx, wz);
                        least = Math.min(least, h);
                        most = Math.max(most, h);
                        sum += h;
                        squares += (double) h * h;
                        n++;
                    }
                }
            }
            if (!there || n == 0) {
                continue;
            }
            int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
            double mean = sum / n, off = Math.sqrt(Math.max(0.0, squares / n - mean * mean)) * 2.0 + (most - least) * 0.3 + Math.abs(h - mean) * 0.5;
            if (off >= worst) {
                continue;
            }
            net.minecraft.world.phys.AABB room = net.minecraft.world.phys.AABB.ofSize(new Vec3(x, h + 3.0, z), 12.0, 7.0, 12.0);
            if (!level.getEntitiesOfClass(dev.halo3mc.arena.HaloProp.class, room, p -> dev.halo3mc.physics.hull.Hulls.hasHull(p.what())).isEmpty()) {
                off += 4.0;
            }
            if (off < worst) {
                worst = off;
                best = new Stand(new Vec3(x, h, z), yaw);
            }
        }
        return best;
    }

    /** Takes away the grass and the flowers that would stand before the camera; a Pelican leaves none of it standing anyway. */
    static void mows(ServerLevel level, Stand stand, Vec3 low, Vec3 high) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (double lx = low.x; lx <= high.x; lx += 0.5) {
            for (double lz = low.z; lz <= high.z; lz += 0.5) {
                Vec3 p = stand.in(lx, lz);
                int x = Mth.floor(p.x), z = Mth.floor(p.z), top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                for (int y = top - 1; y > top - 6; y--) {
                    var s = level.getBlockState(at.set(x, y, z));
                    if (s.isAir()) {
                        continue;
                    }
                    if (!dev.halo3mc.frontier.SitePiece.grown(s) || s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.LEAVES) || !s.getCollisionShape(level, at).isEmpty()) {
                        break;
                    }
                    level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
                }
            }
        }
    }

    /** High ground some way off, from which one looks down on a place. */
    static Stand over(ServerLevel level, Vec3 what, double least, double most) {
        return over(level, what, least, most, null);
    }

    /** @param side only on that side of it, or null for wherever it is highest */
    static Stand over(ServerLevel level, Vec3 what, double least, double most, Vec3 side) {
        Stand best = null;
        double high = -Double.MAX_VALUE;
        for (int i = 0; i < 120; i++) {
            double a = i * 2.399963, far = least + (most - least) * (i % 7) / 6.0, x = what.x + Math.cos(a) * far, z = what.z + Math.sin(a) * far;
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null || side != null && Math.cos(a) * side.x + Math.sin(a) * side.z < 0.45) {
                continue;
            }
            int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (!level.getFluidState(new BlockPos(bx, h - 1, bz)).isEmpty() || level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) > h + 1) {
                continue;
            }
            // Nothing right before him that is higher than he is.
            Vec3 way = what.subtract(x, 0.0, z).multiply(1, 0, 1).normalize();
            double over = 0.0;
            for (int d = 3; d < 24; d += 3) {
                over = Math.max(over, level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x + way.x * d), Mth.floor(z + way.z * d)) - h);
            }
            // And some room around him that is as high as where he stands: whoever is there with him must not stand in a hole.
            double rough = 0.0;
            for (int lx = -5; lx <= 5; lx += 5) {
                for (int lz = -8; lz <= 8; lz += 4) {
                    rough += Math.min(Math.abs(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x - way.z * lx + way.x * lz), Mth.floor(z + way.x * lx + way.z * lz)) - h), 6);
                }
            }
            double good = h - over * 3.0 - rough * 0.9;
            if (good <= high) {
                continue;
            }
            Vec3 eye = new Vec3(x, h + 2.8, z);
            for (double up : new double[] {4.0, 16.0}) {
                var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, what.add(0.0, up, 0.0), net.minecraft.world.level.ClipContext.Block.VISUAL,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
                good -= hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS && hit.getLocation().distanceTo(what) > 22.0 ? 30.0 : 0.0;
            }
            if (good > high) {
                high = good;
                best = new Stand(new Vec3(x, h, z), (float) Math.toDegrees(Math.atan2(-way.x, way.z)));
            }
        }
        return best;
    }

    private static BlockPos search(ServerLevel level, Vec3 from, float yaw, float round, int least, int most, int reach) {
        var chunks = level.getChunkSource();
        int sea = chunks.getGenerator().getSeaLevel();
        BlockPos best = null;
        double worst = Double.MAX_VALUE;
        int[] high = new int[25];
        for (int i = 0; i < 90 && worst > 4.0; i++) {
            // To both sides in turn, farther and farther off.
            double turn = (i % 2 == 0 ? 1 : -1) * (i / 6) / 15.0 * round, far = least + (most - least) * (i % 6) / 5.0, a = Math.toRadians(yaw + turn);
            int x = Mth.floor(from.x - Math.sin(a) * far), z = Mth.floor(from.z + Math.cos(a) * far);
            int wet = 0;
            for (int k = 0; k < 25; k++) {
                int px = x + (k % 5 - 2) * reach / 2, pz = z + (k / 5 - 2) * reach / 2;
                high[k] = 1 + chunks.getGenerator().getFirstOccupiedHeight(px, pz, Heightmap.Types.WORLD_SURFACE_WG, level, chunks.randomState());
                wet += high[k] <= sea ? 1 : 0;
            }
            Arrays.sort(high);
            double off = high[22] - high[2] + wet * 12.0 + Math.abs(turn) * 0.03;
            if (off >= worst) {
                continue;
            }
            // One wants to get there on wheels.
            for (int k = 1; k < 14; k++) {
                int px = Mth.floor(from.x + (x - from.x) * k / 14.0), pz = Mth.floor(from.z + (z - from.z) * k / 14.0);
                off += chunks.getGenerator().getFirstOccupiedHeight(px, pz, Heightmap.Types.WORLD_SURFACE_WG, level, chunks.randomState()) + 1 <= sea ? 1.6 : 0.0;
            }
            if (off < worst) {
                worst = off;
                best = new BlockPos(x, high[12], z);
            }
        }
        return best;
    }
}
