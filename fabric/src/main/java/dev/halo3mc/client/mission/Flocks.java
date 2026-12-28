package dev.halo3mc.client.mission;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.motion.HaloThing;
import dev.halo3mc.mission.MissionFile;
import dev.halo3mc.mission.MissionFile.Flock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** The war in the distance: Banshees and Hornets that hunt each other over a level, and ships that pass by. Nobody can reach them. */
public final class Flocks {
    public static final Flocks INSTANCE = new Flocks();
    /** Blocks a second, and how quickly they turn, in radians a second. */
    private static final Map<String, float[]> WAYS = Map.of("banshee", new float[] {27.0f, 1.1f}, "hornet", new float[] {24.0f, 1.0f}, "pelican", new float[] {30.0f, 0.35f},
            "phantom", new float[] {24.0f, 0.3f});
    private static final String BANG = "objects/vehicles/banshee/fx/destruction/trans_hull_destroyed";

    private static final class Bird {
        Vec3 at;
        Vec3 before;
        Vec3 way;
        float bank;
        Vec3 goal;
        float wanders;
        Bird prey;
        float hunts;
        HaloThing thing;
        final HaloInputs values = new HaloInputs();
    }

    private static final class Band {
        final Flock of;
        final List<Bird> birds = new ArrayList<>();
        boolean comes = true;
        float due;
        long heard;

        Band(Flock of) {
            this.of = of;
        }
    }

    private final Map<String, Band> bands = new HashMap<>();
    private final RandomSource random = RandomSource.create();
    private ClientLevel level;

    private Flocks() {
    }

