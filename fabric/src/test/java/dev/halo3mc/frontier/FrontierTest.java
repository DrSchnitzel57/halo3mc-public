package dev.halo3mc.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.forge.Forge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class FrontierTest {
    @Test
    void campsTurnByQuarters() {
        Vec3 at = new Vec3(3.0, 1.0, -5.0);
        Vec3 all = at;
        for (int i = 0; i < 4; i++) {
            Vec3 one = Pitch.spin(at, i);
            assertEquals(at.length(), one.length(), 1.0e-9);
            all = Pitch.spin(all, 1);
        }
        assertEquals(at, all);
        assertEquals(new Vec3(5.0, 1.0, 3.0), Pitch.spin(at, 1));
    }

    @Test
    void placesAreWrittenAndReadBack() {
        for (Kind kind : Kind.values()) {
            Site s = new Site(kind, kind.camps.getFirst(), 2, new BlockPos(-300, 71, 4000), 77);
            s.level = 2;
            s.orders = 3;
            s.known.add(java.util.UUID.randomUUID());
            Site again = Site.read(s.write());
            assertEquals(s.name(), again.name());
            assertEquals(s.holder, again.holder);
            assertEquals(s.known, again.known);
            assertEquals(s.key, again.key);
            assertEquals(3, again.orders);
            assertEquals(kind, Kind.of(kind.id()));
        }
    }

    @Test
    void everybodyInTheForgeExists() {
        Forge.SQUADS.values().forEach(all -> all.forEach(FrontierTest::exists));
        Forge.CREWS.values().forEach(all -> all.forEach(FrontierTest::exists));
        for (HaloFactions.Team side : new HaloFactions.Team[] {HaloFactions.Team.COVENANT, HaloFactions.Team.FLOOD, HaloFactions.Team.UNSC}) {
            Squads.kinds(side).forEach(who -> {
                exists(who);
                assertEquals(side, HaloFactions.byId(who).team());
            });
        }
    }

    private static void exists(String who) {
        assertTrue(java.util.Arrays.stream(HaloFactions.values()).anyMatch(f -> f.id().equals(who)), who);
    }
}
