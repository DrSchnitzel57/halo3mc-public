package dev.halo3mc.client.fx;

import dev.halo3mc.client.sound.HaloSound;

/** A sound that goes on for as long as whatever makes it. */
final class FxVoice extends FxActor {
    private final HaloSound.Going going;

    FxVoice(FxPlaying owner, FxPlaying.Spot spot, String path) {
        super(owner, spot);
        going = HaloSound.loop(path, spot.place, owner.a, owner.host.inHand(), java.lang.System.identityHashCode(owner));
    }

    @Override
    boolean step(float dt, float age, boolean runs) {
        going.scale(owner.a);
        if (!runs) {
            going.stop();
        }
        return runs;
    }

    @Override
    void gather(FxFrame frame) {
    }
}
