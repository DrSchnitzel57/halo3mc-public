package dev.halo3mc;

import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HaloSpartanModeTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrapAttributes() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static AttributeInstance attribute(double base) {
        return new AttributeInstance(Holder.direct(new RangedAttribute("test", base, 0, 10)), a -> {});
    }

    @Test
    void aLongerStrideLeavesOtherModsBasesAndModifiersAlone() {
        var step = attribute(0.8);
        var foreign = new AttributeModifier(Identifier.fromNamespaceAndPath("other", "boots"),
                0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        step.addPermanentModifier(foreign);
        for (int i = 0; i < 2; i++) {
            HaloSpartanMode.stride(step, true);
            assertEquals((0.8 + 0.45) * 1.5, step.getValue(), 1e-6);
            assertEquals(0.8, step.getBaseValue());
        }
        HaloSpartanMode.stride(step, false);
        assertEquals(0.8 * 1.5, step.getValue(), 1e-6);
        assertTrue(step.getPermanentModifiers().contains(foreign));
    }

    @Test
    void onlyNumbersThisModOnceSavedAreUndone() {
        var jump = attribute(0.56f);
        HaloSpartanMode.restore(jump, 0.56f, 0.42f);
        assertEquals(0.42, jump.getBaseValue(), 1e-6);
        var other = attribute(0.65);
        HaloSpartanMode.restore(other, 0.56f, 0.42f);
        assertEquals(0.65, other.getBaseValue());
    }

    @Test
    void explicitPreferenceOverridesDefaultAndClientMirrorHasNoVote() {
        UUID id = UUID.randomUUID();
        try {
            HaloSpartanMode.setOnClient(id, false);
            assertFalse(HaloSpartanMode.isOn(id));
            assertTrue(HaloSpartanMode.effective(null, true));
            assertFalse(HaloSpartanMode.effective(null, false));
            assertTrue(HaloSpartanMode.effective(true, false));
            assertFalse(HaloSpartanMode.effective(false, true));
        } finally {
            HaloSpartanMode.clearClient();
        }
        assertTrue(HaloSpartanMode.isOn(id));
    }
}
