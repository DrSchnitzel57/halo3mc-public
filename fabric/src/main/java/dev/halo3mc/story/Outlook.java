package dev.halo3mc.story;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * What one sees from the rooms of the {@link Wreck} through the way out: the land that really lies there, as it is just now. Halo's rooms are a level
 * of their own, and without this the way would end at a wall, or at nothing.
 */
final class Outlook {
    /** How far one sees, how wide that is where the way ends and at most, and how much wider with each block. */
    private static final int FAR = 104, BEGINS = 8, MOST = 84;
    private static final double WIDER = 1.4;
    /** How far below the sill there can be land, and how far above it. */
    private static final int BELOW = 40, ABOVE = 26;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;
    /** Nanoseconds it may take of each tick. */
    private static final long EACH_TICK = 4_000_000L;

    private final ServerLevel land, rooms;
    private final Vec3 sill, out, right;
    /** Where the way ends there, and how much lower everything is. */
    private final int x0, z0, lower;
    private final BlockPos.MutableBlockPos there = new BlockPos.MutableBlockPos(), here = new BlockPos.MutableBlockPos();
    private int ahead = 1, aside;

    private static Outlook on;

    /** @param mouth the first block beyond the floor of the way, which goes towards smaller x */
    private Outlook(ServerLevel land, ServerLevel rooms, Wreck wreck, BlockPos mouth) {
        this.land = land;
        this.rooms = rooms;
        sill = wreck.sill();
        out = Vec3.directionFromRotation(0.0f, wreck.yaw());
        right = new Vec3(-out.z, 0.0, out.x);
        x0 = mouth.getX() + 1;
        z0 = mouth.getZ();
        lower = (int) Math.floor(sill.y) - 1 - mouth.getY();
        aside = -wide(ahead);
    }

    /** Brings it up to date, a little at a time. */
    static void look(ServerLevel rooms, Wreck wreck, BlockPos mouth) {
        if (on == null) {
            on = new Outlook(rooms.getServer().overworld(), rooms, wreck, mouth);
        }
    }

    static void tick() {
        if (on != null && on.done()) {
            on = null;
        }
    }

    static void forget() {
        on = null;
    }

    private static int wide(int ahead) {
        return Math.min(BEGINS + (int) (ahead * WIDER), MOST);
    }

    private boolean done() {
        long until = System.nanoTime() + EACH_TICK;
        while (System.nanoTime() < until) {
            column();
            if (++aside > wide(ahead)) {
                if (++ahead > FAR) {
                    return true;
                }
                aside = -wide(ahead);
            }
        }
        return false;
    }

    /** The land is not always turned as the rooms are: each column here is the one there that lies nearest. */
    private int top(int ahead, int aside, Heightmap.Types of) {
        int x = (int) Math.floor(sill.x + out.x * ahead + right.x * aside), z = (int) Math.floor(sill.z + out.z * ahead + right.z * aside);
        there.set(x, 0, z);
        return land.getChunk(x >> 4, z >> 4).getHeight(of, x & 15, z & 15) + 1;
    }

    private void column() {
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < 5; i++) { // what is under the leaves is seen, too
            lowest = Math.min(lowest, top(ahead + (i == 1 ? 1 : i == 2 ? -1 : 0), aside + (i == 3 ? 1 : i == 4 ? -1 : 0), Heightmap.Types.MOTION_BLOCKING_NO_LEAVES));
        }
        int top = top(ahead, aside, Heightmap.Types.WORLD_SURFACE), middle = (int) Math.floor(sill.y);
        here.set(x0 - ahead, 0, z0 - aside);
        rooms.getChunkAt(here);
        for (int y = Math.max(middle - BELOW, Math.min(lowest, top) - 2); y <= middle + ABOVE; y++) {
            here.setY(y - lower);
            BlockState put = y < top ? land.getBlockState(there.setY(y)) : Blocks.AIR.defaultBlockState();
            if (put.hasBlockEntity()) {
                put = Blocks.AIR.defaultBlockState(); // whoever finds a chest here finds it twice
            }
            if (rooms.getBlockState(here) != put) {
                rooms.setBlock(here, put, QUIET);
            }
        }
    }
}
