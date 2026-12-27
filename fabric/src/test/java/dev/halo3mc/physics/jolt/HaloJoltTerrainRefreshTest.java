package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.Quat;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Terrain under an active Halo body must follow block edits, and must be cheap to (re)build. */
class HaloJoltTerrainRefreshTest {

    private static final class Blocks implements HaloJoltChunkBridge.BlockSolidity {
        final Set<Long> removed = new HashSet<>();
        final AtomicLong reads = new AtomicLong();
        int floorTop = 63;

        void remove(int x, int y, int z) {
            removed.add(key(x, y, z));
        }

        private static long key(int x, int y, int z) {
            return ((long) x & 0x1FFFFF) << 42 | ((long) y & 0x1FFFFF) << 21 | ((long) z & 0x1FFFFF);
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            reads.incrementAndGet();
            return y <= floorTop && !removed.contains(key(x, y, z));
        }
    }

    private static void touch(HaloJoltChunkBridge bridge, Blocks blocks, long tick) {
        bridge.ensureRegion(blocks, tick, -12, 57, -12, 12, 71, 12);
    }

    @Test
    void cellTouchedEveryTickStillNoticesMissedEdits() {
        try (HaloJoltWorld world = new HaloJoltWorld()) {
            HaloJoltChunkBridge bridge = new HaloJoltChunkBridge(world);
            Blocks blocks = new Blocks();
            touch(bridge, blocks, 0);
            int before = bridge.totalStaticBoxCount();
            blocks.floorTop = 40; // everything under the vehicle is gone, and nobody told the bridge
            for (long t = 1; t <= 420; t++) {
                touch(bridge, blocks, t);
            }
            assertTrue(before > 0);
            assertEquals(0, bridge.totalStaticBoxCount(), "a cell in constant use kept stale terrain");
        }
    }

    @Test
    void editOnCellBorderAlsoRefreshesTheNeighbour() {
        try (HaloJoltWorld world = new HaloJoltWorld()) {
            HaloJoltChunkBridge bridge = new HaloJoltChunkBridge(world);
            Blocks blocks = new Blocks();
            // A one-block step up at x = 0. Its ramp belongs to cell x>=0 but stands on the floor at x = -1.
            HaloJoltChunkBridge.BlockSolidity step = (x, y, z) -> (y == 64 && x >= 0) || blocks.isSolid(x, y, z);
            bridge.ensureRegion(step, 0, 0, 64, 0, 7, 71, 7);
            int withRamp = bridge.totalStaticBoxCount();
            for (int z = -4; z < 12; z++) {
                for (int y = 62; y <= 63; y++) { // a vehicle still climbs two blocks of natural ground, but not three
                    blocks.remove(-1, y, z);
                    bridge.invalidateBlock(-1, y, z);
                }
            }
            bridge.ensureRegion(step, 1, 0, 64, 0, 7, 71, 7);
            assertEquals(withRamp - 1, bridge.totalStaticBoxCount(), "the ramp must go when its floor is dug out");
        }
    }

    @Test
    void sleepingBodyFallsWhenItsGroundIsDugOut() {
        try (HaloJoltWorld world = new HaloJoltWorld()) {
            HaloJoltChunkBridge bridge = new HaloJoltChunkBridge(world);
            Blocks blocks = new Blocks();
            touch(bridge, blocks, 0);
            int id = world.addDynamicBody(new BoxShapeSettings(1f, 0.5f, 1f).create().get(),
                    0.5, 64.6, 0.5, Quat.sIdentity(), HaloJoltWorld.LAYER_VEHICLE, 1000f, 0.05f, 0.05f, 0.7f, 0f);
            for (int i = 0; i < 60; i++) world.stepMinecraftTick();
            world.bodies().deactivateBody(id); // parked vehicles sleep
            double parked = world.getPosition(id).yy();
            for (int x = -4; x < 6; x++) {
                for (int z = -4; z < 6; z++) {
                    for (int y = 57; y <= 63; y++) {
                        blocks.remove(x, y, z);
                        bridge.invalidateBlock(x, y, z);
                    }
                }
            }
            for (long t = 1; t <= 20; t++) {
                touch(bridge, blocks, t);
                world.stepMinecraftTick();
            }
            assertTrue(world.getPosition(id).yy() < parked - 1.0,
                    "body stayed asleep in mid-air at y=" + world.getPosition(id).yy());
        }
    }

    @Test
    void buildingTerrainReadsEachBlockAboutOnce() {
        try (HaloJoltWorld world = new HaloJoltWorld()) {
            HaloJoltChunkBridge bridge = new HaloJoltChunkBridge(world);
            Blocks blocks = new Blocks();
            touch(bridge, blocks, 0);
            long perCell = blocks.reads.get() / Math.max(1, bridge.loadedCellCount());
            System.out.println("[terrain] cells=" + bridge.loadedCellCount() + " reads/cell=" + perCell);
            // Once each: its own 8 x 8 x 8, two more to every side and as far up and down as a hillside can go on.
            assertTrue(perCell <= 12 * 20 * 12, "reads per 8x8x8 cell: " + perCell);
        }
    }
}
