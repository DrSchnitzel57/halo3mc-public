package dev.halo3mc.arena;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.frontier.Camps;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where everything goes on a field: two homes across from one another, whatever any game wants between them, guns, machines
 * and things to stand behind. What one side has the other has too, half a turn about the middle.
 */
final class Layout {
    /** So much of a field has to be ground one gets to and back from. */
    private static final double WHOLE = 0.42;
    private static final String ARMY = "objects/gear/human/military/", TOOLS = "objects/gear/human/industrial/", THEIRS = "objects/gear/covenant/military/";
    private static final String[] GAMES = {"slayer", "ctf", "koth", "oddball", "territories", "assault", "vip", "infection", "juggernaut"};
    /** Things to stand behind, and how far they reach to every side. */
    private record Cover(String what, float wide) {
    }

    private static final List<List<Cover>> COVERS = List.of(
            List.of(new Cover(ARMY + "crate_packing_giant/crate_packing_giant_mp", 1.9f), new Cover(TOOLS + "jersey_barrier/jersey_barrier", 2.3f), new Cover(ARMY + "barricade_large/barricade_large", 2.2f),
                    new Cover(ARMY + "sandbag_wall/sandbag_wall", 1.7f), new Cover(ARMY + "crate_packing/crate_packing", 1.0f), new Cover(TOOLS + "crate_tech_semi_short_closed/crate_tech_semi_short_closed", 4.0f)),
            List.of(new Cover(THEIRS + "crate_space/crate_space", 1.5f), new Cover(THEIRS + "cov_barrier/cov_barrier", 2.2f), new Cover(THEIRS + "crate_space_a/crate_space_a", 1.5f),
                    new Cover(THEIRS + "crate_space_small/crate_space_small", 1.5f), new Cover(THEIRS + "battery/battery", 1.0f), new Cover(THEIRS + "cov_barrier/cov_barrier", 2.2f)));
    /** What the middle may hold besides the best gun of the match. */
    private static final List<String> MIDDLES = List.of("store_1", "wreck_2", "wreck_3", "tower_7", "tower_8", "tower_4", "");

    private final Field field;
    private final Roads roads;
    private final Random random;
    private final int people;
    private final List<Thing> things = new ArrayList<>();
    /** What is taken already, and how far about it. */
    private final List<Vec3> taken = new ArrayList<>();
    private final List<Float> about = new ArrayList<>();
    private boolean[] good;
    private Vec3 home, away, middle;
    /** What somebody has set himself, and the names of it; only what is missing is thought up here. */
    private final List<Thing> given;
    private final java.util.Set<String> has = new java.util.HashSet<>();
    /** How high the middle of a map somebody built is. */
    private final double floor;

    private Layout(Field field, Roads roads, int people, Random random, List<Thing> given, double floor) {
        this.given = given;
        this.floor = floor;
        this.field = field;
        this.roads = roads;
        this.people = people;
        this.random = random;
    }

    /**
     * Null when the ground is good for nothing.
     *
     * @param given what stands there already
     * @param floor how high its middle is, on a map somebody built
     */
    static MapThings of(Field field, String title, int people, Random random, List<Thing> given, double floor) {
        List<Vec3> all = new ArrayList<>();
        given.forEach(t -> all.add(t.at()));
        for (int x = field.x - field.reach; x <= field.x + field.reach; x += 12) {
            for (int z = field.z - field.reach; z <= field.z + field.reach; z += 12) {
                if (field.holds(x + 0.5, z + 0.5)) {
                    all.add(new Vec3(x + 0.5, field.height(x + 0.5, z + 0.5), z + 0.5));
                    all.add(new Vec3(x + 0.5, floor, z + 0.5));
                }
            }
        }
        Roads roads = Roads.bare(field, MapThings.made(title, List.of(), List.of(), all));
        Layout l = new Layout(field, roads, people, random, given, floor);
        if (!l.known() || !l.homes()) {
            return null;
        }
        l.lay();
        List<MapThings.Start> starts = l.things.stream().filter(t -> t.name().equals("respawn_point")).map(t -> new MapThings.Start(t.at(), t.yaw())).toList();
        return MapThings.made(title, l.things, starts, List.of());
    }

    // ------------------------------------------------------------------ where people can be

