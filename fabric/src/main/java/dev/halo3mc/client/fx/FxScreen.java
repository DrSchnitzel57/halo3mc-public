package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Screen;
import net.minecraft.client.Minecraft;
import org.joml.Vector3f;

/** Changes the whole picture for whoever is close enough to it. */
final class FxScreen extends FxActor {
    private static final float[] IN = new float[FxValue.INPUTS];

    private final Screen def;
    private float lived;

    FxScreen(FxPlaying owner, FxPlaying.Spot spot, Screen def) {
        super(owner, spot);
        this.def = def;
    }

    @Override
    void again() {
        lived = 0.0f;
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        lived += dt;
        return def.life > 0.0f ? lived < def.life + dt : runs;
    }

    @Override
    void gather(FxFrame frame) {
        boolean own = !Minecraft.getInstance().gameRenderer.mainCamera().isDetached();
        if ((def.flags & Screen.OFF) != 0 || (def.flags & Screen.OWN_EYES) != 0 && !own || (def.flags & Screen.FROM_BEHIND) != 0 && own) {
            return;
        }
        Vector3f to = new Vector3f((float) (spot.now.x - frame.cameraX), (float) (spot.now.y - frame.cameraY), (float) (spot.now.z - frame.cameraZ));
        float distance = to.length();
        if (def.reach > 0.0f && distance > def.reach && (def.flags & Screen.BEYOND) == 0) {
            return;
        }
        float share = part(def.far, def.reach > 0.0f ? distance / def.reach : 0.0f) * part(def.time, def.life > 0.0f ? lived / def.life : 0.0f);
        if (share > 0.0f && !def.angle.fixed()) {
            float off = distance < 0.01f ? 0.0f : (float) Math.acos(Math.clamp(to.dot(frame.forward) / distance, -1.0f, 1.0f));
            share *= part(def.angle, off / (float) Math.PI);
        }
        if (share > 0.001f) {
            FxWorld.INSTANCE.screen.add(def, Math.min(share, 1.0f));
        }
    }

    private static float part(FxValue of, float at) {
        IN[FxValue.AGE] = Math.min(at, 1.0f);
        return of.at(IN);
    }
}
