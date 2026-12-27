package dev.halo3mc.physics.loose;

import com.github.stephengold.joltjni.BatchBodyInterface;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.StaticCompoundShapeSettings;
import com.github.stephengold.joltjni.Vec3;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.arena.TerrainBodies;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Minecraft's blocks as something to fall on: every slab, stair and fence as it is, in cells of 8 blocks
 * that are made when something comes near, looked at again now and then and thrown away later.
 */
final class Ground {
    private static final int SIZE = 8;
    private static final int LOOKS_AGAIN = 10;
    private static final int KEEPS = 200;

    private static final class Cell {
        int body = -1;
        long print;
        int looked;
        int used;
    }

    private final BatchBodyInterface bodies;
    private final int layer;
    private final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private final BlockState[] states = new BlockState[SIZE * SIZE * SIZE];
    /** What of a level is no box: slopes, and Halo's own maps. */
    private TerrainBodies faces;
    private int ticked = -1;

    Ground(BatchBodyInterface bodies, int layer) {
        this.bodies = bodies;
        this.layer = layer;
    }

    /** @return whether something under the box has changed since the last look */
    boolean near(BlockGetter level, AABB box, int now) {
        boolean changed = false;
        Terrain terrain = level instanceof Level l ? Terrain.known(l) : null;
        if (terrain != null) {
            if (faces == null || faces.terrain() != terrain) {
                if (faces != null) {
                    faces.clear();
                }
                faces = new TerrainBodies(terrain, bodies, layer, 0.8f, 0.25f, true);
            }
            if (ticked != now) {
                ticked = now;
                changed = faces.tick();
            }
            changed |= faces.near(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        }
        int x1 = Math.floorDiv((int) Math.floor(box.maxX), SIZE);
        int y1 = Math.floorDiv((int) Math.floor(box.maxY), SIZE);
        int z1 = Math.floorDiv((int) Math.floor(box.maxZ), SIZE);
        for (int y = Math.floorDiv((int) Math.floor(box.minY), SIZE); y <= y1; y++) {
            for (int z = Math.floorDiv((int) Math.floor(box.minZ), SIZE); z <= z1; z++) {
                for (int x = Math.floorDiv((int) Math.floor(box.minX), SIZE); x <= x1; x++) {
                    long key = BlockPos.asLong(x, y, z);
                    Cell cell = cells.get(key);
                    if (cell == null) {
                        cells.put(key, cell = new Cell());
                        cell.looked = now - LOOKS_AGAIN - 1;
                    }
                    cell.used = now;
                    if (now - cell.looked > LOOKS_AGAIN) {
                        boolean first = cell.print == 0L;
                        cell.looked = now;
                        changed |= look(level, cell, x, y, z) && !first;
                    }
                }
            }
        }
        return changed;
    }

    private boolean look(BlockGetter level, Cell cell, int cx, int cy, int cz) {
        long print = 7L;
        int i = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++) {
                    BlockState s = level.getBlockState(at.set(cx * SIZE + x, cy * SIZE + y, cz * SIZE + z));
                    states[i++] = s;
                    print = print * 1_000_003L + System.identityHashCode(s);
                }
            }
        }
        if (print == cell.print) {
            return false;
        }
        cell.print = print == 0L ? 1L : print;
        remove(cell);
        List<float[]> boxes = boxes(level, cx, cy, cz);
        if (boxes.isEmpty()) {
            return true;
        }
        ShapeRefC shape;
        if (boxes.size() == 1) {
            float[] b = boxes.getFirst();
            shape = BodyPlan.made(new com.github.stephengold.joltjni.RotatedTranslatedShapeSettings(middle(b), Quat.sIdentity(), box(b)));
        } else {
            StaticCompoundShapeSettings all = new StaticCompoundShapeSettings();
            for (float[] b : boxes) {
                all.addShape(middle(b), Quat.sIdentity(), box(b));
            }
            shape = BodyPlan.made(all);
        }
        try (BodyCreationSettings made = new BodyCreationSettings(shape, new RVec3(cx * SIZE, cy * SIZE, cz * SIZE), Quat.sIdentity(),
                EMotionType.Static, layer)) {
            made.setFriction(0.8f);
            made.setRestitution(0.25f);
            cell.body = bodies.createAndAddBody(made, EActivation.DontActivate);
        }
        return true;
    }

    private static Vec3 middle(float[] b) {
        return new Vec3((b[0] + b[3]) * 0.5f, (b[1] + b[4]) * 0.5f, (b[2] + b[5]) * 0.5f);
    }

    private static ShapeRefC box(float[] b) {
        float x = Math.max(0.01f, (b[3] - b[0]) * 0.5f);
        float y = Math.max(0.01f, (b[4] - b[1]) * 0.5f);
        float z = Math.max(0.01f, (b[5] - b[2]) * 0.5f);
        return BodyPlan.made(new BoxShapeSettings(x, y, z, Math.min(0.02f, Math.min(x, Math.min(y, z)) * 0.5f)));
    }

    /** Whole blocks joined to as few boxes as possible, the others as they are. */
    private List<float[]> boxes(BlockGetter level, int cx, int cy, int cz) {
        List<float[]> out = new ArrayList<>();
        boolean[] whole = new boolean[states.length];
        int i = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++, i++) {
                    BlockState s = states[i];
                    if (s.isAir() || s.getBlock() instanceof HaloBlock && !HaloBlock.form(s).boxy) {
                        continue;
                    }
                    VoxelShape shape = s.getCollisionShape(level, at.set(cx * SIZE + x, cy * SIZE + y, cz * SIZE + z));
                    if (shape.isEmpty()) {
                        continue;
                    }
                    if (net.minecraft.world.level.block.Block.isShapeFullBlock(shape)) {
                        whole[i] = true;
                        continue;
                    }
                    for (AABB b : shape.toAabbs()) {
                        out.add(new float[] {(float) (x + b.minX), (float) (y + b.minY), (float) (z + b.minZ), (float) (x + b.maxX),
                                (float) (y + b.maxY), (float) (z + b.maxZ)});
                    }
                }
            }
        }
        for (int y = 0; y < SIZE; y++) {
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++) {
                    if (!whole[index(x, y, z)]) {
                        continue;
                    }
                    int x1 = x + 1;
                    while (x1 < SIZE && whole[index(x1, y, z)]) {
                        x1++;
                    }
                    int z1 = z + 1;
                    while (z1 < SIZE && filled(whole, x, x1, y, y + 1, z1, z1 + 1)) {
                        z1++;
                    }
                    int y1 = y + 1;
                    while (y1 < SIZE && filled(whole, x, x1, y1, y1 + 1, z, z1)) {
                        y1++;
                    }
                    for (int b = y; b < y1; b++) {
                        for (int c = z; c < z1; c++) {
                            java.util.Arrays.fill(whole, index(x, b, c), index(x, b, c) + x1 - x, false);
                        }
                    }
                    out.add(new float[] {x, y, z, x1, y1, z1});
                }
            }
        }
        return out;
    }

    private static int index(int x, int y, int z) {
        return (y * SIZE + z) * SIZE + x;
    }

    private static boolean filled(boolean[] whole, int x0, int x1, int y0, int y1, int z0, int z1) {
        for (int y = y0; y < y1; y++) {
            for (int z = z0; z < z1; z++) {
                for (int x = x0; x < x1; x++) {
                    if (!whole[index(x, y, z)]) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void remove(Cell cell) {
        if (cell.body >= 0) {
            bodies.removeBody(cell.body);
            bodies.destroyBody(cell.body);
            cell.body = -1;
        }
    }

    /** Lets go of what nothing has been near for a while. */
    void tidy(int now) {
        cells.values().removeIf(c -> {
            boolean old = now - c.used > KEEPS;
            if (old) {
                remove(c);
            }
            return old;
        });
    }

    int count() {
        return cells.size();
    }
}
