package dev.halo3mc.client.sound;

import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.fx.FxSpot;
import dev.halo3mc.client.couch.Seats;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

/** Plays Halo's sounds the way its files say: which take, how loud, how high, how far off and how many at once. */
public final class HaloSound {
    /** Halo leaves room for a whole battle at once; Minecraft's own sounds are a good deal louder. */
    static final float LOUDER = 9.0f;
    /** Decibels more for the voices of the story, and what is left of everything else while they speak. */
    private static final float TOLD = 6.0f, HUSHED = 0.45f;
    private static float hush = 1.0f;
    /** A sound that is not ready by now has missed its moment. */
    private static final long LATE = 400_000_000L;
    private static final Map<String, List<Voice>> PLAYING = new HashMap<>();
    private static final List<Going> GOING = new ArrayList<>();
    private static final List<Runnable> READY = new ArrayList<>();
    private static final Copies COPIES = new Copies();
    /** Whose sounds are being kept up just now, or -1 for those of whoever's turn it is. */
    private static int keeping = -1;

    private static int whose() {
        return keeping >= 0 ? keeping : Seats.turn();
    }

    /** Where a scene without a world is heard from, and which way; null in a world. */
    private static org.joml.Vector3f stageEar;
    private static org.joml.Quaternionf stageLook;

    public static void ear(org.joml.Vector3f at, org.joml.Quaternionf look) {
        stageEar = at;
        stageLook = look;
    }

    /** Whether what is heard belongs to a scene without a world. */
    private static boolean staged() {
        return stageEar != null && Minecraft.getInstance().level == null;
    }

    private HaloSound() {
    }

    // ------------------------------------------------------------------ one sound being played

    private static final class Voice extends AbstractSoundInstance implements TickableSoundInstance, Echo.Heard {
        final Noise noise;
        final Noise.Take take;
        final FxPlace place;
        /** Whether it is the player's own and in his ears. */
        final boolean near;
        final int owner;
        private final float loud;
        private final float bend;
        private final FxSpot spot = new FxSpot();
        /** 0 to 1, for sounds that follow something. */
        float scale;
        /** Decibels on top, and a share of all. */
        float extra;
        float share = 1.0f;
        /** How far off it is still whole and how far it carries, when that is said of the place rather than of the sound. */
        float whole;
        float carries;
        /** Who on the couch was told of it, in which world, and whether somebody else there has the same one going. */
        final int whose = whose();
        private final Object where = Seats.where();
        private boolean mute;
        private boolean stopped;
        private boolean leaving;
        private boolean gone;
        private double farBefore = -1.0;
        private float rush = 1.0f;

        Voice(Noise noise, Noise.Take take, Identifier name, FxPlace place, float scale, boolean near, int owner, boolean round, float bend) {
            super(name, source(noise.kind.name()), SoundInstance.createUnseededRandom());
            this.noise = noise;
            this.take = take;
            this.place = place;
            this.scale = scale;
            this.near = near;
            this.owner = owner;
            this.bend = bend;
            sound = new Sound(name, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), 1, Sound.Type.FILE, false, false, 16);
            soundEvent = new WeighedSoundEvents(null);
            loud = noise.varied();
            attenuation = Attenuation.NONE;
            relative = near;
            looping = round;
            follow();
        }

        private static SoundSource source(String kind) {
            return kind.contains("dialog") ? SoundSource.VOICE : kind.startsWith("ambient") || kind.startsWith("scripted")
                    ? SoundSource.AMBIENT : kind.equals("ui") || kind.equals("game_event") ? SoundSource.UI
                    : kind.equals("music") ? SoundSource.MUSIC : SoundSource.PLAYERS;
        }

        @Override
        public boolean resolveAndSelectSound(SoundManager manager) {
            return true;
        }

        private void follow() {
            float level = noise.loud(take, scale) + loud + extra + LOUDER;
            float heard = mute ? 0.0f : share;
            if (near) {
                x = 0.0;
                y = 0.0;
                z = 0.0;
            } else {
                if (place.find(spot)) {
                    x = spot.x;
                    y = spot.y;
                    z = spot.z;
                }
                Vec3 ear = staged() ? new Vec3(stageEar) : Seats.nearest(new Vec3(x, y, z), where);
                double off = ear.distanceTo(new Vec3(x, y, z));
                heard *= carries > 0.0f ? Noise.carried(off, whole, carries) : noise.carried(off);
                if (noise.kind.doppler() > 0.0f && farBefore >= 0.0) {
                    float toward = (float) Math.clamp((farBefore - off) * 20.0, -120.0, 120.0);
                    rush += (340.0f / (340.0f - toward * noise.kind.doppler()) - rush) * 0.5f;
                }
                farBefore = off;
                if (staged()) {
                    // Nothing tells the sound engine how this scene is seen: it hears it from its own place.
                    org.joml.Vector3f to = new org.joml.Vector3f((float) (x - ear.x), (float) (y - ear.y), (float) (z - ear.z))
                            .rotate(new org.joml.Quaternionf(stageLook).conjugate());
                    relative = true;
                    x = to.x;
                    y = to.y;
                    z = to.z;
                }
            }
            boolean told = dev.halo3mc.client.story.Talks.told(noise.path);
            volume = Math.clamp(heard * (float) Math.pow(10.0, (told ? level + TOLD : level) / 20.0f), 0.0f, 1.0f) * (told ? 1.0f : hush);
            pitch = (float) Math.pow(2.0, (bend + noise.bent(scale)) / 1200.0f) * rush;
        }

