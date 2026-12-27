package dev.halo3mc.client.sound;

import dev.halo3mc.match.Pod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/** The air about a falling pod, for whoever sits in it. */
public final class PodWind extends AbstractTickableSoundInstance {
    private static PodWind now;
    private final Pod pod;

    private PodWind(Pod pod) {
        super(SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.pod = pod;
        looping = true;
        delay = 0;
        relative = true;
        volume = 0.05f;
        pitch = 0.7f;
    }

    /** Call every tick. */
    public static void tick(Minecraft mc) {
        if (mc.player != null && mc.player.getVehicle() instanceof Pod p && (now == null || now.isStopped() || now.pod != p)) {
            now = new PodWind(p);
            mc.getSoundManager().play(now);
        }
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != pod || pod.isRemoved()) {
            stop();
            now = null;
            return;
        }
        float fast = (float) Math.clamp((pod.yo - pod.getY()) / 2.5, 0.0, 1.0);
        volume += ((fast < 0.02f ? 0.0f : 0.35f + 0.65f * fast) - volume) * 0.2f;
        pitch = 0.6f + 0.6f * fast;
    }
}
