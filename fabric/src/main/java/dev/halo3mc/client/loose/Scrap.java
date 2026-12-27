package dev.halo3mc.client.loose;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.fx.FxLoose;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.client.motion.HaloThing;
import dev.halo3mc.physics.loose.BodyPlan;
import dev.halo3mc.physics.loose.LooseWorld;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A wheel, a plate of armour, a backpack: something of Halo's that came off and lies about for a while. */
final class Scrap {
    /** How long it stays once it lies still, and how long nobody looks before it may go. */
    private static final float RESTS = 14.0f;
    private static final float LASTS = 45.0f;
    private static final float FADES = 1.2f;

    private final HaloObject object;
    private final HaloLook look;
    private final HaloThing thing;
    private final LooseWorld.Piece piece;
    /** From the piece's node to the model. */
    private final Matrix4f back;
    private final HaloInputs values = new HaloInputs();
    private final FxLoose carries;
    /** How far it reaches from its middle, blocks. */
    private final float reach;
    private float age;
    private float rested;
    private float left = FADES;

    private Scrap(HaloObject object, HaloLook look, LooseWorld.Piece piece, Matrix4f back, float reach) {
        this.reach = reach;
        this.object = object;
        this.look = look;
        this.piece = piece;
        this.back = back;
        thing = new HaloThing(look.model, object);
        carries = new FxLoose(object, values);
    }

    static Scrap of(LooseWorld world, HaloObject object, Vec3 at, Matrix3f turn, Vector3f speed, Vector3f spin, int seed) {
        HaloLook look = HaloLook.of(object.key, seed);
        BodyPlan plan = BodyPlan.get(object.physics);
        if (look == null || plan.solids.length == 0) {
            return null;
        }
        BodyPlan.Solid solid = plan.solids[0];
        int node = solid.node.isEmpty() ? -1 : look.model.node(solid.node);
        Matrix4f bind = node < 0 ? new Matrix4f() : new Matrix4f(look.model.bind[node]);
        // Halo throws it from its middle.
        Matrix4f here = new Matrix4f().set(turn).mulAffine(bind);
        LooseWorld.Piece piece = world.throwOne(solid, here, at.x, at.y, at.z, speed, spin, seed);
        if (piece == null) {
            return null;
        }
        String surfaces = object.surfaces;
        if (!surfaces.isEmpty()) {
            piece.listener = (p, fast) -> Loose.knock(surfaces, p, fast, false);
        }
        look.prepare();
        return new Scrap(object, look, piece, bind.invertAffine(), solid.reach());
    }

    /** @return false once it is gone */
    boolean draw(ClientLevel level, Vec3 eye, float dt, PoseStack poseStack, SubmitNodeCollector collector) {
        age += dt;
        rested = piece.awake() ? 0.0f : rested + dt;
        if (rested > RESTS || age > LASTS || piece.y() < level.getMinY() - 30) {
            left -= dt;
            if (left <= 0.0f) {
                return false;
            }
        }
        double far = eye.distanceToSqr(piece.x(), piece.y(), piece.z());
        Matrix4f root = piece.place(eye.x, eye.y, eye.z, new Matrix4f()).mulAffine(back);
        carries.at(eye.x + root.m30(), eye.y + root.m31(), eye.z + root.m32(), root);
        if (far > 160.0 * 160.0) {
            return true;
        }
        // A big piece has its middle in the ground more often than not: the light is that of the air over it.
        int block = 0, sky = 0;
        for (double up = 0.2; up <= Math.max(0.2, reach) + 0.1 && sky < 15; up += Math.max(0.5, reach / 3.0)) {
            BlockPos at = BlockPos.containing(piece.x(), piece.y() + up, piece.z());
            block = Math.max(block, level.getBrightness(LightLayer.BLOCK, at));
            sky = Math.max(sky, level.getBrightness(LightLayer.SKY, at));
        }
        int light = LightCoordsUtil.pack(block, sky);
        HaloModelDrawer.submit(look, poseStack, collector, light, thing.place(root, values),
                HaloModelDrawer.Show.PLAIN.withFade(Math.clamp(left / FADES, 0.0f, 1.0f)).withInputs(values));
        return true;
    }

    void remove() {
        carries.drop();
        piece.remove();
    }
}
