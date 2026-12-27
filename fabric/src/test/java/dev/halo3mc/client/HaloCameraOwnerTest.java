package dev.halo3mc.client;

import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The camera owner is the ONE place that decides the player perspective (plan Phase 4): heavy
 * weapons force Halo's over-the-shoulder carry, ordinary third-person gunplay gets shoulder
 * framing, and the user's own F5 choice survives every forced mode. These gates pin the pure
 * decision core; the mixin applies the resolved offset to the real camera.
 */
class HaloCameraOwnerTest {

    @Test
    void heavyWeaponsForceTheShoulderCarry() {
        // The set follows the plan/source carry semantics per weapon, not an "all launchers"
        // grouping: the recovered plan names missile pod + flamethrower for automatic
        // shoulder-third-person carry.
        assertTrue(HaloCameraOwner.heavyCarry("missile_pod"));
        assertTrue(HaloCameraOwner.heavyCarry("flamethrower"));
    }

    @Test
    void ordinaryWeaponsKeepTheUsersPerspective() {
        assertFalse(HaloCameraOwner.heavyCarry("battle_rifle"));
        assertFalse(HaloCameraOwner.heavyCarry("assault_rifle"));
        assertFalse(HaloCameraOwner.heavyCarry("energy_sword"));
        assertFalse(HaloCameraOwner.heavyCarry(null));
        // Rocket launcher: Halo 3 shoulders the tube IN first person (FP model rests on the
        // shoulder, muzzle offset already high) -- forcing third person would contradict it.
        assertFalse(HaloCameraOwner.heavyCarry("rocket_launcher"));
        // Fuel rod gun: the Brute fires it from the hip, held at the side -- no shoulder carry.
        assertFalse(HaloCameraOwner.heavyCarry("fuel_rod_gun"));
    }

    @Test
    void whoeverIsSeenFromBehindOnFootIsSeenOverTheShoulder() {
        assertTrue(HaloCameraOwner.shoulderActive(false, true));
        assertFalse(HaloCameraOwner.shoulderActive(true, true), "the vehicle chase owns the camera while riding");
        assertFalse(HaloCameraOwner.shoulderActive(false, false), "first person has no shoulder to frame");
    }

    @Test
    void aHeavyWeaponForcesThirdPersonAndRestoresIntentOnSwap() {
        // Intent first person; heavy weapon in hand -> forced third person...
        var forced = HaloCameraOwner.nextState(CameraType.FIRST_PERSON, null,
                CameraType.FIRST_PERSON, true);
        assertEquals(CameraType.THIRD_PERSON_BACK, forced.apply());
        assertEquals(CameraType.THIRD_PERSON_BACK, forced.forcedType());
        assertEquals(CameraType.FIRST_PERSON, forced.userIntent(),
                "the user's intent is remembered, not overwritten");
        // ...switch to an ordinary weapon -> the remembered intent comes back.
        var restored = HaloCameraOwner.nextState(forced.userIntent(), forced.forcedType(),
                CameraType.THIRD_PERSON_BACK, false);
        assertEquals(CameraType.FIRST_PERSON, restored.apply());
        assertNull(restored.forcedType());
    }

    @Test
    void aUserPerspectiveChangeBecomesTheIntent() {
        // While we force third person (heavy carry), the user presses F5 to first person:
        // that change IS the new intent, and the forced flag is released.
        var after = HaloCameraOwner.nextState(CameraType.FIRST_PERSON,
                CameraType.THIRD_PERSON_BACK, CameraType.FIRST_PERSON, false);
        assertEquals(CameraType.FIRST_PERSON, after.userIntent());
        assertNull(after.forcedType());
        assertNull(after.apply(), "the camera already shows the intent");
    }

    @Test
    void aUserChosenThirdPersonIsNotRecordedAsForced() {
        // The user prefers third person and boards a vehicle: we never forced anything, so
        // leaving the vehicle must NOT yank them back to first person.
        var riding = HaloCameraOwner.nextState(CameraType.THIRD_PERSON_BACK, null,
                CameraType.THIRD_PERSON_BACK, true);
        assertNull(riding.forcedType());
        assertNull(riding.apply());
        var left = HaloCameraOwner.nextState(riding.userIntent(), riding.forcedType(),
                CameraType.THIRD_PERSON_BACK, false);
        assertNull(left.apply(), "no persistent forced first person after a dismount");
    }

