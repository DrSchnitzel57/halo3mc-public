package dev.halo3mc.match;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloShields;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.BotGun;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Vigour;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.mind.Rivalry;
import dev.halo3mc.scarab.HaloScarabGameTest;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** In a match nobody is made of anything better than anybody else; bots only aim better or worse. */
public class FairFightGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY)
    public void aBotIsAsToughAsAPlayer(GameTestHelper helper) {
        for (HaloDifficulty tier : HaloDifficulty.values()) {
            helper.assertTrue(Vigour.of(HaloFactions.SPARTAN, tier).equals(Vigour.player()), "at " + tier + " a bot is " + Vigour.of(HaloFactions.SPARTAN, tier));
        }
        Vigour v = Vigour.player();
        helper.assertTrue(v.body() == 45.0f && v.shield() == 70.0f && v.shieldAfter() == 5.0f && v.shieldSeconds() == 2.0f, "a Spartan is " + v);
        helper.succeed();
    }

    /** Somebody who runs from side to side a dozen blocks off: how long bots of each skill take to bring him down. */
    @GameTest(structure = EMPTY, maxTicks = 17000)
    @SuppressWarnings("removal")
    public void botsShootAboutAsWellAsPeople(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = HaloScarabGameTest.arena(helper, 20);
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 20; z++) {
                level.removeBlock(middle.offset(x, 0, z), false);
            }
        }
        Vec3 at = Vec3.atBottomCenterOf(middle);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        HaloSpartanMode.setOnServer(p, true);
        Rival bot = HaloEntities.RIVAL.create(level, EntitySpawnReason.EVENT);
        bot.snapTo(at.x, at.y, at.z, 0.0f, 0.0f);
        bot.setNoAi(true);
        level.addFreshEntity(bot);
        List<String> guns = List.of("assault_rifle", "battle_rifle");
        int each = 2000;
        float share = HaloDifficulty.current(level.getDifficulty()).damage;
        double[][] took = new double[2][4];
        BotGun[] gun = new BotGun[1];
        double[] now = new double[4]; // points dealt, seconds in this fight, fights, seconds in all of them
        double[] run = {0.0, 1.0, 0.0};
        helper.onEachTick(() -> {
            long t = helper.getTick() - 80; // nobody is hurt right after he came
            if (t < 0) {
                p.teleportTo(at.x, at.y, at.z + 12.0);
                return;
            }
            int round = (int) (t / each);
            if (t % each == 0) {
                if (round > 0) {
                    took[(round - 1) / 4][(round - 1) % 4] = now[2] == 0 ? 99.0 : now[3] / now[2];
                }
                if (round == 8) {
                    level.getServer().getPlayerList().remove(p);
                    bot.discard();
                    String what = "";
                    for (int g = 0; g < 2; g++) {
                        what += guns.get(g) + String.format(" %.1f %.1f %.1f %.1f s  ", took[g][0], took[g][1], took[g][2], took[g][3]);
                    }
                    System.out.println("FAIR " + what);
                    for (int g = 0; g < 2; g++) {
                        for (int s = 1; s < 4; s++) {
                            helper.assertTrue(took[g][s] < took[g][s - 1], "better ones are better: " + what);
                        }
                        helper.assertTrue(took[g][0] > 9.0 && took[g][1] > 5.0 && took[g][1] < 17.0 && took[g][3] > 2.5 && took[g][3] < 7.0, "and all of them are people: " + what);
                    }
                    helper.succeed();
                    return;
                }
                Arms.Weapon w = Arms.get().weapon(HaloWeaponItem.kitId(guns.get(round / 4)));
                gun[0] = new BotGun(w, new Rivalry.Hand(bot.brain().mind, w, level.getRandom(), round % 4), level.getRandom(), false);
                java.util.Arrays.fill(now, 0.0);
            }
            double left = HaloShields.getOrCreate(p.getUUID()).shield + p.getHealth() / Arms.HEALTH;
            now[0] += Math.max(0.0, Vigour.player().shield() + p.getMaxHealth() / Arms.HEALTH - left) / share;
            now[1] += 0.05;
            HaloShields.fill(p.getUUID());
            p.setHealth(p.getMaxHealth());
            if (now[0] >= 115.0 || now[1] > 40.0) {
                now[2]++;
                now[3] += now[1];
                now[0] = now[1] = 0.0;
                gun[0].trigger.rest();
            }
            // Six blocks a second to one side and then to the other, never for quite as long.
            if (--run[2] <= 0) {
                run[1] = -run[1];
                run[2] = 8 + level.getRandom().nextInt(16);
            }
            double step = Math.abs(run[0] + run[1] * 0.3) > 5.0 ? 0.0 : run[1] * 0.3;
            run[0] += step;
            p.setOnGround(true);
            p.setKnownMovement(new Vec3(step, 0.0, 0.0));
            p.setPos(at.x + run[0], at.y, at.z + 12.0);
            Vec3 point = p.position().add(0.0, Bodies.middle(p), 0.0);
            bot.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, point);
            gun[0].tick(level, bot, HaloDifficulty.HEROIC, true, p, point, bot.getEyePosition());
        });
    }
}
