package dev.halo3mc.client.film;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.fx.FxHost;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.model.HaloInputs;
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

        Player(Reel.Actor as, HaloAssembly body) {
            this.as = as;
            this.body = body;
            pose = new HaloPose(body.hull.machine.skeleton);
            body.parts.forEach(part -> part.machine.values.mood(mood));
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

    private Film(Reel reel) {
        this.reel = reel;
        origin = scene().at();
        turned.set(scene().turn());
    }

    /** @return null when the files lack it */
    public static Film start(String name) {
        Reel reel = Reel.get(name);
        stop();
        on = reel == null ? null : new Film(reel);
        return on;
    }

    public static void stop() {
        if (on != null) {
            on.hung.forEach(Hung::stop);
            on.heard.forEach(HaloSound::end);
            on = null;
        }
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
            origin = scene().at();
            turned.set(scene().turn());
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
            ready = there(scene()) || waited > PATIENCE;
        } else if (scene + 1 < reel.scenes.size()) {
            there(reel.scenes.get(scene + 1));
        }
        return ready;
    }

    /** Reads what a scene needs, somebody new in every picture. */
    private boolean there(Reel.Scene s) {
        boolean all = true;
        if (s.shots().stream().anyMatch(x -> x.out() != null)) {
            all = dev.halo3mc.client.sky.HaloSky.uploaded();
        }
        s.shots().forEach(x -> x.plays().forEach(p -> HaloMotions.get(p.graph())));
        for (Reel.Actor a : s.actors()) {
            boolean known = !asked.add(s.name() + "/" + a.name());
            Player who = player(s, a);
            if (!known) {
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
            }
        }
        int number = 0;
        double left = frame;
        List<Reel.Shot> all = scene().shots();
        while (number < all.size() - 1 && left >= all.get(number).frames()) {
            left -= all.get(number++).frames();
        }
        within = left;
        origin = scene().at();
        turned.set(scene().turn());
        if (number != shot) {
            shot = number;
            hung.forEach(Hung::stop);
            hung.clear();
            hang(all.get(shot));
        }
        cue(all);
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
        for (Reel.Play p : now.plays()) {
            int i = p.who();
            Player who = player(scene(), scene().actors().get(i));
            HaloMotions graph = who == null || p.graph().isEmpty() ? null : HaloMotions.get(p.graph());
            HaloMotions.Motion m = graph == null ? null : graph.named(p.motion());
            if (who == null || m == null && !p.graph().isEmpty()) {
                continue;
            }
            HaloInputs values = who.body.hull.machine.values;
            for (Reel.Value v : now.values()) {
                if (v.on() == i) {
                    values.set(v.name(), v.at(within));
                }
            }
            light(now, i, who);
            who.body.update(held ? 0.0f : Pictures.seconds());
            Matrix4f there = p.place() == null ? root : new Matrix4f(root).mul(p.place().at(within));
            if (m == null) {
                who.body.place(there);
            } else {
                Matrix4f[] bones = HaloPose.matrices(who.pose.skeleton.size());
                who.pose.rest().play(m, (float) Math.clamp(p.from() + within * p.rate(), 0.0, m.frames - 1.0));
                speak(who);
                who.pose.place(there, bones);
                who.body.place(bones);
            }
            FxModels.begin(FxModels.FILM - i);
            who.body.draw(poseStack, collector, 0x00F00000);
            FxModels.end();
        }
        poseStack.popPose();
        for (Hung h : hung) {
            if (h.stops == null) {
                h.stops = FxWorld.INSTANCE.keep(h.what, h);
            }
        }
    }

    private final float[] mouth = new float[Lips.SHAPES];

    /** Moves his lips, if it is he who says something just now. */
    private void speak(Player who) {
        int before = 0;
        for (Reel.Shot s : scene().shots()) {
            for (Reel.Cue c : s.lines()) {
                double since = (frame - before - c.at()) / Reel.RATE;
                if (c.mouth() != null && since > -0.3 && since < HaloSound.seconds(c.sound()) + 0.3 && who.as.name().replace("cin_", "").equals(c.who())) {
                    c.mouth().at(since, mouth);
                    String id = who.as.id();
                    Lips.wear(who.pose, id.substring(id.indexOf(':') + 1, id.lastIndexOf('/')), mouth);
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

    /** Towards a light that Bungie placed by the camera: degrees round its axis, and from in front of what it looks at. */
    private static Vector3f way(float round, float front) {
        double r = Math.toRadians(round), f = Math.toRadians(front);
        return new Vector3f((float) (Math.sin(f) * Math.cos(r)), (float) (Math.sin(f) * Math.sin(r)), (float) Math.cos(f))
                .rotate(Minecraft.getInstance().gameRenderer.mainCamera().rotation());
    }

    /** What falls on somebody: a share of the room's light, and what Bungie set up for this shot, which goes by the camera. */
    private static void light(Reel.Shot now, int number, Player who) {
        who.mood.reset();
        boolean first = true;
        for (Reel.Light l : now.light()) {
            if (l.on() != number) {
                continue;
            }
            who.mood.room = first ? l.room() : Math.min(who.mood.room, l.room());
            first = false;
            for (Reel.Around a : l.around()) {
                who.mood.add(way(a.round(), a.front()), a.colour(), a.soft());
            }
        }
    }
}
