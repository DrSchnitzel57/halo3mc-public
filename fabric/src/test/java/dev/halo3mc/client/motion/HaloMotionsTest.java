package dev.halo3mc.client.motion;

import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.client.model.HaloModel;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class HaloMotionsTest {
    private static final String[] BODY = {"pelvis,-1,0,1,0", "spine,0,0,0.5,0", "head,1,0,0.5,0"};

    private static Vector3f forward(Matrix4f bone) {
        return bone.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f));
    }

    @Test
    void looksFromTheExactWeaponOutToAny() {
        HaloMotions g = new Graphs("""
                {"combat":{"rifle":{"ar":{"o":{"fire_1":2}},"any":{"a":{"idle":1}}},"any":{"any":{"a":{"idle":0,"jump":0}}}}}""",
                "", "pelvis,-1").motion("any", 0, 1, "").motion("rifle", 0, 1, "").motion("ar", 1, 1, "").read();
        assertEquals("ar", g.find("combat", "rifle", "ar", "fire_1").name);
        assertEquals("rifle", g.find("combat", "rifle", "ar", "idle").name);
        assertEquals("any", g.find("combat", "pistol", "hp", "idle").name);
        assertEquals("any", g.find("combat", "rifle", "ar", "jump").name);
        assertNull(g.find("crouch", "rifle", "ar", "fly"));
        assertTrue(g.holds("combat", "rifle"));
        assertEquals("ar", g.anywhere("fire_1").name);
    }

    @Test
    void severalTakesOfOneActionFollowTheirOdds() {
        HaloMotions g = new Graphs("{\"combat\":{\"any\":{\"any\":{\"a\":{\"idle\":0}}}}}", "", "pelvis,-1")
                .motion("idle:var1", 0, 1, ",\"w\":1,\"nx\":1").motion("idle:var2", 0, 1, ",\"w\":3").read();
        HaloMotions.Motion first = g.find("combat", "any", "any", "idle");
        assertEquals("idle:var1", HaloMotions.variant(first, 0.2f).name);
        assertEquals("idle:var2", HaloMotions.variant(first, 0.3f).name);
        assertEquals("idle:var2", HaloMotions.variant(first, 0.99f).name);
    }

    @Test
    void overlaysTurnOnTopOfWhatPlays() {
        HaloModel model = Graphs.model(BODY);
        HaloMotions g = new Graphs("{}", "", "pelvis,-1", "spine,0", "head,1")
                .motion("lean", 0, 1, "", 1, Graphs.about('y', 30.0f))
                .motion("nod", 1, 3, "", 1, Graphs.about('y', 0.0f, 20.0f, 40.0f)).read();
        HaloSkeleton skeleton = HaloSkeleton.of(model);
        HaloPose pose = new HaloPose(skeleton).play(g.named("lean"), 0.0f).add(g.named("nod"), 1.5f, 1.0f);
        Matrix4f[] bones = HaloPose.matrices(3);
        pose.place(new Matrix4f(), bones);
        Vector3f f = forward(bones[2]);
        assertEquals(60.0, Math.toDegrees(Math.atan2(-f.x, -f.z)), 0.3, "30 played, 30 on top, half way between two frames");
        assertEquals(2.0f, bones[2].m31(), 1.0e-4f, "the head still sits on the spine");
    }

    @Test
    void theAimGridBlendsBetweenItsNineLooks() {
        // Rows from low to high, columns from right to left, a radian a step across and half a radian up.
        float[] turn = {-57.29578f, 0.0f, 57.29578f, -57.29578f, 0.0f, 57.29578f, -57.29578f, 0.0f, 57.29578f};
        HaloMotions g = new Graphs("{}", "", "pelvis,-1", "spine,0", "head,1")
                .motion("aim", 1, 9, ",\"s\":0", 1, Graphs.about('y', turn)).read();
        HaloSkeleton skeleton = HaloSkeleton.of(Graphs.model(BODY));
        Matrix4f[] bones = HaloPose.matrices(3);
        for (float yaw : new float[] {-1.0f, -0.4f, 0.0f, 0.7f, 1.0f}) {
            new HaloPose(skeleton).rest().aim(g.named("aim"), yaw, 0.2f, 1.0f).place(new Matrix4f(), bones);
            Vector3f f = forward(bones[1]);
            assertEquals(yaw, Math.atan2(-f.x, -f.z), 0.03, "left is positive");
        }
        new HaloPose(skeleton).rest().aim(g.named("aim"), 3.0f, 0.0f, 1.0f).place(new Matrix4f(), bones);
        assertEquals(1.0, Math.atan2(-forward(bones[1]).x, -forward(bones[1]).z), 0.02, "no further than the grid goes");
    }

    @Test
    void loopsHaveAsManyStepsAsFrames() {
        HaloMotions g = new Graphs("{}", "", "pelvis,-1").motion("run", 0, 10, "", 0, Graphs.about('y', new float[10])).read();
        HaloMotions.Motion run = g.named("run");
        assertEquals(10.0f / 30.0f, run.seconds(), 1.0e-6f);
        assertEquals(9.5f, HaloPose.loop(run, 9.5 / 30.0), 1.0e-4f, "on the way from the last frame back to the first");
        assertEquals(0.5f, HaloPose.loop(run, 10.5 / 30.0), 1.0e-4f);
    }

    @Test
    void handsGoWhereTheSeatWantsThem() {
        HaloMotions g = new Graphs("{}", """
                ,"ik":[["warthog_d","","left_hand","wheel_l"],["any","any","right_hand","grip"]]""", "pelvis,-1").read();
        List<HaloMotions.Grip> grips = g.grips("warthog_d", "unarmed");
        assertEquals(2, grips.size());
        assertNotNull(grips.stream().filter(x -> x.target().equals("wheel_l")).findAny().orElse(null));
    }
}
