package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Flare;
import dev.halo3mc.client.fx.FxTags.Ray;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

/** The glare of a bright point in the lens. It fades as something moves in front of the point: the shader looks how much of it is in sight. */
final class FxFlare extends FxActor {
    private static final int UNHIDDEN = 1 << 1;
    private static final int FIRST_PERSON = 1 << 2;
    private static final int THIRD_PERSON = 1 << 3;
    private static final float[] IN = new float[FxValue.INPUTS];
    private static final float[] COLOUR = new float[3];
    private static final Vector3f V = new Vector3f();

    private final Flare def;
    private float seen;
    private boolean open;
    private int look;
    private float lived;
    private float age;
    private boolean runs;

    FxFlare(FxPlaying owner, FxPlaying.Spot spot, Flare def) {
        super(owner, spot);
        this.def = def;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        this.age = age;
        this.runs = runs;
        lived += dt;
        if (!runs) {
            return false;
        }
        boolean first = look == 0;
        if (look++ % 3 == 0) {
            open = (def.flags & UNHIDDEN) != 0 || owner.host.inHand() || open();
        }
        seen = first ? (open ? 1.0f : 0.0f) : seen + Math.clamp((open ? 1.0f : 0.0f) - seen, -dt * 8.0f, dt * 8.0f);
        return true;
    }

