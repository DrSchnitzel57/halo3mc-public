package dev.halo3mc.client.loose;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.entity.HaloCorpse;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.physics.loose.BodyPlan;
import dev.halo3mc.physics.loose.LooseWorld;
import dev.halo3mc.physics.loose.Ragdoll;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Somebody dead, from the blow that killed him to the last twitch: he goes through the start of Bungie's
 * death motion and then falls the rest of the way by himself, from the pose and the speed he had.
 */
public final class Fallen {
    /** Everybody who was drawn alive lately, by entity id, for his body to take over from. */
    static Map<Integer, HaloActor> LAST = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, HaloActor> eldest) {
            return size() > 256;
        }
    };
    private static final float FASTEST = 9.0f;
    private static final float SPINS = 14.0f;

    private final Loose loose;
    public final HaloActor actor;
    private final HaloMotions.Motion falls;
    private final float limpAt;
    private final Vector3f thrown;
    private final Vector3f struck;
    private final float size;
    private final BodyPlan plan;
    private final float raised;
    private Ragdoll ragdoll;
    private boolean lost;
    private double began = Double.NaN;
    private Matrix4f[] before;
    private Vec3 beforeAt;
    private double beforeTime;
    /** Where his model stands while he still goes through his motion. */
    private Vec3 stands;

    /** Remembers somebody while he lives. */
    public static void saw(int id, HaloActor actor) {
        LAST.put(id, actor);
    }

    Fallen(Loose loose, HaloCorpse corpse) {
        this.loose = loose;
        HaloActor was = LAST.get(corpse.whose());
        String model = corpse.model();
        actor = was != null ? was : HaloActor.of(model);
        thrown = new Vector3f(corpse.thrown());
        struck = new Vector3f(corpse.struck());
        size = corpse.size();
        Arms.Body made = Arms.get().body(model);
        raised = made == null ? 0.0f : made.raised;
        HaloModels.Entry entry = HaloModels.entry(model);
        plan = entry == null || entry.object() == null ? null : BodyPlan.get(entry.object().physics);
        if (actor == null) {
            falls = null;
            limpAt = 0.0f;
            return;
        }
        HaloBody body = actor.body;
        falls = corpse.falls().isEmpty() ? null : body.graph.named(corpse.falls());
        limpAt = HaloCorpse.limp(falls);
        if (was == null) {
            body.aimYaw = corpse.getYRot();
        }
        boolean rode = body.seat != null;
        stands = rode && was != null && was.drawnFrom != null ? was.drawnFrom : null;
        actor.lets();
        body.vx = body.vy = body.vz = 0.0;
        body.ground = true;
        if (falls != null) {
            body.seat = null;
            body.release();
            body.mode = "combat";
            body.perform(falls, "dies", 0.06f);
        }
    }

    /**
     * Brings the pose up to this picture.
     *
     * @param at  where the spot is now
     * @param now this picture's time in seconds
     * @return where the model stands
     */
    public Vec3 pose(Vec3 at, double now) {
        loose.picture();
        if (ragdoll != null) {
            ragdoll.leans(at.x, at.z);
            Vec3 middle = trunk(at);
            // The model is drawn from where it lies, so that it is lit and seen by that place.
            actor.body.laid = true;
            ragdoll.pose(actor.body.bones, middle.x, middle.y + raised * size, middle.z);
            return middle;
        }
        if (Double.isNaN(began)) {
            began = now;
        }
        Vec3 here = stands != null ? stands : at;
        if (falls != null || !actor.body.placed()) {
            Matrix4f[] bones = actor.body.bones;
            if (actor.body.placed()) {
                before = new Matrix4f[bones.length];
                for (int i = 0; i < bones.length; i++) {
                    before[i] = new Matrix4f(bones[i]);
                }
                beforeAt = here;
                beforeTime = now;
            }
            actor.body.update(now);
        }
        if (!lost && now - began >= limpAt) {
            letGo(here, now);
        }
        return here;
    }

    private void letGo(Vec3 here, double now) {
        LooseWorld world = loose.world();
        lost = true;
        if (world == null || plan == null || plan.solids.length == 0) {
            return;
        }
        HaloBody body = actor.body;
        Matrix4f[] bind = actor.mesh.look().model.bind;
        float[][] speeds = new float[body.bones.length][];
        float dt = before == null ? 0.0f : (float) (now - beforeTime);
        for (int i = 0; i < speeds.length; i++) {
            Vector3f v = new Vector3f();
            Vector3f w = new Vector3f();
            if (dt > 0.004f && falls != null) {
                Matrix4f a = before[i];
                Matrix4f b = body.bones[i];
                v.set((b.m30() - a.m30()) * size + (float) (here.x - beforeAt.x), (b.m31() - a.m31()) * size + (float) (here.y - beforeAt.y),
                        (b.m32() - a.m32()) * size + (float) (here.z - beforeAt.z)).div(dt);
                Quaternionf turn = b.getNormalizedRotation(new Quaternionf()).mul(a.getNormalizedRotation(new Quaternionf()).conjugate());
                if (turn.w < 0.0f) {
                    turn.mul(-1.0f);
                }
                float angle = 2.0f * (float) Math.acos(Math.min(1.0f, turn.w));
                w.set(turn.x, turn.y, turn.z);
                if (w.lengthSquared() > 1.0e-9f) {
                    w.normalize(angle / dt);
                }
                shorten(v, FASTEST);
                shorten(w, SPINS);
            }
            speeds[i] = new float[] {v.x, v.y, v.z, w.x, w.y, w.z};
        }
        ragdoll = new Ragdoll(world, plan, body.skeleton, bind, body.bones, speeds, here.x, here.y + raised * size, here.z, size,
                HaloCorpse.holds(falls));
        before = null;
        float fast = thrown.length();
        if (fast > 0.05f) {
            Vector3f way = new Vector3f(thrown).div(fast);
            boolean somewhere = struck.lengthSquared() > 1.0e-6f;
            for (LooseWorld.Piece p : ragdoll.pieces) {
                if (p != null) {
                    double lever = falls == null && somewhere ? 0.12 : 0.0;
                    p.push(here.x + struck.x, here.y + struck.y, here.z + struck.z, way.x * fast, way.y * fast, way.z * fast, (float) lever);
                }
            }
        }
        String surfaces = actor.surfaces();
        LooseWorld.Piece trunk = ragdoll.trunk();
        for (LooseWorld.Piece p : ragdoll.pieces) {
            if (p != null) {
                p.listener = (piece, speed) -> Loose.knock(surfaces, piece, speed, piece == trunk);
            }
        }
    }

    private static void shorten(Vector3f v, float most) {
        float l = v.length();
        if (l > most) {
            v.mul(most / l);
        }
    }

    private Vec3 trunk(Vec3 otherwise) {
        LooseWorld.Piece t = ragdoll.trunk();
        return t == null ? otherwise : new Vec3(t.x(), t.y(), t.z());
    }

    /** Where he is, for whoever asks whether he is in sight. */
    public Vec3 where(Vec3 otherwise) {
        return ragdoll == null ? stands != null ? stands : otherwise : trunk(otherwise);
    }

    public boolean limp() {
        return ragdoll != null;
    }

    void remove() {
        if (ragdoll != null) {
            ragdoll.remove();
        }
    }
}
