package dev.halo3mc.client;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** What the picture of one Halo creature needs from the creature. */
public class HaloMobRenderState extends LivingEntityRenderState {
    public String faction = "grunt";
    /** What it is seen as, if not as what it is. */
    public String guise = "";
    public int entityId = -1;
    /** What it acts out, and how it stands; see {@link dev.halo3mc.entity.HaloMobEntity#act()}. */
    public String act = "";
    public String stance = "";
    /** The last blow that shook it. */
    public int ping;
    public int shots;
    public boolean berserk;
    public boolean ready;
    public boolean alive = true;
    /** Whether he means the player no harm, and who he is if he has a name in the story. */
    public boolean friend;
    public String named = "";
    /** Energy shield left, 0..1; and whether the creature has one that is up. */
    public float shield = 1.0f;
    public boolean shieldUp = true;
    public float health = 1.0f;
    /** Where eyes and gun point, in degrees; up is positive. */
    public float aimYaw;
    public float aimPitch;
    /** Movement over the ground, blocks a second. */
    public double vx;
    public double vy;
    public double vz;
    public boolean ground = true;
    /** The corpse or the reborn form has taken over the picture. */
    public boolean suppressVisual;
    /** How broken each part of it is. */
    public java.util.Map<String, String> broken = java.util.Map.of();
    /** What it holds, or null. */
    public String weapon;
    /** The vehicle it rides, or null on foot. */
    public HaloRide ride;
    public dev.halo3mc.vehicle.HaloCrew.Rider doing;
    public int seat;
    /** Whether somebody has him over his shoulder, and which way that one faces. */
    boolean slung;
    float slungYaw;
}
