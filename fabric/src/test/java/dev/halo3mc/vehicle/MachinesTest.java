package dev.halo3mc.vehicle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.physics.vehicle.VehicleSim;
import java.util.List;
import org.junit.jupiter.api.Test;

class MachinesTest {
    private static final List<String> DRIVEN = List.of("warthog", "gauss_hog", "mongoose", "scorpion", "hornet", "elephant", "ghost", "banshee", "wraith", "chopper", "prowler");
    private static final List<String> STANDS = List.of("warthog_turret", "plasma_turret", "missile_turret", "shade");

    @Test
    void whatIsDrivenAndWhatStands() {
        for (String id : DRIVEN) {
            assertTrue(VehicleSim.supports(id), id);
            assertFalse(Machines.isStaticTurret(id), id);
            assertNotNull(HaloVehicleSeats.seats(id), id);
        }
        for (String id : STANDS) {
            assertFalse(VehicleSim.supports(id), id);
            assertTrue(Machines.isStaticTurret(id), id);
            assertTrue(Machines.mayFireTurret(id, 0, 1), id);
        }
    }

    @Test
    void whatIsTornOffGoesBackOnTheSameStand() {
        for (String id : STANDS) {
            assertEquals(!id.equals("shade"), Machines.isPortableTurret(id), id);
            if (Machines.isPortableTurret(id)) {
                assertEquals(id, Machines.stand(Machines.torn(id)));
            }
        }
    }

    @Test
    void whoeverMayShootHasAGun() {
        for (List<String> all : List.of(DRIVEN, STANDS)) {
            for (String id : all) {
                for (int seat = 0; seat < HaloVehicleSeats.seats(id).length; seat++) {
                    if (Machines.mayFireTurret(id, seat, 2)) {
                        assertTrue(dev.halo3mc.arms.Mounted.carries(id), id);
                    }
                }
            }
        }
    }

    @Test
    void aDriverAloneWorksTheGunBehindHim() {
        assertTrue(Machines.mayFireTurret("warthog", 0, 1));
        assertFalse(Machines.mayFireTurret("warthog", 0, 2));
        assertTrue(Machines.mayFireTurret("warthog", 1, 2));
        assertFalse(Machines.mayFireTurret("warthog", 2, 3), "whoever sits beside him has his own gun");
        assertTrue(Machines.mayFireHeldWeapon("mongoose", 1));
    }

    @Test
    void sidewaysAndFaster() {
        assertTrue(VehicleSim.slides("ghost") && VehicleSim.slides("banshee") && VehicleSim.slides("wraith") && VehicleSim.slides("hornet"));
        assertFalse(VehicleSim.slides("warthog") || VehicleSim.slides("chopper") || VehicleSim.slides("scorpion"));
        assertTrue(VehicleSim.boosts("chopper") && VehicleSim.boosts("ghost"));
        assertFalse(VehicleSim.boosts("warthog"));
    }
}
