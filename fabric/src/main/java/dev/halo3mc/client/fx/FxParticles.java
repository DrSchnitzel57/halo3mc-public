package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Emitter;
import dev.halo3mc.client.fx.FxTags.Look;
import dev.halo3mc.client.fx.FxTags.Material;
import dev.halo3mc.client.fx.FxTags.System;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/** The particles of one emitter at one place, moved and dressed the way Halo's own do it. */
final class FxParticles extends FxActor {
    private static final int X = 0;
    private static final int VX = 3;
    private static final int AGE = 6;
    private static final int LIFE = 7;
    private static final int RANDOM = 8;
    private static final int CORRELATION = 9;
    private static final int BORN = 13;
    private static final int TURN = 14;
    private static final int SPIN = 15;
    private static final int PICTURE = 16;
    private static final int AXIS = 17;
    private static final int STRIDE = 20;
    /** More than any of Halo's effects puts out at one place. */
    private static final int MOST = 1024;

    private static final float[] IN = new float[FxValue.INPUTS];
    private static final float[] TINT = new float[3];
    private static final float[] COLOUR = new float[3];
    private static final Vector3f V = new Vector3f();
    private static final Vector3f W = new Vector3f();
    private static final Vector3f POINT = new Vector3f();
    private static final Vector3f WAY = new Vector3f();
    private static final Vector3f SIDE = new Vector3f();
    private static final Vector3f LEAN = new Vector3f();
    private static final RandomSource DICE = RandomSource.createThreadLocalInstance();

    private final System def;
    private final Emitter emitter;
    private final Look look;
    private final boolean local;
    /** Ground-matched tint for the orbital Scarab impact snow plumes on non-snow biomes (null = unmodified). */
    private final float[] groundTint;
    private double originX;
    private double originY;
    private double originZ;
    private float[] p = new float[8 * STRIDE];
    private int count;
    private float due;
    private boolean opened;
    private float age;
    private float lod = 1.0f;

    FxParticles(FxPlaying owner, FxPlaying.Spot spot, System def, Emitter emitter, Look look) {
        super(owner, spot);
        this.def = def;
        this.emitter = emitter;
        this.look = look;
        local = def.local;
        originX = spot.now.x;
        originY = spot.now.y;
        originZ = spot.now.z;
        groundTint = scarabImpactTint(def, originX, originY, originZ);
    }

