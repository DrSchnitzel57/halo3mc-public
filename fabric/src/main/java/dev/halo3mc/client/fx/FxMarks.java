package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Mark;
import dev.halo3mc.client.fx.FxTags.Marks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

/** Bullet holes, scorch marks and blood: pictures wrapped over the faces of the blocks they land on. */
final class FxMarks {
    static final FxMarks INSTANCE = new FxMarks();
    private static final int MOST = 512;
    private static final float LONGEST = 120.0f;
    private static final double FARTHEST = 80.0;

    /** One picture on the world. Corners: x, y, z from {@code at}, u, v; four to a piece. */
    private static final class Placed {
        FxTags.Material material;
        Vec3 at;
        Direction face;
        float[] corners;
        final List<BlockPos> on = new ArrayList<>();
        final List<BlockState> made = new ArrayList<>();
        float life;
        float fade;
        float lived;
        int blockLight;
        int skyLight;
        float radius;
    }

    private final List<Placed> placed = new ArrayList<>();
    private int round;

    private FxMarks() {
    }

    void clear() {
        placed.clear();
    }

    /** Puts a set of marks where the spot's forward runs into the world. */
    void put(Marks marks, FxSpot spot, boolean down, float reach) {
        Level level = Minecraft.getInstance().level;
        if (level == null || FxWorld.beyond(spot.x, spot.y, spot.z)) {
            return;
        }
        Vector3f way = down ? new Vector3f(0.0f, -1.0f, 0.0f) : spot.turn.getColumn(2, new Vector3f()).negate();
        Vec3 from = new Vec3(spot.x - way.x * 0.25, spot.y - way.y * 0.25, spot.z - way.z * 0.25);
        Vec3 to = new Vec3(spot.x + way.x * reach, spot.y + way.y * reach, spot.z + way.z * reach);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.MISS || hit.isInside()) {
            return;
        }
        RandomSource dice = level.getRandom();
        float turn = (marks.flags & Marks.RANDOM_TURN) != 0 ? dice.nextFloat() * (float) (Math.PI * 2.0) : 0.0f;
        boolean flipU = (marks.flags & Marks.FLIP_U) != 0 && dice.nextBoolean();
        boolean flipV = (marks.flags & Marks.FLIP_V) != 0 && dice.nextBoolean();
        for (Mark mark : marks.marks) {
            Placed p = wrap(level, mark, hit, turn, flipU, flipV, dice, spot);
            if (p != null) {
                if (placed.size() >= MOST) {
                    placed.removeFirst();
                }
                placed.add(p);
            }
        }
    }

    private static float between(RandomSource dice, float low, float high) {
        return low + (high - low) * dice.nextFloat();
    }

    private static Placed wrap(Level level, Mark mark, BlockHitResult hit, float turn, boolean flipU, boolean flipV,
                               RandomSource dice, FxSpot spot) {
        float radius = between(dice, mark.sizeLow, mark.sizeHigh);
        if (radius <= 0.0f) {
            return null;
        }
        Direction face = hit.getDirection();
        Vec3 at = hit.getLocation();
        // Two directions along the face; the mark's own top follows the spot's up where it can.
        Vector3f normal = face.step();
        Vector3f up = spot.turn.getColumn(1, new Vector3f());
        up.sub(new Vector3f(normal).mul(up.dot(normal)));
        if (up.lengthSquared() < 1e-4f) {
            up.set(face.getAxis() == Direction.Axis.Y ? new Vector3f(0.0f, 0.0f, -1.0f) : new Vector3f(0.0f, 1.0f, 0.0f));
        }
        up.normalize();
        up.rotateAxis(turn, normal.x, normal.y, normal.z);
        Vector3f side = up.cross(normal, new Vector3f());
        Placed p = new Placed();
        p.material = mark.material;
        p.at = at;
        p.face = face;
        p.radius = radius;
        p.life = between(dice, mark.lifeLow, mark.lifeHigh);
        p.fade = Math.max(between(dice, mark.fadeLow, mark.fadeHigh), 0.25f);
        if (p.life <= 0.0f || p.life > LONGEST) {
            p.life = LONGEST;
        }
        int frame = dice.nextInt(mark.frames.length / 4) * 4;
        List<float[]> pieces = new ArrayList<>();
        double deep = Math.clamp(radius * 0.3, 0.02, 0.6);
        int r = (int) Math.ceil(radius * 1.42);
        BlockPos middle = BlockPos.containing(at.x - normal.x * 0.01, at.y - normal.y * 0.01, at.z - normal.z * 0.01);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int d = (int) Math.ceil(deep);
        int rx = face.getAxis() == Direction.Axis.X ? d : r;
        int ry = face.getAxis() == Direction.Axis.Y ? d : r;
        int rz = face.getAxis() == Direction.Axis.Z ? d : r;
        if ((long) (2 * rx + 1) * (2 * ry + 1) * (2 * rz + 1) > 2500) {
            return null;
        }
        for (int x = -rx; x <= rx; x++) {
            for (int y = -ry; y <= ry; y++) {
                for (int z = -rz; z <= rz; z++) {
                    pos.setWithOffset(middle, x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    var shape = state.getCollisionShape(level, pos);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    boolean any = false;
                    for (AABB box : shape.toAabbs()) {
                        double height = switch (face) {
                            case UP -> box.maxY;
                            case DOWN -> box.minY;
                            case SOUTH -> box.maxZ;
                            case NORTH -> box.minZ;
                            case EAST -> box.maxX;
                            case WEST -> box.minX;
                        };
                        if ((height == 0.0 || height == 1.0) && level.getBlockState(pos.relative(face)).isSolidRender()) {
                            continue;
                        }
                        any |= piece(pieces, box.move(pos), face, at, side, up, radius, deep, mark.frames, frame, flipU, flipV);
                    }
                    if (any) {
                        p.on.add(pos.immutable());
                        p.made.add(state);
                    }
                }
            }
        }
        if (pieces.isEmpty()) {
            return null;
        }
        p.corners = new float[pieces.size() * 20];
        for (int i = 0; i < pieces.size(); i++) {
            System.arraycopy(pieces.get(i), 0, p.corners, i * 20, 20);
        }
        light(level, p);
        return p;
    }

    private static void light(Level level, Placed p) {
        BlockPos out = BlockPos.containing(p.at.add(p.face.getUnitVec3().scale(0.1)));
        p.blockLight = level.getBrightness(LightLayer.BLOCK, out);
        p.skyLight = level.getBrightness(LightLayer.SKY, out);
    }

    /** Cuts the mark's square to one face of a box and adds what is left, in fours. */
    private static boolean piece(List<float[]> into, AABB box, Direction face, Vec3 at, Vector3f side, Vector3f up, float radius,
                                 double deep, float[] frames, int frame, boolean flipU, boolean flipV) {
        double plane;
        double low1;
        double high1;
        double low2;
        double high2;
        Direction.Axis axis = face.getAxis();
        boolean positive = face.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        switch (axis) {
            case X -> {
                plane = (positive ? box.maxX : box.minX) - at.x;
                low1 = box.minY - at.y;
                high1 = box.maxY - at.y;
                low2 = box.minZ - at.z;
                high2 = box.maxZ - at.z;
            }
            case Y -> {
                plane = (positive ? box.maxY : box.minY) - at.y;
                low1 = box.minX - at.x;
                high1 = box.maxX - at.x;
                low2 = box.minZ - at.z;
                high2 = box.maxZ - at.z;
            }
            default -> {
                plane = (positive ? box.maxZ : box.minZ) - at.z;
                low1 = box.minX - at.x;
                high1 = box.maxX - at.x;
                low2 = box.minY - at.y;
                high2 = box.maxY - at.y;
            }
        }
        if (Math.abs(plane) > deep) {
            return false;
        }
        // The square, as places along the two axes of the face.
        double[] shape = new double[32];
        double[] cut = new double[32];
        int n = 4;
        for (int i = 0; i < 4; i++) {
            float a = i == 0 || i == 3 ? -radius : radius;
            float b = i < 2 ? -radius : radius;
            float x = side.x * a + up.x * b;
            float y = side.y * a + up.y * b;
            float z = side.z * a + up.z * b;
            shape[i * 2] = axis == Direction.Axis.X ? y : x;
            shape[i * 2 + 1] = axis == Direction.Axis.Y ? z : axis == Direction.Axis.X ? z : y;
        }
        for (int edge = 0; edge < 4 && n > 0; edge++) {
            int which = edge / 2;
            double limit = edge == 0 ? low1 : edge == 1 ? high1 : edge == 2 ? low2 : high2;
            double sign = edge % 2 == 0 ? 1.0 : -1.0;
            int m = 0;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double di = (shape[i * 2 + which] - limit) * sign;
                double dj = (shape[j * 2 + which] - limit) * sign;
                if (di >= 0.0) {
                    cut[m * 2] = shape[i * 2];
                    cut[m * 2 + 1] = shape[i * 2 + 1];
                    m++;
                }
                if (di >= 0.0 != dj >= 0.0) {
                    double t = di / (di - dj);
                    cut[m * 2] = shape[i * 2] + (shape[j * 2] - shape[i * 2]) * t;
                    cut[m * 2 + 1] = shape[i * 2 + 1] + (shape[j * 2 + 1] - shape[i * 2 + 1]) * t;
                    m++;
                }
            }
            double[] swap = shape;
            shape = cut;
            cut = swap;
            n = m;
        }
        if (n < 3) {
            return false;
        }
        float[] flat = new float[n * 5];
        for (int i = 0; i < n; i++) {
            double c1 = shape[i * 2];
            double c2 = shape[i * 2 + 1];
            float x = (float) (axis == Direction.Axis.X ? plane : c1);
            float y = (float) (axis == Direction.Axis.Y ? plane : axis == Direction.Axis.X ? c1 : c2);
            float z = (float) (axis == Direction.Axis.Z ? plane : c2);
            float u = (x * side.x + y * side.y + z * side.z) / radius * 0.5f + 0.5f;
            float v = 0.5f - (x * up.x + y * up.y + z * up.z) / radius * 0.5f;
            u = flipU ? 1.0f - u : u;
            v = flipV ? 1.0f - v : v;
            flat[i * 5] = x;
            flat[i * 5 + 1] = y;
            flat[i * 5 + 2] = z;
            flat[i * 5 + 3] = frames[frame] + u * frames[frame + 2];
            flat[i * 5 + 4] = frames[frame + 1] + v * frames[frame + 3];
        }
        for (int i = 1; i + 1 < n; i += 2) {
            float[] four = new float[20];
            System.arraycopy(flat, 0, four, 0, 5);
            System.arraycopy(flat, i * 5, four, 5, 5);
            System.arraycopy(flat, (i + 1) * 5, four, 10, 5);
            System.arraycopy(flat, Math.min(i + 2, n - 1) * 5, four, 15, 5);
            into.add(four);
        }
        return true;
    }

    void update(float dt) {
        Level level = Minecraft.getInstance().level;
        int turn = round++ % 16;
        for (int i = placed.size() - 1; i >= 0; i--) {
            Placed p = placed.get(i);
            p.lived += dt;
            boolean gone = p.lived > p.life + p.fade;
            if (!gone && i % 16 == turn) {
                for (int k = 0; k < p.on.size() && !gone; k++) {
                    gone = level.getBlockState(p.on.get(k)) != p.made.get(k);
                }
                light(level, p);
            }
            if (gone) {
                placed.remove(i);
            }
        }
    }

    void gather(FxFrame frame) {
        for (Placed p : placed) {
            if (!p.material.ready()) {
                continue;
            }
            float x = (float) (p.at.x - frame.cameraX);
            float y = (float) (p.at.y - frame.cameraY);
            float z = (float) (p.at.z - frame.cameraZ);
            float ahead = x * frame.forward.x + y * frame.forward.y + z * frame.forward.z;
            if (ahead < -p.radius * 1.5f || x * x + y * y + z * z > FARTHEST * FARTHEST) {
                continue;
            }
            float shown = p.lived <= p.life ? 1.0f : 1.0f - (p.lived - p.life) / p.fade;
            float nx = p.face.getStepX();
            float ny = p.face.getStepY();
            float nz = p.face.getStepZ();
            // Every mark lies a hair above the one before, so they never flicker through each other.
            float lift = 0.004f + 0.0015f * (frame.batches.size() % 8);
            int first = frame.corners();
            for (int i = 0; i < p.corners.length; i += 5) {
                frame.corner(x + p.corners[i] + nx * lift, y + p.corners[i + 1] + ny * lift, z + p.corners[i + 2] + nz * lift,
                        p.corners[i + 3], p.corners[i + 4], 1.0f, 1.0f, 1.0f, shown, 0.0f, 0.0f, nx, ny, nz, p.blockLight, p.skyLight);
            }
            FxFrame.Batch batch = frame.add(p.material, ahead, false);
            batch.first = first;
            batch.count = frame.corners() - first;
            batch.layer = 0;
        }
    }
}
