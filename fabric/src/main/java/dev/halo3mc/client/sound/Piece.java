package dev.halo3mc.client.sound;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;

/** A piece of Halo's music that has been asked for: it starts once its files are in, and leaves the way they say. */
final class Piece {
    /** Halo mixes its music under everything else; Minecraft keeps its own a little louder. */
    private static final float LOUDER = 3.0f;

    private static final class Voice extends AbstractSoundInstance implements TickableSoundInstance {
        final Tune tune;
        private float share;
        private float to = 1.0f;
        private final float comes;
        private float goes = 1.0f;
        private boolean stopped;
        private boolean started;

        Voice(Tune tune, Identifier name, float comes, SoundSource source) {
            super(name, source, SoundInstance.createUnseededRandom());
            this.tune = tune;
            this.comes = comes;
            share = comes <= 0.0f ? 1.0f : 0.0f;
            sound = new Sound(name, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), 1, Sound.Type.FILE, true, false, 16);
            soundEvent = new WeighedSoundEvents(name, null);
            attenuation = Attenuation.NONE;
            relative = true;
            looping = false;
            volume = share;
        }

        @Override
        public WeighedSoundEvents getOrResolve(SoundManager manager) {
            return soundEvent;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        @Override
        public void tick() {
            share = to > share ? Math.min(to, share + 0.05f / Math.max(0.05f, comes)) : Math.max(to, share - 0.05f / Math.max(0.05f, goes));
            volume = share * share;
            stopped |= to <= 0.0f && share <= 0.0f;
        }

        void leave(float seconds) {
            to = 0.0f;
            goes = seconds;
        }
    }

    final String path;
    private final SoundSource source;
    private final float loud;
    private final List<Voice> voices = new ArrayList<>();
    private Noises.Loop def;
    private boolean heavy;
    private boolean leaving;
    private boolean failed;
    private int wait;

    /** @param loud decibels on top of what the files say */
    Piece(String path, SoundSource source, float loud) {
        this.path = path;
        this.source = source;
        this.loud = loud;
    }

    private static float times(float decibels) {
        return (float) Math.pow(10.0, decibels / 20.0f);
    }

    private static CompletableFuture<Noise> noise(String path) {
        return path.isEmpty() ? CompletableFuture.completedFuture(null) : Noises.noise(path);
    }

    /** One tick; false once nothing of it is left. */
    boolean tick() {
        if (failed) {
            return false;
        }
        if (def == null) {
            CompletableFuture<Noises.Loop> coming = Noises.loop(path);
            if (!coming.isDone()) {
                return !leaving;
            }
            def = coming.join();
            if (def == null || def.tracks().isEmpty() || leaving) {
                failed = true;
                return false;
            }
            for (Noises.Track t : def.tracks()) {
                noise(t.in());
                noise(t.loop());
                noise(t.otherLoop());
                noise(t.out());
                noise(t.otherOut());
            }
        }
        SoundManager manager = Minecraft.getInstance().getSoundManager();
        if (voices.isEmpty()) {
            for (Noises.Track t : def.tracks()) {
                if (!noise(t.in()).isDone() || !noise(t.loop()).isDone() || !noise(t.otherLoop()).isDone()) {
                    return !leaving;
                }
            }
            if (wait-- > 0) {
                return !leaving;
            }
            for (Noises.Track t : def.tracks()) {
                Tune tune = new Tune(noise(t.in()), noise(t.loop()), noise(t.otherLoop()), times(t.gain() + loud + LOUDER));
                tune.heavy = heavy;
                Voice v = new Voice(tune, Noises.tune(tune), t.fadeIn(), source);
                if (manager.play(v) == SoundEngine.PlayResult.NOT_STARTED) {
                    // The sound engine is not up yet, or has no channel to spare.
                    voices.forEach(o -> o.stopped = true);
                    voices.clear();
                    wait = 20;
                    return !leaving;
                }
                voices.add(v);
            }
            return true;
        }
        boolean any = false;
        for (Voice v : voices) {
            v.started |= manager.isActive(v);
            any |= !v.stopped && (!v.started || manager.isActive(v));
        }
        return any;
    }

    /** Whether its heavier takes are to be heard from the next time round on. */
    void heavy(boolean heavy) {
        this.heavy = heavy;
        voices.forEach(v -> v.tune.heavy = heavy);
    }

    /** Whether any of it has been handed to the sound engine. */
    boolean sounds() {
        return !voices.isEmpty();
    }

    /** Ends it the way it was written to end: with its last notes over the fading rest, or by fading alone. */
    void leave() {
        if (leaving) {
            return;
        }
        leaving = true;
        List<Voice> ends = new ArrayList<>();
        for (int i = 0; i < voices.size(); i++) {
            Noises.Track t = def.tracks().get(i);
            String out = heavy && !t.otherOut().isEmpty() ? t.otherOut() : t.out();
            voices.get(i).leave(t.fadeOut() > 0.05f ? t.fadeOut() : out.isEmpty() ? 4.0f : 0.8f);
            if (!out.isEmpty()) {
                Tune tune = new Tune(noise(out), CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(null), times(t.gain() + loud + LOUDER));
                tune.last = true;
                Voice v = new Voice(tune, Noises.tune(tune), 0.0f, source);
                ends.add(v);
                Minecraft.getInstance().getSoundManager().play(v);
            }
        }
        voices.addAll(ends);
    }

    /** Silence, now. */
    void stop() {
        leaving = true;
        failed = true;
        voices.forEach(v -> {
            v.stopped = true;
            Minecraft.getInstance().getSoundManager().stop(v);
        });
    }
}
