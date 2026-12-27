package dev.halo3mc.vehicle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class HaloVehicleSeatsTest {
    @Test
    void theFirstSeatDrives() {
        for (String id : new String[] {"warthog", "gauss_hog", "mongoose", "ghost", "banshee", "chopper", "scorpion",
            "wraith", "hornet", "prowler", "elephant"}) {
            HaloVehicleSeats.Seat driver = HaloVehicleSeats.seat(id, HaloVehicleSeats.SEAT_DRIVER);
            assertNotNull(driver, id);
            assertTrue(driver.label().endsWith("_d"), id + " is driven from " + driver.label());
            assertFalse(driver.turret(), id);
        }
    }

    @Test
    void onlyRealSeatsExist() {
        assertNull(HaloVehicleSeats.seat("warthog", 3));
        assertNull(HaloVehicleSeats.seat("warthog", -1));
        assertNull(HaloVehicleSeats.seat("boat", 0));
        assertEquals("turret", HaloVehicleSeats.seat("warthog", HaloVehicleSeats.SEAT_GUNNER).mount());
        assertEquals("mongoose_p", HaloVehicleSeats.seat("mongoose", 1).label());
    }
}
