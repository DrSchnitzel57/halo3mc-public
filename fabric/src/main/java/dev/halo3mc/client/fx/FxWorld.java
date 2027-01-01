package dev.halo3mc.client.fx;

import dev.halo3mc.client.Pictures;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.joml.Matrix3f;

/** Every Halo effect going on around the player. */
public final class FxWorld {
    public static FxWorld INSTANCE = new FxWorld();
    /** Beyond this nobody would see it start. */
    private static final double FARTHEST = 400.0;
    private static final int MOST = 700;

    private record Waiting(FxTags.Ref ref, FxHost host, float since) { }

    private final List<FxPlaying> playing = new ArrayList<>();
    private final List<FxPlaying> fresh = new ArrayList<>();
    private final List<Waiting> waiting = new ArrayList<>();
    final FxFrame frame = new FxFrame();
    /** What the effects around the player do to the whole picture. */
    final ScreenLook screen = new ScreenLook();
    private Object level;
    private float time;
    /** Set while the effects of a scene without a world go on. */
    private boolean staged;
    /** When set, everything goes on until this moment and then stands still, for taking pictures. */
    public float hold = Float.NaN;
    /** The last frame's numbers, for the frame report. */
    public int lastPlaying;
    public long lastNanosSpent;

    private FxWorld() {
    }

    /** Plays an effect, or with its kind behind a dot any other part of one, on something as soon as its files are in. */
    public void play(String path, FxHost host) {
        play(FxTags.Ref.of(path), host);
    }

    void play(FxTags.Ref ref, FxHost host) {
        start(ref, host);
    }

    /** The same, for whoever has to stop it again. Null when it has to wait for its files. */
    FxPlaying start(FxTags.Ref ref, FxHost host) {
        if (ref == null || Minecraft.getInstance().level == null && !staged || playing.size() + fresh.size() > MOST) {
            return null;
        }
        if (ref.kind().equals("material_effects")) {
            FxSpot at = new FxSpot();
            List<FxPlace> places = new ArrayList<>();
            host.places("", places);
            if (!places.isEmpty() && places.getFirst().find(at)) {
                FxShots.touch(ref.path(), dev.halo3mc.arms.Touches.KNOCK_SMALL, FxShots.under(at), host);
            }
            return null;
        }
        if (ref.kind().equals("sound")) {
            return begin(new FxPlaying(new FxTags.Effect(ref), host));
        }
        if (!FxLibrary.ready(ref.kind(), ref.path())) {
            if (waiting.size() < 200) {
                waiting.add(new Waiting(ref, host, time));
            }
            return null;
        }
        if (!ref.kind().equals("effect")) {
            return begin(new FxPlaying(new FxTags.Effect(ref), host));
        }
        FxTags.Effect def = FxLibrary.effect(ref.path());
        return def == null ? null : begin(new FxPlaying(def, host));
    }

    /** Starts something its owner keeps; null as long as its files are not in, when it is to be asked again. */
    FxPlaying hang(FxTags.Ref ref, FxHost host) {
        FxPlaying p = ref == null || !ref.kind().equals("sound") && !FxLibrary.ready(ref.kind(), ref.path()) ? null : start(ref, host);
        if (p != null) {
            p.worn = true;
        }
        return p;
    }

    /** Plays something that goes on until it is stopped. @return what stops it; null as long as its files are not in, when it is to be asked again */
    public Runnable keep(String path, FxHost host) {
        FxPlaying p = hang(FxTags.Ref.of(path), host);
        return p == null ? null : p::stop;
    }

    private FxPlaying begin(FxPlaying p) {
        fresh.add(p);
        return p;
    }

    /** Reads an effect's files ahead of time. */
    public void prepare(String path) {
        FxTags.Ref ref = FxTags.Ref.of(path);
        if (ref != null && !ref.kind().equals("sound")) {
            FxLibrary.ready(ref.kind(), ref.path());
        }
    }

    /** Seconds effects have run. */
    public float time() {
        return time;
    }

    float distance(FxSpot spot) {
        return frame.distance(spot.x, spot.y, spot.z);
    }

    FxPlaying onStage(FxTags.Ref ref, FxHost host) {
        staged = true;
        return hang(ref, host);
    }

    void offStage() {
        if (staged) {
            staged = false;
            dev.halo3mc.client.sound.HaloSound.ear(null, null);
            clear();
        }
    }

