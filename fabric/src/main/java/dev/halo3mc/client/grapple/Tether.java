package dev.halo3mc.client.grapple;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.render3d.HaloFPRenderer;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.grapple.Grapple;
import dev.halo3mc.grapple.Grapples;
import dev.halo3mc.grapple.Grapples.Cable;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The player's side of grappling hooks: his own is thrown, flies and holds here first; everybody's cables are drawn here. */
public final class Tether {
    private static final String LAUNCH = "sound/weapons/spike_rifle/spike_rifle_fire", BITES = "sound/materials/havok/winch", RINGS = "sound/materials/havok/tether_cable_hits",
            REELS = "sound/device_machines/servo_looping/servo_looping", BACK = "sound/weapons/equipment/tripmine/tripmine_ammo";
    private static final dev.halo3mc.client.fx.FxPlace HERE = HaloSound.at(0.0, 0.0, 0.0);
    /** Blocks between two bones of the cable. */
    private static final double STEP = 2.0;
    /** Frames it takes to be wound up again, in seconds. */
    private static final float WINDS = 0.16f;

    /** Somebody's cable. */
    private static final class Line {
        final int who;
        int does;
        Entity what;
        /** Where its end is, or on what it holds; and where that was a tick ago. */
        Vec3 at;
        Vec3 was;
        Vec3 way = Vec3.ZERO;
        /** Seconds since it took hold, and since it let go. */
        float held;
        float gone;
        HaloSound.Going hums;

        Line(int who) {
            this.who = who;
        }

        Vec3 end(float partial) {
            return what != null ? Grapple.off(what, at, partial) : was == null ? at : was.lerp(at, partial);
        }
    }

    private static final Map<Integer, Line> LINES = new HashMap<>();
    private static HaloLook look;
    private static Matrix4f[] bones;
    /** Throws he has used up, and ticks until one of them is back, out of how many. */
    private static int used;
    private static int rest;
    private static int rests = 1;
    /** Ticks until he may throw again, however many he has left. */
    private static int pause;
    private static boolean inReach;
    private static Vec3 eye = Vec3.ZERO;
    private static double flown;

