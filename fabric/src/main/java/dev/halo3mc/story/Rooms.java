package dev.halo3mc.story;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Halls, ways and stairs below the ground, thought out block by block; {@link Raise} then builds them. What is said later counts. */
final class Rooms {
    /** What something is made of, by where it is. */
    interface Stuff {
        BlockState at(int x, int y, int z);
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private final Map<Long, BlockState> all = new HashMap<>();
    private int lx = Integer.MAX_VALUE, ly = lx, lz = lx, hx = Integer.MIN_VALUE, hy = hx, hz = hx;

    BlockPos low() {
        return new BlockPos(lx, ly, lz);
    }

    BlockPos high() {
        return new BlockPos(hx, hy, hz);
    }

    BlockState at(int x, int y, int z) {
        return all.get(BlockPos.asLong(x, y, z));
    }

    Rooms set(int x, int y, int z, BlockState s) {
        all.put(BlockPos.asLong(x, y, z), s);
        lx = Math.min(lx, x);
        ly = Math.min(ly, y);
        lz = Math.min(lz, z);
        hx = Math.max(hx, x);
        hy = Math.max(hy, y);
        hz = Math.max(hz, z);
        return this;
    }

    Rooms set(int x, int y, int z, Block b) {
        return set(x, y, z, b.defaultBlockState());
    }

    /** All of a box. */
    Rooms fill(int x0, int y0, int z0, int x1, int y1, int z1, Stuff s) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    BlockState b = s.at(x, y, z);
                    if (b != null) {
                        set(x, y, z, b);
                    }
                }
            }
        }
        return this;
    }

    /** A hall: the air in it from corner to corner, and around that a floor, walls and a ceiling, where there is not air already. */
    Rooms hall(int x0, int y0, int z0, int x1, int y1, int z1, Stuff floor, Stuff wall, Stuff roof) {
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int y = y0 - 1; y <= y1 + 1; y++) {
                for (int z = z0 - 1; z <= z1 + 1; z++) {
                    boolean in = x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1;
                    if (in) {
                        set(x, y, z, AIR);
                    } else if (at(x, y, z) != AIR) {
                        set(x, y, z, (y < y0 ? floor : y > y1 ? roof : wall).at(x, y, z));
                    }
                }
            }
        }
        return this;
    }

    /** Stairs down from a place, so many steps of them, in a way of their own. @param wide to either side @param high above every step */
    Rooms down(int x, int y, int z, Direction way, int steps, int wide, int high, Block stair, Stuff wall) {
        Direction side = way.getClockWise();
        for (int i = 0; i < steps; i++) {
            int px = x + way.getStepX() * i, pz = z + way.getStepZ() * i, py = y - 1 - i;
            for (int w = -wide - 1; w <= wide + 1; w++) {
                int sx = px + side.getStepX() * w, sz = pz + side.getStepZ() * w;
                boolean edge = Math.abs(w) > wide;
                for (int up = -1; up <= high + 2; up++) {
                    if (edge || up == high + 2 || up < 0) {
                        if (at(sx, py + up, sz) != AIR) {
                            set(sx, py + up, sz, wall.at(sx, py + up, sz));
                        }
                    } else {
                        set(sx, py + up, sz, up == 0 ? stair.defaultBlockState().setValue(StairBlock.FACING, way.getOpposite()) : AIR);
                    }
                }
            }
        }
        return this;
    }

    /** Light without a lamp, so that one sees where one goes and nothing is born in the dark. */
    Rooms lights(int x0, int x1, int y, int z0, int z1, int step, int bright) {
        BlockState light = Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, bright);
        for (int x = x0; x <= x1; x += step) {
            for (int z = z0; z <= z1; z += step) {
                if (at(x, y, z) == AIR) {
                    set(x, y, z, light);
                }
            }
        }
        return this;
    }

    /** One of several, now and then another one, always the same at the same place. */
    static Stuff mix(Object... what) {
        BlockState[] s = new BlockState[what.length];
        for (int i = 0; i < s.length; i++) {
            s[i] = what[i] instanceof Block b ? b.defaultBlockState() : (BlockState) what[i];
        }
        return (x, y, z) -> {
            int h = x * 73428767 ^ y * 9122371 ^ z * 42331;
            return s[Math.floorMod(h >>> 4 ^ h >>> 13, s.length)];
        };
    }

    static Stuff of(Block b) {
        BlockState s = b.defaultBlockState();
        return (x, y, z) -> s;
    }

    static Stuff of(BlockState s) {
        return (x, y, z) -> s;
    }
}