        @Override
        public float echo() {
            return staged() ? -64.0f : noise.kind.echo();
        }

        @Override
        public float under() {
            return noise.kind.under();
        }

        @Override
        public boolean placed() {
            return !near && owner != AROUND && !staged();
        }

        @Override
        public boolean canStartSilent() {
            return looping;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        @Override
        public void tick() {
            if (leaving && (share -= 0.5f) <= 0.0f) {
                share = 0.0f;
                stopped = gone;
                gone = true;
            }
            follow();
        }

        private Vec3 heardAt() {
            return near ? Seats.ear(whose) : new Vec3(x, y, z);
        }

        /** Makes way for another; it takes a tenth of a second, or it would crack. */
        void leave() {
            leaving = true;
        }

        void end() {
            stopped = true;
        }
    }

    // ------------------------------------------------------------------ playing

    /**
     * Plays a sound once.
     *
     * @param scale how hard whatever made it struck, 0 to 1
     * @param near  whether it is in the player's own hands
     * @param owner number of whatever makes it; only so many of one kind come from the same thing
     */
    public static void play(String path, FxPlace place, float scale, boolean near, int owner) {
        play(path, place, scale, near, owner, 0.0f, 1.0f);
        if (owner > 0 && !near && path.contains("dialog")) {
            dev.halo3mc.client.film.act.InPlay.says(owner, null, "", seconds(path), dev.halo3mc.client.render3d.HaloAnimClock.frameSeconds(Minecraft.getInstance()));
        }
    }

    /** How long a sound lasts; a guess while it has not been read. */
    public static float seconds(String path) {
        Noise n = Noises.noise(path).getNow(null);
        return n == null ? 1.4f : n.seconds();
    }

    /** Whether there is such a sound; null while nobody knows yet. */
    public static Boolean there(String path) {
        var noise = Noises.noise(path);
        return noise.isDone() ? noise.join() != null : null;
    }

    /** A sound of the menus. */
    public static void ui(String path) {
        if (!path.isEmpty()) {
            play(path, at(0.0, 0.0, 0.0), 1.0f, true, 0);
        }
    }

    private static void play(String path, FxPlace place, float scale, boolean near, int owner, float extra, float share) {
        if (Seats.several() && owner != AROUND) {
            FxSpot at = new FxSpot();
            boolean there = !near && place.find(at);
            if (COPIES.again(path, there ? new Vec3(at.x, at.y, at.z) : Seats.ear(whose()), Seats.where(), whose(), System.nanoTime())) {
                return;
            }
        }
        CompletableFuture<Noise> coming = Noises.noise(path);
        if (coming.isDone()) {
            start(coming.join(), place, scale, near, owner, extra, share);
            return;
        }
        long asked = System.nanoTime();
        coming.thenAccept(n -> {
            synchronized (READY) {
                READY.add(() -> {
                    if (System.nanoTime() - asked < LATE) {
                        start(n, place, scale, near, owner, extra, share);
                    }
                });
            }
        });
    }

    /** Owner of what is only part of the air: no wall stands in its way. */
    private static final int AROUND = Integer.MIN_VALUE;

    /** Something of the air itself, heard from somewhere around. */
    static void around(String path, Vec3 at, float extra, float share) {
        play(path, at(at.x, at.y, at.z), 1.0f, false, AROUND, extra, share);
    }

    /** Something of the air itself that is everywhere at once. */
    static void everywhere(String path, float extra, float share) {
        play(path, at(0.0, 0.0, 0.0), 1.0f, true, AROUND, extra, share);
    }

    /** Something simply lies there. */
    public static FxPlace at(double x, double y, double z) {
        return out -> {
            out.at(x, y, z);
            return true;
        };
    }

