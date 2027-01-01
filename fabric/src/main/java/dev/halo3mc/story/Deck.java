package dev.halo3mc.story;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.mark.Marks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * What lies deeper in the {@link Wreck}: a way down to the reactors, one up to the top of its hull, and the cell that is carried from one to the other so
 * that the antenna there can send. {@code deck.py} builds the ways and says the same about where they are.
 */
public final class Deck {
    /** The rooms as they are after the crash; those of the films and of the fall are another map. */
    public static final String MAP = "wreck";
    /** How far it has got: nobody has asked for the cell, it is wanted, it has been taken, the antenna sends. */
    static final int NOTHING = 0, WANTED = 1, TAKEN = 2, SENDS = 3;

    /** Where the hall with the reactors begins, which way it goes, and which way its far side is. */
    private static final Vec3 HALL = new Vec3(29.75, 54.87, -64.8), AHEAD = new Vec3(Math.sqrt(0.5), 0.0, -Math.sqrt(0.5)), ASIDE = new Vec3(-Math.sqrt(0.5), 0.0, -Math.sqrt(0.5));
    private static final float HALL_TURN = (float) Math.toRadians(45.0);
    /** Where the two ways begin in the walls. */
    public static final Vec3 DOWN = new Vec3(5.55, 67.26, -40.6), UP = new Vec3(8.875, 67.26, -9.47);
    /** Where one comes out at the top, and comes in from there. */
    private static final double TOP = 45.6;
    private static final Vec3 BACK = new Vec3(43.2, 77.9, -9.47);
    /** On the hull, counted as {@link Wreck#in} does: the antenna, the torn piece one comes out of, and where one stands then. */
    private static final Vec3 MAST = new Vec3(14.5, 39.8, 10.0), HATCH = new Vec3(31.0, 41.8, 10.0), OUT = new Vec3(27.0, 40.05, 10.0);

    private static final String HOME = "film:halo3mc/deck/", CELL = HOME + "cell", REACTOR = HOME + "reactor", HUMAN = "film:objects/gear/human/",
            KETTLE = HUMAN + "industrial/generator_heavy_kettle/generator_heavy_kettle", GRILL = HUMAN + "industrial/generator_heavy_grill/generator_heavy_grill",
            SERVER = HUMAN + "industrial/h_server/h_server", CASE = HUMAN + "military/case/case", TOOLS = HUMAN + "industrial/toolbox_large/toolbox_large",
            COIL = HUMAN + "military/fusion_coil/fusion_coil", RACK = HUMAN + "military/crate_h_gun_rack_1/crate_h_gun_rack_1",
            CRATE = HUMAN + "military/crate_packing/crate_packing", ANTENNA = HUMAN + "military/antennae_mast/antennae_mast", LENGTH = "film:halo3mc/torn/torn_05";
    /** Where the cell waits. */
    private static final Vec3 WAITS = hall(28.4, 3.4, 0.95);
    public static final String ITEM = "power_cell";

    /** Ticks nobody has seen it, and nobody who dropped it takes it up again. */
    private static int lost, rests;
    /** Where it lies, looked up once a second. */
    private static HaloGroundWeaponEntity lying;

    private Deck() {
    }

    /** A place in the hall. @param aside from the door; its middle is at 3.4 */
    private static Vec3 hall(double ahead, double aside, double up) {
        return HALL.add(AHEAD.scale(ahead)).add(ASIDE.scale(aside)).add(0.0, up, 0.0);
    }

    /** Whether this is the ship, before the crash or after it. */
    static boolean aboard(net.minecraft.world.level.Level level) {
        String map = Arenas.mapOf(level);
        return MAP.equals(map) || Fall.MAP.equals(map);
    }

    /** Whether the files have it at all. */
    static boolean there() {
        return dev.halo3mc.physics.hull.Hulls.hasHull(REACTOR);
    }

    // ------------------------------------------------------------------ what stands there

