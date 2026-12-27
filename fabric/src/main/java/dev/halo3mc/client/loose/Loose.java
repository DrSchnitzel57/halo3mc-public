package dev.halo3mc.client.loose;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.arms.Jolts;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.client.fx.FxShots;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.entity.HaloCorpse;
import dev.halo3mc.physics.jolt.HaloJoltNative;
import dev.halo3mc.physics.loose.BodyPlan;
import dev.halo3mc.physics.loose.LooseWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Everything lying about in this player's game: the dead ({@link Fallen}) and what broke off ({@link Scrap}). */
public final class Loose {
    public static final Loose INSTANCE = new Loose();
    private static final int MOST_SCRAPS = 220;

    private ClientLevel level;
    private LooseWorld world;
    private boolean broken;
    private final Map<Integer, Fallen> dead = new HashMap<>();
    private final List<Scrap> scraps = new ArrayList<>();
    private final Map<Integer, LyingGun> guns = new HashMap<>();
    private long pictured = -1L;

    private Loose() {
    }

    /** The world they fall in, or null when there is none. */
    LooseWorld world() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            clear();
            level = now;
        }
        if (world == null && level != null && !broken) {
            try {
                HaloJoltNative.ensureLoaded();
                world = new LooseWorld(level);
            } catch (RuntimeException | LinkageError e) {
                broken = true;
                Halo3Mod.LOGGER.warn("Halo 3: nothing will fall over here", e);
            }
        }
        return world;
    }

    public void clear() {
        dead.clear();
        guns.clear();
        scraps.clear();
        if (world != null) {
            world.close();
            world = null;
        }
        level = null;
        Fallen.LAST.clear();
    }

    /** Once a game tick. */
    public void tick() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            clear();
        }
        if (world == null || level == null || Minecraft.getInstance().isPaused()) {
            return;
        }
        world.tick();
        guns.entrySet().removeIf(e -> {
            var entity = level.getEntity(e.getKey());
            boolean gone = entity == null || entity.isRemoved();
            if (gone && e.getValue() != null) {
                e.getValue().remove();
            }
            return gone;
        });
        dead.entrySet().removeIf(e -> {
            boolean gone = !(level.getEntity(e.getKey()) instanceof HaloCorpse c) || c.isRemoved();
            if (gone) {
                e.getValue().remove();
            }
            return gone;
        });
    }

    /** Moves everything on by one picture; the first to ask does it. */
    void picture() {
        long now = Pictures.number();
        if (now != pictured) {
            pictured = now;
            long number = now;
            if (world != null) {
                world.advance(Pictures.seconds());
                for (Iterator<Shove> it = shoves.iterator(); it.hasNext(); ) {
                    Shove s = it.next();
                    if (number > s.after) {
                        it.remove();
                        world.blast(s.at.x, s.at.y, s.at.z, s.hurt.inner, s.hurt.outer, s.hurt.shove);
                    }
                }
            }
        }
    }

    /** The body of somebody dead. */
    public Fallen of(HaloCorpse corpse) {
        world();
        return dead.computeIfAbsent(corpse.getId(), id -> new Fallen(this, corpse));
    }

    /** A gun on the ground, or null when there is nothing to show of it. */
    public LyingGun of(HaloGroundWeaponEntity entity, String model) {
        LooseWorld w = world();
        LyingGun gun = guns.get(entity.getId());
        if (w == null || model == null) {
            return gun;
        }
        if (gun == null && !guns.containsKey(entity.getId()) || gun != null && !gun.model.equals(model)) {
            if (gun != null) {
                gun.remove();
            }
            gun = LyingGun.of(w, entity, model);
            guns.put(entity.getId(), gun);
        }
        return gun;
    }

    /** Something broke off. */
    public void scrap(String path, Vec3 at, Matrix3f turn, Vector3f speed, Vector3f spin, int seed) {
        LooseWorld w = world();
        HaloObject object = w == null ? null : HaloModels.object(path + ".crate");
        if (object == null || object.modelPath.isEmpty() || BodyPlan.get(object.physics) == null) {
            return;
        }
        if (scraps.size() >= MOST_SCRAPS) {
            scraps.removeFirst().remove();
        }
        Scrap s = Scrap.of(w, object, at, turn, speed, spin, seed);
        if (s != null) {
            scraps.add(s);
        }
    }

    private record Shove(Arms.Hurt hurt, Vec3 at, long after) {
    }

    private final java.util.ArrayList<Shove> shoves = new java.util.ArrayList<>();

    /** Whether somebody comes to see the world shaken: what lies near flies, and who stands near feels it. */
    public void blast(String hurt, Vec3 at) {
        Arms.Hurt h = hurt.isEmpty() ? null : Arms.get().hurts.get(hurt);
        if (h == null) {
            return;
        }
        Jolts.blast(h, at);
        if (world != null && h.wide() && h.shove > 0.0f) {
            // What broke off in the same moment has to be there first.
            shoves.add(new Shove(h, at, Pictures.number() + 1));
        }
    }

    /** Something with a surface of its own hit something. */
    static void knock(String surfaces, LooseWorld.Piece p, float speed, boolean trunk) {
        if (surfaces.isEmpty()) {
            return;
        }
        int row = trunk && speed > 3.0f ? Touches.COLLAPSE : speed > 9.0f ? Touches.KNOCK_LARGE : speed > 4.5f ? Touches.KNOCK_MEDIUM : Touches.KNOCK_SMALL;
        Vec3 at = new Vec3(p.x(), p.y(), p.z());
        Vector3f way = p.speed();
        FxShots.touch(surfaces, row, FxShots.under(at), new FxImpact(at, new Vec3(0.0, 1.0, 0.0), new Vec3(way.x, way.y - 0.5, way.z),
                Math.clamp(speed / 10.0f, 0.0f, 1.0f), 1.0f));
    }

    public void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        if (world == null) {
            return;
        }
        picture();
        Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        float dt = Pictures.seconds();
        for (Iterator<Scrap> it = scraps.iterator(); it.hasNext(); ) {
            Scrap s = it.next();
            if (!s.draw(level, eye, dt, poseStack, collector)) {
                s.remove();
                it.remove();
            }
        }
    }

    /** For the frame report. */
    public String toString() {
        return world == null ? "nothing loose" : dead.size() + " dead, " + scraps.size() + " scraps, " + world.awake() + "/" + world.count()
                + " moving, " + world.nanos / 1000 + " us";
    }

    /** Pictures and tests ask for this. */
    public List<Fallen> dead() {
        return List.copyOf(dead.values());
    }

    static Matrix4f copy(Matrix4f m) {
        return new Matrix4f(m);
    }
}
