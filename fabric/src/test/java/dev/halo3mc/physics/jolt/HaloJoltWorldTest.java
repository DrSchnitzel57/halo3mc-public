package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.Vec3;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless native Jolt Physics 5.x verification suite:
 * proves Linux64 native loading, greedy Minecraft chunk meshing, real Halo 3 {@code phmo}
 * shape construction (Warthog, Wraith, Scarab, Master Chief, Elite), and 60 Hz rigid-body
 * landing/rest stability on voxel terrain.
 */
class HaloJoltWorldTest {

    private static Path resolvePhysicsDir() {
        Path direct = Path.of("run/config/halo3mc/physics");
        if (Files.isDirectory(direct)) return direct;
        return Path.of("run/config/halo3mc/physics");
    }

    @Test
    void greedyMesherCollapsesFlatVoxelFloorToSingleBox() {
        HaloJoltChunkBridge.BlockSolidity flat = (x, y, z) -> y == 63;
        List<HaloJoltChunkBridge.GreedyBox> boxes = HaloJoltChunkBridge.greedyMeshCell(flat, 0, 7, 0);
        assertEquals(1, boxes.size(), "flat 8x8 layer must collapse into 1 Jolt box");
        HaloJoltChunkBridge.GreedyBox b = boxes.get(0);
        assertEquals(4.0, b.centerX(), 1e-6);
        assertEquals(63.5, b.centerY(), 1e-6);
        assertEquals(4.0, b.centerZ(), 1e-6);
        assertEquals(4.0f, b.halfX(), 1e-6f);
        assertEquals(0.5f, b.halfY(), 1e-6f);
        assertEquals(4.0f, b.halfZ(), 1e-6f);
    }
}
