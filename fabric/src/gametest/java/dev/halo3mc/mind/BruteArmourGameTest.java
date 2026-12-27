package dev.halo3mc.mind;

import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** What a Brute wears is armour: it comes back slowly, and once broken not at all. */
public final class BruteArmourGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static void shoot(GameTestHelper h, Player p, HaloMobEntity at) {
        Vec3 to = at.position().add(0.0, at.getBbHeight() * 0.6, 0.0), from = to.add(4.0, 0.3, 0.0);
        p.setPos(from);
        Shots.of(h.getLevel()).fire(p, null, Guns.of(new ItemStack(HaloWeapons.get("assault_rifle"))), 0, 0, from, to.subtract(from), 0.0f, 0.0f, null);
    }

    private static void is(GameTestHelper h, boolean so, String what) {
        h.assertTrue(so, Component.literal(what));
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 700)
    public void itWaitsLongAndStaysOffOnceBroken(GameTestHelper h) {
        Arena arena = new Arena(h, 0);
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        HaloMobEntity scratched = arena.dummy("brute_captain", 10, 10), bare = arena.dummy("brute_captain", 26, 10);
        float[] left = new float[1];
        h.runAtTickTime(20, () -> {
            shoot(h, p, scratched);
            bare.drainShield();
        });
        h.runAtTickTime(30, () -> {
            left[0] = scratched.shieldFraction();
            is(h, left[0] > 0.5f && left[0] < 1.0f, "one shot scratches it: " + left[0]);
        });
        h.runAtTickTime(420, () -> is(h, scratched.shieldFraction() == left[0], "nothing comes back within twenty seconds"));
        h.runAtTickTime(690, () -> {
            is(h, scratched.shieldFraction() == 1.0f, "after half a minute it is whole");
            is(h, !bare.hasShield(), "what is broken stays broken");
            h.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 200)
    public void aRegeneratorDoesNotOutrunAGun(GameTestHelper h) {
        Arena arena = new Arena(h, 1);
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        HaloMobEntity one = arena.dummy("brute_captain", 20, 20);
        h.onEachTick(() -> {
            if (h.getTick() >= 20 && one.hasShield()) {
                one.mendShield();
                if (h.getTick() % 2 == 0) {
                    shoot(h, p, one);
                }
            }
        });
        h.runAtTickTime(80, () -> {
            is(h, !one.hasShield(), "three seconds of fire break it all the same: " + one.shieldFraction());
            h.succeed();
        });
    }

    @GameTest(structure = EMPTY, padding = 48, maxTicks = 100)
    public void whoeverWasKeptForAPlayerFallsToHim(GameTestHelper h) {
        Arena arena = new Arena(h, 2);
        Player p = h.makeMockPlayer(GameType.SURVIVAL);
        HaloMobEntity one = arena.target("brute_chieftain", 20, 20);
        h.runAtTickTime(20, () -> shoot(h, p, one));
        h.runAtTickTime(30, () -> {
            is(h, one.shieldFraction() < 1.0f && !one.isInvulnerable(), "a player's shot always counts");
            h.succeed();
        });
    }
}
