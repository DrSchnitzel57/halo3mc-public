package dev.halo3mc.client;

import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.ScarabStance;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** One Scarab at one moment between two ticks. */
public class HaloScarabRenderState extends EntityRenderState {
    public HaloScarab scarab;
    public final ScarabStance stance = new ScarabStance();
}