    /**
     * Halo 3's orbital Scarab drop effect comes from the snowy Covenant level. Keep white snow on snow/ice
     * ground and re-tint its snow plumes to dirt, sand, terracotta, stone, or ash to match other biomes.
     */
    private static float[] scarabImpactTint(System def, double x, double y, double z) {
        if (def.particle == null || !def.particle.path().startsWith("fx/cinematics/100pb_scarab_orbital/_particles/")
                || !def.particle.path().contains("snow")) {
            return null;
        }
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return new float[] {0.48f, 0.38f, 0.28f};
        }
        BlockPos base = BlockPos.containing(x, y, z);
        BlockState ground = null;
        for (int dy = 1; dy >= -4; dy--) {
            BlockState s = level.getBlockState(base.offset(0, dy, 0));
            if (!s.isAir() && s.getFluidState().isEmpty()) {
                ground = s;
                break;
            }
        }
        if (ground == null) {
            return new float[] {0.48f, 0.38f, 0.28f};
        }
        if (ground.is(net.minecraft.tags.BlockTags.SNOW) || ground.is(net.minecraft.tags.BlockTags.ICE)) {
            return null;
        }
        String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ground.getBlock()).getPath();
        if (id.contains("red_sand") || id.contains("terracotta")) {
            return new float[] {0.72f, 0.42f, 0.28f};
        }
        if (ground.is(net.minecraft.tags.BlockTags.SAND) || id.contains("sandstone")) {
            return new float[] {0.82f, 0.72f, 0.52f};
        }
        if (id.contains("netherrack") || id.contains("nylium") || id.contains("soul_") || id.contains("basalt") || id.contains("blackstone")) {
            return new float[] {0.38f, 0.26f, 0.23f};
        }
        if (ground.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || id.contains("stone") || id.contains("gravel")
                || id.contains("deepslate") || id.contains("andesite") || id.contains("diorite") || id.contains("granite")
                || id.contains("tuff") || id.contains("concrete")) {
            return new float[] {0.52f, 0.50f, 0.48f};
        }
        return new float[] {0.48f, 0.38f, 0.28f};
    }

    @Override
    void again() {
        opened = false;
    }

    @Override
    boolean lasts() {
        return false;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        this.age = age;
        inputs(IN, age);
        lod = def.detail(FxWorld.INSTANCE.distance(spot.now));
        IN[FxValue.LOD] = lod;
        move(dt);
        if (runs && lod > 0.0f) {
            emit(dt);
        } else if (!runs && (def.flags & System.DIES_WITH_EFFECT) != 0) {
            count = 0;
        }
        return runs || count > 0;
    }

    // ------------------------------------------------------------------ moving

    private void move(float dt) {
        if (count == 0) {
            return;
        }
        boolean physics = (emitter.moves & Emitter.PHYSICS) != 0;
        boolean collides = (emitter.moves & Emitter.COLLIDES) != 0 && !local;
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int at = i * STRIDE;
            float older = p[at + AGE] + dt / p[at + LIFE];
            if (older >= 1.0f) {
                end(at);
                continue;
            }
            p[at + AGE] = older;
            personal(at);
            float oldX = p[at + X];
            float oldY = p[at + X + 1];
            float oldZ = p[at + X + 2];
            p[at + X] = oldX + p[at + VX] * dt;
            p[at + X + 1] = oldY + p[at + VX + 1] * dt;
            p[at + X + 2] = oldZ + p[at + VX + 2] * dt;
            if (collides && !bounce(at, oldX, oldY, oldZ)) {
                end(at);
                continue;
            }
            if (emitter.pull != null) {
                emitter.pull.at(IN, V);
                p[at + VX] += V.x * dt;
                p[at + VX + 1] += V.y * dt;
                p[at + VX + 2] += V.z * dt;
            }
            if (physics) {
                float gravity = emitter.gravity.at(IN) * dt;
                if (gravity != 0.0f) {
                    if (local) {
                        spot.now.turn.transformTranspose(V.set(0.0f, -gravity, 0.0f));
                        p[at + VX] += V.x;
                        p[at + VX + 1] += V.y;
                        p[at + VX + 2] += V.z;
                    } else {
                        p[at + VX + 1] -= gravity;
                    }
                }
                float drag = 1.0f - Math.clamp(emitter.drag.at(IN) * dt, 0.0f, 1.0f);
                p[at + VX] *= drag;
                p[at + VX + 1] *= drag;
                p[at + VX + 2] *= drag;
                p[at + SPIN] *= 1.0f - Math.clamp(emitter.spinDrag.at(IN) * dt, 0.0f, 1.0f);
            }
            float turn = p[at + TURN] + p[at + SPIN] * dt;
            p[at + TURN] = turn - (float) Math.floor(turn);
            float picture = p[at + PICTURE] + look.rate.at(IN) * dt;
            p[at + PICTURE] = picture - (float) Math.floor(picture);
            if (kept != i) {
                java.lang.System.arraycopy(p, at, p, kept * STRIDE, STRIDE);
            }
            kept++;
        }
        count = kept;
    }

    /** Fills in the values that are this particle's own. */
    private void personal(int at) {
        IN[FxValue.AGE] = p[at + AGE];
        IN[FxValue.RANDOM] = p[at + RANDOM];
        IN[FxValue.CORRELATION] = p[at + CORRELATION];
        IN[FxValue.CORRELATION + 1] = p[at + CORRELATION + 1];
        IN[FxValue.CORRELATION + 2] = p[at + CORRELATION + 2];
        IN[FxValue.CORRELATION + 3] = p[at + CORRELATION + 3];
        IN[FxValue.BORN] = p[at + BORN];
        IN[FxValue.ROTATION] = p[at + TURN];
    }

    private void end(int at) {
        for (FxTags.Follow follow : look.follows) {
            if (follow.when() == 2) {
                follow(follow, at, 0.0f, 1.0f, 0.0f);
            }
        }
    }

    private void follow(FxTags.Follow follow, int at, float nx, float ny, float nz) {
        if (follow.skip() > 0.0f && DICE.nextFloat() < follow.skip()) {
            return;
        }
        double x = originX + p[at + X];
        double y = originY + p[at + X + 1];
        double z = originZ + p[at + X + 2];
        if (local) {
            spot.now.turn.transform(V.set(p[at + X], p[at + X + 1], p[at + X + 2]));
            x = spot.now.x + V.x;
            y = spot.now.y + V.y;
            z = spot.now.z + V.z;
        }
        float a = follow.a() == 20 ? 0.0f : Math.clamp(IN[follow.a()], 0.0f, 1.0f);
        float b = follow.b() == 20 ? 0.0f : Math.clamp(IN[follow.b()], 0.0f, 1.0f);
        FxWorld.INSTANCE.play(follow.ref(), new FxImpact(new Vec3(x, y, z), new Vec3(nx, ny, nz),
                new Vec3(p[at + VX], p[at + VX + 1], p[at + VX + 2]), a, b));
    }

    /** Stops a particle at the blocks it runs into. Returns false when that is the end of it. */
    private boolean bounce(int at, float oldX, float oldY, float oldZ) {
        double x = originX + p[at + X];
        double y = originY + p[at + X + 1];
        double z = originZ + p[at + X + 2];
        BlockGetter level = Minecraft.getInstance().level;
        if (level == null) {
            return true;
        }
        BlockPos pos = BlockPos.containing(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return true;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return true;
        }
        var hit = shape.clip(new Vec3(originX + oldX, originY + oldY, originZ + oldZ), new Vec3(x, y, z), pos);
        if (hit == null) {
            return true;
        }
        var normal = hit.getDirection();
        float nx = normal.getStepX();
        float ny = normal.getStepY();
        float nz = normal.getStepZ();
        float vx = p[at + VX];
        float vy = p[at + VX + 1];
        float vz = p[at + VX + 2];
        float into = vx * nx + vy * ny + vz * nz;
        float hard = -into;
        p[at + X] = (float) (hit.getLocation().x - originX) + nx * 0.01f;
        p[at + X + 1] = (float) (hit.getLocation().y - originY) + ny * 0.01f;
        p[at + X + 2] = (float) (hit.getLocation().z - originZ) + nz * 0.01f;
        if (into < 0.0f) {
            float bounce = emitter.bounce.at(IN);
            float rub = 1.0f - Math.clamp(emitter.rub.at(IN), 0.0f, 1.0f);
            if (hard * bounce < 0.35f) {
                bounce = 0.0f;
            }
            p[at + VX] = (vx - into * nx) * rub - into * bounce * nx;
            p[at + VX + 1] = (vy - into * ny) * rub - into * bounce * ny;
            p[at + VX + 2] = (vz - into * nz) * rub - into * bounce * nz;
            p[at + SPIN] *= rub;
        }
        if (hard > 0.5f) {
            for (FxTags.Follow follow : look.follows) {
                if (follow.when() == 1) {
                    follow(follow, at, nx, ny, nz);
                }
            }
        }
        if ((look.flags & 2) != 0) {
            return false;
        }
        return (look.flags & 1) == 0 || Math.abs(p[at + VX]) + Math.abs(p[at + VX + 1]) + Math.abs(p[at + VX + 2]) > 0.05f;
    }

    // ------------------------------------------------------------------ emitting

    private void emit(float dt) {
        IN[FxValue.AGE] = 0.0f;
        IN[FxValue.RANDOM] = DICE.nextFloat();
        IN[FxValue.BORN] = age;
        float most = emitter.most.at(IN);
        int limit = most <= 0.0f ? MOST : Math.min(MOST, Math.round(most));
        if (!opened) {
            opened = true;
            float start = emitter.count.at(IN);
            int n = (int) start + (DICE.nextFloat() < start - (int) start ? 1 : 0);
            for (int i = 0; i < n && count < limit; i++) {
                spawn(0.0f, 1.0f);
            }
        }
        float rate = emitter.rate.at(IN);
        if (rate <= 0.0f || owner.instant()) {
            return;
        }
        due += rate * dt;
        int n = (int) due;
        for (int i = 0; i < n && count < limit; i++) {
            float back = (due - 1.0f - i) / rate;
            spawn(Math.clamp(back, 0.0f, dt), dt <= 0.0f ? 1.0f : 1.0f - Math.clamp(back / dt, 0.0f, 1.0f));
        }
        due -= n;
    }

    /**
     * Lets one go.
     *
     * @param before how many seconds ago it left
     * @param along  how far between where the place was last frame and where it is now, 0 to 1
     */
    private void spawn(float before, float along) {
        if ((count + 1) * STRIDE > p.length) {
            p = Arrays.copyOf(p, p.length * 2);
        }
        int at = count * STRIDE;
        for (int i = 0; i < 5; i++) {
            p[at + RANDOM + i] = DICE.nextFloat();
        }
        p[at + AGE] = 0.0f;
        p[at + BORN] = age;
        p[at + TURN] = 0.0f;
        personal(at);
        IN[FxValue.AGE] = 0.0f;
        float life = emitter.life.at(IN);
        if (life <= 1e-4f) {
            return;
        }
        p[at + LIFE] = life;
        p[at + AGE] = Math.min(before / life, 0.999f);
        shape(emitter.radius.at(IN), emitter.angle.at(IN));
        float speed = emitter.speed.at(IN);
        V.set(WAY).mul(speed);
        if (emitter.way != null) {
            float t = emitter.way.at().at(IN);
            float yaw = emitter.way.yawA() + (emitter.way.yawB() - emitter.way.yawA()) * t;
            float pitch = emitter.way.pitchA() + (emitter.way.pitchB() - emitter.way.pitchA()) * t;
            POINT.rotateX(pitch).rotateY(yaw);
            V.rotateX(pitch).rotateY(yaw);
        }
        if (emitter.off != null) {
            POINT.add(emitter.off.at(IN, W));
        }
        if (!local) {
            FxSpot now = spot.now;
            FxSpot last = spot.last;
            now.turn.transform(POINT);
            now.turn.transform(V);
            double x = last.x + (now.x - last.x) * along;
            double y = last.y + (now.y - last.y) * along;
            double z = last.z + (now.z - last.z) * along;
            if ((def.flags & System.INHERITS_SPEED) != 0) {
                V.add(now.velocity);
            }
            if (count == 0) {
                originX = x;
                originY = y;
                originZ = z;
            }
            POINT.add((float) (x - originX), (float) (y - originY), (float) (z - originZ));
            POINT.add(V.x * before, V.y * before, V.z * before);
        }
        p[at + X] = POINT.x;
        p[at + X + 1] = POINT.y;
        p[at + X + 2] = POINT.z;
        p[at + VX] = V.x;
        p[at + VX + 1] = V.y;
        p[at + VX + 2] = V.z;
        p[at + TURN] = (look.looks & Look.SPIN_START) != 0 ? DICE.nextFloat() : 0.0f;
        p[at + SPIN] = emitter.spin.at(IN);
        p[at + PICTURE] = 0.0f;
        if (look.shapes != null) {
            axis(emitter.axisAngle.at(IN));
            p[at + AXIS] = W.x;
            p[at + AXIS + 1] = W.y;
            p[at + AXIS + 2] = W.z;
        }
        count++;
        for (FxTags.Follow follow : look.follows) {
            if (follow.when() == 0) {
                FxWorld.INSTANCE.play(follow.ref(), new FxOnParticle(this, p[at + RANDOM], p[at + CORRELATION]));
            }
        }
    }

    /** Where the particle leaves and which way, in the emitter's own axes: forward is away from +z. */
    private void shape(float radius, float angle) {
        float around = DICE.nextFloat() * (float) (Math.PI * 2.0);
        float c = (float) Math.cos(around);
        float s = (float) Math.sin(around);
        SIDE.set(c, s, 0.0f);
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        switch (emitter.shape) {
            case "disc" -> {
                // Outwards over the disc, lifted off it.
                POINT.set(SIDE).mul(radius);
                WAY.set(SIDE.x * cos, SIDE.y * cos, -sin);
            }
            case "globe", "implode" -> {
                float up = DICE.nextFloat() * 2.0f - 1.0f;
                float flat = (float) Math.sqrt(Math.max(0.0f, 1.0f - up * up));
                WAY.set(c * flat, s * flat, up);
                POINT.set(WAY).mul(radius);
                if (angle != 0.0f) {
                    lean(WAY, sin, cos);
                }
                if (emitter.shape.equals("implode")) {
                    WAY.negate();
                }
            }
            case "halo", "impact contour", "impact area" -> {
                // A crown: everything leaves outwards from where it stands on the ring.
                POINT.set(SIDE).mul(radius);
                WAY.set(SIDE.x * sin, SIDE.y * sin, -cos);
            }
            case "tube" -> {
                POINT.set(SIDE).mul(radius);
                around = DICE.nextFloat() * (float) (Math.PI * 2.0);
                WAY.set((float) Math.cos(around) * sin, (float) Math.sin(around) * sin, -cos);
            }
            case "line" -> {
                POINT.set((DICE.nextFloat() * 2.0f - 1.0f) * radius, 0.0f, 0.0f);
                WAY.set(SIDE.x * sin, SIDE.y * sin, -cos);
            }
            default -> {
                WAY.set(SIDE.x * sin, SIDE.y * sin, -cos);
                POINT.set(WAY).mul(radius);
            }
        }
    }

    /** Tilts a direction by an angle, any way round. */
    private static void lean(Vector3f way, float sin, float cos) {
        LEAN.set(DICE.nextFloat() - 0.5f, DICE.nextFloat() - 0.5f, DICE.nextFloat() - 0.5f);
        LEAN.cross(way);
        if (LEAN.lengthSquared() < 1e-6f) {
            return;
        }
        LEAN.normalize(sin);
        way.mul(cos).add(LEAN);
    }

    /** The axis a solid particle tumbles about, into {@code W}. */
    private void axis(float tilt) {
        switch (emitter.axis) {
            case 1 -> W.set(-1.0f, 0.0f, 0.0f);
            case 2 -> W.set(0.0f, 1.0f, 0.0f);
            default -> W.set(0.0f, 0.0f, -1.0f);
        }
        if (emitter.axisKind == 3) {
            W.set(DICE.nextFloat() - 0.5f, DICE.nextFloat() - 0.5f, DICE.nextFloat() - 0.5f);
            if (W.lengthSquared() < 1e-4f) {
                W.set(0.0f, 1.0f, 0.0f);
            }
        } else if (emitter.axisKind == 1 || emitter.axisKind == 2) {
            float by = emitter.axisKind == 2 ? (float) Math.PI * 0.5f : tilt * DICE.nextFloat();
            lean(W, (float) Math.sin(by), (float) Math.cos(by));
        }
        W.normalize();
    }

    // ------------------------------------------------------------------ showing

    @Override
    void gather(FxFrame frame) {
        Material material = look.material;
        if (count == 0 || (def.flags & System.HIDDEN) != 0 || !material.ready()) {
            return;
        }
        boolean hand = owner.host.inHand();
        if (def.view == 1 && !hand || def.view == 2 && hand) {
            return;
        }
        inputs(IN, age);
        IN[FxValue.LOD] = lod;
        FxSpot now = spot.now;
        float ox = (float) (originX - frame.cameraX);
        float oy = (float) (originY - frame.cameraY);
        float oz = (float) (originZ - frame.cameraZ);
        float px = (float) (now.x - frame.cameraX);
        float py = (float) (now.y - frame.cameraY);
        float pz = (float) (now.z - frame.cameraZ);
        boolean blur = (look.looks & Look.MOTION_BLUR) != 0 && look.blurAspect != 0.0f;
        int pictures = look.shapes == null ? look.frames.length / 4 : look.shapes.length;
        int light = now.blockLight * 16 + now.skyLight * 256;
        // Solid ones go out shape by shape.
        for (int shape = 0; shape < (look.shapes == null ? 1 : pictures); shape++) {
            int first = frame.records();
            double depth = 0.0;
            int shown = 0;
            for (int i = 0; i < count; i++) {
                int at = i * STRIDE;
                personal(at);
                float picture = pictures > 1 ? picture(at, pictures) : 0.0f;
                if (look.shapes != null && Math.floorMod((int) picture, pictures) != shape) {
                    continue;
                }
                float alpha = emitter.alpha.at(IN) * look.alpha.at(IN);
                float size = emitter.size.at(IN) * emitter.scale.at(IN);
                float bright = look.bright.at(IN);
                if ((look.looks & Look.BRIGHT_ALPHA) != 0) {
                    alpha *= bright;
                }
                if (alpha <= 0.0f || size <= 0.0f) {
                    continue;
                }
                float x = p[at + X];
                float y = p[at + X + 1];
                float z = p[at + X + 2];
                V.set(p[at + VX], p[at + VX + 1], p[at + VX + 2]);
                if (local) {
                    now.turn.transform(W.set(x, y, z));
                    now.turn.transform(V);
                    x = W.x + px;
                    y = W.y + py;
                    z = W.z + pz;
                } else {
                    x += ox;
                    y += oy;
                    z += oz;
                }
                emitter.tint.colour(IN, TINT);
                if (groundTint != null) {
                    TINT[0] *= groundTint[0];
                    TINT[1] *= groundTint[1];
                    TINT[2] *= groundTint[2];
                }
                look.colour.colour(IN, COLOUR);
                float aspect = look.aspect.at(IN);
                float speed = V.length();
                if (blur) {
                    aspect += speed * look.blurAspect / (30.0f * size);
                }
                float turn = p[at + TURN] + emitter.turn.at(IN);
                if ((look.looks & Look.STANDS_UP) != 0) {
                    turn += 0.25f;
                }
                int bits = light;
                if ((look.looks & Look.FLIP_U) != 0 && ((int) (256.0f * p[at + RANDOM]) & 1) != 0) {
                    bits |= 1;
                }
                if ((look.looks & Look.FLIP_V) != 0 && ((int) (256.0f * p[at + CORRELATION]) & 1) != 0) {
                    bits |= 2;
                }
                // The second axis: what a solid one tumbles about, or the place's own up and side.
                if (look.shapes != null) {
                    W.set(p[at + AXIS], p[at + AXIS + 1], p[at + AXIS + 2]);
                    if (local) {
                        now.turn.transform(W);
                    }
                } else if (look.faces == 6) {
                    now.turn.getColumn(1, V);
                } else if (look.faces == 7) {
                    now.turn.getColumn(2, V).negate();
                    now.turn.getColumn(0, W).negate();
                }
                if (V.lengthSquared() < 1e-8f) {
                    now.turn.getColumn(2, V).negate();
                }
                frame.record(x, y, z, size, V.x, V.y, V.z, aspect, clear(TINT[0] * COLOUR[0]) * bright,
                        clear(TINT[1] * COLOUR[1]) * bright, clear(TINT[2] * COLOUR[2]) * bright, alpha, turn,
                        Math.clamp(look.palette.at(IN), 0.0f, 0.9999f), Math.clamp(emitter.black.at(IN), 0.0f, 0.9999f), picture,
                        W.x, W.y, W.z, bits);
                depth += x * frame.forward.x + y * frame.forward.y + z * frame.forward.z;
                shown++;
            }
            if (shown == 0) {
                continue;
            }
            FxFrame.Batch batch = frame.add(material, (float) (depth / shown) - def.bias, hand);
            batch.look = look;
            batch.first = first;
            batch.count = shown;
            batch.shape = look.shapes == null ? -1 : shape;
            batch.nearRange = def.nearRange;
            batch.nearCutoff = def.nearCutoff;
            batch.scrollU = emitter.scrollU;
            batch.scrollV = emitter.scrollV;
        }
    }

    /** Which of its pictures or shapes a particle shows, with how far it is on to the next. */
    private float picture(int at, int pictures) {
        float way = p[at + PICTURE] + look.frame.at(IN);
        way -= (float) Math.floor(way);
        int spread = (look.plays & 1) != 0 ? pictures - 1 : pictures;
        float picture = spread * way;
        return (look.plays & 2) != 0 && ((int) (256.0f * p[at + CORRELATION + 1]) & 1) != 0 ? spread - picture : picture;
    }

    private static float clear(float v) {
        return Math.clamp(v, 0.0f, 1.0f);
    }

    /** Where the particle with these numbers is, for what it drags along. */
    boolean find(float random, float correlation, FxSpot out) {
        for (int i = 0; i < count; i++) {
            int at = i * STRIDE;
            if (p[at + RANDOM] == random && p[at + CORRELATION] == correlation) {
                V.set(p[at + VX], p[at + VX + 1], p[at + VX + 2]);
                W.set(p[at + X], p[at + X + 1], p[at + X + 2]);
                if (local) {
                    spot.now.turn.transform(V);
                    spot.now.turn.transform(W);
                    out.at(spot.now.x + W.x, spot.now.y + W.y, spot.now.z + W.z);
                } else {
                    out.at(originX + W.x, originY + W.y, originZ + W.z);
                }
                out.facing(V.x, V.y, V.z);
                out.velocity.set(V);
                out.blockLight = spot.now.blockLight;
                out.skyLight = spot.now.skyLight;
                return true;
            }
        }
        return false;
    }
}
