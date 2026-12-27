package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Trail;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3f;

/** A ribbon left behind by something that moves: the streak of a needle, the smoke of a rocket. */
final class FxTrail extends FxActor {
    private static final int X = 0;
    private static final int VX = 3;
    private static final int AGE = 6;
    private static final int LIFE = 7;
    private static final int RANDOM = 8;
    private static final int TURN = 13;
    private static final int SPIN = 14;
    private static final int LENGTH = 15;
    private static final int STRIDE = 16;
    private static final int MOST = 160;
    private static final float[] IN = new float[FxValue.INPUTS];
    private static final Vector3f V = new Vector3f();
    private static final float[] COLOUR = new float[3];

    private final Trail def;
    private final double originX;
    private final double originY;
    private final double originZ;
    private float[] p = new float[16 * STRIDE];
    private int count;
    private float due = 1.0f;
    private float length;
    private float age;
    private boolean runs = true;
    private boolean ended;

    FxTrail(FxPlaying owner, FxPlaying.Spot spot, Trail def) {
        super(owner, spot);
        this.def = def;
        originX = spot.now.x;
        originY = spot.now.y;
        originZ = spot.now.z;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        this.age = age;
        this.runs = runs;
        inputs(IN, age);
        IN[FxValue.SPEED] = spot.now.velocity.length() / FxTags.BLOCKS; // in Halo's units: so many points for each of them
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int at = i * STRIDE;
            float older = p[at + AGE] + dt / p[at + LIFE];
            if (older >= 1.0f) {
                continue;
            }
            p[at + AGE] = older;
            personal(at);
            p[at + X] += p[at + VX] * dt;
            p[at + X + 1] += p[at + VX + 1] * dt;
            p[at + X + 2] += p[at + VX + 2] * dt;
            if (def.pull != null) {
                def.pull.at(IN, V);
                p[at + VX] += V.x * dt;
                p[at + VX + 1] += V.y * dt;
                p[at + VX + 2] += V.z * dt;
            }
            p[at + TURN] += p[at + SPIN] * dt;
            if (kept != i) {
                System.arraycopy(p, at, p, kept * STRIDE, STRIDE);
            }
            kept++;
        }
        count = kept;
        if (runs) {
            IN[FxValue.AGE] = 0.0f;
            float rate = def.rate.at(IN);
            float moved = (float) Math.sqrt(square(spot.now.x - spot.last.x) + square(spot.now.y - spot.last.y)
                    + square(spot.now.z - spot.last.z));
            due += rate * dt;
            int n = (int) due;
            for (int i = 0; i < n; i++) {
                float back = rate <= 0.0f ? 0.0f : Math.clamp((due - 1.0f - i) / rate, 0.0f, dt);
                float along = dt <= 0.0f ? 1.0f : 1.0f - back / dt;
                add(along, back, length + moved * along);
            }
            due -= n;
            length += moved;
        } else if (!ended) {
            // Whatever drew it has arrived: the ribbon reaches there and fades like the rest of it.
            ended = true;
            if (count > 0 && spot.found) {
                add(1.0f, 0.0f, length + (float) Math.sqrt(square(spot.now.x - spot.last.x) + square(spot.now.y - spot.last.y)
                        + square(spot.now.z - spot.last.z)));
            }
        }
        return runs || count > 1;
    }

    private static double square(double v) {
        return v * v;
    }

    private void personal(int at) {
        IN[FxValue.AGE] = p[at + AGE];
        IN[FxValue.LIFESPAN] = p[at + LIFE];
        IN[FxValue.RANDOM] = p[at + RANDOM];
        for (int k = 0; k < 4; k++) {
            IN[FxValue.CORRELATION + k] = p[at + RANDOM + 1 + k];
        }
    }

    private void add(float along, float before, float length) {
        if (count >= MOST) {
            System.arraycopy(p, STRIDE, p, 0, (count - 1) * STRIDE);
            count--;
        }
        if ((count + 1) * STRIDE > p.length) {
            p = Arrays.copyOf(p, p.length * 2);
        }
        int at = count * STRIDE;
        for (int k = 0; k < 5; k++) {
            p[at + RANDOM + k] = ThreadLocalRandom.current().nextFloat();
        }
        p[at + AGE] = 0.0f;
        personal(at);
        float life = def.life.at(IN);
        if (life <= 1e-4f) {
            return;
        }
        p[at + LIFE] = life;
        p[at + AGE] = Math.min(before / life, 0.999f);
        p[at + X] = (float) (spot.last.x + (spot.now.x - spot.last.x) * along - originX);
        p[at + X + 1] = (float) (spot.last.y + (spot.now.y - spot.last.y) * along - originY);
        p[at + X + 2] = (float) (spot.last.z + (spot.now.z - spot.last.z) * along - originZ);
        p[at + VX] = p[at + VX + 1] = p[at + VX + 2] = 0.0f;
        p[at + TURN] = 0.0f;
        p[at + SPIN] = def.spin.at(IN) / 360.0f;
        p[at + LENGTH] = length;
        count++;
    }

    @Override
    void gather(FxFrame frame) {
        int points = count + (runs && count > 0 ? 1 : 0);
        if (points < 2 || !def.material.ready()) {
            return;
        }
        FxRibbon ribbon = FxRibbon.INSTANCE;
        ribbon.begin(def.shape, def.sides, def.tileU, def.tileV, def.scrollU * frame.time, def.scrollV * frame.time,
                def.edgeRange, def.edgeCutoff);
        inputs(IN, age);
        for (int i = 0; i < points; i++) {
            // The last point rides on the thing itself, so the ribbon never hangs behind it.
            boolean head = i == count;
            int at = (head ? count - 1 : i) * STRIDE;
            personal(at);
            float born = p[at + LENGTH];
            float x = p[at + X];
            float y = p[at + X + 1];
            float z = p[at + X + 2];
            if (head) {
                IN[FxValue.AGE] = 0.0f;
                x = (float) (spot.now.x - originX);
                y = (float) (spot.now.y - originY);
                z = (float) (spot.now.z - originZ);
                born = length;
            }
            float alpha = def.alpha.at(IN) * def.alpha2.at(IN);
            if ((def.looks & 4) != 0) {
                alpha *= owner.a;
            }
            if (def.originRange > 0.0f || def.originCutoff > 0.0f) {
                alpha *= Math.clamp((born - def.originCutoff) / Math.max(def.originRange, 1e-3f), 0.0f, 1.0f);
            }
            def.colour.colour(IN, COLOUR);
            float bright = def.bright.at(IN);
            V.zero();
            if (def.off != null) {
                def.off.at(IN, V);
            }
            ribbon.point((float) (originX - frame.cameraX) + x, (float) (originY - frame.cameraY) + y,
                    (float) (originZ - frame.cameraZ) + z, def.size.at(IN), def.turn.at(IN) / 360.0f + p[at + TURN], V.x, V.y,
                    born, COLOUR[0] * bright, COLOUR[1] * bright, COLOUR[2] * bright, alpha, def.black.at(IN), def.palette.at(IN));
        }
        ribbon.end(frame, def.material, owner.host.inHand(), spot.now);
    }
}
