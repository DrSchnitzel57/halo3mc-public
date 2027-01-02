package dev.halo3mc.story;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** A road through the country, even enough for whatever has wheels: through a hill it is a cutting, and over water or a hollow a bridge. A piece of it a tick. */
final class Lane {
    private static final int HALF = 4, SOFT = 5, QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private final ServerLevel level;
    private final Vec3[] at, way;
    private final double[] high, even;
    private int known, next;

    /** @param from the first place, whose height it has, as the last one's */
    Lane(ServerLevel level, List<Vec3> through) {
        this.level = level;
        List<Vec3> all = new java.util.ArrayList<>(), ways = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < through.size(); i++) {
            Vec3 a = through.get(i), b = through.get(i + 1), d = b.subtract(a).multiply(1, 0, 1);
            int n = Math.max(1, (int) Math.round(d.length()));
            for (int k = 0; k < n; k++) {
                all.add(a.add(d.scale(k / (double) n)));
                ways.add(d.normalize());
            }
        }
        at = all.toArray(Vec3[]::new);
        way = ways.toArray(Vec3[]::new);
        // It bends, and has no corners.
        for (int round = 0; round < 3; round++) {
            smooth(at, 24);
        }
        for (int i = 0; i < at.length; i++) {
            Vec3 d = at[Math.min(at.length - 1, i + 1)].subtract(at[Math.max(0, i - 1)]).multiply(1, 0, 1);
            way[i] = d.lengthSqr() < 1.0e-6 ? way[i] : d.normalize();
        }
        high = new double[at.length];
        even = new double[at.length];
        high[0] = through.getFirst().y;
        high[at.length - 1] = through.getLast().y;
    }

    private static void smooth(Vec3[] p, int reach) {
        Vec3[] was = p.clone();
        for (int i = 1; i < p.length - 1; i++) {
            int r = Math.min(reach, Math.min(i, p.length - 1 - i));
            Vec3 sum = Vec3.ZERO;
            for (int k = -r; k <= r; k++) {
                sum = sum.add(was[i + k]);
            }
            p[i] = sum.scale(1.0 / (2 * r + 1));
        }
    }

    int length() {
        return at.length;
    }

    /** Somewhere along it, by blocks from where it begins. */
    Vec3 spot(double far) {
        int i = Math.clamp((long) far, 0, at.length - 1);
        return new Vec3(at[i].x, even[i], at[i].z);
    }

    Vec3 way(double far) {
        return way[Math.clamp((long) far, 0, at.length - 1)];
    }

    /** How far along it somebody is. */
    double along(Vec3 who) {
        int best = 0;
        double near = Double.MAX_VALUE;
        for (int i = 0; i < at.length; i += 3) {
            double d = at[i].subtract(who).horizontalDistanceSqr();
            if (d < near) {
                near = d;
                best = i;
            }
        }
        return best;
    }

    /** Knows how high it goes before anything of it is laid. @return whether it does */
    boolean knows() {
        for (int i = 0; i < 24 && known < at.length; i++, known++) {
            if (known > 0 && known < at.length - 1) {
                high[known] = Math.max(Scout.high(level, at[known].x, at[known].z), level.getSeaLevel() + 2);
            }
            if (known == at.length - 1) {
                double[] a = high.clone();
                for (int round = 0; round < 3; round++) {
                    double[] was = a.clone();
                    for (int k = 1; k < a.length - 1; k++) {
                        int r = Math.min(16, Math.min(k, a.length - 1 - k));
                        double sum = 0.0;
                        for (int j = -r; j <= r; j++) {
                            sum += was[k + j];
                        }
                        a[k] = sum / (2 * r + 1);
                    }
                }
                for (int k = 0; k < a.length; k++) {
                    even[k] = Math.round(a[k]);
                }
            }
        }
        return known >= at.length;
    }

    /** Goes on with it. @return whether all of it is laid */
    boolean done() {
        if (!knows()) {
            return false;
        }
        long until = System.nanoTime() + 5_000_000L;
        while (next < at.length && System.nanoTime() < until) {
            Vec3 p = at[next];
            int cx = (int) Math.floor(p.x) >> 4, cz = (int) Math.floor(p.z) >> 4;
            if (next % 16 == 0 || !Scout.there(level, cx - 1 << 4, cz - 1 << 4, (cx + 1 << 4) + 15, (cz + 1 << 4) + 15)) {
                for (int ahead = 0; ahead <= 96; ahead += 32) {
                    Vec3 q = at[Math.min(at.length - 1, next + ahead)];
                    level.getChunkSource().addTicketWithRadius(Finale.KEEP, new ChunkPos((int) Math.floor(q.x) >> 4, (int) Math.floor(q.z) >> 4), 2);
                }
            }
            if (!Scout.there(level, cx - 1 << 4, cz - 1 << 4, (cx + 1 << 4) + 15, (cz + 1 << 4) + 15)) {
                return false;
            }
            lay(next++);
        }
        return next >= at.length;
    }

    private void lay(int i) {
        Vec3 side = new Vec3(-way[i].z, 0.0, way[i].x);
        int y = (int) even[i];
        for (double a = -HALF - SOFT; a <= HALF + SOFT; a += 0.7) {
            int x = (int) Math.floor(at[i].x + side.x * a), z = (int) Math.floor(at[i].z + side.z * a), off = (int) Math.round(Math.abs(a));
            if (Site.made(level, x, z)) {
                continue; // the road goes around nobody's house, but it does not go through one either
            }
            int ground = floor(x, z);
            if (off <= HALF) {
                road(x, y, z, off, ground, i);
            } else {
                shoulder(x, y, z, off - HALF, ground);
            }
        }
    }

    /** The ground itself, without what grows on it. */
    private int floor(int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y - 1, z);
        while (p.getY() > level.getMinY() && (dev.halo3mc.frontier.SitePiece.grown(level.getBlockState(p)) || level.getBlockState(p).isAir() || !level.getFluidState(p).isEmpty())) {
            p.move(0, -1, 0);
        }
        return p.getY() + 1;
    }

    private void set(int x, int y, int z, BlockState s) {
        BlockPos p = new BlockPos(x, y, z);
        if (level.getBlockState(p) != s && level.getBlockEntity(p) == null) {
            level.setBlock(p, s, QUIET);
        }
    }

    private void clear(int x, int from, int z, int to) {
        for (int y = from; y <= to; y++) {
            if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                set(x, y, z, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private void road(int x, int y, int z, int off, int ground, int i) {
        int worn = Math.floorMod((x * 73428767 ^ z * 42331) >>> 5, 11);
        BlockState top = off == HALF ? Citadel.of("forerunner_dark_plate") : off == 0 && i % 12 < 5 ? Citadel.of("forerunner_metal") : worn < 3 ? Blocks.GRAVEL.defaultBlockState() : Citadel.of("forerunner_floor");
        set(x, y - 1, z, top);
        boolean bridge = ground < y - 7;
        for (int down = 2; down <= (bridge ? 2 : Math.max(3, y - ground + 1)); down++) {
            set(x, y - down, z, Citadel.of("forerunner_base_floor"));
        }
        if (bridge && i % 24 < 3 && off <= 2) {
            for (int v = y - 3; v >= ground - 1; v--) {
                set(x, v, z, Citadel.of("forerunner_dark_plate"));
            }
        }
        clear(x, y, z, Math.max(y + 7, Math.min(y + 34, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 1)));
    }

    /** It goes up or down to what the land does there. */
    private void shoulder(int x, int y, int z, int off, int ground) {
        int up = y + off, down = y - off;
        if (ground > up) {
            BlockState grass = level.getBlockState(new BlockPos(x, ground - 1, z));
            clear(x, up, z, Math.max(ground, Math.min(up + 34, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 1)));
            if (up - 1 > y - 1) {
                set(x, up - 1, z, grass);
            }
        } else if (ground < down && ground >= y - 7) {
            BlockState grass = level.getBlockState(new BlockPos(x, ground - 1, z));
            for (int v = ground; v < down; v++) {
                set(x, v, z, v == down - 1 ? grass : Blocks.DIRT.defaultBlockState());
            }
        }
    }
}