    /** Finds the largest part of it everybody gets to and back from. */
    private boolean known() {
        int most = 0;
        List<Vec3> from = new ArrayList<>();
        given.stream().filter(t -> t.name().contains("spawn_point")).limit(6).forEach(t -> from.add(t.at()));
        for (int i = 0; i < 9; i++) {
            double a = i * 2.4, r = i == 0 ? 0.0 : field.reach * 0.35, x = field.x + Math.cos(a) * r, z = field.z + Math.sin(a) * r;
            from.add(new Vec3(x, field.built ? floor : field.height(x, z), z));
        }
        for (int i = 0; i < from.size() && most < WHOLE * 1.4 * Math.PI * field.reach * field.reach; i++) {
            int seed = roads.near(from.get(i), 9.0);
            if (seed < 0 || good != null && good[seed]) {
                continue;
            }
            float[] to = roads.far(seed, false), back = roads.far(seed, true);
            boolean[] here = new boolean[to.length];
            int n = 0;
            for (int k = 0; k < to.length; k++) {
                Vec3 p = roads.at(k);
                here[k] = to[k] < 1.0e6f && back[k] < 1.0e6f && (field.built || Math.abs(p.y - field.height(p.x, p.z)) < 1.3);
                n += here[k] ? 1 : 0;
            }
            if (n > most) {
                most = n;
                good = here;
            }
        }
        return most > (field.built ? 60.0 : WHOLE * Math.PI * field.reach * field.reach);
    }

    /** How high people are likely to stand there. */
    private double about(double x, double z) {
        return !field.built ? field.height(x, z) : home == null || away == null ? floor : (home.y + away.y) * 0.5;
    }

    /** Where somebody stands in a column of blocks, or -1. */
    private int node(double x, double z) {
        int n = field.built ? roads.near(new Vec3(x, about(x, z), z), 5.0) : roads.in((int) Math.floor(x), (int) Math.floor(z), field.height(x, z), 1.3);
        return n >= 0 && good[n] ? n : -1;
    }

    /** The place nearest to one where somebody can stand, or null. @param flat how much it matters that the ground about is level */
    private Vec3 stand(double x, double z, double within, double flat) {
        Vec3 best = null;
        double least = Double.MAX_VALUE;
        double y = about(x, z);
        for (double r = 0.0; r <= within; r += 1.5) {
            int n = Math.max(1, (int) (r * 4.0));
            for (int i = 0; i < n; i++) {
                double px = x + Math.cos(i * Math.PI * 2.0 / n) * r, pz = z + Math.sin(i * Math.PI * 2.0 / n) * r;
                if (!field.holds(px, pz)) {
                    continue;
                }
                int node = node(px, pz);
                if (node < 0) {
                    continue;
                }
                Vec3 at = roads.at(node);
                double bad = r + (flat <= 0.0 || field.built ? 0.0 : field.slope(at.x, at.z, 7.0) * flat) + Math.abs(at.y - y) * 0.2 + (roads.room(node) < 2 ? 3.0 : 0.0);
                if (bad < least && free(at, 0.9)) {
                    least = bad;
                    best = at;
                }
            }
            if (best != null && flat <= 0.0) {
                break;
            }
        }
        return best;
    }

    private boolean free(Vec3 at, double wide) {
        for (int i = 0; i < taken.size(); i++) {
            if (taken.get(i).subtract(at).horizontalDistance() < about.get(i) + wide) {
                return false;
            }
        }
        return true;
    }

    private void take(Vec3 at, double wide) {
        taken.add(at);
        about.add((float) wide);
    }

    /** Two level places across from one another, about as high. */
    private boolean homes() {
        for (String mark : new String[] {"slayer_initial_spawn_point", "ctf_flag_spawn_point", "assault_bomb_goal_area"}) {
            for (Thing t : given) {
                if (t.name().equals(mark) && t.team() < 2 && (t.team() == 0 ? home : away) == null) {
                    int n = roads.near(t.at(), 6.0);
                    Vec3 at = n < 0 ? t.at() : roads.at(n);
                    home = t.team() == 0 ? at : home;
                    away = t.team() == 1 ? at : away;
                }
            }
        }
        if (home != null && away != null) {
            Vec3 between = home.add(away).scale(0.5);
            middle = stand(between.x, between.z, field.reach * 0.5, 0.0);
            return middle != null;
        }
        home = away = null;
        double least = Double.MAX_VALUE, turn = random.nextDouble() * Math.PI;
        for (int i = 0; i < 12; i++) {
            double a = turn + i * Math.PI / 12.0, far = field.reach * 0.74;
            Vec3 one = stand(field.x + Math.cos(a) * far, field.z + Math.sin(a) * far, field.reach * 0.16, 2.0);
            Vec3 two = stand(field.x - Math.cos(a) * far, field.z - Math.sin(a) * far, field.reach * 0.16, 2.0);
            if (one == null || two == null) {
                continue;
            }
            double bad = field.slope(one.x, one.z, 9.0) + field.slope(two.x, two.z, 9.0) + Math.abs(one.y - two.y) * 0.6 + random.nextDouble();
            if (bad < least) {
                least = bad;
                home = one;
                away = two;
            }
        }
        if (home == null) {
            return false;
        }
        Vec3 between = home.add(away).scale(0.5);
        middle = stand(between.x, between.z, field.reach * 0.2, 1.0);
        return middle != null;
    }

