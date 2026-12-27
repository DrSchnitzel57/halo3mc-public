package dev.halo3mc.physics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.entity.HaloCorpse;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.gametest.Awake;
import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.physics.loose.BodyPlan;
import dev.halo3mc.physics.loose.LooseWorld;
import dev.halo3mc.physics.loose.Ragdoll;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The dead and the broken fall the way Halo's physics models say, on Minecraft's own blocks. */
public class HaloLooseGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static void floor(GameTestHelper helper) {
        for (int x = -4; x < 12; x++) {
            for (int z = -4; z < 12; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
                for (int y = 1; y < 6; y++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
        // A step to lie across.
        for (int x = 5; x < 12; x++) {
            for (int z = -4; z < 12; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE_SLAB);
            }
        }
    }

    /** One of every kind goes limp in his fighting stance, thrown or not, and comes to rest on the ground in one piece. */
    @GameTest(structure = EMPTY, padding = 24, maxTicks = 100)
    public void everyKindFallsAndLies(GameTestHelper helper) throws Exception {
        floor(helper);
        JsonObject all = JsonParser.parseString(new String(HaloFiles.read("objects.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        List<String> wrong = new ArrayList<>();
        int seen = 0;
        try (LooseWorld world = new LooseWorld(helper.getLevel())) {
            for (HaloFactions f : HaloFactions.values()) {
                JsonObject id = all.getAsJsonObject("ids").getAsJsonObject(f.modelId());
                JsonObject o = id == null || !id.has("object") ? null : all.getAsJsonObject("objects").getAsJsonObject(id.get("object").getAsString());
                if (o == null || !o.has("physics") || !o.has("animation") || f.has(HaloFactions.Ability.CARRIER_EXPLOSION)) {
                    continue;
                }
                BodyPlan plan = BodyPlan.get(o.get("physics").getAsString());
                HaloBones model = HaloBones.get(o.get("model").getAsString());
                HaloMotions graph = HaloMotions.get(o.get("animation").getAsString());
                if (plan == null || plan.joints.length == 0 || model == null || graph == null) {
                    continue;
                }
                HaloSkeleton skeleton = HaloSkeleton.of(model);
                for (float thrown : new float[] {0.0f, 7.0f}) {
                    seen++;
                    HaloPose pose = new HaloPose(skeleton).rest();
                    HaloMotions.Motion idle = graph.find("combat", "any", "any", "idle");
                    if (idle != null) {
                        pose.play(idle, 0.0f);
                    }
                    Matrix4f[] bones = HaloPose.matrices(skeleton.names.length);
                    pose.place(new Matrix4f(), bones);
                    float[][] speeds = new float[bones.length][6];
                    for (float[] s : speeds) {
                        s[0] = -thrown * 0.6f;
                        s[1] = thrown * 0.6f;
                    }
                    Vec3 at = helper.absoluteVec(new Vec3(3.5, 1.05, 3.5));
                    Ragdoll doll = new Ragdoll(world, plan, skeleton, model.bind, bones, speeds, at.x, at.y, at.z, 1.0f, -1.0f);
                    float fastest = 0.0f;
                    int steps = 0;
                    for (; steps < 60 * 14 && !doll.lying(); steps++) {
                        if (steps % 3 == 0) {
                            world.tick();
                        }
                        world.advance(1.0f / 60.0f + 1.0e-5f);
                        for (LooseWorld.Piece p : doll.pieces) {
                            if (p != null) {
                                fastest = Math.max(fastest, p.speed().length());
                            }
                        }
                    }
                    doll.pose(bones, at.x, at.y, at.z);
                    double low = 1e9;
                    double high = -1e9;
                    double spread = 0.0;
                    Vector3f middle = bones[skeleton.bone(plan.solids[0].node)].getTranslation(new Vector3f());
                    for (BodyPlan.Solid s : plan.solids) {
                        Vector3f v = bones[skeleton.bone(s.node)].getTranslation(new Vector3f());
                        low = Math.min(low, v.y);
                        high = Math.max(high, v.y);
                        spread = Math.max(spread, v.distance(middle));
                    }
                    double tall = 0.0;
                    double wide = 0.0;
                    for (Matrix4f b : model.bind) {
                        tall = Math.max(tall, b.m31());
                        wide = Math.max(wide, Math.hypot(b.m30(), b.m32()));
                    }
                    String name = f.id() + (thrown > 0.0f ? " thrown" : "");
                    if (!doll.lying()) {
                        wrong.add(name + " never lies still");
                    }
                    if (low < -0.35) {
                        wrong.add(name + " sank to " + low);
                    }
                    if (high > tall * 0.75 + 0.9) {
                        wrong.add(name + " still stands, " + high + " of " + tall);
                    }
                    if (spread > Math.max(tall, wide * 1.4) * 1.6) {
                        wrong.add(name + " came apart: " + spread);
                    }
                    if (fastest > (thrown > 0.0f ? 20.0f : 12.0f)) {
                        wrong.add(name + " burst: " + fastest);
                    }
                    System.out.println("[fallen] " + name + " lies after " + steps / 60.0f + " s, " + String.format("%.2f..%.2f of %.2f, fastest %.1f", low, high,
                            tall, fastest));
                    doll.remove();
                }
            }
            helper.assertTrue(world.count() == 0, "everything taken away again");
        }
        helper.assertTrue(seen > 30, "only " + seen + " kinds can fall");
        helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
        helper.succeed();
    }

    /** Thirty bodies at once stay within the time of a picture, and cost nothing once they lie. */
    @GameTest(structure = EMPTY, padding = 24, maxTicks = 100)
    public void manyDeadAreCheap(GameTestHelper helper) {
        floor(helper);
        BodyPlan plan = BodyPlan.get("objects/characters/marine/marine");
        HaloBones model = HaloBones.get("objects/characters/marine/marine");
        HaloSkeleton skeleton = HaloSkeleton.of(model);
        try (LooseWorld world = new LooseWorld(helper.getLevel())) {
            List<Ragdoll> all = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                Vec3 at = helper.absoluteVec(new Vec3(-3.0 + i % 6 * 1.3, 1.05, -3.0 + i / 6 * 1.6));
                all.add(new Ragdoll(world, plan, skeleton, model.bind, model.bind, new float[model.bind.length][6], at.x, at.y, at.z, 1.0f, -1.0f));
            }
            long most = 0L;
            long sum = 0L;
            for (int i = 0; i < 600; i++) {
                if (i % 3 == 0) {
                    world.tick();
                }
                world.advance(1.0f / 60.0f + 1.0e-5f);
                if (i > 60 && i < 180) {
                    sum += world.nanos;
                    most = Math.max(most, world.nanos);
                }
            }
            long lying = all.stream().filter(Ragdoll::lying).count();
            System.out.println("[fallen] 30 at once: " + sum / 120 / 1000 + " us a step, most " + most / 1000 + " us; " + lying + " lie after 10 s, "
                    + world.nanos / 1000 + " us then");
            helper.assertTrue(sum / 120 < 8_000_000L, "a step of 30 bodies takes " + sum / 120 / 1000 + " us");
            helper.assertTrue(lying >= 27, lying + " of 30 lie still after 10 seconds");
        }
        helper.succeed();
    }

    /** What kills somebody leaves a body behind that slides to a stop, and an Infection Form can use it. */
    @GameTest(structure = EMPTY, padding = 24, maxTicks = 160)
    public void theDeadLeaveABody(GameTestHelper helper) {
        Awake.around(helper);
        floor(helper);
        HaloMobEntity mob = helper.spawn(HaloEntities.mob("marine"), new Vec3(3.5, 1.0, 3.5));
        helper.runAtTickTime(20, () -> mob.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 10000.0f));
        HaloCorpse[] body = new HaloCorpse[1];
        helper.runAtTickTime(24, () -> {
            List<HaloCorpse> found = helper.getLevel().getEntitiesOfClass(HaloCorpse.class, mob.getBoundingBox().inflate(4.0));
            helper.assertTrue(found.size() == 1, found.size() + " bodies");
            body[0] = found.getFirst();
            helper.assertTrue(body[0].whose() == mob.getId(), "it is his");
            helper.assertTrue(!body[0].falls().isEmpty(), "he goes down in one of his own motions");
            helper.assertTrue(body[0].floodReanimationForm() != null, "the Flood can use it");
        });
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(!body[0].isRemoved() && body[0].onGround(), "it lies there");
            helper.assertTrue(body[0].getDeltaMovement().horizontalDistance() < 0.01, "it lies still");
            helper.succeed();
        });
    }
}
