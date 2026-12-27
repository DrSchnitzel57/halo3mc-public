package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Glow;
import org.joml.Vector3f;

/** A shaft of glowing air: an engine's flame, a headlight's cone. Soft discs strung along a line. */
final class FxGlow extends FxActor {
    private static final float[] IN = new float[FxValue.INPUTS];
    private static final float[] COLOUR = new float[3];
    private static final Vector3f WAY = new Vector3f();
    private static final Vector3f EYE = new Vector3f();
    private static final Vector3f ACROSS = new Vector3f();
    private static final Vector3f ALONG = new Vector3f();
    private static final int MOST = 96;

    private final Glow def;
    private float age;
    private boolean runs;

    FxGlow(FxPlaying owner, FxPlaying.Spot spot, Glow def) {
        super(owner, spot);
        this.def = def;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        this.age = age;
        this.runs = runs;
        return runs;
    }

    @Override
    void gather(FxFrame frame) {
        if (!runs || !def.material.ready()) {
            return;
        }
        inputs(IN, age);
        FxSpot now = spot.now;
        now.turn.getColumn(2, WAY).negate();
        float length = def.length.at(IN);
        if (length <= 1e-4f) {
            return;
        }
        float off = def.off.at(IN);
        int count = Math.clamp((int) Math.ceil(def.density.at(IN) * length), 2, MOST);
        float apart = length / (count - 1);
        float step = def.step.at(IN);
        float ox = (float) (now.x - frame.cameraX);
        float oy = (float) (now.y - frame.cameraY);
        float oz = (float) (now.z - frame.cameraZ);
        int first = frame.corners();
        float depth = 0.0f;
        for (int i = 0; i < count; i++) {
            float share = i / (float) (count - 1);
            IN[FxValue.AGE] = share;
            float along = off + share * length;
            float x = ox + WAY.x * along;
            float y = oy + WAY.y * along;
            float z = oz + WAY.z * along;
            EYE.set(x, y, z).normalize();
            WAY.cross(EYE, ACROSS);
            float side = ACROSS.length();
            float size = def.size.at(IN);
            float alpha = def.alpha.at(IN);
            float bright = def.bright.at(IN);
            if (alpha <= 0.0f || size <= 0.0f || side < 1e-5f) {
                continue;
            }
            EYE.cross(WAY, ACROSS).normalize();
            EYE.cross(ACROSS, ALONG);
            float long_ = size + (step - size) * side;
            float overdraw = Math.max(1.0f, Math.min(count, long_ / Math.max(apart * side, 1e-5f)));
            alpha *= (def.ratio + (1.0f - def.ratio) * side) / overdraw;
            def.colour.colour(IN, COLOUR);
            float r = COLOUR[0] * bright;
            float g = COLOUR[1] * bright;
            float b = COLOUR[2] * bright;
            float ax = ALONG.x * long_ * 0.5f;
            float ay = ALONG.y * long_ * 0.5f;
            float az = ALONG.z * long_ * 0.5f;
            float bx = ACROSS.x * size * 0.5f;
            float by = ACROSS.y * size * 0.5f;
            float bz = ACROSS.z * size * 0.5f;
            frame.corner(x - ax - bx, y - ay - by, z - az - bz, 0.0f, 0.0f, r, g, b, alpha, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 15.0f);
            frame.corner(x + ax - bx, y + ay - by, z + az - bz, 1.0f, 0.0f, r, g, b, alpha, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 15.0f);
            frame.corner(x + ax + bx, y + ay + by, z + az + bz, 1.0f, 1.0f, r, g, b, alpha, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 15.0f);
            frame.corner(x - ax + bx, y - ay + by, z - az + bz, 0.0f, 1.0f, r, g, b, alpha, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 15.0f);
            depth = Math.max(depth, x * frame.forward.x + y * frame.forward.y + z * frame.forward.z);
        }
        int corners = frame.corners() - first;
        if (corners > 0) {
            FxFrame.Batch batch = frame.add(def.material, depth, owner.host.inHand());
            batch.first = first;
            batch.count = corners;
        }
    }
}
