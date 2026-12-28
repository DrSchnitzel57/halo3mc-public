package dev.halo3mc.scarab;

import dev.halo3mc.support.Library;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies Scarab leg IK stays smooth and never flips 180 degrees when climbing high terrain. */
class ScarabPoseTest {
    @Test
    void legsClimbHighWithoutFlippingKneeOrAnkle() {
        assumeTrue(Library.open(), "converted Halo assets required");
        ScarabRig rig = ScarabRig.get();
        assumeTrue(rig != null, "Scarab rig required");

        ScarabPose pose = new ScarabPose(rig);
        ScarabStance stance = new ScarabStance();
        // yaw=180 aligns model space directly with world space (facing=0).
        stance.yaw = 180.0f;
        stance.planted = 1.0f;

        for (int leg = 0; leg < ScarabRig.LEGS; leg++) {
            int thigh = rig.leg[leg][1];
            int shin = rig.leg[leg][2];
            int ankle = rig.leg[leg][3];
            int toe = rig.leg[leg][4];

            // Capture rest-pose knee bend plane (hinge axis) and rest sole orientation at dy = 0.
            setFeet(rig, stance, leg, 0.0f);
            Matrix4f[] restBones = pose.solve(stance);
            Vector3f restHip = restBones[thigh].getTranslation(new Vector3f());
            Vector3f restKnee = restBones[shin].getTranslation(new Vector3f());
            Vector3f restAnkle = restBones[ankle].getTranslation(new Vector3f());
            Vector3f restHinge = new Vector3f(restAnkle).sub(restHip)
                    .cross(new Vector3f(restKnee).sub(restHip)).normalize();
            Quaternionf restSoleRot = restBones[toe].mulAffine(rig.sole[leg], new Matrix4f())
                    .getNormalizedRotation(new Quaternionf());

            Quaternionf prevThigh = null;
            Quaternionf prevShin = null;
            Quaternionf prevAnkle = null;

            // Sweep this foot across the full vertical reach (-16..+14 blocks) while others stay at rest.
            for (float dy = -16.0f; dy <= 14.0f; dy += 0.5f) {
                setFeet(rig, stance, leg, dy);
                Matrix4f[] bones = pose.solve(stance);

                Vector3f hipPos = bones[thigh].getTranslation(new Vector3f());
                Vector3f kneePos = bones[shin].getTranslation(new Vector3f());
                Vector3f anklePos = bones[ankle].getTranslation(new Vector3f());

                // Knee must stay on the same side of the hip-to-ankle plane as at rest (never flip 180 deg).
                Vector3f hingeNow = new Vector3f(anklePos).sub(hipPos).cross(new Vector3f(kneePos).sub(hipPos));
                assertTrue(hingeNow.lengthSquared() > 1e-4f && hingeNow.normalize().dot(restHinge) > 0.5f,
                        "leg " + leg + " knee flipped at dy=" + dy + ": dot=" + (hingeNow.lengthSquared() > 1e-4f ? hingeNow.dot(restHinge) : 0.0f));

                // Sole must not invert or tilt wildly from its flat rest pose.
                Quaternionf curSoleRot = bones[toe].mulAffine(rig.sole[leg], new Matrix4f())
                        .getNormalizedRotation(new Quaternionf());
                float soleTilt = angleBetween(restSoleRot, curSoleRot);
                assertTrue(soleTilt < 45.0f,
                        "leg " + leg + " sole tilted " + soleTilt + " deg at dy=" + dy);

                Quaternionf curThigh = bones[thigh].getNormalizedRotation(new Quaternionf());
                Quaternionf curShin = bones[shin].getNormalizedRotation(new Quaternionf());
                Quaternionf curAnkle = bones[ankle].getNormalizedRotation(new Quaternionf());
                if (prevThigh != null) {
                    float dThigh = angleBetween(prevThigh, curThigh);
                    float dShin = angleBetween(prevShin, curShin);
                    float dAnkle = angleBetween(prevAnkle, curAnkle);
                    assertTrue(dThigh < 15.0f, "leg " + leg + " thigh snapped " + dThigh + " deg at dy=" + dy);
                    assertTrue(dShin < 15.0f, "leg " + leg + " shin snapped " + dShin + " deg at dy=" + dy);
                    assertTrue(dAnkle < 20.0f, "leg " + leg + " ankle snapped " + dAnkle + " deg at dy=" + dy);
                }
                prevThigh = curThigh;
                prevShin = curShin;
                prevAnkle = curAnkle;
            }
        }
    }

