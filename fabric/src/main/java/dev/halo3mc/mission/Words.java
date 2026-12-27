package dev.halo3mc.mission;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.mission.Mission.Member;
import dev.halo3mc.mission.MissionFile.Area;
import dev.halo3mc.mission.MissionFile.Flag;
import dev.halo3mc.mission.MissionFile.Task;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** What the words of Bungie's scripts come to in this world. */
final class Words implements Teller.World {
    /** How somebody who follows a script flies. */
    private static final class Helm {
        float speed = 1.0f;
        boolean boost;
        Vec3 face;
    }

    /** So much is a ship's usual speed, and when it is in a hurry. */
    private static final float USUAL = 0.8f, HURRY = 1.6f;

    private final Mission mission;
    private final ServerLevel level;
    private final MissionFile file;
    Teller teller;
    private final Map<UUID, Helm> helms = new HashMap<>();
    /** What is marked for the players: a flag or a thing, by its name. */
    private final Map<String, Object> marks = new HashMap<>();
    private final Set<String> music = new HashSet<>();
    private final Set<String> unknown = new HashSet<>();
    private final Set<UUID> known = new HashSet<>();
    private String aim = "";

    Words(Mission mission) {
        this.mission = mission;
        level = mission.level;
        file = mission.file;
    }

    @Override
    public void broken(String script, RuntimeException why) {
        Halo3Mod.LOGGER.error("Halo 3: the script {} went wrong", script, why);
    }

    /** Whom somebody would rather shoot at than at anybody else. */
    private record Liking(Object who, Object whom) {
    }

    private final List<Liking> likings = new ArrayList<>();

    void tick() {
        List<ServerPlayer> players = mission.players();
        if (level.getGameTime() % 100 == 3) {
            mission.flocks.forEach(f -> cue("flock", f, null, 1.0)); // for whoever has just come
        }
        if (level.getGameTime() % 20 == 7) {
            for (Liking l : likings) {
                java.util.Set<UUID> whom = new java.util.HashSet<>();
                mission.meant(l.whom).forEach(m -> whom.add(m.id));
                for (Entity e : bodies(l.who)) {
                    if (e instanceof HaloMobEntity mob) {
                        mob.brain().likes = whom;
                    }
                }
            }
        }
        for (Map.Entry<String, Object> e : marks.entrySet()) {
            Vec3 at = e.getValue() instanceof Vec3 v ? v : e.getValue() instanceof UUID id && level.getEntity(id) instanceof Entity on ? on.position().add(0.0, 1.5, 0.0) : null;
            if (at != null) {
                players.forEach(p -> Marks.show(p, Marks.Mark.at("mission_" + e.getKey(), at, Marks.Icon.PLACE, Marks.Tone.NORMAL, "")));
            }
        }
        // Whoever comes later hears and reads what the others do.
        for (ServerPlayer p : players) {
            if (known.add(p.getUUID())) {
                music.forEach(m -> MissionNet.send(List.of(p), new MissionNet.Cue("music", m, -1, 1.0f)));
                if (!aim.isEmpty()) {
                    MissionNet.send(List.of(p), new MissionNet.Cue("aim", aim, -1, 1.0f));
                }
            }
        }
        known.retainAll(players.stream().map(Entity::getUUID).toList());
    }

    // ------------------------------------------------------------------ orders of an objective

    /** Whether a task is for somebody. */
    boolean suits(Member m, String kind) {
        if (kind.isEmpty()) {
            return true;
        }
        Entity e = level.getEntity(m.id);
        String who = file.squads.get(m.squad).teams().isEmpty() ? "" : file.squads.get(m.squad).teams().getFirst().who().who();
        String own = e instanceof HaloMobEntity mob ? mob.faction().id() : who;
        String rides = e instanceof HaloVehicleEntity v ? v.vehicleId() : e != null && e.getVehicle() instanceof HaloVehicleEntity v ? v.vehicleId() : "";
        return switch (kind) {
            case "leader" -> own.contains("captain") || own.contains("chieftain") || own.contains("sgt") || own.startsWith("brute") && !who.startsWith("brute_body");
            case "no_leader" -> !own.contains("captain") && !own.contains("chieftain") && !own.contains("sgt");
            case "arbiter" -> own.equals("arbiter");
            case "player_in_vehicle" -> e != null && e.getVehicle() != null && e.getVehicle().getPassengers().stream().anyMatch(p -> p instanceof ServerPlayer);
            case "sighted" -> e instanceof HaloMobEntity mob && mob.brain().target != null;
            case "flood" -> own.startsWith("flood");
            case "flood_combat" -> own.startsWith("flood_combat") || own.equals("flood");
            case "flood_carrier" -> own.equals("flood_carrier");
            case "flood_pure" -> own.startsWith("flood_pure");
            case "marine" -> own.startsWith("marine") || own.equals("odst");
            case "bugger" -> own.equals("drone");
            case "ground_vehicle" -> rides.equals("warthog") || rides.equals("gauss_hog") || rides.equals("mongoose") || rides.equals("ghost") || rides.equals("chopper");
            case "scorpion", "ghost", "wraith", "phantom", "pelican", "banshee", "hornet", "prowler" -> rides.equals(kind);
            default -> own.startsWith(kind);
        };
    }

