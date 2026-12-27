package dev.halo3mc.client.fx;

import java.util.List;

/** An effect a particle drags along: the smoke behind a flying ember. */
final class FxOnParticle implements FxHost {
    private final FxParticles from;
    private final float random;
    private final float correlation;
    private final FxSpot last = new FxSpot();
    private boolean gone;

    FxOnParticle(FxParticles from, float random, float correlation) {
        this.from = from;
        this.random = random;
        this.correlation = correlation;
    }

    @Override
    public void places(String name, List<FxPlace> into) {
        into.add(out -> {
            gone = !from.find(random, correlation, last);
            out.set(last);
            return true;
        });
    }

    @Override
    public boolean alive() {
        return !gone;
    }

    @Override
    public boolean inHand() {
        return from.owner.host.inHand();
    }
}
