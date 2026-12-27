package dev.halo3mc.client.fx;

import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloObject;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** What something lying about always carries: the smoke it trails, the sound it makes. */
public final class FxLoose {
    private final HaloObject object;
    private final HaloInputs values;
    private final FxPlaying[] playing;
    private final Matrix3f turn = new Matrix3f();
    private double x;
    private double y;
    private double z;
    private boolean gone;

    public FxLoose(HaloObject object, HaloInputs values) {
        this.object = object;
        this.values = values;
        playing = new FxPlaying[object.attachments.length];
    }

    /** Where it is in this picture. */
    public void at(double x, double y, double z, Matrix4f turned) {
        this.x = x;
        this.y = y;
        this.z = z;
        turned.get3x3(turn);
        for (int i = 0; i < playing.length; i++) {
            HaloObject.Attachment a = object.attachments[i];
            boolean on = a.primary().isEmpty() || values.value(a.primary(), object, FxWorld.INSTANCE.time()) > 0.0f;
            if (on && playing[i] == null) {
                playing[i] = FxWorld.INSTANCE.hang(new FxTags.Ref(a.kind(), a.path()), host());
            } else if (!on && playing[i] != null) {
                playing[i].stop();
                playing[i] = null;
            }
        }
    }

    private FxHost host() {
        return new FxHost() {
            @Override
            public void places(String name, List<FxPlace> into) {
                into.add(out -> {
                    out.at(x, y, z);
                    out.turn.set(turn);
                    return !gone;
                });
            }

            @Override
            public boolean alive() {
                return !gone;
            }

            @Override
            public boolean swift() {
                return true;
            }
        };
    }

    public void drop() {
        gone = true;
        for (int i = 0; i < playing.length; i++) {
            if (playing[i] != null) {
                playing[i].stop();
                playing[i] = null;
            }
        }
    }
}