    /** Has somebody be where his task wants him. */
    void post(Member m, Task t, boolean other) {
        Entity e = level.getEntity(m.id);
        long now = level.getGameTime();
        if (e instanceof HaloDropship ship) {
            if (!t.areas.isEmpty() && (other || now - m.since > 240)) {
                m.since = now;
                ship.fly(any(t.areas, null, 0), false, 0.55f, null);
            }
            return;
        }
        if (!(e instanceof HaloMobEntity mob)) {
            return;
        }
        if (t.follow.equals("player") && !mob.engagesPlayer()) {
            ServerPlayer near = mission.players().stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(mob))).orElse(null);
            if (near != null && !mob.joined()) {
                mob.join(near);
                mob.keep(null);
            }
            return;
        }
        if (t.areas.isEmpty()) {
            return;
        }
        boolean drives = mob.getVehicle() instanceof HaloVehicleEntity v && v.crew().at(0) == mob;
        List<Vec3> all = t.areas.stream().flatMap(a -> a.at().stream()).toList();
        if (other || m.spot == null || drives && now - m.since > 200 || now - m.since > 900 && mob.brain().target == null) {
            m.since = now;
            m.spot = any(t.areas, mob.position(), 5);
            mob.keep(drives ? null : all);
            mob.hold(m.spot);
            if (m.spot.distanceTo(mob.position()) > 5.0) {
                if (t.walks) {
                    mob.march(m.spot);
                } else {
                    mob.order(m.spot);
                }
            }
        }
    }

    /** A spot of some areas; the nearest of a few when it says from where. */
    private Vec3 any(List<Area> areas, Vec3 from, int of) {
        Vec3 best = null;
        for (int i = 0; i <= of; i++) {
            Area a = areas.get(level.getRandom().nextInt(areas.size()));
            Vec3 at = a.at().get(level.getRandom().nextInt(a.at().size()));
            if (best == null || from != null && at.distanceToSqr(from) < best.distanceToSqr(from)) {
                best = at;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ what is meant

    private static String word(List<Object> told, int i) {
        return i < told.size() && told.get(i) instanceof String s ? s : "";
    }

    private static double number(List<Object> told, int i, double otherwise) {
        return i < told.size() && told.get(i) != null ? Teller.number(told.get(i)) : otherwise;
    }

    private static boolean yes(List<Object> told, int i) {
        return i >= told.size() || Teller.truth(told.get(i));
    }

    /** A place by the name of a point or a flag, or where something is. */
    private Vec3 place(Object what) {
        if (what instanceof String s) {
            Vec3 p = file.points.get(s);
            Flag f = file.flags.get(s);
            if (p != null || f != null) {
                return p != null ? p : f.at();
            }
        }
        Entity e = body(what);
        return e == null ? null : e.position();
    }

    /** Everybody and everything something stands for. */
    private List<Entity> bodies(Object what) {
        List<Entity> out = new ArrayList<>();
        if (what instanceof List<?> some) {
            some.forEach(one -> out.addAll(bodies(one)));
        } else if (what instanceof UUID id) {
            Entity e = level.getEntity(id);
            if (e != null) {
                out.add(e);
            }
        } else if (what instanceof String name) {
            for (int number : mission.stock.called(name, false)) {
                Entity e = mission.stock.here(number);
                if (e != null) {
                    out.add(e);
                }
            }
            mission.meant(name).forEach(m -> out.addAll(bodies(m.id)));
        }
        return out;
    }

    private Entity body(Object what) {
        List<Entity> all = bodies(what);
        return all.isEmpty() ? null : all.getFirst();
    }

    private HaloVehicleEntity machine(Object what) {
        if (body(what) instanceof HaloVehicleEntity v) {
            return v;
        }
        return mission.entity(mission.ride(what)) instanceof HaloVehicleEntity v ? v : null;
    }

    private List<Object> players() {
        return new ArrayList<>(mission.players().stream().map(Entity::getUUID).toList());
    }

    private Helm helm(UUID who) {
        return helms.computeIfAbsent(who, k -> new Helm());
    }

    private void cue(String what, String which, Object from, double much) {
        Entity e = from == null ? null : body(from);
        MissionNet.send(mission.players(), new MissionNet.Cue(what, which.replace('\\', '/'), e == null ? -1 : e.getId(), (float) much));
    }

    // ------------------------------------------------------------------ the words

    @Override
    public Object call(String word, List<Object> a, UUID by, String in, long since) {
        return switch (word) {
            // who there is
            case "ai_place" -> {
                mission.place(word(a, 0), (int) number(a, 1, 0));
                yield null;
            }
            case "ai_living_count", "ai_nonswarm_count", "ai_task_count" -> (double) mission.meant(a.getFirst()).size();
            case "ai_swarm_count" -> 0.0;
            case "ai_task_status" -> mission.meant(a.getFirst()).isEmpty() ? 0.0 : 3.0;
            case "ai_combat_status" -> mission.meant(a.getFirst()).stream().map(m -> level.getEntity(m.id)).anyMatch(e -> e instanceof HaloMobEntity mob && mob.brain().target != null)
                    ? 7.0 : 2.0;
            // Those who are not in anything yet come first: the scripts put them into machines one by one.
            case "ai_actors" -> new ArrayList<Object>(mission.meant(a.getFirst()).stream()
                    .sorted(java.util.Comparator.comparing(m -> level.getEntity(m.id) instanceof Entity e && e.getVehicle() != null)).map(m -> m.id).toList());
            case "ai_get_object", "ai_get_unit", "object_get_ai", "unit" -> a.isEmpty() ? null : a.getFirst() instanceof String s && !mission.meant(s).isEmpty()
                    ? mission.meant(s).getFirst().id : a.getFirst();
            case "vs_cast" -> {
                cast(in, a);
                yield null;
            }
            case "vs_role" -> {
                List<UUID> cast = casts.getOrDefault(in, List.of());
                int who = (int) number(a, 0, 1) - 1;
                yield who >= 0 && who < cast.size() ? cast.get(who) : null;
            }
            case "ai_get_squad" -> a.getFirst() instanceof UUID id && mission.member(id) != null ? file.squads.get(mission.member(id).squad).name() : a.getFirst();
            case "ai_set_objective" -> {
                mission.aim(a.getFirst(), word(a, 1));
                yield null;
            }
            case "ai_set_task_condition" -> {
                condition(word(a, 0), yes(a, 1));
                yield null;
            }
            case "ai_erase", "ai_erase_inactive", "ai_erase_all" -> {
                List<Member> all = word.equals("ai_erase_all") ? List.of() : mission.meant(a.getFirst());
                for (Member m : all) {
                    Entity e = level.getEntity(m.id);
                    // Only what nobody sees go.
                    if (e != null && (!word.equals("ai_erase_inactive") || mission.players().stream().allMatch(p -> p.distanceToSqr(e) > 60 * 60))) {
                        e.discard();
                    }
                }
                yield null;
            }
            case "ai_kill", "ai_kill_silent", "unit_kill" -> {
                for (Entity e : bodies(a.getFirst())) {
                    if (e instanceof LivingEntity l && !(e instanceof ServerPlayer)) {
                        l.kill(level);
                    }
                }
                yield null;
            }
            case "ai_allegiance" -> {
                if (word(a, 0).equals("player")) {
                    mission.allies.add(word(a, 1));
                }
                yield null;
            }
            case "ai_allegiance_remove" -> {
                if (word(a, 0).equals("player")) {
                    mission.allies.remove(word(a, 1));
                }
                yield null;
            }
            case "ai_cannot_die", "object_cannot_die", "object_cannot_take_damage" -> {
                boolean so = !word.equals("ai_cannot_die") || yes(a, 1);
                bodies(a.getFirst()).stream().filter(e -> !(e instanceof ServerPlayer)).forEach(e -> e.setPermanentlyInvulnerable(so));
                yield null;
            }
            case "object_can_take_damage" -> {
                bodies(a.getFirst()).forEach(e -> e.setPermanentlyInvulnerable(false));
                yield null;
            }
            case "ai_magically_see", "ai_magically_see_object" -> {
                Entity seen = word.endsWith("object") ? body(a.get(1)) : null;
                List<Entity> all = seen != null ? List.of(seen) : bodies(a.get(1));
                for (Entity e : bodies(a.getFirst())) {
                    if (e instanceof HaloMobEntity mob) {
                        all.forEach(s -> mob.brain().tell(s, s.position()));
                    }
                }
                yield null;
            }
            case "ai_bring_forward", "ai_teleport" -> {
                forward(a);
                yield null;
            }

            // machines
            case "ai_vehicle_get_from_starting_location", "ai_vehicle_get" -> mission.ride(word(a, 0).equals("ai_current_actor") ? by : a.getFirst());
            case "ai_vehicle_reserve", "ai_vehicle_reserve_seat" -> {
                HaloVehicleEntity v = machine(a.getFirst());
                if (v != null) {
                    v.reserve(yes(a, a.size() - 1));
                }
                yield null;
            }
            case "ai_vehicle_enter", "ai_vehicle_enter_immediate" -> {
                enter(mission.meant(a.getFirst()), machine(a.get(1)), word(a, 2), word.endsWith("immediate"));
                yield null;
            }
            case "ai_enter_squad_vehicles" -> {
                squadMachines(mission.meant(a.getFirst()));
                yield null;
            }
            case "ai_vehicle_exit", "unit_exit_vehicle" -> {
                for (Entity e : bodies(a.getFirst())) {
                    if (e.getVehicle() instanceof HaloVehicleEntity v && !(e instanceof ServerPlayer)) {
                        v.crew().leave(e);
                    }
                }
                yield null;
            }
            case "vehicle_load_magic" -> {
                load(machine(a.getFirst()), word(a, 1), a.size() > 2 ? bodies(a.get(2)) : List.of());
                yield null;
            }
            case "ai_place_in_vehicle" -> { // aboard whatever another squad drives, and out of it at once
                mission.place(word(a, 0), 0);
                HaloVehicleEntity v = a.size() > 1 ? machine(a.get(1)) : null;
                if (v != null) {
                    List<Entity> all = new ArrayList<>();
                    mission.meant(word(a, 0)).stream().filter(m -> mission.ride(m.id) == null).forEach(m -> all.addAll(bodies(m.id)));
                    load(v, "", all);
                    if (v instanceof HaloDropship ship) {
                        ship.doors(true);
                    }
                    all.stream().filter(e -> e.getVehicle() == v).forEach(e -> v.crew().leave(e));
                }
                yield null;
            }
            case "vehicle_unload" -> {
                unload(machine(a.getFirst()), word(a, 1));
                yield null;
            }
            case "vehicle_test_seat_list", "vehicle_test_seat" -> {
                HaloVehicleEntity v = machine(a.getFirst());
                Object whom = a.size() > 2 ? a.get(2) : null;
                yield v != null && v.getPassengers().stream().anyMatch(p -> labelled(v, v.crew().seat(p), word(a, 1)) && (whom == null || bodies(whom).contains(p)));
            }
            case "vehicle_driver" -> {
                HaloVehicleEntity v = machine(a.getFirst());
                Entity e = v == null ? null : v instanceof HaloDropship ? v : v.crew().at(0);
                yield e == null ? null : e.getUUID();
            }
            case "vehicle_gunner" -> {
                HaloVehicleEntity v = machine(a.getFirst());
                Entity e = v == null ? null : v.crew().at(1);
                yield e == null ? null : e.getUUID();
            }
            case "unit_in_vehicle" -> !bodies(a.getFirst()).isEmpty() && bodies(a.getFirst()).stream().allMatch(e -> e.getVehicle() != null);
            case "ai_player_any_needs_vehicle" -> false;
            case "ai_player_get_vehicle_squad" -> null;
            case "unit_open", "unit_close" -> {
                if (machine(a.getFirst()) instanceof HaloDropship ship) {
                    ship.doors(word.equals("unit_open"));
                }
                yield null;
            }
            case "object_set_phantom_power" -> {
                if (machine(a.getFirst()) instanceof HaloDropship ship) {
                    ship.beam(yes(a, 1));
                }
                yield null;
            }

            // somebody follows a script
            case "cs_run_command_script" -> {
                String script = word(a, 1);
                for (Member m : mission.meant(a.getFirst())) {
                    helms.remove(m.id);
                    if (script.equals("abort")) {
                        teller.drop(m.id);
                        m.spot = null;
                        pose(m.id, null);
                    } else {
                        teller.act(m.id, script);
                    }
                }
                yield null;
            }
            case "cs_fly_to", "cs_fly_by", "vs_fly_to", "vs_fly_by", "cs_go_to", "vs_go_to", "cs_go_by",
                 "vs_swarm_to", "cs_swarm_to", "vs_go_to_nearest", "cs_go_to_nearest" -> go(word, a, by, since);
            case "cs_vehicle_speed", "cs_vehicle_speed_instantaneous" -> {
                helm(by).speed = (float) Math.clamp(number(a, 0, 1.0), 0.05, 2.0);
                yield null;
            }
            case "cs_vehicle_boost" -> {
                helm(by).boost = yes(a, 0);
                yield null;
            }
            case "vs_face_player", "vs_look_player", "vs_aim_player", "vs_action_at_player" -> {
                attend(a.getFirst(), yes(a, 1) || word.startsWith("vs_action") ? this::listener : null, word.startsWith("vs_action") ? 60 : 1200);
                yield null;
            }
            case "vs_face_object", "vs_look_object", "vs_aim_object", "vs_face", "vs_look", "vs_aim" -> {
                Object what = a.size() > 2 ? a.get(2) : null;
                attend(a.getFirst(), yes(a, 1) && what != null ? mob -> body(what) instanceof Entity e ? e.getEyePosition() : place(what) : null, 1200);
                yield null;
            }
            case "cs_face_player", "cs_look_player" -> {
                attend(by, yes(a, 0) ? this::listener : null, 1200);
                yield null;
            }
            case "vs_release", "vs_release_all" -> {
                casts.getOrDefault(in, List.of()).forEach(who -> attend(who, null, 0));
                yield null;
            }
            case "cs_face" -> {
                helm(by).face = yes(a, 0) ? place(a.get(1)) : null;
                yield null;
            }
            case "cs_face_object" -> {
                helm(by).face = yes(a, 0) ? place(a.get(1)) : null;
                yield null;
            }
            case "cs_shoot_point" -> since < 60 ? Teller.AGAIN : null;
            // Less than nothing is for good.
            case "cs_pause" -> {
                if (level.getEntity(by) instanceof HaloMobEntity mob && mob.brain().target == null) {
                    mob.brain().pose("", 4);
                }
                yield number(a, 0, 0.1) < 0.0 || since < number(a, 0, 0.1) * 20.0 ? Teller.AGAIN : null;
            }
            case "vs_posture_set", "cs_posture_set" -> {
                boolean named = word.startsWith("vs");
                pose(named ? a.getFirst() : by, word(a, named ? 1 : 0));
                yield null;
            }
            case "vs_posture_exit", "cs_posture_exit" -> {
                pose(word.startsWith("vs") ? a.getFirst() : by, null);
                yield null;
            }
            // (vs_custom_animation who loop graph "combat:hammer:cheer" lerp)
            case "vs_custom_animation", "vs_custom_animation_loop", "cs_custom_animation", "cs_custom_animation_loop" -> {
                boolean named = word.startsWith("vs");
                String what = word(a, named ? 3 : 1);
                if (what.startsWith("act_")) {
                    pose(named ? a.getFirst() : by, what.replaceFirst(":.*", ""));
                } else {
                    bodies(named ? a.getFirst() : by).forEach(e -> {
                        if (e instanceof HaloMobEntity mob) {
                            mob.perform(true, null, what.substring(what.lastIndexOf(':') + 1));
                        }
                    });
                }
                yield null;
            }
            case "cs_jump_to_point" -> {
                Vec3 to = place(a.getFirst());
                if (level.getEntity(by) instanceof HaloMobEntity mob && to != null) {
                    mob.order(to);
                }
                yield null;
            }

            // where somebody is
            case "players" -> players();
            case "list_get" -> {
                List<?> some = a.getFirst() instanceof List<?> l ? l : a.getFirst() == null ? List.of() : List.of(a.getFirst());
                int i = (int) number(a, 1, 0);
                yield i < some.size() ? some.get(i) : null;
            }
            case "list_count" -> a.getFirst() instanceof List<?> l ? (double) l.size() : 0.0;
            case "volume_test_players" -> mission.players().stream().anyMatch(p -> mission.things.in(word(a, 0), Mission.middle(p)));
            case "volume_test_players_all" -> mission.players().stream().allMatch(p -> mission.things.in(word(a, 0), Mission.middle(p)));
            case "volume_test_object", "volume_test_objects" -> bodies(a.get(1)).stream().anyMatch(e -> mission.things.in(word(a, 0), Mission.middle(e)));
            case "volume_test_objects_all" -> !bodies(a.get(1)).isEmpty() && bodies(a.get(1)).stream().allMatch(e -> mission.things.in(word(a, 0), Mission.middle(e)));
            case "objects_distance_to_flag", "objects_distance_to_object" -> {
                Vec3 to = place(a.get(1));
                yield to == null ? 1000.0 : bodies(a.getFirst()).stream().mapToDouble(e -> e.position().distanceTo(to) / Minds.WU).min().orElse(1000.0);
            }
            case "objects_can_see_flag", "objects_can_see_object" -> {
                Vec3 to = place(a.get(1));
                double wide = Math.cos(Math.toRadians(number(a, 2, 30.0)));
                yield to != null && bodies(a.getFirst()).stream().anyMatch(e -> to.subtract(e.getEyePosition()).normalize().dot(e.getLookAngle()) > wide);
            }

            // things
            case "object_create", "object_create_anew", "object_create_containing" -> {
                mission.stock.called(word(a, 0), false).forEach(mission.stock::bring);
                yield null;
            }
            case "object_create_folder" -> {
                mission.stock.called(word(a, 0), true).forEach(mission.stock::bring);
                yield null;
            }
            // What lies about in a place somebody has left stays there: he may come back.
            case "object_destroy_folder" -> null;
            case "object_set_region_state" -> "destroyed".equals(word(a, 2)) ? call("object_destroy", a, by, in, since) : null; // glass, and nothing else ever is
            case "ai_set_targeting_group" -> {
                for (Entity e : bodies(a.getFirst())) {
                    if (e instanceof HaloMobEntity mob) {
                        mob.brain().band = (int) number(a, 1, -1);
                    }
                }
                yield null;
            }
            case "ai_prefer_target_ai" -> {
                likings.removeIf(l -> l.who.equals(a.getFirst()) && l.whom.equals(a.get(1)));
                if (yes(a, 2)) {
                    likings.add(new Liking(a.getFirst(), a.get(1)));
                }
                yield null;
            }
            case "kill_volume_disable" -> {
                mission.quiet.add(word(a, 0));
                yield null;
            }
            case "kill_volume_enable" -> {
                mission.quiet.remove(word(a, 0));
                yield null;
            }
            case "object_destroy" -> {
                List<Integer> stood = a.getFirst() instanceof String s ? mission.stock.called(s, false) : List.of();
                stood.forEach(mission.stock::take);
                for (Entity e : bodies(a.getFirst())) {
                    if (!(e instanceof ServerPlayer)) {
                        List.copyOf(e.getPassengers()).stream().filter(p -> !(p instanceof ServerPlayer)).forEach(Entity::discard);
                        e.ejectPassengers();
                        e.discard();
                    }
                }
                yield null;
            }
            case "objects_attach" -> {
                mission.stock.called(word(a, 2), false).forEach(n -> mission.hangs.put(n, new Mission.Hang(a.getFirst(), word(a, 1), word(a, 3))));
                yield null;
            }
            case "objects_detach" -> {
                for (int n : mission.stock.called(word(a, 1), false)) {
                    if (mission.hangs.remove(n) != null && mission.stock.here(n) instanceof HaloProp p) {
                        p.drop();
                    }
                }
                yield null;
            }
            case "object_damage_damage_section" -> {
                if (body(a.getFirst()) instanceof HaloProp p) {
                    p.harm(word(a, 1), (float) number(a, 2, 1));
                }
                yield null;
            }
            case "object_set_function_variable" -> {
                for (int n : mission.stock.called(word(a, 0), false)) {
                    mission.values.put(n, word(a, 1) + " " + (float) number(a, 2, 0));
                    if (mission.stock.here(n) instanceof HaloProp p) {
                        p.value(word(a, 1), (float) number(a, 2, 0), (int) (number(a, 3, 0) * 20.0 / 30.0));
                    }
                }
                yield null;
            }
            case "object_teleport" -> {
                teleport(a);
                yield null;
            }
            case "object_get_health" -> bodies(a.getFirst()).stream().findFirst().map(e -> e instanceof LivingEntity l ? (double) (l.getHealth() / l.getMaxHealth())
                    : e instanceof dev.halo3mc.scarab.HaloScarab s && s.wrecked() ? 0.0 : e instanceof HaloVehicleEntity v ? (double) v.getHealthShare() : 1.0).orElse(-1.0);
            case "object_model_target_destroyed" -> {
                UUID id = mission.rides.get(word(a, 0));
                Mission.Member m = id == null ? null : mission.member(id);
                yield m != null && (m.dead || mission.entity(id) instanceof dev.halo3mc.scarab.HaloScarab s && s.wrecked());
            }
            case "object_get_variant_child_object_by_marker_id" -> { // its core: where it is, and how it is
                Entity on = body(a.getFirst()) == null ? mission.entity(mission.rides.get(word(a, 0))) : body(a.getFirst());
                yield on == null ? null : on.getUUID();
            }
            case "object_get_shield" -> body(a.getFirst()) instanceof HaloMobEntity mob ? (double) mob.shieldFraction() : 1.0;
            case "unit_has_weapon" -> false;

            // machines and switches
            case "device_get_position" -> position(word(a, 0));
            case "device_set_position", "device_set_position_immediate" -> {
                for (int number : mission.stock.called(word(a, 0), false)) {
                    MapThings.Called c = mission.stock.thing(number).called();
                    if (c.position() >= 0) {
                        mission.settings.put(c.position(), (float) number(a, 1, 0));
                    } else {
                        mission.positions.put(number, (float) number(a, 1, 0));
                    }
                }
                yield true;
            }
            case "device_set_power" -> {
                for (int number : mission.stock.called(word(a, 0), false)) {
                    if (number(a, 1, 1) > 0.0) {
                        mission.powerless.remove(number);
                    } else {
                        mission.powerless.add(number);
                    }
                }
                yield null;
            }
            case "device_operates_automatically_set" -> {
                for (int number : mission.stock.called(word(a, 0), false)) {
                    if (yes(a, 1)) {
                        mission.told.remove(number);
                    } else {
                        mission.told.add(number);
                    }
                }
                yield null;
            }
            case "device_group_set_immediate", "device_group_set" -> {
                int group = file.devices.indexOf(word(a, word.endsWith("immediate") ? 0 : a.size() - 2));
                if (group >= 0) {
                    mission.settings.put(group, (float) number(a, a.size() - 1, 0));
                }
                yield null;
            }
            case "device_group_change_only_once_more_set" -> {
                int group = file.devices.indexOf(word(a, 0));
                if (yes(a, 1)) {
                    mission.once.putIfAbsent(group, true);
                } else {
                    mission.once.remove(group);
                }
                yield null;
            }
            case "device_group_get" -> (double) mission.settings.getOrDefault(file.devices.indexOf(word(a, 0)), 0.0f);

            // sections
            case "switch_zone_set" -> {
                int to = file.sets.indexOf(word(a, 0));
                mission.set = to >= 0 ? to : mission.set;
                yield null;
            }
            case "current_zone_set", "current_zone_set_fully_active" -> (double) mission.set;
            case "zone_set_trigger_volume_enable" -> {
                if (yes(a, 1)) {
                    mission.quiet.remove(word(a, 0));
                } else {
                    mission.quiet.add(word(a, 0));
                }
                yield null;
            }

            // the game
            case "game_difficulty_get", "game_difficulty_get_real" -> (double) HaloDifficulty.current(level.getDifficulty()).ordinal();
            case "game_is_cooperative" -> mission.players().size() > 1;
            case "game_coop_player_count" -> (double) mission.players().size();
            case "game_insertion_point_get" -> (double) mission.from;
            case "game_safe_to_save", "game_safe_to_respawn", "game_all_quiet" -> true;
            case "game_save", "game_save_immediate", "game_save_no_timeout" -> {
                mission.save();
                yield null;
            }
            case "game_saving" -> false;
            // Films are not shown: as far as the scripts know somebody has skipped them.
            case "game_reverted" -> true;
            case "game_won" -> {
                cue("title", mission.things.title + "\nMission complete", null, 1.0);
                music.forEach(m -> cue("quiet", m, null, 1.0));
                music.clear();
                mission.end();
                yield null;
            }

            // what one sees and hears
            case "cinematic_set_title", "cinematic_set_chud_objective" -> {
                String title = file.titles.getOrDefault(word(a, 0), "");
                if (!title.isEmpty()) {
                    cue(word.endsWith("title") ? "title" : "aim", word.endsWith("title") ? mission.things.title + "\n" + title : title, null, 1.0);
                }
                yield null;
            }
            case "objectives_show_up_to" -> {
                int i = (int) number(a, 0, 0);
                aim = i < file.aims.size() ? file.aims.get(i) : aim;
                yield null;
            }
            case "hud_activate_team_nav_point_flag", "hud_breadcrumbs_activate_team_nav_point_flag", "hud_breadcrumbs_activate_team_nav_point_position" -> {
                Vec3 at = place(a.get(1));
                if (at != null) {
                    marks.put(word(a, 1), at.add(0.0, number(a, 2, 0) * Minds.WU, 0.0));
                }
                yield null;
            }
            case "hud_activate_team_nav_point_object", "hud_breadcrumbs_activate_team_nav_point_object" -> {
                Object what = a.size() > 3 ? a.get(3) : a.get(1);
                Entity e = body(what);
                if (e != null) {
                    marks.put(a.size() > 3 ? word(a, 1) : e.getUUID().toString(), e.getUUID());
                }
                yield null;
            }
            case "hud_deactivate_team_nav_point_flag", "hud_breadcrumbs_deactivate_team_nav_point_flag", "hud_breadcrumbs_deactivate_team_nav_point_position",
                 "hud_deactivate_team_nav_point_object", "hud_breadcrumbs_deactivate_team_nav_point_object" -> {
                marks.remove(a.get(1) instanceof UUID id ? id.toString() : word(a, 1));
                yield null;
            }
            case "sound_looping_start" -> {
                String path = word(a, 0);
                if (!path.isEmpty() && a.size() > 1 && a.get(1) == null && music.add(path)) {
                    cue("music", path, null, number(a, 2, 1));
                }
                yield null;
            }
            case "sound_looping_stop", "sound_looping_stop_immediately" -> {
                if (music.remove(word(a, 0))) {
                    cue("quiet", word(a, 0), null, 1.0);
                }
                yield null;
            }
            case "sound_impulse_start", "sound_impulse_trigger" -> {
                if (!word(a, 0).isEmpty()) {
                    cue("sound", word(a, 0), word.endsWith("start") && a.size() > 1 ? a.get(1) : null, number(a, 2, 1));
                }
                yield null;
            }
            // Said by somebody: when there is nobody left who could, it is not said.
            case "ai_play_line", "ai_play_line_at_player", "vs_play_line" -> {
                if (body(a.getFirst()) != null) {
                    yield line(a.getFirst(), word(a, a.size() - 1));
                }
                if (ear != null) {
                    ear.accept(null, word(a, a.size() - 1) + " by nobody of " + in);
                }
                yield 0.0;
            }
            case "ai_play_line_on_object", "ai_play_line_on_point_set" -> line(a.getFirst(), word(a, word.endsWith("set") ? 1 : a.size() - 1));
            case "flock_create", "flock_start" -> {
                mission.flocks.add(word(a, 0));
                cue("flock", word(a, 0), null, 1.0);
                yield null;
            }
            case "flock_stop", "flock_delete" -> {
                mission.flocks.remove(word(a, 0));
                cue("flock", word(a, 0), null, word.equals("flock_stop") ? 0.0 : -1.0);
                yield null;
            }
            case "effect_new" -> null;
            case "effect_new_on_object_marker" -> {
                Entity on = body(a.get(1));
                if (on != null) {
                    dev.halo3mc.arms.Shots.of(level).show(word(a, 0).replace('\\', '/').replaceFirst("\\.effect$", ""), on, Mission.middle(on), new Vec3(0.0, 1.0, 0.0), Vec3.ZERO);
                }
                yield null;
            }
            default -> {
                if (!teller.has(word) && unknown.add(word)) {
                    Halo3Mod.LOGGER.debug("Halo 3: the scripts of {} say {}, which nothing comes of here", mission.things.title, word);
                }
                yield null;
            }
        };
    }

    private Object position(String name) {
        for (int number : mission.stock.called(name, false)) {
            if (mission.stock.here(number) instanceof HaloProp p) {
                return (double) p.position(0.0f);
            }
            MapThings.Called c = mission.stock.thing(number).called();
            return (double) (c.position() >= 0 ? mission.settings.getOrDefault(c.position(), 0.0f) : mission.positions.getOrDefault(number, 0.0f));
        }
        return 0.0;
    }

    // ------------------------------------------------------------------ what is said

    /** Hears who says what, for tests. */
    static java.util.function.BiConsumer<Entity, String> ear;

    /** Who plays the parts of a scene, by the script it is in. */
    private final Map<String, List<UUID>> casts = new HashMap<>();

    /** Finds somebody for each line of a scene: whoever has a voice for it and is nearest to a player. */
    private void cast(String in, List<Object> a) {
        List<UUID> out = new ArrayList<>();
        for (int i = 3; i < a.size(); i++) {
            MissionFile.Line line = file.lines.get(word(a, i));
            HaloMobEntity best = null;
            double least = Double.MAX_VALUE;
            for (Member m : mission.meant(a.getFirst())) {
                if (!(level.getEntity(m.id) instanceof HaloMobEntity mob) || out.contains(m.id)) {
                    continue;
                }
                String letters = mob.brain().speech.letters();
                if (line != null && !line.suits(letters) && !(human(letters) && line.says().stream().anyMatch(s -> human(s.letters())))) {
                    continue;
                }
                double off = mission.players().stream().mapToDouble(p -> p.distanceToSqr(mob)).min().orElse(0.0) + (line == null || line.suits(letters) ? 0.0 : 1.0e6);
                if (off < least) {
                    least = off;
                    best = mob;
                }
            }
            out.add(best == null ? null : best.getUUID());
        }
        casts.put(in, out);
    }

    /** Has them stand, sit or kneel as they are told, or no longer. */
    private void pose(Object who, String how) {
        for (Entity e : who == null ? List.<Entity>of() : bodies(who)) {
            if (e instanceof HaloMobEntity mob) {
                mob.brain().pose(how, 20 * 600);
            }
        }
    }

    /** Has somebody look at something, or no longer. */
    private void attend(Object who, java.util.function.Function<HaloMobEntity, Vec3> what, int ticks) {
        if (who != null && body(who) instanceof HaloMobEntity mob) {
            mob.brain().attend(what == null ? null : () -> what.apply(mob), ticks);
        }
    }

    /** The eyes of the player who is nearest to somebody. */
    private Vec3 listener(HaloMobEntity mob) {
        return mission.players().stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(mob))).map(Entity::getEyePosition).orElse(null);
    }

    /** One of the men: they may stand in for each other. */
    private static boolean human(String letters) {
        return letters.matches("(ma|sg|fm|pi|no|cv)\\d|ods");
    }

    /**
     * Has a line said, by somebody or over the radio.
     *
     * @return how long that takes, in Halo's time
     */
    private Object line(Object who, String name) {
        MissionFile.Line line = file.lines.get(name);
        if (line == null) {
            return 0.0;
        }
        Entity from = who == null ? null : body(who);
        MissionFile.Say say = line.in(from instanceof HaloMobEntity mob ? mob.brain().speech.letters() : "");
        cue(from == null ? "radio" : "sound", say.sound(), who, 1.0);
        if (!line.text().isEmpty()) {
            cue("words", line.by() + "\n" + line.text(), who, say.seconds());
        }
        int ticks = Math.round(say.seconds() * 20.0f);
        if (ear != null) {
            ear.accept(from, say.sound());
        }
        if (from instanceof HaloMobEntity mob) {
            mob.brain().speech.holds(ticks + 10);
            mob.brain().attend(() -> listener(mob), ticks);
        }
        for (ServerPlayer p : mission.players()) {
            for (HaloMobEntity near : level.getEntitiesOfClass(HaloMobEntity.class, p.getBoundingBox().inflate(24.0), m -> !m.foe(p))) {
                near.brain().speech.holds(ticks);
            }
        }
        return say.seconds() * 30.0;
    }

    private void condition(String name, boolean on) {
        int cut = name.indexOf('/');
        Integer objective = cut < 0 ? null : file.objective.get(name.substring(0, cut));
        if (objective == null) {
            return;
        }
        List<Task> tasks = file.objectives.get(objective).tasks();
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).name.equals(name.substring(cut + 1))) {
                mission.decided.put(objective << 12 | i, on);
            }
        }
    }

    // ------------------------------------------------------------------ getting somewhere

    private Object go(String word, List<Object> a, UUID by, long since) {
        // With somebody named first it is he who goes.
        boolean named = word.startsWith("vs_");
        Object point = a.get(named ? Math.min(2, a.size() - 1) : 0);
        UUID who = named && !mission.meant(a.getFirst()).isEmpty() ? mission.meant(a.getFirst()).getFirst().id : by;
        Vec3 to = place(point);
        Entity e = who == null ? null : level.getEntity(who);
        if (to == null || e == null || since > 20 * 90) {
            return null;
        }
        if (named && !yes(a, 1)) {
            // Nobody waits for them.
            for (Entity one : bodies(a.getFirst())) {
                if (one instanceof HaloMobEntity mob) {
                    mob.order(to);
                }
            }
            if (!(e instanceof HaloDropship)) {
                return null;
            }
        }
        double near = number(a, named ? 3 : 1, 0.0) * Minds.WU;
        Helm h = helm(who);
        boolean by_ = word.endsWith("_by");
        if (e instanceof HaloDropship ship) {
            ship.fly(to, by_, (h.boost ? HURRY : USUAL) * h.speed, h.face);
            return ship.there(near) ? null : Teller.AGAIN;
        }
        if (e instanceof HaloMobEntity mob) {
            if (since % 20 == 0) {
                mob.order(to);
            }
            double off = mob.position().distanceTo(to);
            return off <= Math.max(near, mob.getVehicle() != null ? 9.0 : 3.5) ? null : Teller.AGAIN;
        }
        return null;
    }

    private void teleport(List<Object> a) {
        Vec3 to = place(a.get(1));
        Flag f = file.flags.get(word(a, 1));
        // Where it all begins people are set down in a way of its own.
        if (to == null || word(a, 1).contains("_init_")) {
            return;
        }
        ServerPlayer first = mission.players().stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(to))).orElse(null);
        for (Entity e : bodies(a.getFirst())) {
            // Whoever has stayed behind to do something else is left alone.
            if (e instanceof ServerPlayer p && (first == null || p.distanceTo(first) > 100.0f)) {
                continue;
            }
            Vec3 at = Arenas.stand(level, to);
            e.teleportTo(level, at.x, at.y, at.z, java.util.Set.of(), f == null ? e.getYRot() : f.yaw(), e.getXRot(), true);
        }
    }

    /** Whoever has fallen far behind turns up closer, where nobody looks. */
    private void forward(List<Object> a) {
        ServerPlayer lead = mission.players().stream().findFirst().orElse(null);
        if (lead == null) {
            return;
        }
        double far = Math.max(10.0, number(a, 1, 10.0) * Minds.WU);
        for (Entity e : bodies(a.getFirst())) {
            if (e.getVehicle() != null || e instanceof HaloVehicleEntity || lead.distanceTo(e) < far * 1.5) {
                continue;
            }
            Vec3 behind = Vec3.directionFromRotation(0.0f, lead.getYRot()).scale(-Math.min(far, 14.0));
            Vec3 at = Arenas.stand(level, lead.position().add(behind).add((level.getRandom().nextDouble() - 0.5) * 4.0, 0.5, (level.getRandom().nextDouble() - 0.5) * 4.0));
            if (level.noCollision(e, e.getBoundingBox().move(at.subtract(e.position())))) {
                e.teleportTo(at.x, at.y, at.z);
            }
        }
    }

    // ------------------------------------------------------------------ in and out of machines

    private static boolean labelled(HaloVehicleEntity v, int seat, String label) {
        HaloVehicleSeats.Seat s = seat < 0 || seat >= HaloCrew.GRAB ? null : HaloVehicleSeats.seat(v.vehicleId(), seat);
        return s != null && s.label().startsWith(label);
    }

    private static boolean cargo(String label) {
        return label.contains("_lc") || label.contains("_sc") || label.contains("cargo");
    }

    private void load(HaloVehicleEntity into, String label, List<Entity> all) {
        if (into == null) {
            return;
        }
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(into.vehicleId());
        for (Entity e : all) {
            if (e instanceof ServerPlayer || e == into) {
                continue;
            }
            if (e instanceof HaloVehicleEntity v) {
                if (into instanceof HaloDropship ship) {
                    v.setPos(ship.position().add(0.0, -3.0, 0.0));
                    ship.carry(v);
                }
                continue;
            }
            for (int i = 0; seats != null && i < seats.length; i++) {
                if (into.crew().at(i) == null && labelled(into, i, cargo(label) ? "" : label)) {
                    e.stopRiding();
                    e.setPos(into.position());
                    if (into.crew().take(e, i, HaloCrew.Act.SIT)) {
                        break;
                    }
                }
            }
        }
    }

    private void unload(HaloVehicleEntity from, String label) {
        if (from == null) {
            return;
        }
        if (from instanceof HaloDropship ship) {
            if (cargo(label)) {
                ship.letGo();
                return;
            }
            ship.doors(true);
        }
        for (Entity e : List.copyOf(from.getPassengers())) {
            if (labelled(from, from.crew().seat(e), label)) {
                from.crew().leave(e);
            }
        }
    }

    private void enter(List<Member> all, HaloVehicleEntity v, String label, boolean now) {
        if (v == null) {
            return;
        }
        for (Member m : all) {
            if (level.getEntity(m.id) instanceof HaloMobEntity mob && mob.getVehicle() == null) {
                if (now) {
                    load(v, label, List.of(mob));
                } else {
                    v.reserve(false);
                    mob.order(v.position());
                }
            }
        }
    }

    /** Whoever is near a machine of his own squad gets in. */
    private void squadMachines(List<Member> all) {
        for (Member m : all) {
            if (level.getEntity(m.id) instanceof HaloMobEntity mob && mob.getVehicle() == null) {
                HaloVehicleEntity v = machine(file.squads.get(m.squad).name());
                if (v != null && v.distanceTo(mob) < 40.0f && !(v instanceof HaloDropship)) {
                    v.reserve(false);
                    mob.order(v.position());
                }
            }
        }
    }
}