    /** Does what {@link #update} does for a scene without a world. */
    void stage(org.joml.Vector3f eye, Matrix3f look, float dt) {
        time = (time + dt) % 3600.0f;
        frame.begin(eye.x, eye.y, eye.z, look, time);
        FxLights.INSTANCE.clear();
        screen.clear();
        arrive();
        FxLibrary.warm();
        FxLibrary.simmer(700_000L);
        run(dt);
        for (FxPlaying p : playing) {
            p.gather(frame);
        }
    }

    /** Starts what has been waiting for its files. */
    private void arrive() {
        for (int i = waiting.size() - 1; i >= 0; i--) {
            Waiting w = waiting.get(i);
            if (FxLibrary.ready(w.ref().kind(), w.ref().path())) {
                waiting.remove(i);
                if (time - w.since() < 1.5f && w.host().alive()) {
                    start(w.ref(), w.host());
                }
            } else if (time < w.since()) {
                waiting.remove(i);
            }
        }
    }

    private void run(float step) {
        playing.removeIf(p -> !p.step(step));
        // An effect may start others while it runs.
        for (int guard = 0; guard < 4 && !fresh.isEmpty(); guard++) {
            List<FxPlaying> starting = new ArrayList<>(fresh);
            fresh.clear();
            for (FxPlaying p : starting) {
                if (p.step(0.0f)) {
                    playing.add(p);
                }
            }
        }
    }

    /** Moves everything on and gathers what there is to draw. Call once a frame, after the models were placed. */
    public void update() {
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        float dt = Pictures.seconds();
        if (mc.level != level) {
            staged = false;
            clear();
            level = mc.level;
        }
        if (mc.level == null) {
            return;
        }
        if (!Float.isNaN(hold)) {
            dt = Math.clamp(hold - time, 0.0f, Math.min(dt, 0.034f));
        }
        time = (time + dt) % 3600.0f;
        var camera = mc.gameRenderer.mainCamera();
        var eye = camera.position();
        frame.begin(eye.x, eye.y, eye.z, camera.rotation().get(new Matrix3f()), time);
        FxLights.INSTANCE.clear();
        screen.clear();
        FxModels.attach();
        arrive();
        FxLibrary.warm();
        FxLibrary.simmer(700_000L);
        run(dt);
        FxMarks.INSTANCE.update(dt);
        for (FxPlaying p : playing) {
            p.gather(frame);
        }
        FxMarks.INSTANCE.gather(frame);
        torch(mc, camera);
        dev.halo3mc.client.film.Film.lamps(FxLights.INSTANCE.lights, FxLights.INSTANCE.sheets);
        lastPlaying = playing.size();
        lastNanosSpent = System.nanoTime() - now;
    }

    /** The player's own flashlight, which shines from his eyes while he looks out of them; everybody else's hangs on his model. */
    private void torch(Minecraft mc, net.minecraft.client.Camera camera) {
        if (mc.player == null || !mc.options.getCameraType().isFirstPerson() || camera.entity() != mc.player || !dev.halo3mc.combat.Flashlight.on(mc.player)
                || !FxLibrary.ready("light", TORCH)) {
            return;
        }
        FxTags.Lamp def = FxLibrary.lamp(TORCH);
        float[] c = new float[3], in = new float[FxValue.INPUTS];
        def.colour.colour(in, c);
        float bright = def.bright.at(in);
        var eye = camera.position();
        FxLights.INSTANCE.lights.add(new FxLights.Light(eye.x, eye.y, eye.z, def.reach, def.soft, c[0] * bright, c[1] * bright, c[2] * bright,
                new org.joml.Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation()), def.fov, def.gel));
    }

    private static final String TORCH = "objects/characters/masterchief/flashlight_1p";

    /** What is playing right now, for looking into it. */
    public List<String> names() {
        return playing.stream().map(FxPlaying::toString).toList();
    }

    /** Grows whenever everything stopped at once, for whoever keeps something going. */
    int swept;

    public void clear() {
        swept++;
        playing.clear();
        fresh.clear();
        waiting.clear();
        frame.batches.clear();
        screen.clear();
        FxMarks.INSTANCE.clear();
        FxModels.clear();
    }

    /** After the resource packs changed. */
    public void reload() {
        clear();
        FxLibrary.clear();
        FxTags.Material.clear();
        FxZone.clear();
        dev.halo3mc.client.model.Shimmer.INSTANCE.reload();
        FxRenderer.INSTANCE.clear();
    }

    /** Whether something is too far off to bother starting. */
    static boolean beyond(double x, double y, double z) {
        var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
        return eye.distanceToSqr(x, y, z) > FARTHEST * FARTHEST;
    }
}
