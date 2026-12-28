package dev.halo3mc.scarab;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** An encounter trigger, not a vanilla spawn egg: no dispenser/spawner orphan hulls. */
public final class ScarabEgg extends Item {
    /** Whether it comes empty, for whoever called it. */
    private final boolean own;
    private static final double AHEAD = 40.0;

    public ScarabEgg(boolean own, Properties properties) {
        super(properties);
        this.own = own;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        var pos = context.getClickedPos().relative(context.getClickedFace());
        if (!(context.getPlayer() instanceof ServerPlayer player) || player.isSpectator()
                || !player.getAbilities().mayBuild || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand())
                || !Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack())) {
            return InteractionResult.FAIL;
        }
        // His own comes down before him, with room to spare.
        Vec3 at = Vec3.atBottomCenterOf(pos).add(own ? Vec3.directionFromRotation(0.0f, player.getYRot()).scale(AHEAD) : Vec3.ZERO);
        String refusal = Scarabs.drop(level, at, player.getYRot() + 180.0f, own);
        if (!refusal.isEmpty()) {
            player.sendSystemMessage(Component.literal(refusal));
            return InteractionResult.FAIL;
        }
        if (!player.getAbilities().instabuild) {
            context.getItemInHand().shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}
