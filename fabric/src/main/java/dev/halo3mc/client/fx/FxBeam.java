package dev.halo3mc.client.fx;

import dev.halo3mc.client.fx.FxTags.Beam;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

/** A straight line of light from one place to another, or as far as it reaches. */
final class FxBeam extends FxActor {
    private static final float[] IN = new float[FxValue.INPUTS];
    private static final float[] COLOUR = new float[3];
    private static final Vector3f V = new Vector3f();
    private static final Vector3f WAY = new Vector3f();
    private static final int MOST = 64;

    private final Beam def;
    private final FxPlaying.Spot end;
    private float age;
    private boolean runs;

    FxBeam(FxPlaying owner, FxPlaying.Spot spot, FxPlaying.Spot end, Beam def) {
        super(owner, spot);
        this.def = def;
        this.end = end;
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
        float whole = def.length.at(IN);
        float length = whole;
        if (end != null) {
            WAY.set((float) (end.now.x - now.x), (float) (end.now.y - now.y), (float) (end.now.z - now.z));
            length = WAY.length();
            whole = length;
            if (length < 1e-3f) {
                return;
            }
            WAY.div(length);
        } else if (!owner.host.inHand() && Minecraft.getInstance().level != null) {
            var mc = Minecraft.getInstance();
            Vec3 from = new Vec3(now.x, now.y, now.z);
            Vec3 to = from.add(WAY.x * whole, WAY.y * whole, WAY.z * whole);
            length = (float) mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty())).getLocation().distanceTo(from);
        }
        float off = def.off.at(IN);
        IN[FxValue.LENGTH] = Math.clamp(length / Math.max(whole, 1e-3f), 0.0f, 1.0f);
        int count = Math.clamp((int) Math.ceil(def.density.at(IN) * length) + 1, 2, MOST);
        FxRibbon ribbon = FxRibbon.INSTANCE;
        ribbon.begin(def.shape, def.sides, def.tileU, def.tileV, def.scrollU * frame.time, def.scrollV * frame.time,
                def.edgeRange, def.edgeCutoff);
        for (int i = 0; i < count; i++) {
            float share = i / (float) (count - 1);
            IN[FxValue.AGE] = share;
            IN[FxValue.UNCAPPED] = share * length / Math.max(whole, 1e-3f);
            float along = off + share * length;
            float alpha = def.alpha.at(IN);
            if (def.originRange > 0.0f || def.originCutoff > 0.0f) {
                alpha *= Math.clamp((share * length - def.originCutoff) / Math.max(def.originRange, 1e-3f), 0.0f, 1.0f);
            }
            def.colour.colour(IN, COLOUR);
            float bright = def.bright.at(IN);
            V.zero();
            if (def.shift != null) {
                def.shift.at(IN, V);
            }
            ribbon.point((float) (now.x - frame.cameraX) + WAY.x * along, (float) (now.y - frame.cameraY) + WAY.y * along,
                    (float) (now.z - frame.cameraZ) + WAY.z * along, def.size.at(IN), def.turn.at(IN) / 360.0f, V.x, V.y,
                    share * length, COLOUR[0] * bright, COLOUR[1] * bright, COLOUR[2] * bright, alpha, def.black.at(IN),
                    def.palette.at(IN));
        }
        ribbon.end(frame, def.material, owner.host.inHand(), now);
    }
}
