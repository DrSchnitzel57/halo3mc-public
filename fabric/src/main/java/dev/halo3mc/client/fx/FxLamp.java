package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Lamp;
import org.joml.Vector3f;

/** A light an effect switches on for a while. */
final class FxLamp extends FxActor {
    private static final float[] IN = new float[FxValue.INPUTS];
    private static final float[] COLOUR = new float[3];

    private final Lamp def;
    private float lived;
    private float age;

    FxLamp(FxPlaying owner, FxPlaying.Spot spot, Lamp def) {
        super(owner, spot);
        this.def = def;
    }

    @Override
    void again() {
        lived = 0.0f;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        this.age = age;
        lived += dt;
        return def.life > 0.0f ? lived < def.life + dt : runs;
    }

    @Override
    void gather(FxFrame frame) {
        inputs(IN, age);
        // A lamp that burns for good follows what it is attached to.
        IN[FxValue.AGE] = def.life > 0.0f ? Math.min(lived / def.life, 1.0f) : owner.worn || owner.def.loop >= 0 ? owner.a : age;
        def.colour.colour(IN, COLOUR);
        float bright = def.bright.at(IN);
        if (bright <= 0.0f || def.reach <= 0.0f || (def.flags & Lamp.OWN_EYES) != 0) {
            return;
        }
        Vector3f way = def.cone ? spot.now.turn.getColumn(2, new Vector3f()).negate() : null;
        FxLights.INSTANCE.lights.add(new FxLights.Light(spot.now.x, spot.now.y, spot.now.z, def.reach, def.soft, COLOUR[0] * bright,
                COLOUR[1] * bright, COLOUR[2] * bright, way, def.fov, def.gel));
    }
}
