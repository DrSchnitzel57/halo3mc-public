package dev.halo3mc.client.film;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.fx.FxHost;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.sound.Lips;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Plays one of Halo's cutscenes in the world around the player: its actors, their light, what is heard, and the camera. It can be stopped
 * and set to any moment.
 */
public final class Film {
    /** One of the cast. */
    private static final class Player {
        final Reel.Actor as;
        final HaloAssembly body;
        final HaloPose pose;
        final HaloInputs.Mood mood = new HaloInputs.Mood();
        boolean here;
        /** Whether he has a face that moves by itself. */
        final boolean walks;
        /** The folder of his body, which his face is beside. */
        final String face;
        /** What he has in his right hand, or null. */
        final dev.halo3mc.client.render3d.Halo3Mesh gun;
        final dev.halo3mc.client.motion.HaloThing thing;
        final Matrix4f grip = new Matrix4f();
        final HaloInputs gunValues = new HaloInputs();
        /** His bones in the world, when he acts by himself. */
        final Matrix4f[] placed;
        /** What his feet sound like. */
        final String surfaces;

        Player(Reel.Actor as, HaloAssembly body) {
            this.as = as;
            this.body = body;
            var made = dev.halo3mc.arms.Arms.get().body(as.id().startsWith("film:") ? as.id().contains("/marine") ? "marine" : "" : as.id());
            surfaces = made == null ? "" : made.surfaces;
            pose = new HaloPose(body.hull.machine.skeleton);
            body.parts.forEach(part -> part.machine.values.mood(mood));
            if (as.paint() >= 0) {
                body.parts.forEach(part -> part.wear(dev.halo3mc.client.HaloActor.painted(as.paint()), dev.halo3mc.client.HaloActor.paint(as.paint())));
            }
            var entry = HaloModels.entry(as.id());
            String model = entry == null || entry.modelPath() == null ? "" : entry.modelPath();
            walks = model.contains("/characters/") && !as.floats();
            face = model.contains("/") ? model.substring(0, model.lastIndexOf('/')) : "";
            gun = as.holds().isEmpty() ? null : dev.halo3mc.client.render3d.Halo3Mesh.named(as.holds());
            placed = HaloPose.matrices(body.hull.machine.skeleton.size());
            thing = gun == null ? null : new dev.halo3mc.client.motion.HaloThing(gun.look().model, gun.look().object);
        }
    }

    /** Something that goes on for as long as its shot. */
    private final class Hung implements FxHost {
        final String what;
        final Player on;
        final String marker;
        final Reel.Lamp lamp;
        Runnable stops;
        boolean over;

        Hung(String what, Player on, String marker, Reel.Lamp lamp) {
            this.lamp = lamp;
            this.what = what;
            this.on = on;
            this.marker = marker;
        }

        @Override
        public void places(String name, List<FxPlace> into) {
            String mark = name.isEmpty() ? marker : name;
            Matrix4f at = new Matrix4f();
            if (mark.isEmpty() || on.body.hull.machine.marker(mark, at) != null) {
                into.add(out -> {
                    Matrix4f now = mark.isEmpty() ? on.body.hull.machine.bones[0] : on.body.hull.machine.marker(mark, at);
                    out.at(origin.x + now.m30(), origin.y + now.m31(), origin.z + now.m32());
                    now.get3x3(out.turn).normal();
                    if (lamp != null && lamp.far() > 0.0f) {
                        Vector3f way = lamp.worn() ? out.turn.getColumn(2, new Vector3f()).negate() : way(lamp.round(), lamp.front());
                        out.at(out.x + way.x * lamp.far(), out.y + way.y * lamp.far(), out.z + way.z * lamp.far());
                        if (!lamp.worn()) {
                            out.facing(-way.x, -way.y, -way.z);
                        }
                    }
                    return true;
                });
            }
        }

        @Override
        public boolean alive() {
            return !over;
        }

        void stop() {
            over = true;
            if (stops != null) {
                stops.run();
                stops = null;
            }
        }
    }

    /** Seconds until it begins without what is still missing. */
    private static final float PATIENCE = 20.0f;

    /** The one that is on. */
    private static Film on;