    private Tether() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Cable.TYPE, (cable, context) -> told(cable));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        Grapple.matches = () -> dev.halo3mc.client.match.MatchClient.view() != null;
    }

    public static void clear() {
        LINES.values().forEach(Tether::quiet);
        LINES.clear();
        Grapple.mine = null;
        rest = used = pause = 0;
        look = null;
    }

    // ------------------------------------------------------------------ his own

    /** The key went down: throws it, or lets go. */
    public static void press() {
        LocalPlayer p = Minecraft.getInstance().player;
        Line mine = p == null ? null : LINES.get(p.getId());
        if (mine != null && mine.does != Grapples.LOOSE) {
            if (Grapple.mine != null) {
                Grapple.mine.end("told");
            }
            loose(p, mine, rest(p));
            return;
        }
        if (!throwable() || !Grapple.ready(p) || Minecraft.getInstance().gui.screen() != null) {
            return;
        }
        Line l = new Line(p.getId());
        eye = p.getEyePosition();
        l.way = p.getLookAngle();
        l.does = Grapples.FLIES;
        l.at = l.was = eye;
        flown = 0.0;
        LINES.put(l.who, l);
        HaloFPRenderer.act(false, "throw_equipment");
        HaloSound.play(LAUNCH, HERE, 0.5f, true, p.getId());
        send(new Cable(p.getId(), Grapples.FLIES, -1, l.way));
    }

    private static void send(Cable c) {
        if (ClientPlayNetworking.canSend(Cable.TYPE)) {
            ClientPlayNetworking.send(c);
        }
    }

    private static void loose(LocalPlayer p, Line l, int wait) {
        if (l.does != Grapples.LOOSE) {
            l.at = l.end(1.0f);
            l.was = l.at;
            l.what = null;
            l.does = Grapples.LOOSE;
            l.gone = 0.0f;
            quiet(l);
            send(new Cable(p.getId(), Grapples.LOOSE, -1, l.at));
        }
        if (Grapple.mine != null && !Grapple.mine.vaults()) {
            Grapple.mine = null;
        }
        pause = wait == Grapple.MISSED ? wait : Grapple.GAP;
        if (wait != Grapple.MISSED) {
            used++;
            if (rest == 0) {
                rest = rests = wait;
            }
        }
    }

    private static int rest(LocalPlayer p) {
        return Grapple.reel(p).rest();
    }

    /** Whether he has a throw left. */
    public static boolean throwable() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && pause == 0 && used < Grapple.reel(p).held();
    }

    private static void quiet(Line l) {
        if (l.hums != null) {
            l.hums.stop();
            l.hums = null;
        }
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            if (!LINES.isEmpty()) {
                clear();
            }
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        pause = Math.max(0, pause - 1);
        if (rest > 0 && --rest == 0) {
            used = Math.max(0, used - 1);
            rest = used > 0 ? rests = rest(p) : 0;
            HaloSound.play(BACK, HERE, 0.35f, true, p.getId());
        }
        Line mine = LINES.get(p.getId());
        if (Grapple.mine != null && Grapple.mine.over() != null && (mine == null || mine.does == Grapples.LOOSE)) {
            Grapple.mine = null; // he is over the edge
        }
        if (mine != null && mine.does != Grapples.LOOSE) {
            if (!Grapple.ready(p)) {
                if (Grapple.mine != null) {
                    Grapple.mine.end("gone");
                }
                loose(p, mine, rest(p));
            } else if (mine.does == Grapples.FLIES) {
                flies(p, mine);
            } else {
                holds(p, mine);
            }
        }
        inReach = throwable() && (mine == null || mine.does == Grapples.LOOSE) && Grapple.ready(p) && aims(p);
        for (Line l : LINES.values()) {
            if (l.who != p.getId() && l.does == Grapples.FLIES) {
                l.was = l.at;
                l.at = l.at.add(l.way.scale(Grapple.FLIES));
            }
        }
    }

    private static boolean aims(LocalPlayer p) {
        Vec3 from = p.getEyePosition(), to = from.add(p.getLookAngle().scale(Grapple.reel(p).reach()));
        return fetchable(p, from, to) != null || Paths.of(p.level(), p).meet(null, from, to) != null;
    }

    /** The nearest thing lying about that the hook goes by closely enough, or null. */
    private static ItemEntity fetchable(LocalPlayer p, Vec3 from, Vec3 to) {
        ItemEntity best = null;
        double near = Double.MAX_VALUE;
        Vec3 way = to.subtract(from);
        for (ItemEntity e : p.level().getEntitiesOfClass(ItemEntity.class, new AABB(from, to).inflate(Grapple.CATCH), Entity::isAlive)) {
            Vec3 at = e.getBoundingBox().getCenter();
            double along = Math.clamp(at.subtract(from).dot(way) / way.lengthSqr(), 0.0, 1.0);
            double far = from.distanceTo(at);
            if (from.add(way.scale(along)).distanceTo(at) < Grapple.CATCH && far > 2.5 && far < near && Paths.clear(p.level(), from, at.add(0.0, 0.15, 0.0))) {
                near = far;
                best = e;
            }
        }
        return best;
    }

    private static void flies(LocalPlayer p, Line l) {
        double reach = Grapple.reel(p).reach();
        Vec3 from = eye.add(l.way.scale(flown)), to = eye.add(l.way.scale(Math.min(reach, flown + Grapple.FLIES)));
        ItemEntity thing = fetchable(p, from, to);
        Flight.Contact hit = Paths.of(p.level(), p).meet(null, from, to);
        if (thing != null && (hit == null || thing.position().distanceTo(from) < hit.at().distanceTo(from) + 0.5)) {
            bites(p, l, thing, thing.getBoundingBox().getCenter(), new Vec3(0.0, 1.0, 0.0));
            return;
        }
        if (hit != null && hit.normal().lengthSqr() > 0.0 && !hit.liquid()) {
            bites(p, l, hit.entity(), hit.at(), hit.normal());
            return;
        }
        l.was = l.at;
        l.at = to;
        flown += Grapple.FLIES;
        if (flown >= reach || hit != null && hit.liquid()) {
            loose(p, l, Grapple.MISSED);
        }
    }

    private static void bites(LocalPlayer p, Line l, Entity what, Vec3 at, Vec3 normal) {
        l.what = what;
        l.at = what == null ? at : Grapple.on(what, at);
        l.was = null;
        l.does = Grapples.HOLDS;
        l.held = 0.0f;
        noise(l, at);
        send(new Cable(p.getId(), Grapples.HOLDS, what == null ? -1 : what.getId(), l.at));
        if (what instanceof ItemEntity) {
            return; // it comes to him, not he to it
        }
        Grapple.mine = new Grapple.Pull(p, what, at, normal);
        p.setSprinting(false);
    }

    private static void noise(Line l, Vec3 at) {
        HaloSound.play(BITES, HaloSound.at(at.x, at.y, at.z), 0.9f, false, l.who);
        HaloSound.play(RINGS, HaloSound.at(at.x, at.y, at.z), 0.35f, false, l.who);
        Entity who = Minecraft.getInstance().level.getEntity(l.who);
        boolean own = who == Minecraft.getInstance().player;
        l.hums = HaloSound.loop(REELS, own ? HERE : spot -> {
            if (who == null || who.isRemoved()) {
                return false;
            }
            spot.at((float) who.getX(), (float) who.getY() + 1.0f, (float) who.getZ());
            return true;
        }, 0.6f, own, l.who);
    }

    private static void holds(LocalPlayer p, Line l) {
        if (l.what instanceof ItemEntity item) {
            if (item.isRemoved() || l.held > 3.0f) {
                loose(p, l, rest(p) / 2);
            }
            return;
        }
        Grapple.Pull pull = Grapple.mine;
        if (pull == null) {
            loose(p, l, rest(p));
            return;
        }
        if (p.input != null && p.input.keyPresses.jump() && l.held > 0.12f) {
            pull.end("leapt");
            Grapple.leap(p);
        }
        if (l.what instanceof HaloVehicleEntity v && v.distanceTo(p) < 5.5 + v.getBbWidth() * 0.5 && v.crew().offer(p) != null) {
            pull.end("there");
            ClientPlayNetworking.send(new HaloNetworking.VehicleActionPayload("mount", v.getId()));
        }
        if (pull.over() != null || pull.vaults()) {
            loose(p, l, l.what != null && !(l.what instanceof HaloVehicleEntity) ? rest(p) / 2 : rest(p));
        }
    }

    // ------------------------------------------------------------------ everybody else's

    private static void told(Cable c) {
        Minecraft mc = Minecraft.getInstance();
        Entity who = mc.level == null || mc.player != null && c.who() == mc.player.getId() ? null : mc.level.getEntity(c.who());
        if (who == null) {
            return;
        }
        Line l = LINES.computeIfAbsent(c.who(), Line::new);
        if (c.does() == Grapples.FLIES) {
            l.way = c.at().normalize();
            l.at = l.was = who.getEyePosition();
            l.what = null;
            HaloSound.play(LAUNCH, HaloSound.at(who.getX(), who.getEyeY(), who.getZ()), 0.5f, false, c.who());
        } else if (c.does() == Grapples.HOLDS) {
            l.what = c.what() < 0 ? null : mc.level.getEntity(c.what());
            l.at = c.at();
            l.was = null;
            l.held = 0.0f;
            if (c.what() < 0 || l.what != null) {
                noise(l, l.end(1.0f));
            }
        } else if (l.at != null) {
            l.at = l.was = l.end(1.0f);
            l.what = null;
            l.gone = 0.0f;
            quiet(l);
        }
        l.does = l.at == null ? Grapples.LOOSE : c.does();
    }

    // ------------------------------------------------------------------ how it looks

    /** How far it is ready again, 1 when it is; less than 0 when he has none. */
    public static float ready() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!Grapple.ready(p)) {
            return -1.0f;
        }
        int held = Grapple.reel(p).held();
        return Math.clamp((held - used + (rest > 0 ? 1.0f - rest / (float) rests : 0.0f)) / held, 0.0f, 1.0f);
    }

    /** Whether what he looks at is near enough. */
    public static boolean reaches() {
        return inReach;
    }

    public static boolean out() {
        LocalPlayer p = Minecraft.getInstance().player;
        Line l = p == null ? null : LINES.get(p.getId());
        return l != null && l.does != Grapples.LOOSE;
    }

    /** Where it comes out: his left wrist. */
    private static Vec3 wrist(Entity who, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (who == mc.player && mc.options.getCameraType().isFirstPerson()) {
            var camera = mc.gameRenderer.mainCamera();
            Vector3f at = new Vector3f(-0.40f, -0.40f, -0.38f).rotate(camera.rotation());
            return camera.position().add(at.x, at.y, at.z);
        }
        float yaw = who instanceof net.minecraft.world.entity.LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : who.getYRot(partial);
        return who.getPosition(partial).add(new Vec3(0.42, Bodies.middle(who instanceof net.minecraft.world.entity.LivingEntity l ? l : null) * 1.25, 0.45)
                .yRot((float) -Math.toRadians(yaw)));
    }

    public static void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (LINES.isEmpty() || level == null) {
            return;
        }
        if (look == null) {
            look = HaloLook.of("tether");
            if (look == null) {
                return;
            }
            bones = new Matrix4f[look.model.nodes.length];
            for (int i = 0; i < bones.length; i++) {
                bones[i] = new Matrix4f();
            }
        }
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), dt = mc.isPaused() ? 0.0f : dev.halo3mc.client.Pictures.seconds();
        Vec3 camera = mc.gameRenderer.mainCamera().position();
        for (Iterator<Line> all = LINES.values().iterator(); all.hasNext(); ) {
            Line l = all.next();
            Entity who = level.getEntity(l.who);
            if (who == null || who instanceof Player p && !p.isAlive() || l.does == Grapples.LOOSE && (l.gone += dt) > WINDS || l.at == null) {
                quiet(l);
                all.remove();
                continue;
            }
            l.held += l.does == Grapples.HOLDS ? dt : 0.0f;
            Vec3 from = wrist(who, partial), to = l.end(partial);
            if (l.does == Grapples.LOOSE) {
                to = to.lerp(from, Math.min(1.0f, l.gone / WINDS));
            }
            lay(l, from.subtract(camera), to.subtract(camera));
            BlockPos in = BlockPos.containing(from.lerp(to, 0.5));
            HaloModelDrawer.show(look, poseStack, collector, LightCoordsUtil.pack(level.getBrightness(LightLayer.BLOCK, in), level.getBrightness(LightLayer.SKY, in)), bones);
        }
    }

    /** Lays the cable from one place to another: loose while it flies, humming like a string when it has just taken hold, then taut. */
    private static void lay(Line l, Vec3 from, Vec3 to) {
        Vec3 off = to.subtract(from);
        double far = Math.max(0.05, off.length());
        Vector3f z = new Vector3f((float) (off.x / far), (float) (off.y / far), (float) (off.z / far));
        Vector3f x = Math.abs(z.y) > 0.98f ? new Vector3f(1.0f, 0.0f, 0.0f) : new Vector3f(z.z, 0.0f, -z.x).normalize();
        Vector3f y = new Vector3f(z).cross(x).normalize();
        x.set(y).cross(z).normalize();
        float loose = l.does == Grapples.HOLDS ? 0.10f * (float) Math.exp(-l.held * 7.0f) : l.does == Grapples.FLIES ? 0.16f : 0.22f;
        float clock = System.nanoTime() / 1.0e9f % 100.0f;
        // The anchor's own cable leaves it towards him.
        set(bones[0], x, y, z, to.x, to.y, to.z, true);
        if (far < 2.5) {
            bones[0].scale((float) (far / 2.5)); // nobody wants it in his face as it leaves
        }
        double before = 0.0;
        Vector3f last = null;
        for (int i = 1; i < bones.length; i++) {
            double at = Math.min(far, (i - 1) * STEP);
            float share = (float) (at / far), belly = Mth.sin(share * Mth.PI);
            float a = l.does == Grapples.HOLDS ? Mth.sin(l.held * 95.0f + share * 6.0f) : Mth.sin(share * 11.0f - clock * 26.0f);
            float b = l.does == Grapples.HOLDS ? 0.0f : Mth.cos(share * 9.0f - clock * 21.0f) * 0.6f;
            float swell = loose * belly * (float) Math.min(1.0, far / 6.0);
            Vector3f p = new Vector3f((float) (from.x + z.x * at), (float) (from.y + z.y * at), (float) (from.z + z.z * at))
                    .fma(a * swell, x).fma(b * swell, y);
            set(bones[i], x, y, z, p.x, p.y, p.z, false);
            if (last != null && at > before) {
                // Every bone looks at the next, so that the strands bend with it.
                Vector3f way = new Vector3f(p).sub(last).normalize();
                Vector3f side = new Vector3f(y).cross(way).normalize(), up = new Vector3f(way).cross(side).normalize();
                set(bones[i - 1], side, up, way, last.x, last.y, last.z, false);
            }
            before = at;
            last = p;
        }
    }

    private static void set(Matrix4f m, Vector3f x, Vector3f y, Vector3f z, double px, double py, double pz, boolean back) {
        float s = back ? -1.0f : 1.0f;
        m.set(x.x * s, x.y * s, x.z * s, 0.0f, y.x, y.y, y.z, 0.0f, z.x * s, z.y * s, z.z * s, 0.0f, (float) px, (float) py, (float) pz, 1.0f);
    }
}