    private static boolean has(ServerLevel level, String what, Vec3 near) {
        return !level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(near, 3.0, 3.0, 3.0), p -> p.what().equals(what)).isEmpty();
    }

    private static void put(ServerLevel level, String what, Vec3 at, double turn) {
        level.getChunkAt(BlockPos.containing(at));
        HaloProp.set(level, what, at, new Quaternionf().rotationY((float) Math.toRadians(turn) + HALL_TURN), -1);
    }

    private static void loot(ServerLevel level, String what, Vec3 at) {
        level.getChunkAt(BlockPos.containing(at));
        ItemStack stack = HaloWeapons.WEAPON_IDS.contains(what) ? HaloGroundWeaponEntity.freshStack(what) : new ItemStack(HaloWeapons.get(what), 2);
        level.addFreshEntity(HaloGroundWeaponEntity.create(level, at.x, at.y, at.z, stack, HaloGroundWeaponEntity.MODE_LOOT, null, level.getRandom().nextFloat() * 360.0f));
    }

    /** Sets everything down in the rooms, once in a world. */
    static void furnish(ServerLevel level, Wreck wreck) {
        if (wreck.furnished() || !there()) {
            return;
        }
        for (double a : new double[] {8.5, 16.5, 24.0}) {
            put(level, REACTOR, hall(a, 3.4, 0.0), a * 31.0);
        }
        for (double a : new double[] {5.0, 11.5, 18.0, 24.5}) {
            put(level, KETTLE, hall(a, 12.2, 0.0), 90.0);
        }
        for (double a : new double[] {7.0, 14.0, 21.0}) {
            put(level, GRILL, hall(a, -5.6, 0.0), -90.0);
        }
        for (double s : new double[] {-3.6, -2.0, 8.6, 10.2}) {
            put(level, SERVER, hall(1.6, s, 0.0), 180.0);
        }
        for (double s : new double[] {0.6, 1.9, 5.0, 6.3}) {
            put(level, COIL, hall(29.0, s, 0.0), s * 70.0);
        }
        put(level, CASE, hall(28.4, 3.4, 0.0), 0.0);
        put(level, CELL, WAITS, 0.0);
        put(level, RACK, hall(3.6, 11.4, 0.0), 35.0);
        put(level, CRATE, hall(27.0, -5.2, 0.0), 12.0);
        put(level, TOOLS, hall(12.6, 1.0, 0.0), 65.0);
        loot(level, "shotgun", hall(4.2, 10.0, 0.6));
        loot(level, "battle_rifle", hall(26.0, -4.2, 0.4));
        loot(level, "frag_grenade", hall(13.4, 1.4, 0.4));
        loot(level, "magnum", Fall.RIFLE.add(-1.0, 0.5, 1.6));
        loot(level, "frag_grenade", Fall.RIFLE.add(0.4, 0.5, 2.2));
        wreck.furnished(true);
    }

    /** The antenna on the hull and the way out to it; they come back like the ship itself. */
    static void roof(ServerLevel world, Wreck wreck) {
        if (!there() || !world.isPositionEntityTicking(BlockPos.containing(wreck.in(MAST)))) {
            return;
        }
        if (!has(world, ANTENNA, wreck.in(MAST))) {
            HaloProp.set(world, ANTENNA, wreck.in(MAST).subtract(0.0, 0.9, 0.0), new Quaternionf().rotationY((float) Math.toRadians(-wreck.yaw())), -1);
        }
        if (!has(world, LENGTH, wreck.in(HATCH))) {
            HaloProp.set(world, LENGTH, wreck.in(HATCH), wreck.turn().rotateZ((float) Math.toRadians(-24.0)).rotateX(0.05f), -1);
        }
    }

    // ------------------------------------------------------------------ the cell

    /** The first fight is over, or there was none: now they want to talk to somebody. */
    static void wanted(MinecraftServer server) {
        Wreck wreck = Wreck.of(server);
        if (!there() || !wreck.there() || wreck.step() != NOTHING) {
            return;
        }
        wreck.step(WANTED);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (near(wreck, p) && Story.show(p, "m01_cell", 0)) {
                return;
            }
        }
    }

    private static boolean near(Wreck wreck, ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && (MAP.equals(Arenas.mapOf(p.level()))
                || p.level() == p.level().getServer().overworld() && p.position().distanceToSqr(wreck.sill()) < 300.0 * 300.0);
    }

    /** Whether he has gone for a walk, and the story goes on here. */
    private static boolean far(Wreck wreck, ServerPlayer p, double blocks) {
        return p.isAlive() && !p.isSpectator() && p.level() == p.level().getServer().overworld() && p.position().distanceToSqr(wreck.sill()) > blocks * blocks;
    }

    /** Whether the campaign waits until the antenna sends. */
    static boolean busy(MinecraftServer server) {
        Wreck wreck = Wreck.of(server);
        return there() && wreck.there() && wreck.step() < SENDS;
    }

    public static boolean is(ItemStack stack) {
        return stack.is(HaloWeapons.get(ITEM));
    }

    private static int slot(ServerPlayer p) {
        Inventory all = p.getInventory();
        for (int i = 0; i < all.getContainerSize(); i++) {
            if (is(all.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    private static void hold(ServerPlayer p, int slot) {
        p.getInventory().setSelectedSlot(slot);
        p.connection.send(new ClientboundSetHeldSlotPacket(slot));
    }

    /** Somebody walks over something. @return whether that was the cell, which goes into nobody's bag */
    public static boolean touches(ServerPlayer p, HaloGroundWeaponEntity e) {
        if (!is(e.getItem())) {
            return false;
        }
        if (rests <= 0 && take(p)) {
            e.discard();
        }
        return true;
    }

    private static boolean take(ServerPlayer p) {
        if (slot(p) >= 0) {
            return false;
        }
        Inventory all = p.getInventory();
        int to = all.getItem(all.getSelectedSlot()).isEmpty() ? all.getSelectedSlot() : -1;
        for (int i = 0; i < Inventory.getSelectionSize() && to < 0; i++) {
            to = all.getItem(i).isEmpty() ? i : -1;
        }
        if (to < 0) {
            // His hands are full: what he holds goes into the bag, or to the ground.
            to = all.getSelectedSlot();
            ItemStack held = all.getItem(to);
            int free = all.getFreeSlot();
            if (free >= 0) {
                all.setItem(free, held);
            } else {
                p.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(p.level(), p.getX(), p.getEyeY() - 0.3, p.getZ(), held));
            }
        }
        all.setItem(to, new ItemStack(HaloWeapons.get(ITEM)));
        hold(p, to);
        p.inventoryMenu.broadcastChanges();
        lost = 0;
        Wreck wreck = Wreck.of(p.level().getServer());
        if (wreck.step() < TAKEN) {
            wreck.step(TAKEN);
            Story.show(p, "m01_carry", 0);
        }
        return true;
    }

    /** He wants his gun, or his hands for something else. */
    private static void drop(ServerPlayer p, int slot) {
        p.getInventory().setItem(slot, ItemStack.EMPTY);
        p.inventoryMenu.broadcastChanges();
        Vec3 ahead = Vec3.directionFromRotation(0.0f, p.getYRot());
        HaloGroundWeaponEntity e = HaloGroundWeaponEntity.create(p.level(), p.getX() + ahead.x * 0.4, p.getY() + 0.9, p.getZ() + ahead.z * 0.4, new ItemStack(HaloWeapons.get(ITEM)),
                HaloGroundWeaponEntity.MODE_LOOT, null, p.getYRot());
        e.setDeltaMovement(ahead.x * 0.14, 0.1, ahead.z * 0.14);
        p.level().addFreshEntity(e);
        rests = 30;
    }

    // ------------------------------------------------------------------ every tick

    /** The world is closed. */
    static void forget() {
        lying = null;
        lost = rests = 0;
    }

    /** @param p somebody in the rooms @return whether he has just gone out at the top */
    static boolean leaves(ServerPlayer p, Wreck wreck) {
        return p.getX() > TOP && p.getY() > 74.0 && Math.abs(p.getZ() - UP.z) < 6.0 && wreck.there();
    }

    static Vec3 outside(Wreck wreck) {
        return wreck.in(OUT);
    }

    /** Whether somebody on the hull goes in again. */
    static boolean enters(Wreck wreck, Vec3 at) {
        Vec3 in = wreck.from(at);
        return there() && in.x > HATCH.x - 1.6 && in.x < HATCH.x + 2.0 && Math.abs(in.z - HATCH.z) < 3.8 && in.y > OUT.y - 1.5 && in.y < OUT.y + 3.5;
    }

    static Vec3 inside() {
        return BACK;
    }

    static void tick(MinecraftServer server) {
        Wreck wreck = Wreck.of(server);
        rests = Math.max(0, rests - 1);
        if (!wreck.there() || !there()) {
            return;
        }
        ServerPlayer carries = null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int slot = slot(p);
            if (slot >= 0) {
                carries = p;
                if (slot != p.getInventory().getSelectedSlot() || !p.isAlive() || wreck.step() == SENDS) {
                    if (wreck.step() == SENDS) {
                        p.getInventory().setItem(slot, ItemStack.EMPTY);
                    } else {
                        drop(p, slot);
                    }
                } else if (p.level() == server.overworld() && p.position().distanceToSqr(wreck.in(MAST)) < 7.0) {
                    p.getInventory().setItem(slot, ItemStack.EMPTY);
                    sends(server, wreck, p);
                    return;
                }
            } else if (wreck.step() < TAKEN && MAP.equals(Arenas.mapOf(p.level())) && !p.isSpectator() && p.position().distanceToSqr(WAITS) < 3.2) {
                List<HaloProp> waits = p.level().getEntitiesOfClass(HaloProp.class, AABB.ofSize(WAITS, 2.0, 2.0, 2.0), e -> e.what().equals(CELL));
                if (!waits.isEmpty() && take(p)) {
                    waits.forEach(HaloProp::discard);
                }
            }
        }
        if (wreck.step() == NOTHING || wreck.step() == SENDS) {
            lying = null;
            if (wreck.step() == NOTHING && Campaign.active(server)) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (far(wreck, p, 120.0)) {
                        Marks.show(p, Marks.Mark.at("campaign", entrance(wreck), Marks.Icon.PLACE, Marks.Tone.NEUTRAL, "Forward Unto Dawn"));
                    }
                }
            }
            return;
        }
        if (server.getTickCount() % 20 == 0 || lying != null && lying.isRemoved()) {
            lying = carries != null ? null : lies(server, wreck);
        }
        lost = carries != null || lying != null || wreck.step() == WANTED ? 0 : lost + 1;
        if (lost > 600) {
            // It is at the bottom of a lake, or went up in smoke. There is another one.
            ServerLevel rooms = Arenas.level(server, MAP);
            if (rooms != null && !has(rooms, CELL, WAITS)) {
                put(rooms, CELL, WAITS, 0.0);
            }
            lost = 0;
            wreck.step(WANTED);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            mark(p, wreck, carries != null ? null : lying, carries);
        }
    }

    private static HaloGroundWeaponEntity lies(MinecraftServer server, Wreck wreck) {
        ServerLevel dawn = Arenas.level(server, MAP);
        for (ServerLevel level : new ServerLevel[] {dawn, server.overworld()}) {
            if (level != null) {
                AABB where = level == dawn ? new AABB(-80.0, 40.0, -120.0, 80.0, 110.0, 60.0) : AABB.ofSize(wreck.sill(), 400.0, 300.0, 400.0);
                for (HaloGroundWeaponEntity e : level.getEntitiesOfClass(HaloGroundWeaponEntity.class, where, e -> is(e.getItem()))) {
                    return e;
                }
            }
        }
        return null;
    }

    /** Shows somebody where to go. */
    private static void mark(ServerPlayer p, Wreck wreck, HaloGroundWeaponEntity lies, ServerPlayer carries) {
        if (!near(wreck, p) && !(Campaign.active(p.level().getServer()) && far(wreck, p, 0.0)) || Cutscene.watching(p) || Fall.in(p)) {
            return;
        }
        boolean rooms = MAP.equals(Arenas.mapOf(p.level())), has = slot(p) >= 0;
        Vec3 at;
        String word = has ? "Antenna" : "Power cell";
        if (has) {
            at = rooms ? p.getX() > 9.5 && p.getY() > 65.0 && Math.abs(p.getZ() - UP.z) < 6.0 ? new Vec3(TOP, 79.5, UP.z) : UP : up(wreck, p) ? wreck.in(MAST).add(0.0, 7.0, 0.0) : entrance(wreck);
        } else if (wreck.step() == TAKEN) {
            if (lies == null) {
                if (carries != null && carries.level() == p.level()) {
                    Marks.show(p, Marks.Mark.on("campaign", carries, "", carries.getBbHeight() + 0.5f, Marks.Icon.PLACE, Marks.Tone.NORMAL, word));
                }
                return;
            }
            at = lies.level() == p.level() ? lies.position().add(0.0, 0.9, 0.0) : rooms ? UP : entrance(wreck);
        } else {
            at = !rooms ? entrance(wreck) : p.getX() > 8.0 && p.getZ() < -40.0 ? WAITS.add(0.0, 0.8, 0.0) : DOWN;
        }
        Marks.show(p, Marks.Mark.at("campaign", at, Marks.Icon.PLACE, Marks.Tone.NORMAL, word));
    }

    private static Vec3 entrance(Wreck wreck) {
        return wreck.in(new Vec3(Wreck.DEEP - 1.0, 1.8, 0.0));
    }

    private static boolean up(Wreck wreck, ServerPlayer p) {
        return wreck.from(p.position()).y > MAST.y - 6.0;
    }

    /** The cell is in, and somebody answers. */
    private static void sends(MinecraftServer server, Wreck wreck, ServerPlayer p) {
        wreck.step(SENDS);
        Vec3 foot = wreck.in(MAST.add(1.1, 0.4, 0.0));
        HaloProp.set(server.overworld(), CELL, foot, wreck.turn(), -1);
        server.overworld().playSound(null, BlockPos.containing(foot), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2.0f, 1.3f);
        if (!Story.show(p, "m01_radio", 0)) {
            dev.halo3mc.Halo3Mod.LOGGER.warn("Nobody answers");
        }
        Campaign.of(server).heard(p);
    }
}
