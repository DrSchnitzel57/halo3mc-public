package dev.halo3mc.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sneaking does not get one out of Halo's machines, so nobody is told that it does. */
@Mixin(ClientPacketListener.class)
public abstract class MountMessageMixin {
    @WrapWithCondition(method = "handleSetEntityPassengersPacket", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;setOverlayMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private boolean halo3mc$onlyForMinecraftsOwn(Hud hud, Component text, boolean animate) {
        return Minecraft.getInstance().player == null || !(Minecraft.getInstance().player.getVehicle() instanceof HaloVehicleEntity || Minecraft.getInstance().player.getVehicle() instanceof dev.halo3mc.match.Pod);
    }
}
