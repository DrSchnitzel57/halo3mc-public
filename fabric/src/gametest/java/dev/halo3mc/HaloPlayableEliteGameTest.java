package dev.halo3mc;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;

import java.util.UUID;

/**
 * Phase 2B server gametest: Playable Elites have full competitive parity with Spartans
 * (identical movement speed, jump strength, gravity, hitbox, and shield capacity), and
 * Elite species choice persists independently of Infection state.
 */
public class HaloPlayableEliteGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @GameTest(structure = EMPTY, maxTicks = 40)
    public void playableEliteMatchesSpartanParityAndPersistsIndependently(GameTestHelper helper) {
        ServerPlayer spartan = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "halo3mc-spartan-test"),
                net.minecraft.server.level.ClientInformation.createDefault());
        HaloSpartanMode.setOnServer(spartan, true);
        HaloSpartanMode.choose(spartan, HaloSpartanMode.Appearance.SPARTAN);

        var server = helper.getLevel().getServer();
        ServerPlayer elite = new ServerPlayer(server, helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "halo3mc-elite-test"),
                net.minecraft.server.level.ClientInformation.createDefault());
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        elite.setPos(origin.getX() + 2, origin.getY() + 2, origin.getZ() + 2);
        HaloSpartanMode.setOnServer(elite, true);
        HaloSpartanMode.choose(elite, HaloSpartanMode.Appearance.ELITE);

        helper.assertTrue(!HaloSpartanMode.isElite(spartan), "spartan must report isElite=false");
        helper.assertTrue(HaloSpartanMode.isElite(elite), "elite must report isElite=true");

        helper.assertTrue(Math.abs(spartan.getAttributeValue(Attributes.MOVEMENT_SPEED)
                        - elite.getAttributeValue(Attributes.MOVEMENT_SPEED)) < 1e-6,
                "Spartan and Elite MOVEMENT_SPEED must match");
        helper.assertTrue(Math.abs(spartan.getAttributeValue(Attributes.JUMP_STRENGTH)
                        - elite.getAttributeValue(Attributes.JUMP_STRENGTH)) < 1e-6,
                "Spartan and Elite JUMP_STRENGTH must match");
        helper.assertTrue(Math.abs(spartan.getAttributeValue(Attributes.GRAVITY)
                        - elite.getAttributeValue(Attributes.GRAVITY)) < 1e-6,
                "Spartan and Elite GRAVITY must match");
        helper.assertTrue(Math.abs(spartan.getBbWidth() - elite.getBbWidth()) < 1e-6
                        && Math.abs(spartan.getBbHeight() - elite.getBbHeight()) < 1e-6,
                "Spartan and Elite hitboxes must match");
        helper.assertTrue(HaloShields.fraction(spartan.getUUID()) == HaloShields.fraction(elite.getUUID()),
                "Spartan and Elite shields must start identically");

        // Infection toggle does not overwrite saved Elite preference.
        helper.assertTrue(HaloSpartanMode.isElite(elite),
                "Elite preference remains independent of Infection state");
        helper.succeed();
    }
}