    // ------------------------------------------------------------------ what goes there

    /**
     * A place by how far it is from one home to the other, and how far aside of the straight way.
     *
     * @param along 0 at the first home, 1 at the other
     * @param aside in shares of the field's reach
     */
    private Vec3 spot(double along, double aside, double flat) {
        double dx = away.x - home.x, dz = away.z - home.z, l = Math.hypot(dx, dz);
        double x = home.x + dx * along - dz / l * aside * field.reach, z = home.z + dz * along + dx / l * aside * field.reach;
        return stand(x, z, field.reach * 0.13, flat);
    }

    private static float yaw(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    private static Quaternionf turn(float yaw) {
        // A thing looks the way of minus z, a man with no turn the other.
        return new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw));
    }

    private void mark(String what, Vec3 at, float yaw, int team, int order, int even, int shape, double wide, double up, double down) {
        if (has.contains(what.substring(what.indexOf('/') + 1) + (team == 8 && !what.contains("bomb") ? "" : "/" + team))) {
            return;
        }
        things.add(new Thing("objects/multi/" + what, "crates", at.add(0.0, 0.03, 0.0), turn(yaw), 1.0f, "", 0, even, team, order, 0, 0, 0, 0, 0, shape, (float) wide, 0.0f, (float) up, (float) down, null));
    }

    private void lies(String what, String kind, Vec3 at, int every) {
        if (at != null) {
            things.add(new Thing("objects/" + what + what.substring(what.lastIndexOf('/')), kind, at.add(0.0, 0.25, 0.0), turn(random.nextFloat() * 360.0f), 1.0f, "", 0, 0, 8, 0, 0, 0, every, 0, 0, 0,
                    0.0f, 0.0f, 0.0f, 0.0f, null));
            take(at, 1.2);
        }
    }

    /** The same for both sides, half a turn about the middle. */
    private void both(String what, String kind, double along, double aside, int every) {
        lies(what, kind, spot(along, aside, 0.3), every);
        lies(what, kind, spot(1.0 - along, -aside, 0.3), every);
    }

    private void stands(String what, String variant, String kind, Vec3 at, Quaternionf turn, float wide) {
        things.add(new Thing(what, kind, at, turn, 1.0f, variant, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0.0f, 0.0f, 0.0f, 0.0f, null));
        take(at, wide);
    }

    /** One of the campaign's camps, turned any way, on the ground there is. */
    private boolean camp(String name, Vec3 at, float yaw, double most) {
        Camps.Camp camp = Camps.get(name);
        if (camp == null || at == null || field.slope(at.x, at.z, 6.0) > most) {
            return false;
        }
        Quaternionf about = new Quaternionf().rotationY((float) Math.toRadians(-yaw));
        for (Camps.Thing t : camp.things()) {
            if (t.kind().equals("weapons") || t.kind().equals("equipment") || t.kind().equals("vehicles") || t.name().contains("hologram") || t.name().contains("holo")) {
                continue;
            }
            Vector3f off = about.transform(t.at().toVector3f());
            double x = at.x + off.x, z = at.z + off.z;
            if (Math.abs(field.height(x, z) - at.y) > 3.0) {
                continue;
            }
            stands(t.what(), t.variant(), t.kind(), new Vec3(x, field.height(x, z) + off.y, z), new Quaternionf(about).mul(t.turn()), 1.6f);
        }
        return true;
    }

    private void lay() {
        if (field.built) {
            for (Thing t : given) {
                has.add(t.name() + (t.team() == 8 && !t.name().contains("bomb") ? "" : "/" + t.team()));
                things.add(t);
                take(t.at(), t.kind().equals("crates") && t.shape() == 0 && !t.what().contains("/multi/") ? 1.6 : 0.8);
            }
            marks();
            if (given.stream().noneMatch(t -> t.kind().equals("weapons"))) {
                guns(false);
            }
            if (given.stream().filter(t -> t.name().equals("respawn_point")).count() < 6) {
                people();
            }
            return;
        }
        boolean wide = field.reach >= 88;
        // What stands there first: everything else goes around it.
        String base = random.nextBoolean() ? "nest_1" : "nest_2";
        for (Vec3 h : new Vec3[] {home, away}) {
            take(h, 1.4);
            camp(base, h, yaw(h, middle), 5.0);
        }
        take(middle, 2.0);
        camp(MIDDLES.get(random.nextInt(MIDDLES.size())), middle.add(spin(random.nextDouble() * Math.PI * 2.0, 6.0)), random.nextInt(4) * 90.0f, 5.0);
        marks();
        cover();
        guns(wide);
        machines(wide);
        people();
    }

    private static Vec3 spin(double a, double far) {
        return new Vec3(Math.cos(a) * far, 0.0, Math.sin(a) * far);
    }

    private static Vec3 or(Vec3 a, Vec3 b) {
        return a == null ? b : a;
    }

    /** What the games ask for. */
    private void marks() {
        Vec3[] homes = {home, away};
        for (int team = 0; team < 2; team++) {
            Vec3 h = homes[team];
            float yaw = yaw(h, middle);
            double far = home.subtract(away).horizontalDistance();
            for (String game : GAMES) {
                mark(game + "/" + game + "_initial_spawn_point", h, yaw, team, 0, 0, 0, 0.0, 0.0, 0.0);
                mark(game + "/" + game + "_respawn_zone", h, yaw, team, 0, 0, 1, far * 0.42, 0.0, 0.0);
            }
            mark("ctf/ctf_flag_spawn_point", h, yaw, team, 0, 0, 0, 0.0, 0.0, 0.0);
            mark("ctf/ctf_flag_return_area", h, yaw, team, 0, 0, 0, 0.0, 0.0, 0.0);
            mark("assault/assault_bomb_goal_area", h, yaw, team, 0, 0, 0, 0.0, 0.0, 0.0);
            Vec3 bomb = or(spot(team == 0 ? 0.13 : 0.87, 0.0, 0.0), h);
            mark("assault/assault_bomb_spawn_point", bomb, yaw, team, 0, 0, 0, 0.0, 0.0, 0.0);
        }
        mark("assault/assault_bomb_spawn_point", middle, 0.0f, 8, 0, 0, 0, 0.0, 0.0, 0.0);
        // Along, aside, and how far the ground slopes; the first is the middle itself.
        double[][] open = {{0.5, 0.0}, {0.5, 0.5}, {0.5, -0.5}, {0.27, -0.24}, {0.73, 0.24}, {0.16, 0.42}, {0.84, -0.42}};
        List<Vec3> all = new ArrayList<>();
        for (double[] o : open) {
            Vec3 at = all.isEmpty() ? middle : spot(o[0], o[1], 0.8);
            if (at != null && all.stream().allMatch(b -> b.distanceTo(at) > 14.0)) {
                all.add(at);
            }
        }
        for (int i = 0; i < all.size(); i++) {
            Vec3 at = all.get(i);
            if (i < 5) {
                mark("koth/koth_hill_static", at, 0.0f, 8, i, 0, 2, 4.6, 4.5, 2.0);
                mark("oddball/oddball_ball_spawn_point", at, 0.0f, 8, i, 0, 0, 0.0, 0.0, 0.0);
                mark("territories/territory_static", at, 0.0f, 8, i, 1, 2, 5.0, 6.0, 2.5);
            }
            mark("juggernaut/juggernaut_destination_static", at, 0.0f, 8, i, 0, 0, 0.0, 0.0, 0.0);
            mark("vip/vip_destination_static", at, 0.0f, 8, i, 0, 0, 0.0, 0.0, 0.0);
        }
        // Where one side defends, it has them one behind the other: those near the attackers come first.
        double[][] deep = {{0.62, 0.25}, {0.55, -0.3}, {0.36, 0.3}, {0.28, -0.22}, {0.06, 0.0}};
        int n = 0;
        for (double[] o : deep) {
            Vec3 at = spot(o[0], o[1], 0.8);
            if (at != null) {
                mark("territories/territory_static", at, 0.0f, 8, n++, 2, 2, 5.0, 6.0, 2.5);
            }
        }
    }

    /** Things to stand behind where the ground is bare, as many on either side. */
    private void cover() {
        int nodes = 0, bare = 0;
        for (int i = 0; i < good.length; i += 7) {
            nodes += good[i] ? 1 : 0;
            bare += good[i] && roads.room(i) >= 6 ? 1 : 0;
        }
        double open = nodes == 0 ? 0.0 : (double) bare / nodes;
        int pairs = (int) Math.round(open * Math.PI * field.reach * field.reach / 520.0);
        List<Cover> kinds = COVERS.get(random.nextInt(COVERS.size()));
        for (int i = 0, tries = 0; i < pairs && tries < pairs * 8; tries++) {
            double along = 0.04 + random.nextDouble() * 0.46, aside = (random.nextDouble() * 2.0 - 1.0) * 0.72;
            Vec3 one = spot(along, aside, 0.5), two = spot(1.0 - along, -aside, 0.5);
            if (one == null || two == null || !free(one, 5.0) || !free(two, 5.0) || one.distanceTo(two) < 9.0) {
                continue;
            }
            i++;
            double a = random.nextDouble() * Math.PI * 2.0;
            if (random.nextInt(4) == 0) {
                String post = random.nextBoolean() ? "post_1" : "post_2";
                camp(post, one, (float) Math.toDegrees(a), 2.0);
                camp(post, two, (float) Math.toDegrees(a) + 180.0f, 2.0);
                continue;
            }
            Cover c = kinds.get(random.nextInt(kinds.size()));
            Cover d = random.nextInt(3) > 0 ? kinds.get(random.nextInt(kinds.size() - 1)) : null;
            for (int side = 0; side < 2; side++) {
                Vec3 at = side == 0 ? one : two;
                double w = a + side * Math.PI;
                block(c, at, w);
                if (d != null) {
                    block(d, at.add(spin(w + 1.1, c.wide + d.wide + 0.4)), w + 0.7);
                }
            }
        }
    }

    private void block(Cover c, Vec3 at, double a) {
        if (field.slope(at.x, at.z, c.wide * 0.8) <= 1.0 && field.holds(at.x, at.z)) {
            stands(c.what, "", "crates", new Vec3(at.x, field.height(at.x, at.z), at.z), new Quaternionf().rotationY((float) a), c.wide);
        }
    }

    private void guns(boolean wide) {
        both("weapons/rifle/battle_rifle", "weapons", 0.03, 0.09, 20);
        both("weapons/rifle/battle_rifle", "weapons", 0.03, -0.09, 20);
        both("weapons/rifle/assault_rifle", "weapons", 0.0, 0.14, 20);
        both("weapons/grenade/frag_grenade", "equipment", 0.06, 0.05, 15);
        both("weapons/grenade/plasma_grenade", "equipment", 0.06, -0.05, 15);
        String[][] some = {{"weapons/rifle/covenant_carbine", "weapons"}, {"weapons/rifle/smg", "weapons"}, {"weapons/rifle/spike_rifle", "weapons"}, {"weapons/pistol/needler", "weapons"},
                {"weapons/rifle/plasma_rifle", "weapons"}, {"weapons/pistol/plasma_pistol", "weapons"}, {"weapons/rifle/battle_rifle", "weapons"}};
        double[][] at = {{0.2, 0.25}, {0.2, -0.25}, {0.33, 0.08}, {0.36, -0.12}, {0.3, 0.45}, {0.3, -0.5}, {0.44, 0.2}};
        List<String[]> mixed = new ArrayList<>(List.of(some));
        java.util.Collections.shuffle(mixed, random);
        for (int i = 0; i < at.length; i++) {
            both(mixed.get(i)[0], mixed.get(i)[1], at[i][0], at[i][1], 30);
        }
        both("weapons/rifle/sniper_rifle", "weapons", 0.14, random.nextBoolean() ? 0.33 : -0.33, 150);
        both("weapons/rifle/shotgun", "weapons", 0.42, random.nextBoolean() ? 0.1 : -0.1, 60);
        both(random.nextBoolean() ? "weapons/pistol/excavator" : "weapons/support_low/brute_shot", "weapons", 0.4, 0.33, 60);
        lies("weapons/support_high/" + (wide && random.nextBoolean() ? "spartan_laser" : "rocket_launcher"), "weapons", spot(0.5, 0.03, 0.3), 170);
        lies(random.nextBoolean() ? "weapons/melee/energy_blade" : "weapons/melee/gravity_hammer", "weapons", spot(0.5, random.nextBoolean() ? 0.3 : -0.3, 0.3), 170);
        lies("multi/powerups/powerup_red", "equipment", spot(0.5, 0.46, 0.3), 120);
        lies("multi/powerups/powerup_blue", "equipment", spot(0.5, -0.46, 0.3), 120);
        List<String> gear = new ArrayList<>(List.of("bubbleshield", "regenerator", "powerdrain", "tripmine", "gravlift", "instantcover", "superflare", "jammer"));
        java.util.Collections.shuffle(gear, random);
        both("equipment/" + gear.get(0) + "_equipment", "equipment", 0.24, 0.02, 60);
        both("equipment/" + gear.get(1) + "_equipment", "equipment", 0.38, -0.36, 60);
        for (double[] g : new double[][] {{0.18, 0.12}, {0.28, -0.34}, {0.42, 0.42}, {0.46, -0.06}}) {
            both("weapons/grenade/" + List.of("frag_grenade", "plasma_grenade", "claymore_grenade").get(random.nextInt(3)), "equipment", g[0], g[1], 20);
        }
    }

    private void machines(boolean wide) {
        if (field.reach < 76) {
            return;
        }
        List<String> all = new ArrayList<>(List.of("mongoose", "warthog"));
        if (wide) {
            all.add(random.nextBoolean() ? "ghost" : "brute_chopper");
            all.add("mongoose");
        }
        if (field.reach >= 112) {
            all.add(random.nextBoolean() ? "banshee" : "wraith");
        }
        for (int i = 0; i < all.size(); i++) {
            String id = all.get(i);
            for (int side = 0; side < 2; side++) {
                Vec3 h = side == 0 ? home : away;
                float yaw = yaw(h, middle);
                for (int k = 0; k < 24; k++) {
                    double a = Math.toRadians(yaw) + Math.PI / 2.0 + (i % 2 == 0 ? 1 : -1) * (0.9 + (k / 3) * 0.25), far = 12.0 + i * 2.0 + k % 3 * 4.0;
                    Vec3 p = h.add(spin(a, far));
                    int node = roads.in((int) Math.floor(p.x), (int) Math.floor(p.z), field.height(p.x, p.z), 1.3);
                    if (node < 0 || !good[node] || roads.room(node) < 2 || field.slope(p.x, p.z, 3.0) > 1.0 || !free(roads.at(node), 3.6)) {
                        continue;
                    }
                    Vec3 at = roads.at(node);
                    things.add(new Thing("objects/vehicles/" + id + "/" + id, "vehicles", at.add(0.0, 0.2, 0.0), turn(yaw), 1.0f, "", 0, 0, 8, 0, 0, 0, id.equals("banshee") || id.equals("wraith") ? 180 : 60, 60, 0,
                            0, 0.0f, 0.0f, 0.0f, 0.0f, null));
                    take(at, 3.6);
                    break;
                }
            }
        }
    }

    /** Where people come back: thick about the homes, thin everywhere else, looking inwards. */
    private void people() {
        List<Vec3> all = new ArrayList<>();
        for (Vec3 h : new Vec3[] {home, away}) {
            for (int i = 0, n = 0; i < 60 && n < Math.max(10, people); i++) {
                Vec3 at = h.add(spin(i * 2.399963, 2.5 + i * 0.22));
                int node = node(at.x, at.z);
                if (node >= 0 && free(roads.at(node), 0.6) && all.stream().noneMatch(p -> p.distanceTo(roads.at(node)) < 1.9)) {
                    all.add(roads.at(node));
                    n++;
                }
            }
        }
        double apart = field.reach / 7.5;
        for (int i = 0; i < 900; i++) {
            Vec3 at = new Vec3(field.x, 0.0, field.z).add(spin(i * 2.399963, Math.sqrt(i / 900.0) * (field.reach - 6.0)));
            int node = node(at.x, at.z);
            if (node >= 0 && roads.room(node) >= 1 && free(roads.at(node), 0.6) && all.stream().noneMatch(p -> p.distanceTo(roads.at(node)) < apart)) {
                all.add(roads.at(node));
            }
        }
        for (Vec3 at : all) {
            Vec3 to = at.distanceTo(middle) < 12.0 ? at.add(spin(random.nextDouble() * 6.3, 5.0)) : middle;
            things.add(new Thing("objects/multi/spawning/respawn_point", "scenery", at, turn(yaw(at, to)), 1.0f, "", 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0.0f, 0.0f, 0.0f, 0.0f, null));
        }
    }
}
