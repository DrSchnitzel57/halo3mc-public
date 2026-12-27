package dev.halo3mc.mission;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.match.MapLevels;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Halo's campaign levels go on as Bungie wrote them. */
public final class MissionGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";
    private static final String LEVEL = "the_covenant";

    /** The beach: a Pelican with Marines, the first squads, and the next ones once somebody gets further. */
    @GameTest(structure = EMPTY, maxTicks = 3000)
    public void theBeachGoesAsItWasWritten(GameTestHelper h) {
        ServerLevel level = MapLevels.get(h.getLevel().getServer(), LEVEL);
        if (level == null || Mission.of(level) == null) {
            h.succeed(); // the player's own files are not here
            return;
        }
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        h.assertTrue(Arenas.visit(p, LEVEL), Component.literal("nobody can go there"));
        Mission m = Mission.of(level);
        MapThings things = MapThings.get(LEVEL);
        h.assertTrue(Terrain.at(level).meet(p.position().add(0, 1, 0), p.position().add(0, -3, 0), true) != null, Component.literal("there is nothing to stand on at " + p.position()));
        h.startSequence()
                .thenWaitUntil(() -> {
                    is(h, m.set == 1, "the beach is not there: " + m.said());
                    is(h, m.meant("beach_inf_cov02").size() == 4, "the first Grunts are missing: " + m.meant("beach_inf_cov02").size());
                    is(h, m.meant("beach_inf_marines").size() >= 3, "there are no Marines");
                    is(h, m.entity(m.ride("beach_pelican/driver01")) instanceof HaloDropship, "there is no Pelican");
                })
                .thenExecute(() -> {
                    List<Mission.Member> marines = m.meant("all_allies");
                    is(h, marines.stream().map(x -> level.getEntity(x.id)).filter(e -> e instanceof HaloMobEntity).allMatch(e -> ((HaloMobEntity) e).team() == HaloFactions.Team.UNSC), "an ally is none");
                    is(h, m.meant("beach_inf_cov04").isEmpty(), "somebody came too early");
                })
                .thenWaitUntil(() -> is(h, m.meant("beach_inf_cov02").stream().allMatch(x -> x.task >= 0), "the Grunts have nothing to do"))
                .thenWaitUntil(() -> is(h, m.meant("beach_inf_marines").stream().map(x -> level.getEntity(x.id)).allMatch(e -> e != null && e.getVehicle() == null),
                        "the Marines are still aboard"))
                .thenExecute(() -> {
                    float[] v = things.volumes.get("vol_beach_area02_start");
                    Vec3 middle = new Vec3(v[0] + (v[3] + v[6] + v[9]) * 0.5, v[1] + (v[4] + v[7] + v[10]) * 0.5, v[2] + (v[5] + v[8] + v[11]) * 0.5);
                    is(h, things.in("vol_beach_area02_start", middle), "a box does not hold its own middle");
                    p.teleportTo(level, middle.x, middle.y - 0.9, middle.z, java.util.Set.of(), 0.0f, 0.0f, true);
                    p.getAbilities().flying = true;
                })
                .thenWaitUntil(() -> is(h, !m.meant("beach_inf_cov04").isEmpty(), "nobody comes when somebody gets further"))
                .thenExecute(() -> {
                    m.again(0);
                    is(h, m.meant("beach_inf_cov04").isEmpty() && m.set == 0, "it did not begin again");
                    p.discard();
                })
                .thenSucceed();
    }

    @GameTest(structure = EMPTY)
    public void whoDiesInALevelHasHisThingsWhenHeIsBack(GameTestHelper h) {
        ServerLevel level = MapLevels.get(h.getLevel().getServer(), LEVEL);
        if (level == null || Mission.of(level) == null) {
            h.succeed();
            return;
        }
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        Arenas.visit(p, LEVEL);
        p.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
        // Nothing hurts him before his client says that it has loaded, and he has none.
        p.setHealth(0.0f);
        p.die(level.damageSources().genericKill());
        is(h, !p.isAlive(), "he does not die");
        ServerPlayer again = level.getServer().getPlayerList().respawn(p, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        is(h, again.level() == level, "he comes back in " + again.level().dimension());
        is(h, again.getInventory().countItem(net.minecraft.world.item.Items.DIAMOND) == 7, "he has lost what he had");
        is(h, level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, p.getBoundingBox().inflate(8.0)).stream()
                .noneMatch(e -> e.getItem().is(net.minecraft.world.item.Items.DIAMOND)), "and it lies there as well");
        again.discard();
        h.succeed();
    }

    /** However much is shot at the ground of a level, nobody falls out of it. */
    @GameTest(structure = EMPTY)
    public void nothingBlowsAHoleThroughTheEndOfALevel(GameTestHelper h) {
        ServerLevel level = MapLevels.get(h.getLevel().getServer(), LEVEL);
        MapThings things = level == null ? null : MapThings.get(LEVEL);
        if (things == null) {
            h.succeed();
            return;
        }
        int gone = 0, last = 0;
        for (int i = 0; i < things.footholds.size(); i += Math.max(1, things.footholds.size() / 12)) {
            Vec3 at = things.footholds.get(i);
            net.minecraft.core.BlockPos middle = net.minecraft.core.BlockPos.containing(at);
            for (int c = 0; c < 9; c++) {
                level.getChunk((middle.getX() >> 4) + c % 3 - 1, (middle.getZ() >> 4) + c / 3 - 1);
            }
            for (int deep = 0; deep < 48; deep += 4) {
                gone += dev.halo3mc.HaloDestruction.blast(level, at.add(0, -deep, 0), 6.0f, 1000.0f);
            }
            level.explode(null, at.x, at.y - 3, at.z, 8.0f, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
                    int y = middle.getY() + 1, was = y;
                    while (y >= level.getMinY() && level.getBlockState(pos.set(middle.getX() + x, y, middle.getZ() + z)).isAir()) {
                        y--;
                    }
                    var map = dev.halo3mc.arena.Terrain.mapOf(level);
                    while (was >= level.getMinY() && map.block(middle.getX() + x, was, middle.getZ() + z) == null) {
                        was--;
                    }
                    // Some places are above an abyss that is Bungie's own.
                    is(h, y >= level.getMinY() || was < level.getMinY(), "a hole through the bottom of the level at " + pos.toShortString() + ", there was a block at " + was);
                    last += dev.halo3mc.arena.HaloBlock.holds(level, pos) ? 1 : 0;
                }
            }
        }
        System.out.println("THE END " + gone + " blocks blown away, " + last + " times the last one held");
        is(h, gone > 1000, "nothing was blown away: " + gone);
        is(h, last > 0, "the end was never reached");
        h.succeed();
    }

    private static void is(GameTestHelper h, boolean so, String otherwise) {
        h.assertTrue(so, Component.literal(otherwise));
    }

    @GameTest(structure = EMPTY)
    public void nobodyIsSetDownInAWall(GameTestHelper h) {
        ServerLevel level = MapLevels.get(h.getLevel().getServer(), "the_covenant");
        Mission m = level == null ? null : Mission.of(level);
        if (m == null) {
            h.succeed();
            return;
        }
        java.util.Map<String, net.minecraft.world.phys.Vec3> all = new java.util.TreeMap<>();
        for (int i = 0; i < m.things.starts.size(); i++) {
            all.put("start " + i, m.things.starts.get(i).at());
        }
        m.file.flags.forEach((name, f) -> {
            if (name.startsWith("teleport_") || name.startsWith("cin_")) {
                all.put(name, f.at());
            }
        });
        StringBuilder wrong = new StringBuilder();
        all.forEach((name, at) -> {
            net.minecraft.world.phys.Vec3 to = Arenas.stand(level, at);
            if (!level.noBlockCollision(null, new net.minecraft.world.phys.AABB(to.x - 0.3, to.y, to.z - 0.3, to.x + 0.3, to.y + 1.85, to.z + 0.3)) || to.distanceTo(at) > 4.0) {
                wrong.append(name).append(' ').append(at).append(" -> ").append(to).append("; ");
            }
        });
        h.assertTrue(wrong.isEmpty(), net.minecraft.network.chat.Component.literal(all.size() + " places, in a wall: " + wrong));
        h.succeed();
    }
}