    @Test
    void legsStayContinuousWhenSteppingHighAndCloseToHull() {
        assumeTrue(Library.open(), "converted Halo assets required");
        ScarabRig rig = ScarabRig.get();
        assumeTrue(rig != null, "Scarab rig required");

        ScarabPose pose = new ScarabPose(rig);
        ScarabStance stance = new ScarabStance();
        stance.yaw = 180.0f;
        stance.planted = 1.0f;

        for (int leg = 0; leg < ScarabRig.LEGS; leg++) {
            int thigh = rig.leg[leg][1];
            int shin = rig.leg[leg][2];
            setFeet(rig, stance, leg, 0.0f);
            Matrix4f[] restBones = pose.solve(stance);
            Vector3f restHip = restBones[thigh].getTranslation(new Vector3f());
            Vector3f restKnee = restBones[shin].getTranslation(new Vector3f());
            Vector3f restAnkle = restBones[rig.leg[leg][3]].getTranslation(new Vector3f());
            Vector3f restHinge = new Vector3f(restAnkle).sub(restHip)
                    .cross(new Vector3f(restKnee).sub(restHip)).normalize();

            Quaternionf prevThigh = null;
            Quaternionf prevShin = null;
            // Climb a high ledge while the hull draws 6 blocks closer over the planted foot.
            for (int step = 0; step <= 32; step++) {
                float share = step / 32.0f;
                setFeet(rig, stance, leg, share * 16.0f);
                stance.feet[leg * 3] = rig.rest[leg].x * (1.0f - 0.35f * share);
                stance.feet[leg * 3 + 2] = rig.rest[leg].z * (1.0f - 0.25f * share);
                Matrix4f[] bones = pose.solve(stance);

                Vector3f hipPos = bones[thigh].getTranslation(new Vector3f());
                Vector3f kneePos = bones[shin].getTranslation(new Vector3f());
                Vector3f anklePos = bones[rig.leg[leg][3]].getTranslation(new Vector3f());
                Vector3f hingeNow = new Vector3f(anklePos).sub(hipPos).cross(new Vector3f(kneePos).sub(hipPos));
                assertTrue(hingeNow.lengthSquared() > 1e-4f && hingeNow.normalize().dot(restHinge) > 0.3f,
                        "leg " + leg + " knee flipped on steep climb step=" + step);

                Quaternionf curThigh = bones[thigh].getNormalizedRotation(new Quaternionf());
                Quaternionf curShin = bones[shin].getNormalizedRotation(new Quaternionf());
                if (prevThigh != null) {
                    assertTrue(angleBetween(prevThigh, curThigh) < 18.0f,
                            "leg " + leg + " thigh snapped on steep climb step=" + step);
                    assertTrue(angleBetween(prevShin, curShin) < 18.0f,
                            "leg " + leg + " shin snapped on steep climb step=" + step);
                }
                prevThigh = curThigh;
                prevShin = curShin;
            }
        }
    }

    private static void setFeet(ScarabRig rig, ScarabStance stance, int leg, float dy) {
        for (int i = 0; i < ScarabRig.LEGS; i++) {
            stance.feet[i * 3] = rig.rest[i].x;
            stance.feet[i * 3 + 1] = i == leg ? dy : 0.0f;
            stance.feet[i * 3 + 2] = rig.rest[i].z;
            stance.toes[i] = 0.0f;
        }
    }

    private static float angleBetween(Quaternionf a, Quaternionf b) {
        float dot = Math.abs(a.dot(b));
        return (float) Math.toDegrees(2.0 * Math.acos(Math.clamp(dot, 0.0f, 1.0f)));
    }
}
