package dev.halo3mc.arms;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.mind.Minds;

/**
 * How much somebody can take, in Halo's own points and in seconds.
 *
 * @param shieldAfter   how long his shield waits after a hit
 * @param shieldSeconds how long it then takes to fill
 * @param bodyAfter     the same for the body, 0 when it does not mend by itself
 */
public record Vigour(float body, float shield, float shieldAfter, float shieldSeconds, float bodyAfter, float bodySeconds) {
    /** The Master Chief, for as long as nobody's Halo files say so themselves. */
    private static final Vigour CHIEF = new Vigour(45.0f, 70.0f, 5.0f, 2.0f, 10.0f, 5.0f);

    /** A Spartan or an Elite somebody plays; both take the same. */
    public static Vigour player() {
        Arms.Body b = Arms.get().body("player_spartan");
        return b == null || b.shield <= 0.0f ? CHIEF
                : new Vigour(b.vitality, b.shield, b.shieldAfter, b.shieldSeconds, b.healAfter, b.healSeconds);
    }

    /** One of Halo's creatures: its rank says how much, and where that says nothing, its body does. */
    public static Vigour of(HaloFactions who, HaloDifficulty tier) {
        if (who == HaloFactions.SPARTAN) {
            return player(); // whoever thinks for him, his armour is the same as everybody's
        }
        Minds.Vitality v = Minds.get().mind(who.id()).vitality;
        boolean most = tier == HaloDifficulty.LEGENDARY;
        float body = most && v.legendaryBodyVitality() > 0.0f ? v.legendaryBodyVitality() : v.normalBodyVitality();
        float shield = most && v.legendaryShieldVitality() > 0.0f ? v.legendaryShieldVitality() : v.normalShieldVitality();
        Arms.Body b = Arms.get().body(who.modelId());
        // What swarms has no rank, only a skin, and one shot goes through that.
        if (body <= 0.0f || b != null && b.key.endsWith(".creature")) {
            return b == null || b.vitality <= 0.0f ? new Vigour(CHIEF.body, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f)
                    : new Vigour(b.vitality, b.shield, b.shieldAfter, b.shieldSeconds, 0.0f, 0.0f);
        }
        return new Vigour(body, shield, v.shieldRechargeDelayTime(), v.shieldRechargeTime(), 0.0f, 0.0f);
    }

    /** The body in Minecraft's points. */
    public float health() {
        return Math.max(1.0f, body * Arms.HEALTH);
    }

    /** What of the shield comes back in a second. */
    public float shieldGain() {
        return shieldSeconds <= 0.0f ? 0.0f : shield / shieldSeconds;
    }
}
