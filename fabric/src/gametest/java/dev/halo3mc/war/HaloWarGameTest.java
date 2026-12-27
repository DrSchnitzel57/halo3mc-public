package dev.halo3mc.war;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.scarab.Scarabs;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Whole battles over a Scarab, from the first Phantom to the wreck. */
public class HaloWarGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY, maxTicks = 4000)
    public void aWholeBattleForOne(GameTestHelper helper) {
        battle(helper, 9, 1);
    }

    @GameTest(structure = EMPTY, maxTicks = 4000)
    public void aWholeBattleForTwo(GameTestHelper helper) {
        battle(helper, 10, 2);
    }

    @SuppressWarnings("removal")
    private static void battle(GameTestHelper helper, int lane, int people) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = HaloScarabGameTest.arena(helper, lane);
        List<ServerPlayer> players = new ArrayList<>();
        for (int i = 0; i < people; i++) {
            ServerPlayer p = helper.makeMockServerPlayerInLevel();
            p.teleportTo(at.getX() + i * 6 + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
            p.setNoGravity(true);
            players.add(p);
        }
        Vec3 stands = players.getFirst().position();
        String refused = Wars.start(level, stands);
        helper.assertTrue(refused.isEmpty(), "it can begin, got: " + refused);
        War war = Wars.in(level).stream().filter(w -> w.centre().distanceTo(stands) < 5.0).findFirst().orElseThrow();
        int[] most = new int[2];
        int[] sent = new int[1];
        long[] since = new long[1];
        boolean[] marked = new boolean[1];
        War.Stage[] seen = {war.stage()};
        helper.onEachTick(() -> {
            if (helper.getTick() % 20 == 0) {
                String now = war.describe();
                most[0] = Math.max(most[0], number(now, "Covenant "));
                most[1] = Math.max(most[1], number(now, "UNSC "));
            }
            if (war.stage() != seen[0]) {
                seen[0] = war.stage();
                since[0] = helper.getTick();
                dev.halo3mc.Halo3Mod.LOGGER.info("[war test {}] {} at tick {}", people, war.describe(), since[0]);
            }
            long t = helper.getTick() - since[0];
            switch (war.stage()) {
                case OPENING -> {
                    if (t == 700) {
                        int cov = most[0], marines = most[1];
                        helper.assertTrue(cov >= 8, "Phantoms set troops down, at most " + cov);
                        helper.assertTrue(marines >= 1, "and a Pelican help, at most " + marines);
                        war.call();
                    }
                }
                case FIGHT -> {
                    HaloScarab scarab = war.scarab();
                    if (t == 200) {
                        // Somebody gets aboard: Halo shows him the way to the engine.
                        ServerPlayer p = players.getFirst();
                        Vec3 deck = scarab.place(0.0f, 17.2f, 4.0f);
                        p.teleportTo(deck.x, deck.y, deck.z);
                    } else if (t > 200 && t < 240) {
                        marked[0] |= Marks.shown(players.getFirst()).stream().anyMatch(m -> m.key().equals("scarab_core"));
                        if (t == 239) {
                            players.getFirst().teleportTo(stands.x, stands.y, stands.z);
                        }
                    } else if (t == 900) {
                        scarab.hurtServer(level, level.damageSources().generic(), 1.0f);
                        sent[0] = number(war.describe(), "UNSC ");
                        kill(level, scarab, players.getFirst());
                        helper.assertTrue(scarab.stage() == HaloScarab.Stage.DYING, "without its engine it dies, " + scarab.stage());
                    }
                }
                default -> { }
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(war.stage() == War.Stage.WON, war.describe());
            HaloScarab scarab = war.scarab();
            int alive = 0;
            for (HaloMobEntity m : level.getEntitiesOfClass(HaloMobEntity.class, new AABB(scarab.position(), scarab.position()).inflate(40.0), LivingEntity::isAlive)) {
                alive += m.getY() > scarab.getY() + 8.0 && !m.isPassenger() ? 1 : 0;
            }
            Wars.end(war);
            Scarabs.in(level).stream().filter(s -> s.distanceToSqr(stands) < 200.0 * 200.0).forEach(s -> HaloScarabGameTest.clear(level, s));
            level.getEntitiesOfClass(Entity.class, new AABB(stands, stands).inflate(220.0), e -> e instanceof HaloMobEntity || e instanceof HaloVehicleEntity)
                    .forEach(Entity::discard);
            players.forEach(p -> level.getServer().getPlayerList().remove(p));
            helper.assertTrue(marked[0], "whoever is aboard is shown the core");
            helper.assertTrue(alive == 0, "nobody is left on the wreck, " + alive);
        });
    }

    private static void kill(ServerLevel level, HaloScarab scarab, LivingEntity by) {
        for (int i = 0; i < 20 && scarab.stage() != HaloScarab.Stage.DYING; i++) {
            scarab.blast(level, by, by, Arms.get().hurts.get("objects/giants/scarab/damage_effects/scarab_death_explosion"),
                    scarab.marker("indirect_engine"), 20.0f);
        }
    }

    private static int number(String text, String after) {
        int i = text.indexOf(after) + after.length();
        int j = i;
        while (j < text.length() && Character.isDigit(text.charAt(j))) {
            j++;
        }
        return Integer.parseInt(text.substring(i, j));
    }
}