    public final Reel reel;
    private final Map<String, Player> cast = new HashMap<>();
    private final java.util.Set<String> asked = new java.util.HashSet<>();
    private final List<Hung> hung = new ArrayList<>();
    private final java.util.Set<String> heard = new java.util.HashSet<>();
    private int scene;
    private int shot = -1;
    /** Pictures into the scene, and into its shot. */
    private double frame;
    private double within;
    /** The last picture whose sounds have been heard. */
    private double told = -1.0;
    private boolean held;
    /** Whether somebody else has the clock. */
    private boolean led;
    private boolean ready;
    private float waited;
    private Vec3 origin = Vec3.ZERO;
    private final Quaternionf turned = new Quaternionf();

    /** Where it plays when it has no room of its own: on the ground there, its -z along the way somebody looks. */
    private final Vec3 here;
    private final float way;
    /** Whether it is one of ours that is made for the open, and not one of Halo's that somebody only looks at. */
    private final boolean outside;
    /** The last shot that somebody was missing from. */
    private int lacks = -1;
    /** The ground as it was when the scene began, by column: what is taken out of the way for it changes nothing of that. */
    private final Map<Long, Double> floors = new HashMap<>();
    private final Map<Reel.Scene, Clearing> room = new HashMap<>();

    private Film(Reel reel, Vec3 here, float yaw) {
        this.reel = reel;
        this.here = here;
        way = facing(yaw);
        outside = reel.room.isEmpty() && (reel.name.startsWith("curtain") || Cut.known(reel.name));
        settle();
    }

    /** @return null when the files lack it */
    public static Film start(String name, Vec3 here, float yaw) {
        Reel reel = Reel.get(name);
        stop();
        on = reel == null ? null : new Film(reel, here, yaw);
        return on;
    }

    /** Starts one that somebody has just written. */
    public static Film start(Reel reel, Vec3 here, float yaw) {
        stop();
        on = new Film(reel, here, yaw);
        return on;
    }

    private void settle() {
        if (reel.room.isEmpty()) {
            origin = here;
            turned.rotationY(way);
        } else {
            origin = scene().at();
            turned.set(scene().turn());
        }
    }

    /** Whether no sky is over the stage, so that it is the same there at any hour. */
    private boolean under(net.minecraft.client.multiplayer.ClientLevel level) {
        return !level.dimensionType().hasSkyLight() || level.getBrightness(net.minecraft.world.level.LightLayer.SKY, net.minecraft.core.BlockPos.containing(here.x, here.y + 1.5, here.z)) < 3;
    }