    private static void start(Noise n, FxPlace place, float scale, boolean near, int owner, float extra, float share) {
        if (n == null || n.silent(scale)) {
            return;
        }
        float bend = n.someBend();
        Noise.Take take = n.take(bend + n.bent(scale));
        if (take == null) {
            return;
        }
        Voice v = new Voice(n, take, Noises.take(n, take, !near), place, scale, near, owner, false, bend);
        v.extra = extra;
        v.share = share;
        v.follow();
        if (v.getVolume() < 0.002f || !room(v)) {
            return;
        }
        begin(v);
    }

    private static void begin(Voice v) {
        PLAYING.computeIfAbsent(v.noise.path, k -> new ArrayList<>()).add(v);
        Minecraft.getInstance().getSoundManager().play(v);
    }

    /** Makes room among sounds of its kind, or finds that all of them matter more. */
    private static boolean room(Voice v) {
        List<Voice> all = PLAYING.get(v.noise.path);
        if (all == null) {
            return true;
        }
        SoundManager manager = Minecraft.getInstance().getSoundManager();
        all.removeIf(o -> o.stopped || o.leaving || !manager.isActive(o));
        int own = 0;
        Voice least = null;
        Voice ownFirst = null;
        for (Voice o : all) {
            if (o.owner == v.owner) {
                own++;
                ownFirst = ownFirst == null ? o : ownFirst;
            }
            least = least == null || o.getVolume() < least.getVolume() ? o : least;
        }
        if (v.noise.kind.perObject() > 0 && own >= v.noise.kind.perObject() && ownFirst != null) {
            ownFirst.leave();
            all.remove(ownFirst);
            return true;
        }
        if (v.noise.kind.perTag() > 0 && all.size() >= v.noise.kind.perTag()) {
            if (least.getVolume() > v.getVolume()) {
                return false;
            }
            least.leave();
            all.remove(least);
        }
        return true;
    }

    // ------------------------------------------------------------------ sounds that go on

    /** A sound that goes on until it is told to stop. */
    public static final class Going {
        private final FxPlace place;
        private final boolean near;
        private final int owner;
        private final int whose = whose();
        private final List<Strand> strands = new ArrayList<>();
        private Noises.Loop def;
        private float[] details = new float[0];
        private float scale = 1.0f;
        private float whole;
        private float carries;
        private boolean stopped;

        private Going(FxPlace place, boolean near, int owner) {
            this.place = place;
            this.near = near;
            this.owner = owner;
        }

        /** How strong it is, 0 to 1; what that means is up to the sound. */
        public void scale(float scale) {
            this.scale = scale;
        }

        /** Says how far off it is still whole and how far it carries. */
        public Going carries(float whole, float carries) {
            this.whole = whole;
            this.carries = carries;
            return this;
        }

        public void stop() {
            stopped = true;
        }

        private void begin(Noises.Loop loop) {
            if (loop == null) {
                stopped = true;
                return;
            }
            def = loop;
            details = new float[loop.details().size()];
            for (Noises.Track t : loop.tracks()) {
                strands.add(new Strand(this, t));
            }
            for (int i = 0; i < details.length; i++) {
                details[i] = wait(loop.details().get(i));
            }
        }

        private static float wait(Noises.Detail d) {
            return d.low() + (d.high() - d.low()) * ThreadLocalRandom.current().nextFloat();
        }

        /** One tick; false once nothing of it is left. */
        private boolean tick() {
            if (def == null) {
                return !stopped;
            }
            boolean any = false;
            for (Strand s : strands) {
                any |= s.tick(stopped);
            }
            for (int i = 0; i < details.length && !stopped; i++) {
                if ((details[i] -= 0.05f) <= 0.0f) {
                    Noises.Detail d = def.details().get(i);
                    details[i] = Math.max(0.05f, wait(d));
                    play(d.sound(), place, scale, near, owner, d.gain(), 1.0f);
                }
            }
            return any || !stopped;
        }
    }

    private static final class Strand {
        private final Going of;
        private final Noises.Track track;
        private Voice voice;
        private CompletableFuture<Noise> in;
        private CompletableFuture<Noise> loop;
        private float age;
        private float left = 1.0f;
        private boolean over;

        Strand(Going of, Noises.Track track) {
            this.of = of;
            this.track = track;
            in = track.in().isEmpty() ? CompletableFuture.completedFuture(null) : Noises.noise(track.in());
            loop = track.loop().isEmpty() ? CompletableFuture.completedFuture(null) : Noises.noise(track.loop());
            if (!track.out().isEmpty()) {
                Noises.prepare(track.out());
            }
        }

