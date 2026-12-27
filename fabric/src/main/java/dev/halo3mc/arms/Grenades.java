package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The four grenades: which shot each of them is, who has some and how they are thrown. */
public final class Grenades {
    /** Game id of each against the name of its shot. */
    private static final Map<String, String> SHOTS = new LinkedHashMap<>();

    static {
        SHOTS.put("frag_grenade", "/frag_grenade");
        SHOTS.put("plasma_grenade", "/plasma_grenade");
        SHOTS.put("spike_grenade", "/claymore_grenade");
        SHOTS.put("firebomb_grenade", "/firebomb_grenade");
    }

    private Grenades() {
    }

    /** What Halo's rules say about a grenade: how it sounds when thrown and what flies. Null for anything else. */
    private static Row rule(String id) {
        String end = SHOTS.get(id);
        for (Row r : Arms.get().rules.rows("grenades")) {
            if (end != null && r.path("projectile").endsWith(end)) {
                return r;
            }
        }
        return null;
    }

    public static Round round(String id) {
        Row r = rule(id);
        return r == null ? null : Arms.get().rounds.get(r.path("projectile"));
    }

    /** The effect a throw sounds with. */
    public static String effect(String id) {
        Row r = rule(id);
        return r == null ? "" : r.path("throwing_effect");
    }

    /** The game's names for them, in Halo's order. */
    public static java.util.List<String> ids() {
        return java.util.List.copyOf(SHOTS.keySet());
    }

    /** Which grenade a shot is, or null. */
    public static String id(Round round) {
        for (String id : SHOTS.keySet()) {
            if (round(id) == round) {
                return id;
            }
        }
        return null;
    }

    /** How fast somebody throws, in blocks a second. */
    public static float speed(LivingEntity who) {
        Arms.Body body = Bodies.of(who);
        float own = body == null ? 0.0f : body.unit.number("grenade_velocity");
        return (own <= 0.0f ? 7.5f : own) * Arms.BLOCKS;
    }

    public static ItemStack find(Player player, String id) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.getItem() instanceof HaloGrenadeItem g && g.grenadeId().equals(id)) {
                return s;
            }
        }
        return ItemStack.EMPTY;
    }

    public static int count(Player player, String id) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.getItem() instanceof HaloGrenadeItem g && g.grenadeId().equals(id)) {
                n += s.getCount();
            }
        }
        return n;
    }

    /** A player's own game let one go. */
    static void thrown(ServerLevel level, ServerPlayer player, Volley v) {
        String id = id(v.round());
        if (id == null || player.getVehicle() instanceof HaloVehicleEntity || v.from().distanceTo(player.getEyePosition()) > 3.0) {
            return;
        }
        ItemStack stack = find(player, id);
        boolean free = Guns.bottomless(player);
        if (stack.isEmpty() && !free || !Guns.mayThrow(player)) {
            return;
        }
        if (!free) {
            stack.shrink(1);
        }
        float most = speed(player) + (float) player.getKnownMovement().length() * 20.0f + 2.0f;
        Shots shots = Shots.of(level);
        shots.send(new Volley(null, 0, v.round(), player.getId(), v.number(), 0, v.from(), v.way(), 0.0f, 0.0f, v.seed(),
                Math.min(v.pace(), most), -1, 0.0f), player, null, 1.0f, null, true, 0.0f);
        shots.show(effect(id), player, v.from(), Vec3.ZERO, v.way(), true);
    }

    /** Something that thinks for itself throws one at a point. */
    public static void toss(ServerLevel level, LivingEntity who, String id, Vec3 from, Vec3 to) {
        Round round = round(id);
        if (round == null) {
            return;
        }
        float fast = speed(who);
        Vec3 way = arc(from, to, fast, round.gravity);
        Shots shots = Shots.of(level);
        shots.launch(who, round, from, way, fast);
        shots.show(effect(id), who, from, Vec3.ZERO, way);
    }

    /** One pushed into a machine by whoever hangs on to it goes off. */
    public static void board(ServerLevel level, LivingEntity who, String id, Vec3 at) {
        Round round = round(id);
        if (round != null) {
            Shots shots = Shots.of(level);
            shots.show(round.burstGround, who, at, new Vec3(0.0, 1.0, 0.0), Vec3.ZERO);
            shots.blast(who, Arms.get().hurts.get(round.boardingHurt), at, null, 1.0f, e -> true);
        }
    }

    /** How long after that it goes off. */
    public static float boardingSeconds(String id) {
        Round round = round(id);
        return round == null || round.boardingSeconds <= 0.0f ? 1.5f : round.boardingSeconds;
    }

    /** Which way to throw for something to come down at a point; as far as it will go when that is too far. */
    public static Vec3 arc(Vec3 from, Vec3 to, double speed, double gravity) {
        Vec3 flat = new Vec3(to.x - from.x, 0.0, to.z - from.z);
        double x = flat.length();
        double y = to.y - from.y;
        if (x < 1e-3 || gravity <= 0.0) {
            return to.subtract(from).normalize();
        }
        double v2 = speed * speed;
        double under = v2 * v2 - gravity * (gravity * x * x + 2.0 * y * v2);
        double slope = under <= 0.0 ? 1.0 : (v2 - Math.sqrt(under)) / (gravity * x);
        return flat.scale(1.0 / x).add(0.0, slope, 0.0).normalize();
    }
}
