package dev.halo3mc.client;

import dev.halo3mc.HaloNetworking;
import dev.halo3mc.client.arms.Aim;
import dev.halo3mc.physics.vehicle.VehicleSim;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import dev.halo3mc.vehicle.Machines;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/** The player's own hands on whatever he sits in: reads his keys once a tick and tells the server. */
final class Helm implements HaloVehicleEntity.ClientController {
    private boolean pressed;

    @Override
    public void tick(HaloVehicleEntity machine) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer who = mc.player;
        if (who == null || who.getVehicle() != machine || !ClientPlayNetworking.canSend(HaloNetworking.HelmPayload.TYPE)) {
            return;
        }
        int seat = machine.seatIndexOf(who);
        if (seat >= HaloCrew.GRAB || machine.crew().working(seat) != who) {
            return; // still climbing in, or on his way out, or hanging on to somebody else's
        }
        String id = machine.vehicleId();
        boolean drives = seat == HaloVehicleSeats.SEAT_DRIVER && (!Machines.isStaticTurret(id) || Machines.isHelm(id));
        boolean second = !Machines.isHelm(id) && mc.options.keyUse.isDown() && !(drives && machine.stunned());
        if (second != pressed) {
            pressed = second;
            String does = !second ? Machines.hasHorn(id) ? "hush" : "" : Machines.hasSecondary(id) ? "secondary" : Machines.hasHorn(id) ? "horn" : "";
            if (seat == HaloVehicleSeats.SEAT_DRIVER && !does.isEmpty()) {
                ClientPlayNetworking.send(new HaloNetworking.VehicleActionPayload(does, machine.getId()));
            }
        }
        var stick = dev.halo3mc.client.input.Gamepad.move();
        float gas = !drives ? 0.0f : stick != null ? stick.y : axis(mc.options.keyUp, mc.options.keyDown);
        float side = !drives ? 0.0f : stick != null ? -stick.x : axis(mc.options.keyRight, mc.options.keyLeft);
        boolean slides = VehicleSim.slides(id);
        boolean sinks = VehicleSim.modeFor(id) == VehicleSim.Mode.VTOL;
        boolean fires = machine.mayFireSeat(seat);
        ClientPlayNetworking.send(new HaloNetworking.HelmPayload(machine.getId(), gas, slides ? 0.0f : side, slides ? side : 0.0f,
                drives && mc.options.keyJump.isDown(), drives && (sinks || Machines.isHelm(id) ? mc.options.keyShift : mc.options.keySprint).isDown(),
                fires && mc.options.keyAttack.isDown(), fires && !Machines.isHelm(id) && mc.options.keyUse.isDown(), who.getYRot(), who.getXRot(), fires ? Aim.INSTANCE.at() : Vec3.ZERO));
    }

    private static float axis(KeyMapping more, KeyMapping less) {
        return (more.isDown() ? 1.0f : 0.0f) - (less.isDown() ? 1.0f : 0.0f);
    }
}