    @Test
    void aManualThirdPersonViewIsLearnedAsTheIntent() {
        // The user's original view is third person (they pressed F5 before touching any Halo
        // weapon, while nothing was forced). The intent machine must LEARN that perspective,
        // not keep a stale first-person default.
        var learned = HaloCameraOwner.nextState(CameraType.FIRST_PERSON, null,
                CameraType.THIRD_PERSON_BACK, false);
        assertEquals(CameraType.THIRD_PERSON_BACK, learned.userIntent(),
                "a manual perspective change while nothing is forced becomes the intent");
        assertNull(learned.apply(), "the camera already shows the learned intent");
    }

    @Test
    void aHeavyCarryHandsBackTheOriginalThirdPersonView() {
        // Original view third-person FRONT: the pod forces THIRD_PERSON_BACK for the carry,
        // and switching to stone must restore the user's OWN front view, not a default FP.
        var learned = HaloCameraOwner.nextState(CameraType.FIRST_PERSON, null,
                CameraType.THIRD_PERSON_FRONT, false);
        assertEquals(CameraType.THIRD_PERSON_FRONT, learned.userIntent());
        var forced = HaloCameraOwner.nextState(learned.userIntent(), learned.forcedType(),
                CameraType.THIRD_PERSON_FRONT, true);
        assertEquals(CameraType.THIRD_PERSON_BACK, forced.apply());
        var stone = HaloCameraOwner.nextState(forced.userIntent(), forced.forcedType(),
                CameraType.THIRD_PERSON_BACK, false);
        assertEquals(CameraType.THIRD_PERSON_FRONT, stone.apply(),
                "the user's original view (third-person front) is restored on the context change");
    }

    @Test
    void aThirdPersonUserIsNeverYankedToFirstPersonByAHeavyCycle() {
        // Third-person user picks up the pod (already third person: nothing forced) and puts
        // it down again: the view must simply stay where the user had it.
        var learned = HaloCameraOwner.nextState(CameraType.FIRST_PERSON, null,
                CameraType.THIRD_PERSON_BACK, false);
        var carrying = HaloCameraOwner.nextState(learned.userIntent(), learned.forcedType(),
                CameraType.THIRD_PERSON_BACK, true);
        assertNull(carrying.forcedType(), "already third person: nothing to force");
        var stone = HaloCameraOwner.nextState(carrying.userIntent(), carrying.forcedType(),
                CameraType.THIRD_PERSON_BACK, false);
        assertNull(stone.apply(), "the original third-person view is kept, not yanked to first");
    }

    @Test
    void theChaseStaysForcedUntilThePullInSettles() {
        // Dismount: riding is false but the chase is still retracting (wantForce stays true via
        // exitingChase), so the perspective is NOT handed back mid-retraction...
        var settling = HaloCameraOwner.nextState(CameraType.FIRST_PERSON,
                CameraType.THIRD_PERSON_BACK, CameraType.THIRD_PERSON_BACK, true);
        assertEquals(CameraType.THIRD_PERSON_BACK, settling.forcedType());
        assertNull(settling.apply(), "already third person while the chase settles");
        // ...once it settles, intent is restored.
        var settled = HaloCameraOwner.nextState(settling.userIntent(), settling.forcedType(),
                CameraType.THIRD_PERSON_BACK, false);
        assertEquals(CameraType.FIRST_PERSON, settled.apply());
    }

    @Test
    void theShoulderBlendEasesInAndOut() {
        assertEquals(0.0f, HaloCameraOwner.blendFor(true, 0f), 1.0e-6f);
        assertEquals(1.0f, HaloCameraOwner.blendFor(true, HaloCameraOwner.TRANSITION_SECONDS),
                1.0e-6f);
        assertEquals(1.0f, HaloCameraOwner.blendFor(false, 0f), 1.0e-6f);
        assertEquals(0.0f, HaloCameraOwner.blendFor(false, HaloCameraOwner.TRANSITION_SECONDS),
                1.0e-6f);
        float mid = HaloCameraOwner.blendFor(true, HaloCameraOwner.TRANSITION_SECONDS / 2f);
        assertTrue(mid > 0.0f && mid < 1.0f, "the framing eases, it never snaps: " + mid);
        assertTrue(HaloCameraOwner.blendFor(true, 0.1f) < mid, "the ease is monotonic in");
        assertTrue(HaloCameraOwner.blendFor(true, 99f) == 1.0f, "the blend clamps");
    }
}
