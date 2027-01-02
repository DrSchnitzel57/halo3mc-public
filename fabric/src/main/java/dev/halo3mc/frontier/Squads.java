package dev.halo3mc.frontier;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps.Camp;
import dev.halo3mc.frontier.Camps.Person;
import dev.halo3mc.physics.hull.Hulls;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Who is found at a place, and where he stands: where Bungie had somebody stand when there is such a spot, else near what is there. */
public final class Squads {
    /** Somebody to be put somewhere. @param at from the middle, the height above the ground there */
    public record Post(String who, String gun, Vec3 at, float yaw) {
    }

    /** Names of the campaign's characters that are called something else here. */
    private static final Map<String, String> WHO = Map.ofEntries(Map.entry("brute_chieftain_weapon", "brute_chieftain"), Map.entry("brute_phantom", "brute"),
            Map.entry("brute_chieftain_armor_no_grenade", "brute_chieftain"), Map.entry("marine_odst", "odst"), Map.entry("marine_female", "marine"),
            Map.entry("marine_wounded", "marine"), Map.entry("worker", "marine"),
            Map.entry("marine_pilot", "marine"), Map.entry("marine_odst_sgt", "odst"), Map.entry("brute_chieftain_armor", "brute_chieftain"), Map.entry("bugger", "drone"),
            Map.entry("dervish", "arbiter"), Map.entry("sentinel_aggressor", "sentinel"), Map.entry("sentinel_aggressor_captain", "sentinel"),
            Map.entry("floodcombat_elite", "flood_combat_elite"), Map.entry("floodcombat_brute", "flood_combat_brute"), Map.entry("flood_pureform_tank", "flood_pure_tank"),
            Map.entry("flood_pureform_stalker", "flood_pure_stalker"), Map.entry("flood_pureform_ranged", "flood_pure_ranged"));
    private static final List<String> COVENANT = List.of("brute_captain", "grunt", "grunt", "jackal", "brute", "grunt", "jackal", "grunt_heavy", "brute_major", "grunt",
            "jackal_sniper", "grunt_major", "brute", "grunt", "jackal", "brute_stalker", "grunt", "grunt_ultra");
    private static final List<String> FLOOD = List.of("flood_combat_human", "flood_combat_elite", "flood_carrier", "flood_combat_human", "flood_infection", "flood_infection",
            "flood_infection", "flood_combat_brute", "flood_pure_ranged", "flood_combat_human", "flood_infection", "flood_infection", "flood_pure_stalker", "flood_carrier",
            "flood_pure_tank", "flood_combat_elite");
    static final List<String> MARINES = List.of("marine_sgt", "marine", "marine", "marine", "odst", "marine", "marine", "odst");

    private Squads() {
    }

    static List<String> kinds(Team side) {
        return side == Team.FLOOD ? FLOOD : side == Team.UNSC ? MARINES : COVENANT;
    }

    /** How many hold a place. */
    static int many(ServerLevel level, Kind kind, int players) {
        int n = 5 + HaloDifficulty.current(level.getDifficulty()).ordinal() * 2 + Math.max(0, players - 1) * 2;
        return Math.min(18, switch (kind) {
            case BATTERY -> Math.round(n * 1.6f);
            case HULK -> Math.max(4, n - 2);
            case NEST -> n + 2;
            default -> n;
        });
    }

    private static Team side(String who) {
        return who.startsWith("marine") || who.equals("odst") ? Team.UNSC : who.startsWith("flood") ? Team.FLOOD : who.equals("dervish") || who.equals("monitor") ? Team.FORERUNNER
                : Team.COVENANT;
    }

    private static int rank(String who) {
        return who.contains("chieftain") ? 0 : who.contains("captain") ? 1 : who.contains("major") || who.contains("sgt") ? 2 : who.contains("bodyguard") ? 3 : 4;
    }

