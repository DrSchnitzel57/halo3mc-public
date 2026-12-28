package dev.halo3mc.forge;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.Stake;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Frontier;
import dev.halo3mc.frontier.Kind;
import dev.halo3mc.frontier.Patrols;
import dev.halo3mc.frontier.Pitch;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.scarab.Scarabs;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.war.Wars;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Halo's Forge for a whole world: whoever may build puts troops, machines, ships and battles where he looks. Everybody can
 * be told to hold their fire until all stand where they belong.
 */
public final class Forge {
    /** What each machine is crewed with, driver first. */
    public static final Map<String, List<String>> CREWS = Map.ofEntries(Map.entry("warthog", List.of("marine", "marine", "marine_sgt")), Map.entry("gauss_hog", List.of("marine", "marine", "marine_sgt")),
            Map.entry("mongoose", List.of("marine", "marine")), Map.entry("scorpion", List.of("marine", "marine")), Map.entry("hornet", List.of("marine", "marine", "marine")),
            Map.entry("ghost", List.of("grunt")), Map.entry("chopper", List.of("brute")), Map.entry("prowler", List.of("brute", "brute_major", "brute")), Map.entry("wraith", List.of("brute", "grunt")),
            Map.entry("banshee", List.of("elite")), Map.entry("shade", List.of("grunt")));
    /** Squads, by the name they are chosen by. */
    public static final Map<String, List<String>> SQUADS = squads();
    /** Battles, by the name they are chosen by. */
    public static final List<String> BATTLES = List.of("skirmish", "battle", "armour", "outbreak", "flood_covenant", "scarab_war", "scarab");

    private static final double REACH = 140.0;
    /** Those who wait for a player's word. */
    private static final Map<UUID, Set<UUID>> WAITING = new HashMap<>();
    private static final Set<UUID> HOLDS = new HashSet<>();

    private Forge() {
    }

    private static Map<String, List<String>> squads() {
        Map<String, List<String>> out = new java.util.LinkedHashMap<>();
        out.put("marines", List.of("marine_sgt", "marine", "marine", "marine", "marine", "odst"));
        out.put("odsts", List.of("odst", "odst", "odst", "odst"));
        out.put("grunts", List.of("grunt_major", "grunt", "grunt", "grunt", "grunt", "grunt_heavy"));
        out.put("covenant", List.of("brute_captain", "brute", "grunt", "grunt", "grunt", "jackal", "jackal"));
        out.put("brutes", List.of("brute_chieftain", "brute_bodyguard", "brute_bodyguard", "brute", "brute"));
        out.put("stalkers", List.of("brute_captain", "brute_stalker", "brute_stalker", "brute_jumppack", "brute_jumppack"));
        out.put("hunters", List.of("hunter", "hunter"));
        out.put("drones", List.of("drone", "drone", "drone", "drone", "drone", "drone"));
        out.put("elites", List.of("elite_specops_commander", "elite_major", "elite", "elite", "elite_stealth"));
        out.put("flood", List.of("flood_carrier", "flood_combat_human", "flood_combat_human", "flood_combat_elite", "flood_combat_brute", "flood_infection", "flood_infection", "flood_infection",
                "flood_infection"));
        out.put("pure_forms", List.of("flood_pure_tank", "flood_pure_ranged", "flood_pure_stalker", "flood_pure_stalker"));
        out.put("sentinels", List.of("sentinel", "sentinel", "sentinel"));
        return out;
    }