    private boolean open() {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            return true;
        }
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        Vec3 at = new Vec3(spot.now.x, spot.now.y, spot.now.z);
        Vec3 way = at.subtract(eye);
        double far = way.length();
        if (far < 0.05 || far > 400.0) {
            return far < 1.0;
        }
        // Its own block may surround it, so the look stops just short.
        Vec3 to = eye.add(way.scale(Math.max(0.0, far - 0.4) / far));
        return mc.level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
                CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }

    private static float curve(int kind, float t) {
        t = Math.clamp(t, 0.0f, 1.0f);
        return switch (kind) {
            case 1 -> t * t;
            case 2 -> t * t * t * t;
            case 3 -> (float) Math.sqrt(t);
            case 4 -> (float) Math.sqrt(Math.sqrt(t));
            case 5 -> 0.5f - 0.5f * (float) Math.cos(Math.PI * t);
            case 6 -> 0.0f;
            case 7 -> 1.0f;
            default -> t;
        };
    }

    @Override
    void gather(FxFrame frame) {
        boolean hand = owner.host.inHand();
        if (!runs || seen <= 0.0f || (def.flags & FIRST_PERSON) != 0 && !hand || (def.flags & THIRD_PERSON) != 0 && hand) {
            return;
        }
        FxSpot now = spot.now;
        float x = (float) (now.x - frame.cameraX);
        float y = (float) (now.y - frame.cameraY);
        float z = (float) (now.z - frame.cameraZ);
        float ahead = x * frame.forward.x + y * frame.forward.y + z * frame.forward.z;
        float far = (float) Math.sqrt(x * x + y * y + z * z);
        if (ahead < 0.05f || far < 0.05f) {
            return;
        }
        float bright = seen;
        if (def.cutoff > 0.0f) {
            now.turn.getColumn(2, V);
            float angle = (float) Math.acos(Math.clamp((V.x * x + V.y * y + V.z * z) / far, -1.0f, 1.0f));
            bright *= 1.0f - (angle <= def.falloff ? 0.0f
                    : curve(def.curve, (angle - def.falloff) / Math.max(def.cutoff - def.falloff, 1e-3f)));
        }
        if (def.near1 > def.near0) {
            bright *= Math.clamp((far - def.near0) / (def.near1 - def.near0), 0.0f, 1.0f);
        }
        if (def.far1 > def.far0) {
            bright *= 1.0f - Math.clamp((far - def.far0) / (def.far1 - def.far0), 0.0f, 1.0f);
        }
        inputs(IN, age);
        float r = 1.0f;
        float g = 1.0f;
        float b = 1.0f;
        IN[FxValue.AGE] = lived - (float) Math.floor(lived);
        if (def.time != null) {
            bright *= def.time.at(IN);
        }
        IN[FxValue.AGE] = age;
        if (def.age != null) {
            bright *= def.age.at(IN);
        }
        IN[FxValue.AGE] = owner.a;
        if (def.with != null) {
            bright *= def.with.at(IN);
        } else if (def.age == null) {
            bright *= owner.a;
        }
        if (def.ageColour != null || def.withColour != null) {
            IN[FxValue.AGE] = def.ageColour != null ? age : owner.a;
            (def.ageColour != null ? def.ageColour : def.withColour).colour(IN, COLOUR);
            r = COLOUR[0];
            g = COLOUR[1];
            b = COLOUR[2];
        }
        if (bright <= 0.002f) {
            return;
        }
        IN[FxValue.AGE] = seen;
        for (Ray ray : def.rays) {
            if (!ray.map().ready()) {
                continue;
            }
            float shine = ray.bright().at(IN) * bright;
            float radius = ray.radius().at(IN);
            if ((ray.flags() & 2) != 0) {
                radius *= far / 10.0f;
            }
            if (shine <= 0.002f || radius <= 0.0f) {
                continue;
            }
            // Along the line from the point through the middle of the picture.
            float k = ray.along();
            float cx = x + (frame.forward.x * ahead - x) * k;
            float cy = y + (frame.forward.y * ahead - y) * k;
            float cz = z + (frame.forward.z * ahead - z) * k;
            float turn = ray.turn();
            if ((ray.flags() & 1) != 0) {
                turn += (float) Math.atan2(x * frame.up.x + y * frame.up.y + z * frame.up.z,
                        x * frame.right.x + y * frame.right.y + z * frame.right.z);
            }
            float s = (float) Math.sin(turn);
            float c = (float) Math.cos(turn);
            float w = radius * ray.wide().at(IN);
            float h = radius * ray.high().at(IN);
            float ax = (frame.right.x * c + frame.up.x * s) * w;
            float ay = (frame.right.y * c + frame.up.y * s) * w;
            float az = (frame.right.z * c + frame.up.z * s) * w;
            float bx = (frame.up.x * c - frame.right.x * s) * h;
            float by = (frame.up.y * c - frame.right.y * s) * h;
            float bz = (frame.up.z * c - frame.right.z * s) * h;
            Vector3f own = ray.colour();
            boolean plain = (ray.flags() & 16) != 0;
            float cr = own.x * (plain ? 1.0f : r);
            float cg = own.y * (plain ? 1.0f : g);
            float cb = own.z * (plain ? 1.0f : b);
            int first = frame.corners();
            V.set(hand ? 0.0f : x, hand ? 0.0f : y, hand ? 0.0f : z);
            corner(frame, cx - ax - bx, cy - ay - by, cz - az - bz, 0.0f, 1.0f, cr, cg, cb, shine, ray, V, radius);
            corner(frame, cx + ax - bx, cy + ay - by, cz + az - bz, 1.0f, 1.0f, cr, cg, cb, shine, ray, V, radius);
            corner(frame, cx + ax + bx, cy + ay + by, cz + az + bz, 1.0f, 0.0f, cr, cg, cb, shine, ray, V, radius);
            corner(frame, cx - ax + bx, cy - ay + by, cz - az + bz, 0.0f, 0.0f, cr, cg, cb, shine, ray, V, radius);
            FxFrame.Batch batch = frame.add(FxTags.Material.flare(ray.map()), 0.0f, hand);
            batch.first = first;
            batch.count = 4;
            batch.layer = 4;
            batch.through = true;
        }
    }

    private static void corner(FxFrame frame, float x, float y, float z, float u, float v, float r, float g, float b, float shine,
                               Ray ray, Vector3f from, float large) {
        frame.corner(x, y, z, u, v, r, g, b, shine, ray.modulation(), ray.tintPower(), from.x, from.y, from.z, large, 15.0f);
    }
}