    /** What light there is for them: that of the day, or where no sky ever is, of whatever burns there. */
    private int lit() {
        var level = Minecraft.getInstance().level;
        if (!outside || level == null || !under(level)) {
            return 0x00F00000;
        }
        int near = 0;
        for (int i = 0; i < 9; i++) {
            near = Math.max(near, level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, net.minecraft.core.BlockPos.containing(here.x + (i % 3 - 1) * 3, here.y + 2.5, here.z + (i / 3 - 1) * 3)));
        }
        return net.minecraft.util.LightCoordsUtil.pack(Math.clamp(near, 11, 14), 0);
    }

    /** How much higher than where it plays the ground is at a place, which counts from there; not a number where it goes down too far to see. */
    private double under(float x, float z) {
        return under(here, x, z);
    }

    /** The same of a place in front of whoever stands there and looks that way, before a scene is played there. */
    public static double rises(Vec3 here, float yaw, double x, double z) {
        Vector3f w = new Quaternionf().rotationY(facing(yaw)).transform(new Vector3f((float) x, 0.0f, (float) z));
        return under(here, w.x, w.z);
    }

    /** Where that place is. */
    public static Vec3 place(Vec3 here, float yaw, double x, double y, double z) {
        Vector3f w = new Quaternionf().rotationY(facing(yaw)).transform(new Vector3f((float) x, (float) y, (float) z));
        return here.add(w.x, w.y, w.z);
    }

    private static float facing(float yaw) {
        return (float) Math.toRadians(180.0 - yaw);
    }

    private static double under(Vec3 here, float x, float z) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return 0.0;
        }
        double sum = 0.0;
        for (int i = 0; i < 4; i++) {
            sum += floor(here, level, (int) Math.floor(here.x + x + (i % 2 - 0.5) * 0.5), (int) Math.floor(here.z + z + (i / 2 - 0.5) * 0.5));
        }
        return sum / 4.0 - here.y;
    }

    /** What one stands on there, near the height it plays at, which may be a deck or a roof; not a number where there is nothing. */
    private static double floor(Vec3 here, net.minecraft.client.multiplayer.ClientLevel level, int x, int z) {
        if (on == null || on.here != here) {
            return finds(here, level, x, z);
        }
        return on.floors.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, k -> finds(here, level, x, z));
    }

    /** The height of one column. */
    double floorAt(int x, int z) {
        return floor(here, Minecraft.getInstance().level, x, z);
    }

    /** A place of the stage in the world. */
    Vec3 world(Vector3f at) {
        Vector3f w = out(at);
        return origin.add(w.x, w.y, w.z);
    }

    private static double finds(Vec3 here, net.minecraft.client.multiplayer.ClientLevel level, int x, int z) {
        int y = (int) Math.floor(here.y + 0.01) + 2, most = 9;
        var at = new net.minecraft.core.BlockPos.MutableBlockPos(x, y, z);
        if (solid(level, at)) {
            while (most-- > 0 && solid(level, at.move(0, 1, 0))) {
            }
            return most < 0 ? here.y : at.getY();
        }
        for (int i = 0; i < most + 2; i++) {
            if (solid(level, at.move(0, -1, 0))) {
                return at.getY() + Math.min(1.0, level.getBlockState(at).getCollisionShape(level, at).max(net.minecraft.core.Direction.Axis.Y));
            }
        }
        if (dev.halo3mc.client.map.Maps.entering()) {
            // One of Halo's floors, which is not made of blocks.
            Vec3 over = new Vec3(x + 0.5, here.y + 1.4, z + 0.5);
            double free = dev.halo3mc.arms.Paths.free(level, over, over.add(0.0, -4.0, 0.0));
            return free < 1.0 && free > 0.0 ? over.y - 4.0 * free : Double.NaN;
        }
        return Double.NaN;
    }

    private static boolean solid(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.BlockPos at) {
        var s = level.getBlockState(at);
        return !s.isAir() && !dev.halo3mc.frontier.SitePiece.grown(s) && !s.getCollisionShape(level, at).isEmpty();
    }

    public static void stop() {
        if (on != null) {
            on.hung.forEach(Hung::stop);
            on.heard.forEach(HaloSound::end);
            if (on.rumble != null) {
                on.rumble.stop();
            }
            on.room.values().forEach(Clearing::back);
            on = null;
        }
    }

    /** Whether somebody is not to be seen because one of our scenes plays where he stands. */
    public static boolean hides(net.minecraft.world.entity.Entity who) {
        return on != null && on.outside && on.ready && on.shot >= 0 && ((who instanceof net.minecraft.world.entity.player.Player || who instanceof dev.halo3mc.entity.HaloMobEntity
                || who instanceof dev.halo3mc.entity.HaloCorpse || who instanceof net.minecraft.world.entity.item.ItemEntity)
                && who.position().distanceToSqr(on.here) < 90.0 * 90.0
                // A cow or a village's golem may be seen farther off, but does not walk in front of the camera.
                || who instanceof dev.halo3mc.dropship.HaloDropship && who.position().distanceToSqr(on.here) < 150.0 * 150.0 // the last one of the fight, on its way out
                || who instanceof dev.halo3mc.vehicle.HaloVehicleEntity && who.position().distanceToSqr(on.here) < 13.0 * 13.0 // whatever somebody has parked there
                || who instanceof net.minecraft.world.entity.LivingEntity && (who.position().distanceToSqr(on.here) < 15.0 * 15.0
                || who.position().distanceToSqr(Minecraft.getInstance().gameRenderer.mainCamera().position()) < 8.0 * 8.0));
    }

    /** Whether a fire there burns without smoke: that would stand before the faces. */
    public static boolean clears(net.minecraft.core.BlockPos fire) {
        return on != null && on.outside && fire.distToCenterSqr(on.here.x, on.here.y, on.here.z) < 12.0 * 12.0;
    }

    /** Whether its picture is what one sees by now. */
    public boolean shows() {
        return ready && shot >= 0;
    }

    /** Whether it belongs where it plays, and one goes on there afterwards. */
    public boolean stays() {
        return outside;
    }

    public static Film now() {
        return on;
    }

    public Reel.Scene scene() {
        return reel.scenes.get(scene);
    }

    /** How long all of it is, in seconds. */
    public double seconds() {
        return reel.scenes.stream().mapToInt(Reel.Scene::frames).sum() / (double) Reel.RATE;
    }

    /** Has it follow somebody else's clock. @param seconds since its beginning */
    public void at(double seconds) {
        double left = seconds * Reel.RATE;
        int number = 0;
        while (number < reel.scenes.size() - 1 && left >= reel.scenes.get(number).frames()) {
            left -= reel.scenes.get(number++).frames();
        }
        led = true;
        if (number != scene) {
            scene = number;
            shot = -1;
            told = -1.0;
        }
        frame = left;
        ready();
        step(0.0f);
    }

    /** Goes to a moment. @param seconds into the scene; @param stands whether it stays there */
    public void to(int scene, double seconds, boolean stands) {
        if (scene != this.scene) {
            this.scene = scene;
            shot = -1;
            ready = false;
            waited = 0.0f;
            settle();
        }
        frame = seconds * Reel.RATE;
        told = frame;
        held = stands;
    }

    /** @return whether the last scene is over */
    public boolean over() {
        return !held && scene == reel.scenes.size() - 1 && frame >= scene().frames();
    }

    /** Reads what this scene needs. @return whether it can be shown; nobody waits for ever */
    public boolean ready() {
        if (!ready) {
            waited += Pictures.seconds();
            ready = there(scene()) && clears(scene(), 40_000_000L) || waited > PATIENCE;
            if (ready && room.containsKey(scene())) {
                room.get(scene()).begins();
            }
        } else if (scene + 1 < reel.scenes.size() && there(reel.scenes.get(scene + 1))) {
            clears(reel.scenes.get(scene + 1), 1_500_000L);
        }
        return ready;
    }

    /** Goes through a scene that plays in the open before it is seen, for what is in its way. @return whether that is done */
    private boolean clears(Reel.Scene s, long nanos) {
        if (!outside || s.troupe() == null) {
            return true;
        }
        bodies(s);
        return room.computeIfAbsent(s, k -> new Clearing(this, k)).goes(nanos);
    }

    /** Reads what a scene needs, as much of it in every picture as goes unnoticed. */
    private boolean there(Reel.Scene s) {
        boolean all = true;
        long from = System.nanoTime();
        if (s.shots().stream().anyMatch(x -> x.out() != null)) {
            all = dev.halo3mc.client.sky.HaloSky.uploaded();
        }
        s.shots().forEach(x -> x.plays().forEach(p -> HaloMotions.get(p.graph())));
        if (s.troupe() != null) {
            s.troupe().faces((i, pose) -> face(s, i, pose));
            s.troupe().parts.stream().map(p -> p.number).filter(i -> s.troupe().graph(i).length() > 1).forEach(i -> HaloMotions.get(s.troupe().graph(i)));
        }
        for (Reel.Actor a : s.actors()) {
            boolean known = !asked.add(s.name() + "/" + a.name());
            Player who = player(s, a);
            if (!known && System.nanoTime() - from > 3_000_000L) {
                return false;
            }
            all &= who == null || who.body.parts.stream().allMatch(part -> part.look().ready());
        }
        return all;
    }

    private Player player(Reel.Scene in, Reel.Actor a) {
        return cast.computeIfAbsent(in.name() + "/" + a.name(), k -> {
            HaloAssembly body = HaloAssembly.of(a.id());
            if (body == null) {
                dev.halo3mc.Halo3Mod.LOGGER.warn("Nobody can play {} in {}", a.id(), reel.name);
            }
            return body == null ? null : new Player(a, body);
        });
    }

    /** Gives those who act by themselves their bodies, each as soon as it is there. */
    private void bodies(Reel.Scene s) {
        for (int i = 0; i < s.actors().size(); i++) {
            if (!s.troupe().ready(i)) {
                Player who = player(s, s.actors().get(i));
                if (who != null) {
                    s.troupe().body(i, who.body.hull.machine.skeleton, g -> g.equals("?") ? who.body.hull.machine.graph : HaloMotions.get(g));
                }
            }
        }
    }

    /** What somebody's face does just now who acts by himself. */
    private void face(Reel.Scene s, int number, HaloPose pose) {
        Player who = player(s, s.actors().get(number));
        if (who != null && who.walks) {
            Lips.lids(pose, who.face, frame / Reel.RATE, number);
            speak(who, pose, true);
        }
    }

    /** From the stage into the world. */
    private Vector3f out(Vector3f v) {
        return turned.transform(new Vector3f(v));
    }

    float stageGround(float x, float z) {
        Vector3f w = out(new Vector3f(x, 0.0f, z));
        double y = under(w.x, w.z);
        return Double.isNaN(y) ? Float.NaN : (float) y;
    }

    /** How much of the way between two places of the stage nothing stands in. */
    private float clear(Vector3f from, Vector3f to) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return 1.0f;
        }
        Vector3f a = out(from), b = out(to);
        Vec3 start = origin.add(a.x, a.y, a.z), end = origin.add(b.x, b.y, b.z);
        double hull = dev.halo3mc.client.map.Maps.entering() ? dev.halo3mc.arms.Paths.free(mc.level, start, end) : 1.0;
        if (hull < 1.0) {
            return (float) hull;
        }
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(start, end, net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? 1.0f : (float) (hit.getLocation().distanceTo(start) / Math.max(end.distanceTo(start), 1.0e-3));
    }

    // ------------------------------------------------------------------ time

    /** Moves it on by the time since the last picture. */
    private void step(float dt) {
        if (!held && !led) {
            frame += dt * Reel.RATE;
            if (frame >= scene().frames() && scene < reel.scenes.size() - 1) {
                frame -= scene().frames();
                scene++;
                shot = -1;
                told = -1.0;
                room.values().forEach(Clearing::back);
                if (room.containsKey(scene())) {
                    room.get(scene()).begins();
                }
            }
        }
        int number = 0;
        double left = frame;
        List<Reel.Shot> all = scene().shots();
        while (number < all.size() - 1 && left >= all.get(number).frames()) {
            left -= all.get(number++).frames();
        }
        within = left;
        settle();
        if (scene().troupe() != null) {
            bodies(scene());
            scene().troupe().at(frame / Reel.RATE, outside ? this::stageGround : null);
            noises();
        }
        if (number != shot) {
            shot = number;
            hung.forEach(Hung::stop);
            hung.clear();
            hang(all.get(shot));
        }
        cue(all);
    }

    private static final String RUMBLE = "sound/levels/110_hc/hc_escape_rumble/hc_escape_rumble", BLAST = "sound/visual_fx/h3_lrg_explosion";
    private HaloSound.Going rumble;
    private float shaking;

    /** What nobody has to write down: feet that come down, and the thunder of whatever shakes the place. */
    private void noises() {
        for (dev.halo3mc.client.film.act.Troupe.Part p : scene().troupe().parts) {
            if (p.falls == 0 || held || !p.here(frame / Reel.RATE)) {
                continue;
            }
            Player who = player(scene(), scene().actors().get(p.number));
            if (who != null && !who.surfaces.isEmpty()) {
                Vector3f at = new Vector3f(p.stands());
                float floor = outside ? stageGround(at.x, at.z) : 0.0f;
                Vec3 w = world(at.add(0.0f, Float.isNaN(floor) ? 0.0f : floor, 0.0f));
                dev.halo3mc.client.fx.FxShots.touch(who.surfaces, p.speed() > 3.2f ? dev.halo3mc.arms.Touches.RUN : dev.halo3mc.arms.Touches.WALK, dev.halo3mc.client.fx.FxShots.under(w),
                        new dev.halo3mc.client.fx.FxImpact(w.add(0.0, 0.02, 0.0), new Vec3(0.0, 1.0, 0.0), Vec3.ZERO, 1.0f, 1.0f));
            }
        }
        float hard = held ? 0.0f : scene().troupe().shaken(frame / Reel.RATE);
        if (hard > 0.45f && shaking < 0.15f) {
            HaloSound.play(BLAST, HaloSound.at(0.0, 0.0, 0.0), Math.min(1.0f, 0.35f + hard * 0.5f), true, FxModels.FILM);
        }
        if (hard > 0.04f && rumble == null) {
            rumble = HaloSound.loop(RUMBLE, HaloSound.at(0.0, 0.0, 0.0), 0.0f, true, FxModels.FILM);
        }
        if (rumble != null) {
            rumble.scale(Math.min(1.0f, 0.25f + hard * 1.1f));
            if (hard < 0.02f) {
                rumble.stop();
                rumble = null;
            }
        }
        shaking = hard;
    }

    private void hang(Reel.Shot now) {
        for (Reel.Light light : now.light()) {
            Player who = light.on() < 0 ? null : player(scene(), scene().actors().get(light.on()));
            if (who != null) {
                light.lamps().forEach(l -> hung.add(new Hung(l.light() + ".light", who, light.marker(), l)));
            }
        }
    }

    private void cue(List<Reel.Shot> all) {
        int before = 0;
        for (Reel.Shot s : all) {
            double from = told - before, to = frame - before;
            if (!held && to >= 0.0 && from < s.frames()) {
                for (List<Reel.Cue> cues : List.of(s.lines(), s.sounds())) {
                    for (Reel.Cue c : cues) {
                        if (c.at() > from && c.at() <= to && c.sound().startsWith("-")) {
                            HaloSound.end(c.sound().substring(1));
                        } else if (c.at() > from && c.at() <= to) {
                            HaloSound.play(c.sound(), HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, FxModels.FILM);
                            heard.add(c.sound());
                        }
                    }
                }
                for (Reel.Effect e : s.effects()) {
                    Player who = e.on() < 0 ? null : player(scene(), scene().actors().get(e.on()));
                    if (who != null && e.at() > from && e.at() <= to) {
                        FxWorld.INSTANCE.play(e.effect(), new Hung(e.effect(), who, e.marker(), null));
                    }
                }
            }
            before += s.frames();
        }
        told = frame;
    }

    /** What is being said, or nothing. */
    public String said() {
        String now = "";
        int before = 0;
        for (Reel.Shot s : scene().shots()) {
            for (Reel.Cue c : s.lines()) {
                if (!c.says().isEmpty() && frame >= before + c.at() && frame < before + c.at() + (HaloSound.seconds(c.sound()) + 0.4) * Reel.RATE) {
                    now = c.says();
                }
            }
            before += s.frames();
        }
        return now;
    }

    /** The words there are instead of a picture, or null. */
    public Title title() {
        if (!ready || shot < 0 || scene().shots().get(shot).title().isEmpty()) {
            return null;
        }
        Reel.Shot now = scene().shots().get(shot);
        double since = within / Reel.RATE, left = now.frames() / (double) Reel.RATE - since;
        return new Title(now.title(), (float) Math.clamp(Math.min((since - 0.7) / 0.9, (left - 0.5) / 0.8), 0.0, 1.0));
    }

    /** How black the picture is, 0 to 1. */
    public float black() {
        if (!ready) {
            return 1.0f;
        }
        float now = 0.0f;
        int before = 0;
        for (Reel.Shot s : scene().shots()) {
            for (Reel.Fade f : s.fades()) {
                double since = frame - before - f.at();
                if (since >= 0.0) {
                    float to = f.out() ? 1.0f : 0.0f;
                    now += (to - now) * (f.over() <= 0 ? 1.0f : (float) Math.min(since / f.over(), 1.0));
                }
            }
            before += s.frames();
        }
        return now;
    }

    // ------------------------------------------------------------------ the camera

    /** Where the camera is in the world. @return how wide it sees from top to bottom, in degrees */
    public float eye(Vector3f from, Quaternionf turn) {
        if (scene().shots().get(Math.max(shot, 0)).eye() instanceof dev.halo3mc.client.film.act.Screenplay.Eyes own) {
            double across = own.lens().at(own.since() + within / Reel.RATE, scene().line(), this::clear, outside ? this::stageGround : null, from, turn);
            float hard = scene().troupe().shaken(frame / Reel.RATE);
            if (hard > 0.001f) {
                Cut.shake(hard, (float) (frame / Reel.RATE), from, turn);
            }
            from.rotate(turned);
            turn.premul(turned);
            return (float) Math.toDegrees(2.0 * Math.atan(Math.tan(across / 2.0) * 9.0 / 16.0));
        }
        float wide = scene().shots().get(Math.max(shot, 0)).eye().at(within, from, turn);
        from.rotate(turned);
        turn.premul(turned);
        return (float) Math.toDegrees(wide);
    }

    public Vec3 origin() {
        return origin;
    }

    // ------------------------------------------------------------------ what is seen

    /** Before the camera is placed: how far it has got. */
    public static void frame() {
        if (on != null && !on.led && on.ready()) {
            on.step(Pictures.seconds());
        }
    }

    public static void draw(PoseStack poseStack, SubmitNodeCollector collector) {
        if (on != null && on.shot >= 0) {
            on.show(poseStack, collector);
        }
    }

    private void show(PoseStack poseStack, SubmitNodeCollector collector) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Reel.Shot now = scene().shots().get(shot);
        Matrix4f root = new Matrix4f().rotation(turned);
        poseStack.pushPose();
        poseStack.translate(origin.x - camera.position().x, origin.y - camera.position().y, origin.z - camera.position().z);
        if (scene().troupe() != null) {
            act(now, root, poseStack, collector);
        }
        for (Reel.Play p : now.plays()) {
            int i = p.who();
            Player who = player(scene(), scene().actors().get(i));
            HaloMotions graph = who == null || p.graph().isEmpty() ? null : HaloMotions.get(p.graph());
            HaloMotions.Motion m = graph == null ? null : graph.named(p.motion());
            if (who == null || m == null && !p.graph().isEmpty()) {
                if (lacks != shot) {
                    lacks = shot;
                    dev.halo3mc.Halo3Mod.LOGGER.warn("Film {} {}: {} is not there, for want of {}", scene().name(), shot, scene().actors().get(i).name(), who == null ? "a model" : p.motion());
                }
                continue;
            }
            HaloInputs values = who.body.hull.machine.values;
            for (Reel.Value v : now.values()) {
                if (v.on() == i) {
                    values.set(v.name(), v.at(within));
                }
            }
            light(now, i, who, turned);
            who.body.update(held ? 0.0f : Pictures.seconds());
            if (m == null) {
                who.body.place(root);
            } else {
                Matrix4f[] bones = HaloPose.matrices(who.pose.skeleton.size());
                double at = p.from() + within * p.rate();
                who.pose.rest().play(m, (float) Math.clamp(at, 0.0, m.frames - 1.0));
                boolean bare = who.walks && !p.graph().startsWith(who.face + "/");
                if (bare) {
                    Lips.lids(who.pose, who.face, frame / Reel.RATE, i); // somebody else's motions know nothing of his face
                }
                speak(who, who.pose, bare);
                who.pose.place(root, bones);
                who.body.place(bones);
            }
            FxModels.begin(FxModels.FILM - i);
            who.body.draw(poseStack, collector, lit());
            if (who.gun != null && who.body.hull.machine.marker("right_hand", who.grip) != null) {
                dev.halo3mc.client.render3d.Halo3MeshRenderer.renderPosed(who.gun, poseStack, collector, lit(), who.thing.place(who.grip, who.gunValues));
            }
            FxModels.end();
        }
        poseStack.popPose();
        for (Hung h : hung) {
            if (h.stops == null) {
                h.stops = FxWorld.INSTANCE.keep(h.what, h);
            }
        }
    }

    /** Those who act by themselves, as they stand just now. */
    private void act(Reel.Shot now, Matrix4f root, PoseStack poseStack, SubmitNodeCollector collector) {
        var troupe = scene().troupe();
        double t = frame / Reel.RATE;
        for (var part : troupe.parts) {
            Player who = player(scene(), scene().actors().get(part.number));
            if (who == null || part.bones == null || !part.here(t)) {
                continue;
            }
            part.values.stream().map(v -> v.name()).distinct().forEach(name -> {
                float v = dev.halo3mc.client.film.act.Troupe.value(part, name, t);
                if (!Float.isNaN(v)) {
                    who.body.hull.machine.values.set(name, v);
                }
            });
            light(now, part.number, who, turned);
            who.body.update(held ? 0.0f : Pictures.seconds());
            for (int b = 0; b < who.placed.length; b++) {
                root.mulAffine(part.bones[b], who.placed[b]);
            }
            who.body.place(who.placed);
            FxModels.begin(FxModels.FILM - part.number);
            who.body.draw(poseStack, collector, lit());
            if (who.gun != null && part.armed(t) && who.body.hull.machine.marker("right_hand", who.grip) != null) {
                dev.halo3mc.client.render3d.Halo3MeshRenderer.renderPosed(who.gun, poseStack, collector, lit(), who.thing.place(who.grip, who.gunValues));
            }
            FxModels.end();
        }
    }

    private final float[] mouth = new float[Lips.SHAPES];

    /** Moves his lips, if it is he who says something just now. @param shut whether he has his mouth shut otherwise */
    private void speak(Player who, HaloPose pose, boolean shut) {
        int before = 0;
        for (Reel.Shot s : scene().shots()) {
            for (Reel.Cue c : s.lines()) {
                double since = (frame - before - c.at()) / Reel.RATE;
                if (c.mouth() != null && since > -0.3 && since < HaloSound.seconds(c.sound()) + 0.3 && who.as.name().replace("cin_", "").equals(c.who())) {
                    c.mouth().at(since, mouth);
                    if (shut) {
                        Lips.speaks(pose, who.face, mouth);
                    } else {
                        Lips.wear(pose, who.face, mouth);
                    }
                    return;
                }
            }
            before += s.frames();
        }
    }

    /** What is out there just now, or null for whatever sky the map has. */
    public static dev.halo3mc.client.sky.HaloSky.Space space() {
        if (on == null) {
            return dev.halo3mc.client.story.FallView.space();
        }
        if (on.shot < 0 || !on.ready) {
            return null;
        }
        Reel.Out out = on.scene().shots().get(on.shot).out();
        if (out == null) {
            return null;
        }
        var space = out.at(on.within);
        on.turned.transform(space.sun());
        on.turned.transform(space.middle());
        on.turned.transform(space.through());
        return space;
    }

    /** Adds the lamps that hang over a stage to those that burn in the world just now. @param sheets those that shine on figures alone */
    public static void lamps(List<dev.halo3mc.client.fx.FxLights.Light> into, List<dev.halo3mc.client.fx.FxLights.Light> sheets) {
        if (on == null || on.shot < 0 || !on.ready || on.scene().troupe() == null) {
            return;
        }
        for (var l : on.scene().lamps().at(on.frame / Reel.RATE, on.scene().troupe())) {
            Vector3f at = on.out(l.at());
            into.add(new dev.halo3mc.client.fx.FxLights.Light(on.origin.x + at.x, on.origin.y + at.y, on.origin.z + at.z, l.reach(), 1.0f, l.colour().x, l.colour().y, l.colour().z,
                    l.way() == null ? null : on.out(l.way()), l.cone(), false));
        }
        if (on.outside && on.scene().shots().get(on.shot).eye() instanceof dev.halo3mc.client.film.act.Screenplay.Eyes own) {
            on.sheet(own.lens(), sheets);
        }
    }

    /**
     * Out there nobody has set up any lamps, and with the sun behind somebody his face would be black. So somebody holds up a white sheet beside the camera, as one
     * does: the nearer the camera the more comes from it, and never more than the hour can give.
     */
    private void sheet(dev.halo3mc.client.film.act.Lens lens, List<dev.halo3mc.client.fx.FxLights.Light> sheets) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        float high = dev.halo3mc.client.model.HaloLighting.height();
        // At night it is the moon that is helped, as films do: cooler, and with an edge of light round whoever stands before the dark.
        boolean under = under(level);
        float night = under ? 0.0f : Math.clamp(-high / 0.18f, 0.0f, 1.0f);
        float day = under ? 0.38f : Math.clamp((high + 0.2f) / 0.2f, 0.34f, 0.7f) * (1.0f - 0.4f * level.getRainLevel(1.0f));
        float much = day * switch (lens.kind) {
            case TIGHT, CLOSE -> 1.0f;
            case MEDIUM, OVER, TWO, LEAD -> 0.8f;
            default -> 0.5f;
        };
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        float far = 7.0f;
        Vector3f at = way(128.0f, 52.0f).mul(far * 1.6f).add(new Vector3f(0.0f, 0.0f, -3.0f).rotate(camera.rotation()));
        sheets.add(new dev.halo3mc.client.fx.FxLights.Light(camera.position().x + at.x, camera.position().y + at.y, camera.position().z + at.z, 400.0f, 400.0f, (1.0f - 0.22f * night) * much, 0.92f * much, (0.80f + 0.34f * night) * much, null, 0.0f, false));
        if (night > 0.0f) {
            Vector3f edge = way(-40.0f, 142.0f).mul(40.0f).add(new Vector3f(0.0f, 0.0f, -3.0f).rotate(camera.rotation()));
            float some = 0.5f * night;
            sheets.add(new dev.halo3mc.client.fx.FxLights.Light(camera.position().x + edge.x, camera.position().y + edge.y, camera.position().z + edge.z, 400.0f, 400.0f, 0.62f * some, 0.82f * some, 1.15f * some, null, 0.0f, false));
        }
    }

    /** Towards a light that Bungie placed by the camera: degrees round its axis, and from in front of what it looks at. */
    private static Vector3f way(float round, float front) {
        double r = Math.toRadians(round), f = Math.toRadians(front);
        return new Vector3f((float) (Math.sin(f) * Math.cos(r)), (float) (Math.sin(f) * Math.sin(r)), (float) Math.cos(f))
                .rotate(Minecraft.getInstance().gameRenderer.mainCamera().rotation());
    }

    /** What falls on somebody: a share of the room's light, and what Bungie set up for this shot, which goes by the camera. */
    private static void light(Reel.Shot now, int number, Player who, Quaternionf turned) {
        who.mood.reset();
        boolean first = true;
        for (Reel.Light l : now.light()) {
            if (l.on() != number) {
                continue;
            }
            who.mood.room = first ? l.room() : Math.min(who.mood.room, l.room());
            first = false;
            for (Reel.Around a : l.around()) {
                who.mood.add(a.from() != null ? turned.transform(new Vector3f(a.from())) : way(a.round(), a.front()), a.colour(), a.soft());
            }
        }
    }
}
