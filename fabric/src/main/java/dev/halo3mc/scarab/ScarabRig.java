package dev.halo3mc.scarab;

import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** What never changes about a Scarab: its bones, its motions, its feet and when each of them is in the air. */
public final class ScarabRig {
    public static final String MODEL = "objects/giants/scarab/scarab";
    /** Bungie's own arrival from orbit, for two of them; this mod plays the first. */
    private static final String DROP = "objects/giants/scarab/cinematics/perspectives/100pb_scarab_orbital/100pb_scarab_orbital";
    /** Frames of one full walk cycle: four steps. */
    public static final float CYCLE = 60.0f;
    public static final float IDLE_FRAMES = 149.0f;
    public static final int LEGS = 4;
    private static final String[] LEG = {"lf", "rf", "lb", "rb"};
    private static final String[] SOLE = {"fx_left_front_foot", "fx_right_front_foot", "fx_left_back_foot", "fx_right_back_foot"};

    /** The bones that collide on their own because they move against the hull. */
    static final String[] LIMBS;

    static {
        String[] bones = {"thigh_hinge", "thigh", "shin", "toe_hinge", "toe"};
        LIMBS = new String[LEGS * bones.length + 1];
        for (int leg = 0; leg < LEGS; leg++) {
            for (int i = 0; i < bones.length; i++) {
                LIMBS[leg * bones.length + i] = LEG[leg] + "_" + bones[i];
            }
        }
        LIMBS[LIMBS.length - 1] = "head";
    }

    final HaloBones bones;
    final HaloSkeleton skeleton;
    final HaloMotions.Motion idle, march, front, back, left, right, buckle, death, wobble, aim, firing, drop;
    /** Bone numbers per leg: hip pivot, thigh, shin, ankle, foot. */
    final int[][] leg = new int[LEGS][];
    /** The sole's middle on the foot bone. */
    final Matrix4f[] sole = new Matrix4f[LEGS];
    /** Where the soles rest under a standing Scarab. */
    public final Vector3f[] rest = new Vector3f[LEGS];
    /** Frames at which each foot leaves the ground and comes down again. */
    public final float[] lift = new float[LEGS];
    public final float[] land = new float[LEGS];
    /** Height of each sole over the ground at every frame of the walk. */
    private final float[][] swing;
    /** Blocks one walk cycle covers at full speed, and degrees one cycle turns. */
    public final float stride, swivel;
    final int hull;
    /** The drop, moved so that it ends standing over the origin: undoes where and which way the scene had it. */
    final Matrix4f dropRoot = new Matrix4f();
    /** The frame it hits the ground at. */
    final float dropImpact;
    /** How high each sole is when it stands during the drop: the scene's ground was not level. */
    final float[] dropFloor = new float[LEGS];
    /** Bone numbers of {@link #LIMBS}. */
    final int[] limb = new int[LIMBS.length];

    private static volatile ScarabRig loaded;

    /** Null while the player's files do not have the Scarab. */
    public static ScarabRig get() {
        ScarabRig rig = loaded;
        if (rig == null) {
            HaloBones bones = HaloBones.get(MODEL);
            HaloMotions graph = bones == null ? null : HaloMotions.get(MODEL);
            HaloMotions drop = graph == null ? null : HaloMotions.get(DROP);
            if (drop != null) {
                loaded = rig = new ScarabRig(bones, graph, drop);
            }
        }
        return rig;
    }

