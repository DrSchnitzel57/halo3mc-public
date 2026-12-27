package dev.halo3mc;

import dev.halo3mc.HaloStarterKit.Owed;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HaloStarterKitTest {
    @Test
    void onlyEligibleDeathRestoresDeficitsWithoutReplacingRetainedGear() {
        assertEquals(Owed.NONE, Owed.afterDeath(true, true));
        assertEquals(Owed.NONE, Owed.afterDeath(false, false));
        assertEquals(new Owed(0, 1, 1), Owed.afterDeath(false, true).reconcile(1, 0, 1));
        assertEquals(new Owed(1, 0, 0), Owed.afterDeath(false, true).reconcile(0, 1, 3));
    }

    @Test
    void aLoadedProfileWithoutAMarkerIsNotANewPlayer() {
        assertEquals(new Owed(1, 1, 2), Owed.initial(false, true));
        assertEquals(Owed.NONE, Owed.initial(true, true));
        assertEquals(Owed.NONE, Owed.initial(false, false));
    }

    @Test
    void aPartialDeliverySurvivesEncodingWithoutRegrantingStashedItems() {
        var owed = Owed.KIT.reconcile(1, 0, 1);
        var encoded = Owed.CODEC.encodeStart(NbtOps.INSTANCE, owed).getOrThrow();
        var pending = Owed.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
        assertEquals(new Owed(0, 1, 1), pending.reconcile(0, 0, 0));
        var done = pending.reconcile(0, 1, 4);
        assertEquals(Owed.NONE, done.reconcile(0, 0, 0));
    }
}
