package dev.halo3mc.combat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** Throwable Halo 3 grenade item (frag / plasma / spike). */
public class HaloGrenadeItem extends Item {
    private final String grenadeId;

    public HaloGrenadeItem(String grenadeId, Properties properties) {
        super(properties);
        this.grenadeId = grenadeId;
    }

    public String grenadeId() {
        return grenadeId;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return InteractionResult.PASS; // the player's own game throws it, with the animation
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        String about = switch (grenadeId) {
            case "frag_grenade" -> "Rolls and bounces, then goes off";
            case "plasma_grenade" -> "Sticks to whoever it hits";
            case "spike_grenade" -> "Bites into walls and throws its spikes away from them";
            case "firebomb_grenade" -> "Sets the ground on fire";
            default -> "";
        };
        if (!about.isEmpty()) {
            tooltip.accept(Component.literal(about).withStyle(ChatFormatting.GRAY));
        }
    }
}
