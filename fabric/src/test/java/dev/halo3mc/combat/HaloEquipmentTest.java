package dev.halo3mc.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HaloEquipmentTest {
    @Test
    void elevenPiecesOfWhichTwoAreWorn() {
        assertEquals(11, HaloEquipment.IDS.size());
        for (String id : HaloEquipment.IDS) {
            assertEquals(id.equals("active_camo") || id.equals("invincibility"), HaloEquipment.worn(id), id);
        }
    }

    @Test
    void aCloakThatRanOutIsForgottenOnce() {
        assertFalse(HaloEquipment.cloakExpiryDue(99, 100, false), "not before its time");
        assertTrue(HaloEquipment.cloakExpiryDue(100, 100, false));
        assertFalse(HaloEquipment.cloakExpiryDue(101, 100, true), "the game may be a moment late");
        assertTrue(HaloEquipment.cloakExpiryDue(100 + HaloEquipment.CLOAK_SETTLE_TICKS, 100, true), "but something else hides him then");
    }
}
