package dev.halo3mc.client.motion;

import dev.halo3mc.motion.HaloMotions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class HaloMachineTest {
    private static HaloMachine jeep() {
        HaloMotions g = new Graphs("""
                {"any":{"any":{"any":{"o":{"steering":0,"ground_speed":1}}}},
                 "combat":{"any":{"any":{"a":{"opening":3,"closing":4}}},"fixed":{"any":{"o":{"fire_1":5}}}}}""", """
                ,"suspension":[{"label":"s","anim":2,"marker":"tyre","hang":0.9,"press":0.3}],"driven":[["fan",6,"gear"]]""",
                "hull,-1", "arm,0", "wheel,1", "hatch,0", "fan,0")
                .motion("steering", 1, 3, "", 1, Graphs.about('y', -30.0f, 0.0f, 30.0f))
                .motion("ground_speed", 1, 5, "", 2, Graphs.about('x', 0.0f, -90.0f, -180.0f, -270.0f, -360.0f))
                .motion("spring", 1, 2, "", 1, Graphs.about('z', -20.0f, 10.0f))
                .motion("opening", 0, 4, "", 3, Graphs.about('x', 0.0f, 20.0f, 40.0f, 60.0f))
                .motion("closing", 0, 4, "", 3, Graphs.about('x', 60.0f, 40.0f, 20.0f, 0.0f))
                .motion("fire_1", 1, 3, "", 0, Graphs.about('x', 5.0f, 3.0f, 0.0f))
                .motion("fan", 1, 5, "", 4, Graphs.about('y', 0.0f, 90.0f, 180.0f, 270.0f, 360.0f)).read();
        return new HaloMachine(Graphs.model(new String[] {"hull,-1,0,1,0", "arm,0,-1,0,-2", "wheel,1,0,0,0", "hatch,0,0,1,0",
            "fan,0,0,0,3"}, "tyre,0,-1,0,-2"), g);
    }

    private static Matrix4f[] pose(HaloMachine m, float dt) {
        m.update(dt);
        m.place(new Matrix4f());
        return m.bones;
    }

    private static double pitch(Matrix4f bone) {
        Vector3f f = bone.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f));
        return Math.toDegrees(Math.asin(f.y));
    }

    private static double yaw(Matrix4f bone) {
        Vector3f f = bone.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f));
        return Math.toDegrees(Math.atan2(-f.x, -f.z));
    }

    @Test
    void springsRestWhereTheModelHasThem() {
        HaloMachine m = jeep();
        assertEquals(2.0f / 3.0f, m.pressed[0], 0.03f, "neither hanging nor pressed: 20 of the 30 degrees up");
        assertEquals(0.0, yaw(pose(m, 0.0f)[1]), 0.5);
    }

    @Test
    void leftIsLeft() {
        HaloMachine m = jeep();
        m.steer = 1.0f;
        assertEquals(30.0, yaw(pose(m, 0.0f)[1]), 0.5);
        m.steer = -0.5f;
        assertEquals(-15.0, yaw(pose(m, 0.0f)[1]), 0.5);
    }

    @Test
    void wheelsRollForwardAndKeepGoingRound() {
        HaloMachine m = jeep();
        m.rolled = 7.125;
        double quarterOfARightAngle = pitch(pose(m, 0.0f)[2]);
        assertEquals(-45.0, quarterOfARightAngle, 1.0, "the front of the tyre goes down");
        m.rolled = -0.875;
        assertEquals(quarterOfARightAngle, pitch(pose(m, 0.0f)[2]), 1.0e-3, "the same place after eight turns back");
    }

    @Test
    void hatchesShutBehindTheCrewAndStayShut() {
        HaloMachine m = jeep();
        assertEquals(60.0, pitch(pose(m, 0.0f)[3]), 0.5, "found empty: already open");
        m.crewed = true;
        assertEquals(60.0, pitch(pose(m, 0.0f)[3]), 0.5);
        assertEquals(20.0, pitch(pose(m, 2.0f / 30.0f)[3]), 1.0);
        assertEquals(0.0, pitch(pose(m, 5.0f)[3]), 0.5);
    }

    @Test
    void aShotKicksOnceAndSettles() {
        HaloMachine m = jeep();
        m.fire(0);
        assertEquals(5.0, pitch(pose(m, 1.0f / 30.0f)[0]), 0.2);
        assertTrue(pitch(pose(m, 1.0f / 30.0f)[0]) < 3.5);
        pose(m, 0.2f);
        assertEquals(0.0, pitch(pose(m, 0.0f)[0]), 1.0e-3);
    }

    @Test
    void valuesTurnTheirOwnParts() {
        HaloMachine m = jeep();
        m.values.set("gear", 0.25f);
        assertEquals(90.0, yaw(pose(m, 0.0f)[4]), 0.5);
        assertNull(m.marker("nothing", new Matrix4f()));
        assertEquals(-2.0f, m.marker("tyre", new Matrix4f()).m32(), 1.0e-5f);
    }
}