    /** Who holds a camp for a side. */
    public static List<Post> roster(Camp camp, Team side, int many, RandomSource random) {
        List<Post> out = new ArrayList<>();
        List<Person> known = new ArrayList<>(camp.people());
        for (int i = known.size() - 1; i > 0; i--) {
            Collections.swap(known, i, random.nextInt(i + 1));
        }
        known.sort(Comparator.comparingInt(p -> rank(p.who())));
        int leaders = 0;
        for (Person p : known) {
            String who = WHO.getOrDefault(p.who(), p.who());
            boolean leads = rank(who) < 2;
            if (out.size() >= many || side(who) != side || leads && leaders > 0 || out.stream().anyMatch(o -> o.at().distanceTo(p.at()) < 1.4)) {
                continue;
            }
            leaders += leads ? 1 : 0;
            out.add(new Post(who, p.gun(), p.at(), p.yaw()));
        }
        List<String> kinds = kinds(side);
        for (int i = leaders > 0 ? 1 : 0; out.size() < many; i++) {
            double a = random.nextDouble() * Math.PI * 2.0, far = 3.0 + random.nextDouble() * 9.0;
            Vec3 at = new Vec3(Math.cos(a) * far, 0.0, Math.sin(a) * far);
            out.add(new Post(kinds.get(i % kinds.size()), "", at, random.nextFloat() * 360.0f));
        }
        return out;
    }

    /**
     * The same place on the first day. The one good camp with a gun is from the end of a level, with a chieftain, five bodyguards and heavy arms;
     * Halo begins with a few of the lowest Brutes, spikers, Jackals and Grunts.
     */
    public static List<Post> early(List<Post> all) {
        List<Post> out = new ArrayList<>();
        int brutes = 0;
        for (Post p : all) {
            if (rank(p.who()) < 2) {
                continue; // the story has a captain of its own there
            }
            boolean brute = p.who().startsWith("brute");
            brutes += brute ? 1 : 0;
            String who = brute && brutes <= 3 ? "brute" : brute || p.who().equals("grunt_heavy") || p.who().equals("grunt_ultra") ? "grunt" : p.who();
            out.add(new Post(who, who.equals("brute") ? "spike_rifle" : who.equals(p.who()) ? p.gun() : "plasma_pistol", p.at(), p.yaw()));
        }
        return out;
    }

    /** Halo's name of somebody as the game's own. */
    public static String who(String name) {
        return WHO.getOrDefault(name, name);
    }

    /** Halo's name of a gun as the game's own, or null. */
    public static String gun(String name) {
        if (name.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, String> e : Arms.get().ids().entrySet()) {
            String path = e.getValue();
            int dot = path.lastIndexOf('.');
            String last = path.substring(path.lastIndexOf('/') + 1, dot < 0 ? path.length() : dot);
            if (last.equals(name) && HaloWeapons.weaponItem(e.getKey()) != null) {
                return e.getKey();
            }
        }
        return null;
    }

    /** Puts one there and has him keep to it; null when there is no room. */
    public static HaloMobEntity set(ServerLevel level, Post post, Vec3 middle, int turn) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < 12; i++) {
            Vec3 at = Pitch.place(level, middle, turn, i == 0 ? post.at : new Vec3(post.at.x + (random.nextDouble() - 0.5) * i, i < 3 ? post.at.y : 0.0, post.at.z + (random.nextDouble() - 0.5) * i));
            HaloMobEntity mob = HaloWeapons.spawnFaction(level, post.who, at.add(0.0, 0.05, 0.0));
            if (mob == null) {
                return null;
            }
            if (!level.noCollision(mob) || Hulls.fills(mob, at.x, at.y + 0.1, at.z, 0.0)) {
                mob.discard();
                continue;
            }
            String gun = gun(post.gun);
            if (gun != null) {
                mob.wield(gun);
            }
            float yaw = Pitch.spin(post.yaw, turn);
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
            mob.setYHeadRot(yaw);
            mob.hold(at);
            return mob;
        }
        return null;
    }
}