    /** Whether somebody may use it. */
    public static boolean may(ServerPlayer p) {
        return p.gameMode().isCreative() || Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS).test(p.createCommandSourceStack());
    }

    public static boolean holds(ServerPlayer p) {
        return HOLDS.contains(p.getUUID());
    }

    /**
     * Does what was chosen.
     *
     * @return whether there was room for it
     */
    public static boolean ask(ServerPlayer p, String what) {
        if (!may(p) || !p.isAlive()) {
            return false;
        }
        ServerLevel level = p.level();
        String[] words = what.split(" ");
        String name = words.length > 1 ? words[1] : "";
        Vec3 at = spot(level, p);
        return switch (words[0]) {
            case "unit" -> unit(level, p, name, at, away(p)) != null;
            case "squad" -> SQUADS.containsKey(name) && squad(level, p, SQUADS.get(name), at, away(p));
            case "machine" -> machine(level, p, name, at, List.of());
            case "crewed" -> machine(level, p, name, at, CREWS.getOrDefault(name, List.of()));
            case "ship" -> words.length > 2 && ship(level, p, name, words[2], at);
            case "battle" -> battle(level, p, name, at);
            case "place" -> {
                Kind kind = Kind.of(name);
                yield kind != null && Frontier.of(level).place(level, kind, null, Math.round(p.getYRot() / 90.0f) & 3, BlockPos.containing(at)) != null;
            }
            case "event" -> {
                Patrols.Kind kind = java.util.Arrays.stream(Patrols.Kind.values()).filter(k -> k.id().equals(name)).findFirst().orElse(null);
                yield kind != null && Patrols.of(level).send(kind, p);
            }
            case "stake" -> {
                HaloProp prop = !Stake.KINDS.containsKey(name) ? null : Stake.set(level, name, at, away(p));
                if (prop != null && name.equals("map")) {
                    dev.halo3mc.frontier.Bases.use(p, prop); // it is nothing without a name
                }
                yield prop != null;
            }
            case "thing" -> THINGS.containsKey(name) && HaloProp.set(level, "map:" + THINGS.get(name), at, new org.joml.Quaternionf().rotationY((float) Math.toRadians(180.0f - away(p))), -1) != null;
            case "mark" -> words.length > 2 && name.matches("\\d+") && level.getEntity(Integer.parseInt(name)) instanceof HaloProp prop && mark(level, p, prop, words[2], what.split(" ", 4).length > 3 ? what.split(" ", 4)[3] : "");
            case "hold" -> {
                HOLDS.add(p.getUUID());
                yield true;
            }
            case "go" -> {
                go(level, p);
                yield true;
            }
            case "clear" -> {
                clear(level, p);
                yield true;
            }
            default -> false;
        };
    }

    // ------------------------------------------------------------------ maps of one's own

    /** What can be set down to stand behind, by the name it is chosen by, and its place in the kit. */
    public static final Map<String, String> THINGS = things();

    private static Map<String, String> things() {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        String army = "objects/gear/human/military/", tools = "objects/gear/human/industrial/", theirs = "objects/gear/covenant/military/";
        out.put("large_crate", army + "crate_packing_giant/crate_packing_giant_mp");
        out.put("small_crate", army + "crate_packing/crate_packing");
        out.put("container", tools + "crate_tech_semi_short_closed/crate_tech_semi_short_closed");
        out.put("jersey_barrier", tools + "jersey_barrier/jersey_barrier");
        out.put("barricade", army + "barricade_large/barricade_large");
        out.put("sandbags", army + "sandbag_wall/sandbag_wall");
        out.put("sandbag_corner", army + "sandbag_wall_90corner/sandbag_wall_90corner");
        out.put("gun_rack", army + "crate_h_gun_rack_2/crate_h_gun_rack_2");
        out.put("generator", tools + "generator_heavy_kettle/generator_heavy_kettle");
        out.put("fusion_coil", army + "fusion_coil/fusion_coil");
        out.put("barrel", tools + "h_barrel_rusty/h_barrel_rusty");
        out.put("covenant_crate", theirs + "crate_space/crate_space");
        out.put("covenant_barrier", theirs + "cov_barrier/cov_barrier");
        out.put("covenant_battery", theirs + "battery/battery");
        out.put("covenant_antenna", theirs + "antennae_comm/antennae_comm");
        out.put("watchtower", theirs + "cov_watchtower/cov_watchtower_base/cov_watchtower_base");
        return out;
    }

    /** Changes a mark. @return whether that went well */
    private static boolean mark(ServerLevel level, ServerPlayer p, HaloProp prop, String what, String to) {
        Stake s = Stake.of(prop);
        if (s == null) {
            return false;
        }
        int number = to.matches("\\d{1,3}") ? Integer.parseInt(to) : 0;
        switch (what) {
            case "team" -> prop.use(new Stake(s.kind(), number, s.number(), s.size(), s.name()).use());
            case "number" -> prop.use(new Stake(s.kind(), s.team(), number, s.size(), s.name()).use());
            case "size" -> prop.use(new Stake(s.kind(), s.team(), s.number(), Math.clamp(number, 1, 140), s.name()).use());
            case "name" -> prop.use(new Stake(s.kind(), s.team(), s.number(), s.size(), to.substring(0, Math.min(28, to.length())).replace('\t', ' ')).use());
            case "gone" -> prop.discard();
            case "save" -> {
                String wrong = s.name().isEmpty() ? "It has no name yet" : dev.halo3mc.arena.Build.save(level, prop.blockPosition(), Math.round(s.size()), s.name(), p.getGameProfile().name());
                p.sendSystemMessage(net.minecraft.network.chat.Component.literal(wrong != null ? wrong : s.name() + " is saved. It is in the lobby under My maps."));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ where

    /** Where he looks, or the ground out there when that is only sky. */
    private static Vec3 spot(ServerLevel level, ServerPlayer p) {
        Vec3 eye = p.getEyePosition(), way = p.getLookAngle();
        var hit = level.clip(new ClipContext(eye, eye.add(way.scale(REACH)), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p));
        if (hit.getType() == HitResult.Type.MISS) {
            Vec3 out = eye.add(new Vec3(way.x, 0.0, way.z).normalize().scale(36.0));
            return new Vec3(out.x, Pitch.ground(level, out.x, out.z), out.z);
        }
        Vec3 at = hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i()).scale(0.3));
        return hit.getDirection() == net.minecraft.core.Direction.UP ? hit.getLocation() : new Vec3(at.x, at.y, at.z);
    }

    private static float away(ServerPlayer p) {
        return p.getYRot();
    }

    // ------------------------------------------------------------------ what

    private static HaloMobEntity unit(ServerLevel level, ServerPlayer p, String who, Vec3 middle, float yaw) {
        if (!HaloFactions.isKnown(who)) {
            return null;
        }
        for (int i = 0; i < 20; i++) {
            double a = i * 2.4, far = 0.55 * Math.sqrt(i) * 1.6;
            Vec3 at = middle.add(Math.cos(a) * far, 0.05, Math.sin(a) * far);
            HaloMobEntity mob = HaloWeapons.spawnFaction(level, who, at);
            if (mob == null) {
                return null;
            }
            for (int up = 0; up < 3 && !fits(level, mob); up++) {
                mob.setPos(at.x, mob.getY() + 1.0, at.z);
            }
            if (!fits(level, mob)) {
                mob.discard();
                continue;
            }
            if (mob.flies()) {
                mob.setPos(mob.position().add(0.0, 2.5, 0.0));
            }
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
            mob.setYHeadRot(yaw);
            waits(p, mob);
            return mob;
        }
        return null;
    }

    private static boolean fits(ServerLevel level, HaloMobEntity mob) {
        return level.noCollision(mob) && !Hulls.fills(mob, mob.getX(), mob.getY() + 0.1, mob.getZ(), 0.0)
                && level.getEntities(mob, mob.getBoundingBox(), e -> e instanceof HaloMobEntity).isEmpty();
    }

    private static void waits(ServerPlayer p, HaloMobEntity mob) {
        if (holds(p)) {
            mob.freeWill(false);
            WAITING.computeIfAbsent(p.getUUID(), k -> new HashSet<>()).add(mob.getUUID());
        }
    }

    private static boolean squad(ServerLevel level, ServerPlayer p, List<String> who, Vec3 at, float yaw) {
        HaloMobEntity lead = null;
        for (String one : who) {
            HaloMobEntity mob = unit(level, p, one, at, yaw);
            if (mob != null && lead == null) {
                lead = mob;
            } else if (mob != null) {
                mob.setSquadLeader(lead.getUUID());
            }
        }
        return lead != null;
    }

    private static boolean machine(ServerLevel level, ServerPlayer p, String id, Vec3 at, List<String> crew) {
        HaloVehicleEntity v = Dropships.machine(level, id, at.add(0.0, 0.3, 0.0), away(p));
        if (v == null) {
            return false;
        }
        Dropships.man(level, v, crew);
        for (Entity e : List.copyOf(v.crew().seated())) {
            if (e instanceof HaloMobEntity mob) {
                waits(p, mob);
            }
        }
        return true;
    }

    private static boolean ship(ServerLevel level, ServerPlayer p, String id, String load, Vec3 at) {
        if (!Loads.names(id).contains(load) && !load.equals("pass")) {
            return false;
        }
        Team side = id.equals("pelican") ? Team.UNSC : Team.COVENANT;
        float in = away(p) + 90.0f + (level.getRandom().nextFloat() - 0.5f) * 60.0f;
        HaloDropship ship = load.equals("pass") ? Dropships.pass(level, id, side, at, 34.0, in) : Dropships.send(level, id, side, at, in, Loads.of(id, load), 60);
        return ship != null;
    }

    private static boolean battle(ServerLevel level, ServerPlayer p, String name, Vec3 at) {
        double a = Math.toRadians(p.getYRot());
        Vec3 across = new Vec3(Math.cos(a), 0.0, Math.sin(a));
        List<String> marines = SQUADS.get("marines"), covenant = SQUADS.get("covenant"), flood = SQUADS.get("flood");
        return switch (name) {
            case "skirmish" -> sides(level, p, at, across, 17.0, List.of(marines), List.of(covenant), List.of(), List.of());
            case "battle" -> sides(level, p, at, across, 26.0, List.of(marines, SQUADS.get("odsts"), marines), List.of(covenant, SQUADS.get("grunts"), SQUADS.get("brutes")), List.of("warthog"),
                    List.of("ghost", "ghost"));
            case "armour" -> sides(level, p, at, across, 42.0, List.of(marines), List.of(covenant), List.of("scorpion", "warthog", "gauss_hog"), List.of("wraith", "chopper", "chopper", "ghost"));
            case "outbreak" -> sides(level, p, at, across, 18.0, List.of(marines, marines), List.of(flood, flood), List.of(), List.of());
            case "flood_covenant" -> sides(level, p, at, across, 18.0, List.of(covenant, SQUADS.get("brutes")), List.of(flood, SQUADS.get("pure_forms"), flood), List.of(), List.of());
            case "scarab_war" -> Wars.start(level, at).isEmpty();
            case "scarab" -> Scarabs.drop(level, at, p.getYRot() + 180.0f).isEmpty();
            default -> false;
        };
    }

    private static boolean sides(ServerLevel level, ServerPlayer p, Vec3 middle, Vec3 across, double far, List<List<String>> left, List<List<String>> right, List<String> leftWheels, List<String> rightWheels) {
        boolean any = false;
        for (int side = 0; side < 2; side++) {
            Vec3 out = across.scale(side == 0 ? -1.0 : 1.0), beside = new Vec3(-out.z, 0.0, out.x);
            float yaw = (float) Math.toDegrees(Math.atan2(out.x, -out.z));
            List<List<String>> squads = side == 0 ? left : right;
            for (int i = 0; i < squads.size(); i++) {
                any |= squad(level, p, squads.get(i), land(level, middle.add(out.scale(far)).add(beside.scale((i - (squads.size() - 1) * 0.5) * 11.0))), yaw);
            }
            List<String> wheels = side == 0 ? leftWheels : rightWheels;
            for (int i = 0; i < wheels.size(); i++) {
                Vec3 at = land(level, middle.add(out.scale(far + 11.0)).add(beside.scale((i - (wheels.size() - 1) * 0.5) * 12.0)));
                HaloVehicleEntity v = Dropships.machine(level, wheels.get(i), at.add(0.0, 0.3, 0.0), yaw);
                if (v != null) {
                    Dropships.man(level, v, CREWS.get(wheels.get(i)));
                    v.crew().seated().forEach(e -> {
                        if (e instanceof HaloMobEntity mob) {
                            waits(p, mob);
                        }
                    });
                }
            }
        }
        return any;
    }

    /** The ground there, as high up as there is any near. */
    private static Vec3 land(ServerLevel level, Vec3 at) {
        double y = Pitch.ground(level, at.x, at.z);
        return Math.abs(y - at.y) < 24.0 ? new Vec3(at.x, y, at.z) : at;
    }

    // ------------------------------------------------------------------ and on with it

    private static void go(ServerLevel level, ServerPlayer p) {
        HOLDS.remove(p.getUUID());
        Set<UUID> all = WAITING.remove(p.getUUID());
        if (all != null) {
            for (UUID id : all) {
                if (level.getEntity(id) instanceof HaloMobEntity mob) {
                    mob.freeWill(true);
                }
            }
        }
    }

    /** Everything of Halo's that lives or drives is gone from around here. */
    private static void clear(ServerLevel level, ServerPlayer p) {
        Wars.leave(level, p.position());
        Scarabs.clear(level, p.position(), REACH * 1.2);
        WAITING.remove(p.getUUID());
        List<Entity> gone = new ArrayList<>(level.getEntities(p, AABB.ofSize(p.position(), REACH * 2.4, 400.0, REACH * 2.4), e -> e instanceof HaloMobEntity
                || e instanceof HaloDropship || e instanceof HaloVehicleEntity v && v.crew().seated().stream().noneMatch(s -> s instanceof ServerPlayer)));
        gone.forEach(Entity::discard);
    }

    /** How something is called that has no words of its own. */
    public static String title(String id) {
        String words = id.replace('_', ' ');
        return words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }
}
