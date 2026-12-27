package dev.halo3mc.combat;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.match.Matches;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The light on a Spartan's helmet. Matches have none, as in Halo. */
public final class Flashlight {
    private static final AttachmentType<Boolean> ON = AttachmentRegistry.<Boolean>builder().syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all())
            .buildAndRegister(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "flashlight"));

    private Flashlight() {
    }

    public static void init() {
    }

    public static boolean on(Player player) {
        return Boolean.TRUE.equals(player.getAttached(ON));
    }

    /** Somebody has pressed the switch. */
    public static void flick(ServerPlayer player) {
        player.setAttached(ON, !on(player) && HaloSpartanMode.isOn(player) && !Matches.plays(player));
    }
}