    /** @param much 1 when they are to be there, 0 when no more are to come, less for gone at once */
    void tell(String name, float much) {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            bands.clear();
            level = now;
        }
        var map = now == null ? null : Terrain.mapOf(now);
        MissionFile file = map == null ? null : MissionFile.get(map.name);
        Flock of = file == null ? null : file.flocks.get(name);
        if (of == null || much < 0.0f) {
            bands.remove(name);
            return;
        }
        Band b = much > 0.0f ? bands.computeIfAbsent(name, n -> new Band(of)) : bands.get(name);
        if (b != null) {
            b.comes = much > 0.0f;
            b.heard = now.getGameTime();
        }
    }

    private void hatch(Band b) {
        if (b.of.from().isEmpty()) {
            return;
        }
        Bird n = new Bird();
        Vec3 from = b.of.from().get(random.nextInt(b.of.from().size()));
        n.at = n.before = from.add(random.nextGaussian() * 8.0, random.nextGaussian() * 4.0, random.nextGaussian() * 8.0);
        n.goal = b.of.to().isEmpty() ? null : b.of.to().get(random.nextInt(b.of.to().size()));
        Vec3 to = n.goal != null ? n.goal : middle(b);
        n.way = to == null || to.distanceToSqr(n.at) < 1.0 ? new Vec3(1.0, 0.0, 0.0) : to.subtract(n.at).normalize();
        b.birds.add(n);
    }

    private Vec3 middle(Band b) {
        float[] v = MapThings.get(Terrain.mapOf(level).name).volumes.get(b.of.within());
        return v == null ? b.of.from().getFirst() : new Vec3(v[0] + (v[3] + v[6] + v[9]) * 0.5, v[1] + (v[4] + v[7] + v[10]) * 0.5, v[2] + (v[5] + v[8] + v[11]) * 0.5);
    }

    /** One picture: moves them on and draws them. */
    public void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        Minecraft mc = Minecraft.getInstance();
        if (bands.isEmpty() || mc.level == null) {
            return;
        }
        if (mc.level != level) {
            bands.clear();
            return;
        }
        float dt = Math.min(Pictures.seconds(), 0.1f);
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        bands.values().removeIf(b -> !b.comes && b.birds.isEmpty() || level.getGameTime() - b.heard > 400 && b.comes);
        for (Band b : bands.values()) {
            come(b, dt);
            b.birds.removeIf(bird -> !fly(b, bird, dt));
            for (Bird bird : b.birds) {
                show(b, bird, eye, poseStack, collector);
            }
        }
    }

    private void come(Band b, float dt) {
        if (!b.comes) {
            return;
        }
        if (b.of.to().isEmpty()) {
            b.due -= dt;
            if (b.birds.size() < b.of.many()[0] || b.birds.size() < b.of.many()[1] && b.due <= 0.0f) {
                b.due = 6.0f + random.nextFloat() * 8.0f;
                hatch(b);
            }
            return;
        }
        b.due -= dt * b.of.every();
        if (b.due <= 0.0f && b.birds.size() < 12) {
            b.due = b.of.many()[1];
            for (int i = b.of.many()[0] + random.nextInt(b.of.many()[1] - b.of.many()[0] + 1); i > 0; i--) {
                hatch(b);
            }
        }
    }

    /** @return false when it is gone */
    private boolean fly(Band b, Bird n, float dt) {
        float[] how = WAYS.get(b.of.who());
        Vec3 want;
        n.wanders -= dt;
        if (n.goal != null) {
            if (n.at.distanceToSqr(n.goal) < 30.0 * 30.0) {
                return false;
            }
            want = n.goal.subtract(n.at);
        } else {
            Vec3 home = middle(b);
            Band foes = bands.get(b.of.against());
            if (foes != null && (n.prey == null || !foes.birds.contains(n.prey) || n.hunts > 14.0f) && !foes.birds.isEmpty()) {
                n.prey = foes.birds.get(random.nextInt(foes.birds.size()));
                n.hunts = 0.0f;
            }
            n.hunts += dt;
            if (n.prey != null && foes != null && foes.birds.contains(n.prey)) {
                want = n.prey.at.subtract(n.prey.way.scale(18.0)).subtract(n.at);
                // Right behind the other for a while: now and then that is the end of him.
                double off = n.prey.at.distanceTo(n.at);
                if (off < 45.0 && n.way.dot(n.prey.at.subtract(n.at).scale(1.0 / Math.max(1.0, off))) > 0.93 && random.nextFloat() < b.of.kills() * dt * 0.35f) {
                    FxWorld.INSTANCE.play(BANG, new FxImpact(n.prey.at, new Vec3(0.0, 1.0, 0.0), n.prey.way, 1.0f, 1.0f));
                    foes.birds.remove(n.prey);
                    n.prey = null;
                }
            } else {
                want = n.way;
            }
            // The farther out, the more it wants back.
            Vec3 back = home.subtract(n.at);
            want = want.normalize().add(back.scale(Math.min(2.0, back.lengthSqr() / (160.0 * 160.0)) / Math.max(1.0, back.length())));
        }
        for (Bird o : b.birds) {
            double d = o == n ? 99.0 : o.at.distanceTo(n.at);
            if (d < 12.0) {
                want = want.normalize().add(n.at.subtract(o.at).scale((12.0 - d) / 12.0 / Math.max(0.5, d)));
            }
        }
        want = want.normalize().multiply(1.0, 0.7, 1.0).normalize();
        double angle = Math.acos(Math.clamp(want.dot(n.way), -1.0, 1.0)), part = angle < 1.0e-3 ? 0.0 : Math.min(1.0, how[1] * dt / angle);
        Vec3 next = n.way.lerp(want, part).normalize();
        float turn = dt <= 0.0f ? 0.0f : (float) (n.way.x * next.z - n.way.z * next.x) / dt;
        n.bank += (Math.clamp(turn * 1.1f, -1.1f, 1.1f) - n.bank) * Math.min(1.0f, dt * 3.0f);
        n.way = next;
        n.at = n.at.add(next.scale(how[0] * dt));
        return true;
    }

    private void show(Band b, Bird n, Vec3 eye, PoseStack poseStack, SubmitNodeCollector collector) {
        Vec3 off = n.at.subtract(eye);
        if (off.lengthSqr() > 1200.0 * 1200.0) {
            return;
        }
        HaloModels.Entry entry = HaloModels.entry(b.of.who());
        if (entry == null || entry.object() == null) {
            return;
        }
        HaloLook look = HaloLook.of(b.of.who());
        if (look == null) {
            return;
        }
        if (n.thing == null) {
            n.thing = new HaloThing(look.model, entry.object());
        }
        // They come out of nothing far away, as Halo has them.
        float size = b.of.grows() <= 0.0f ? 1.0f : (float) Math.clamp(b.of.from().stream().mapToDouble(n.at::distanceTo).min().orElse(1.0e9) / Math.min(60.0, b.of.grows()), 0.05, 1.0);
        Quaternionf turn = new Quaternionf().rotationY((float) Math.atan2(-n.way.x, -n.way.z)).rotateX((float) Math.asin(n.way.y)).rotateZ(-n.bank);
        Matrix4f root = new Matrix4f().translation((float) off.x, (float) off.y, (float) off.z).rotate(turn).scale(size);
        HaloModelDrawer.submit(look, poseStack, collector, LightCoordsUtil.pack(0, 15), n.thing.place(root, n.values), HaloModelDrawer.Show.PLAIN.withInputs(n.values));
    }
}
