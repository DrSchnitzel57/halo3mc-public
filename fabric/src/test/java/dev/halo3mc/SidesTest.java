package dev.halo3mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloFactions.Ability;
import dev.halo3mc.entity.HaloFactions.Team;
import org.junit.jupiter.api.Test;

/** Who fights whom. */
class SidesTest {
    @Test
    void everybodyFightsWhoeverIsNotWithHim() {
        for (HaloFactions a : HaloFactions.values()) {
            for (HaloFactions b : HaloFactions.values()) {
                boolean aloof = a.has(Ability.RETALIATES_ONLY) || b.has(Ability.RETALIATES_ONLY);
                // Sentinels leave the UNSC's soldiers alone, though not whoever comes in armour.
                boolean spared = a.team() == Team.FORERUNNER && b.team() == Team.UNSC || a.team() == Team.UNSC && b.team() == Team.FORERUNNER;
                assertEquals(a.team() != b.team() && !aloof && !spared, a.hostileTo(b), a + " and " + b);
                assertEquals(a.hostileTo(b), b.hostileTo(a), "both ways: " + a + " and " + b);
            }
        }
    }

    @Test
    void playersAreFoughtByAllButTheirOwn() {
        for (HaloFactions f : HaloFactions.values()) {
            assertEquals(f.team() != Team.UNSC && !f.has(Ability.RETALIATES_ONLY), f.fightsPlayers(), f.id());
        }
        assertFalse(HaloSettings.creativeAggro(), "nobody is hunted in creative unless he asks for it");
    }
}
