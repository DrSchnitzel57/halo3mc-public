package dev.halo3mc;

import net.minecraft.world.entity.player.Player;

/**
 * How a Spartan lives: a shield, and a body under it that mends when he is left alone for a while ({@link HaloShields}). There are no hearts to look
 * at, and nobody is ever hungry. He can eat all he likes; it does nothing for him, and Cortana has her thoughts about it.
 */
public final class HaloHealth {
    /** One less than full, so that there is always room for a bite. */
    public static final int NEVER_HUNGRY = 19;

    private HaloHealth() {
    }

    /** For the server; what the player's own game shows is {@code RemoteSettings.is} and whether he is a Spartan. */
    public static boolean on(Player player) {
        return HaloSettings.is(HaloSettings.Rule.HALO_HEALTH) && HaloSpartanMode.isOn(player);
    }
}
