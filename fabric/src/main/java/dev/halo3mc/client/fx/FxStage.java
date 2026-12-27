package dev.halo3mc.client.fx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.client.motion.HaloMachine;
import dev.halo3mc.client.sound.HaloSound;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The effects of a scene that is drawn without any world, as the one behind the main menu: lightning, engines, dust. */
public final class FxStage {
    /** One effect of the scene: what it is and what it sits on. */
    private static final class Hung {
        final FxTags.Ref ref;
        final FxHost host;
        FxPlaying playing;

        Hung(FxTags.Ref ref, FxHost host) {
            this.ref = ref;
            this.host = host;
        }
    }

    private final List<Hung> hung = new ArrayList<>();
    private boolean there = true;
    private int swept;

    /** Everything Halo hangs on a thing of the scene. */
    public void wear(HaloAssembly body, java.util.function.BooleanSupplier shown) {
        for (HaloAssembly.Part part : body.parts) {
            HaloObject object = part.look().object;
            if (object == null) {
                continue;
            }
            for (HaloObject.Attachment a : object.attachments) {
                // What a thing only does at times nobody switches on here.
                if (a.primary().isEmpty()) {
                    hung.add(new Hung(new FxTags.Ref(a.kind(), a.path()), new On(part.machine, a.marker(), shown)));
                }
            }
        }
    }

    /** An effect at a place of its own. */
    public void put(String effect, Matrix4f at, java.util.function.BooleanSupplier shown) {
        hung.add(new Hung(FxTags.Ref.of(effect), new On(null, "", shown) {
            @Override
            public void places(String name, List<FxPlace> into) {
                into.add(out -> set(out, at));
            }
        }));
    }

    /** Nothing of it is to go on. */
    public void end() {
        there = false;
        FxWorld.INSTANCE.offStage();
        HaloSound.ear(null, null);
    }

    private static boolean set(FxSpot out, Matrix4f at) {
        out.at(at.m30(), at.m31(), at.m32());
        at.get3x3(out.turn).normal();
        return true;
    }

    private class On implements FxHost {
        private final HaloMachine machine;
        private final String main;
        private final java.util.function.BooleanSupplier shown;

        On(HaloMachine machine, String main, java.util.function.BooleanSupplier shown) {
            this.machine = machine;
            this.main = main;
            this.shown = shown;
        }

        @Override
        public void places(String name, List<FxPlace> into) {
            String marker = name.isEmpty() ? main : name;
            Matrix4f at = new Matrix4f();
            if (!marker.isEmpty() && machine.marker(marker, at) == null) {
                return;
            }
            into.add(out -> set(out, marker.isEmpty() ? machine.bones[0] : machine.marker(marker, at)));
        }

        @Override
        public boolean alive() {
            return there && shown.getAsBoolean();
        }
    }

    /**
     * Moves the effects on and draws them over the scene.
     *
     * @param eye  where it is seen from
     * @param look from in front of the camera to the scene
     */
    public void draw(RenderTarget target, Vector3f eye, Quaternionf look, float dt) {
        if (Minecraft.getInstance().level != null) {
            return;
        }
        HaloSound.ear(eye, look);
        if (swept != FxWorld.INSTANCE.swept) {
            swept = FxWorld.INSTANCE.swept;
            hung.forEach(h -> h.playing = null);
        }
        for (Hung h : hung) {
            boolean on = h.host.alive();
            if (on && h.playing == null) {
                h.playing = FxWorld.INSTANCE.onStage(h.ref, h.host);
            } else if (!on && h.playing != null) {
                h.playing.stop();
                h.playing = null;
            }
        }
        FxWorld.INSTANCE.stage(eye, look.get(new Matrix3f()), dt);
        FxRenderer.INSTANCE.stage(target);
    }
}