        boolean tick(boolean stopping) {
            if (over) {
                return false;
            }
            if (voice == null) {
                if (stopping) {
                    over = true;
                    return false;
                }
                if (!in.isDone() || !loop.isDone()) {
                    return true;
                }
                Noise body = loop.join();
                if (body == null) {
                    if (in.join() != null) {
                        play(track.in(), of.place, of.scale, of.near, of.owner, track.gain(), 1.0f);
                    }
                    over = true;
                    return false;
                }
                voice = new Voice(body, body.takes().isEmpty() ? null : body.takes().getFirst(), Noises.round(in.join(), body, !of.near),
                        of.place, of.scale, of.near, of.owner, true, body.someBend());
                voice.extra = track.gain();
                voice.whole = of.whole;
                voice.carries = of.carries;
                voice.share = track.fadeIn() > 0.0f ? 0.0f : 1.0f;
                voice.follow();
                Minecraft.getInstance().getSoundManager().play(voice);
                return true;
            }
            age += 0.05f;
            float in = track.fadeIn() <= 0.0f ? 1.0f : Math.min(1.0f, age / track.fadeIn());
            if (stopping) {
                if (left >= 1.0f && !track.out().isEmpty()) {
                    play(track.out(), of.place, of.scale, of.near, of.owner, track.gain(), 1.0f);
                }
                left -= track.fadeOut() <= 0.05f ? 1.0f : 0.05f / track.fadeOut();
                if (left <= 0.0f) {
                    voice.leave();
                    over = true;
                    return false;
                }
            }
            voice.scale = of.scale;
            voice.share = in * Math.max(0.0f, left);
            return true;
        }
    }

    /** Starts a sound that goes on; never null. */
    public static Going loop(String path, FxPlace place, float scale, boolean near, int owner) {
        Going g = new Going(place, near, owner);
        g.scale = scale;
        GOING.add(g);
        Noises.loop(path).thenAccept(l -> {
            synchronized (READY) {
                READY.add(() -> g.begin(l));
            }
        });
        return g;
    }

    // ------------------------------------------------------------------ keeping it up

    /** Once a picture: whatever has come in since is played at once. */
    public static void frame() {
        List<Runnable> now;
        synchronized (READY) {
            if (READY.isEmpty()) {
                return;
            }
            now = List.copyOf(READY);
            READY.clear();
        }
        now.forEach(Runnable::run);
    }

    public static void tick() {
        if (Minecraft.getInstance().level == null) {
            frame();
        }
        if (Minecraft.getInstance().isPaused()) {
            return;
        }
        // While somebody of the story speaks, everything else steps back a little.
        hush += (dev.halo3mc.client.story.Talks.on() ? HUSHED - hush : 1.0f - hush) * 0.15f;
        for (Iterator<Going> it = GOING.iterator(); it.hasNext(); ) {
            Going g = it.next();
            keeping = g.whose;
            if (!g.tick()) {
                it.remove();
            }
        }
        keeping = -1;
        if (Seats.several()) {
            hushDoubles();
        }
    }

    /** What two on the couch have going for the same thing, an engine or a fire, is heard once: in his own ears, if it is in anybody's. */
    private static void hushDoubles() {
        List<Voice> all = new ArrayList<>();
        for (Going g : GOING) {
            for (Strand s : g.strands) {
                if (s.voice != null) {
                    s.voice.mute = false;
                    all.add(s.voice);
                }
            }
        }
        for (int i = 0; i < all.size(); i++) {
            Voice one = all.get(i);
            for (int k = i + 1; k < all.size() && !one.mute; k++) {
                Voice two = all.get(k);
                if (!two.mute && one.whose != two.whose && one.where == two.where && one.noise == two.noise
                        && one.heardAt().distanceToSqr(two.heardAt()) <= Copies.ASIDE * Copies.ASIDE) {
                    (two.near && !one.near ? one : two).mute = true;
                }
            }
        }
    }

    /** Somebody has got up from the couch: what only he was told of ends. */
    public static void leaves(int who) {
        for (Going g : GOING) {
            if (g.whose == who) {
                g.stop();
                g.strands.forEach(s -> {
                    if (s.voice != null) {
                        s.voice.end();
                    }
                });
            }
        }
        GOING.removeIf(g -> g.whose == who);
        PLAYING.values().forEach(all -> all.stream().filter(v -> v.whose == who).forEach(Voice::leave));
    }

    /** Ends a sound wherever it is heard. */
    public static void end(String path) {
        var voices = PLAYING.get(path);
        if (voices != null) {
            voices.forEach(Voice::leave);
        }
    }

    public static void stopDialogue() {
        PLAYING.forEach((path, voices) -> {
            if (path.contains("story/")) voices.forEach(Voice::leave);
        });
    }

    public static void clear() {
        GOING.forEach(Going::stop);
        GOING.forEach(g -> g.strands.forEach(s -> {
            if (s.voice != null) {
                s.voice.end();
            }
        }));
        GOING.clear();
        PLAYING.values().forEach(all -> all.forEach(Voice::end));
        PLAYING.clear();
        synchronized (READY) {
            READY.clear();
        }
    }
}
