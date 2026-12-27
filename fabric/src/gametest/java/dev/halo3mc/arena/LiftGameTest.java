package dev.halo3mc.arena;

import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.gametest.Awake;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** The machines of the campaign's levels, and what hangs on them or lies on their crates. */
public final class LiftGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final String TOWER = "map:objects/levels/solo/100_citadel/";

    @GameTest(structure = EMPTY, padding = 40, maxTicks = 560)
    public void aTowersLiftTakesWhoeverStandsOnItUpAndDown(GameTestHelper h) {
        if (Machine.of(TOWER + "citadel_elevator_sm/citadel_elevator_sm") == null) {
            h.succeed(); // nobody has converted that level
            return;
        }
        Awake.around(h);
        Vec3 at = h.absoluteVec(new Vec3(8.0, 90.0, 8.0));
        HaloProp lift = HaloProp.set(h.getLevel(), TOWER + "citadel_elevator_sm/citadel_elevator_sm", at, new Quaternionf(), -1);
        HaloProp button = HaloProp.set(h.getLevel(), TOWER + "citadel_elevator_switch/citadel_elevator_switch", at, new Quaternionf(), -1);
        button.hang(lift, "citadel_elevator_switch", "");
        double off = button.getY() - at.y;
        HaloMobEntity man = h.spawnWithNoFreeWill(HaloEntities.mob("marine"), new Vec3(9.0, 93.0, 8.0));
        double[] stood = {0.0};
        h.runAtTickTime(40, () -> {
            stood[0] = man.getY();
            h.assertTrue(man.onGround() && man.getY() > at.y - 2.0, Component.literal("he stands on it: " + (man.getY() - at.y)));
            lift.move(1.0f);
        });
        h.onEachTick(() -> {
            if (h.getTick() % 40 == 0) {
                System.out.println("LIFT " + h.getTick() + " at " + lift.position(0.0f) + " moved " + lift.moved(0.0f) + " man " + (man.getY() - at.y) + " button " + (button.getY() - at.y) + " ground " + man.onGround());
            }
        });
        h.runAtTickTime(480, () -> {
            double up = lift.moved(0.0f).y;
            h.assertTrue(up > 40.0, Component.literal("it goes up the tower: " + up));
            h.assertTrue(Math.abs(man.getY() - stood[0] - up) < 1.0, Component.literal("he goes with it: " + (man.getY() - stood[0]) + " of " + up));
            h.assertTrue(Math.abs(button.getY() - at.y - off - up) < 0.5, Component.literal("and so does its button: " + (button.getY() - at.y - off) + " of " + up));
            lift.discard();
            button.discard();
            man.discard();
            h.succeed();
        });
    }

    @GameTest(structure = EMPTY)
    public void cratesCarryTheirGunsAndCapsulesOpen(GameTestHelper h) {
        MapThings level = MapThings.get("the_covenant");
        if (level == null) {
            h.succeed();
            return;
        }
        long lying = level.things.stream().filter(t -> t.kind().equals("weapons") && t.name().equals("spike_rifle")).count();
        System.out.println("CRATES " + level.things.stream().filter(t -> t.kind().equals("weapons")).map(MapThings.Thing::name).collect(java.util.stream.Collectors.groupingBy(n -> n, java.util.stream.Collectors.counting())));
        h.assertTrue(lying > 10, Component.literal("spikers lie on the crates: " + lying));
        Vec3 at = h.absoluteVec(new Vec3(3.0, 3.0, 3.0));
        HaloProp capsule = HaloProp.set(h.getLevel(), "map:objects/gear/human/military/resupply_capsule_unfired/resupply_capsule_unfired@br", at, new Quaternionf(), -1);
        h.assertTrue(capsule.shut(), Component.literal("it comes shut"));
        capsule.harm("indirect", 1.0f);
        h.assertFalse(capsule.shut(), Component.literal("it opens"));
        h.assertTrue(!h.getLevel().getEntitiesOfClass(HaloGroundWeaponEntity.class, new AABB(at, at).inflate(4.0)).isEmpty(), Component.literal("and there is a gun in it"));
        h.succeed();
    }
}