    ScarabRig(HaloBones bones, HaloMotions graph, HaloMotions orbital) {
        this.bones = bones;
        skeleton = HaloSkeleton.of(bones);
        idle = graph.named("combat:idle");
        march = graph.named("combat:stationary_march");
        front = graph.named("combat:move_front");
        back = graph.named("combat:move_back");
        left = graph.named("combat:turn_left_45");
        right = graph.named("combat:turn_right_45");
        buckle = graph.named("combat:buckle");
        death = graph.named("combat:buckle_death");
        wobble = graph.named("combat:buckle_wobble");
        aim = graph.named("combat:aim_still_up");
        firing = graph.named("combat:fire_still");
        drop = orbital.named("100pb_cin_scarab_a_1");
        hull = skeleton.bone("hull");
        for (int i = 0; i < LEGS; i++) {
            leg[i] = new int[] {skeleton.bone(LEG[i] + "_thigh_hinge"), skeleton.bone(LEG[i] + "_thigh"),
                skeleton.bone(LEG[i] + "_shin"), skeleton.bone(LEG[i] + "_toe_hinge"), skeleton.bone(LEG[i] + "_toe")};
            sole[i] = bones.marker(SOLE[i]).onBone();
        }
        HaloPose pose = new HaloPose(skeleton);
        Matrix4f[] at = HaloPose.matrices(skeleton.size());
        pose.play(idle, 0.0f).place(new Matrix4f(), at);
        Matrix4f m = new Matrix4f();
        for (int i = 0; i < LEGS; i++) {
            rest[i] = at[leg[i][4]].mulAffine(sole[i], m).getTranslation(new Vector3f());
        }
        int frames = march.frames;
        swing = new float[LEGS][frames];
        for (int f = 0; f < frames; f++) {
            pose.play(march, f).place(new Matrix4f(), at);
            for (int i = 0; i < LEGS; i++) {
                swing[i][f] = Math.max(0.0f, at[leg[i][4]].mulAffine(sole[i], m).m31() - rest[i].y);
            }
        }
        for (int i = 0; i < LEGS; i++) {
            int top = 0;
            for (int f = 0; f < frames; f++) {
                top = swing[i][f] > swing[i][top] ? f : top;
            }
            int from = top;
            int to = top;
            while (from > 0 && swing[i][from] > 0.12f) {
                from--;
            }
            while (to < frames - 1 && swing[i][to] > 0.12f) {
                to++;
            }
            lift[i] = from;
            land[i] = to;
        }
        stride = Math.abs(front.travel()[2]);
        swivel = (float) Math.toDegrees(Math.abs(left.travel()[3]));

        // The scene was filmed far from the origin and facing its own way.
        pose.play(drop, drop.frames - 1).place(new Matrix4f(), at);
        Vector3f ahead = at[hull].transformDirection(bones.inverseBind[hull].transformDirection(new Vector3f(0, 0, -1)));
        float facing = (float) Math.atan2(-ahead.x, -ahead.z);
        float ground = 0.0f;
        for (int i = 0; i < LEGS; i++) {
            ground += at[leg[i][4]].mulAffine(sole[i], m).m31() / LEGS;
        }
        dropRoot.rotateY(-facing).translate(-at[hull].m30(), -ground, -at[hull].m32());
        dropImpact = java.util.Arrays.stream(drop.effects).filter(e -> e.path().endsWith("impact"))
                .mapToInt(HaloMotions.Cue::frame).findFirst().orElse(135);
        for (float frame : new float[] {dropImpact + 12.0f, drop.frames - 1}) {
            pose.play(drop, frame).place(dropRoot, at);
            for (int i = 0; i < LEGS; i++) {
                dropFloor[i] = Math.max(dropFloor[i], at[leg[i][4]].mulAffine(sole[i], m).m31());
            }
        }
        for (int i = 0; i < limb.length; i++) {
            limb[i] = skeleton.bone(LIMBS[i]);
        }
    }

    /** Height of a sole over the ground at a frame of the walk. */
    float height(int foot, float phase) {
        float[] row = swing[foot];
        int f = Math.floorMod((int) Math.floor(phase), row.length);
        float part = phase - (float) Math.floor(phase);
        return row[f] + (row[(f + 1) % row.length] - row[f]) * part;
    }

    /** What its motions announce, for whoever draws it. */
    public HaloMotions.Motion march() {
        return march;
    }

    public HaloMotions.Motion turning(boolean toRight) {
        return toRight ? right : left;
    }

    public HaloMotions.Motion buckle() {
        return buckle;
    }

    public HaloMotions.Motion wobble() {
        return wobble;
    }

    public HaloMotions.Motion drop() {
        return drop;
    }

    static void clear() {
        loaded = null;
    }
}
