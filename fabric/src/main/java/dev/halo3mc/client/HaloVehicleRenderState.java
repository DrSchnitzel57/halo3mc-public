package dev.halo3mc.client;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** What a vehicle's renderer carries from the world to the screen: the posed vehicle itself. */
public class HaloVehicleRenderState extends EntityRenderState {
    /** Null until its models are in the resource packs. */
    public HaloRide ride;
    public int entity;
}
