package dev.halo3mc.client.loose;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.motion.HaloThing;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.physics.loose.BodyPlan;
import dev.halo3mc.physics.loose.LooseWorld;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A gun somebody let go of: it leaves the hand that held it and falls the way Halo's do. */
public final class LyingGun {
    private final LooseWorld world;
    final String model;
    private final HaloLook look;
    private final HaloThing thing;
    private final BodyPlan.Solid solid;
    private final Matrix4f bind;
    private final Matrix4f back;
    private final HaloInputs values = new HaloInputs();
    private LooseWorld.Piece piece;

    private LyingGun(LooseWorld world, String model, HaloLook look, BodyPlan plan) {
        this.world = world;
        this.model = model;
        this.look = look;
        thing = new HaloThing(look.model, look.object);
        solid = plan.solids[0];
        int node = solid.node.isEmpty() ? -1 : look.model.node(solid.node);
        bind = node < 0 ? new Matrix4f() : new Matrix4f(look.model.bind[node]);
        back = new Matrix4f(bind).invertAffine();
        look.prepare();
    }

    /** @return null when the kit says nothing about how it falls */
    static LyingGun of(LooseWorld world, HaloGroundWeaponEntity e, String model) {
        HaloModels.Entry entry = HaloModels.entry(model);
        BodyPlan plan = entry == null || entry.object() == null ? null : BodyPlan.get(entry.object().physics);
        HaloLook look = plan == null || plan.solids.length == 0 ? null : HaloLook.of(model);
        if (look == null) {
            return null;
        }
        LyingGun gun = new LyingGun(world, model, look, plan);
        HaloActor held = e.from() < 0 ? null : Fallen.LAST.get(e.from());
        Vec3 speed = e.getDeltaMovement().scale(20.0);
        if (held != null && held.letGo != null && held.drawnFrom != null && held.drawnFrom.distanceToSqr(e.position()) < 36.0) {
            gun.start(held.drawnFrom, new Matrix4f(held.letGo), new Vector3f((float) speed.x, Math.max(0.6f, (float) speed.y), (float) speed.z),
                    new Vector3f(roll(e, 1) * 3.0f, roll(e, 2) * 3.0f, roll(e, 3) * 3.0f));
            held.letGo = null;
        } else if (e.laid() == null) {
            gun.lay(e, speed);
        }
        return gun;
    }

    private static float roll(HaloGroundWeaponEntity e, int n) {
        return Math.floorMod(e.getId() * 7919 * n + n * 104729, 200) / 100.0f - 1.0f;
    }

    /** On its side, a little above the ground. */
    private void lay(HaloGroundWeaponEntity e, Vec3 speed) {
        float[] b = look.bounds();
        Matrix4f at = new Matrix4f().rotateY((float) Math.toRadians(-e.getYRot())).rotateZ((float) (e.getId() % 2 == 0 ? Math.PI / 2 : -Math.PI / 2))
                .translate(-(b[0] + b[3]) * 0.5f, -(b[1] + b[4]) * 0.5f, -(b[2] + b[5]) * 0.5f);
        start(e.position().add(0.0, (b[3] - b[0]) * 0.5 + 0.12, 0.0), at, new Vector3f((float) speed.x, (float) speed.y, (float) speed.z),
                speed.lengthSqr() > 4.0 ? new Vector3f(roll(e, 1) * 4.0f, roll(e, 2) * 4.0f, roll(e, 3) * 4.0f) : new Vector3f());
    }

    private void start(Vec3 from, Matrix4f root, Vector3f speed, Vector3f spin) {
        if (piece != null) {
            piece.remove();
        }
        piece = world.throwGun(solid, root.mulAffine(bind), from.x, from.y, from.z, speed, spin);
        if (piece != null) {
            Arms.Body made = Arms.get().body(model);
            String surfaces = look.object != null && !look.object.surfaces.isEmpty() ? look.object.surfaces : made == null ? "" : made.surfaces;
            piece.listener = (p, fast) -> Loose.knock(surfaces, p, fast, false);
        }
    }

    /** Where it lies, for whoever asks whether it is in sight. */
    public Vec3 where(Vec3 otherwise) {
        return piece == null ? otherwise : new Vec3(piece.x(), piece.y(), piece.z());
    }

    /** Draws it where it is; the world is seen from {@code eye}. */
    public void draw(HaloGroundWeaponEntity e, Vec3 spot, PoseStack poseStack, SubmitNodeCollector collector, int light) {
        Loose.INSTANCE.picture();
        if (e.laid() != null) {
            if (piece != null) {
                piece.remove();
                piece = null;
            }
            Matrix4f root = new Matrix4f().rotation(e.laid());
            FxModels.begin(e.getId());
            HaloModelDrawer.submit(look.painted(e.paint()), poseStack, collector, light, thing.place(root, values), HaloModelDrawer.Show.PLAIN.withInputs(values));
            FxModels.end();
            return;
        }
        if (piece == null) {
            return;
        }
        double dx = spot.x - piece.x();
        double dz = spot.z - piece.z();
        if (dx * dx + dz * dz > 25.0 || Math.abs(spot.y - piece.y()) > 6.0) {
            lay(e, Vec3.ZERO); // it was carried off
        } else {
            piece.drift(dx, dz);
        }
        Matrix4f root = piece.place(spot.x, spot.y, spot.z, new Matrix4f()).mulAffine(back);
        FxModels.begin(e.getId());
        HaloModelDrawer.submit(look.painted(e.paint()), poseStack, collector, light, thing.place(root, values), HaloModelDrawer.Show.PLAIN.withInputs(values));
        FxModels.end();
    }

    void remove() {
        if (piece != null) {
            piece.remove();
        }
    }
}
