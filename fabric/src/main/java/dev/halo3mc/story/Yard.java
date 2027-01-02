package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps;
import dev.halo3mc.frontier.Pitch;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Mission 5, Heavy Metal: the Brutes' camp with everybody they have carried off and a Scarab that lies in the middle of it, the way out on that, and the one
 * whom Gorvane has kept.
 */
final class Yard extends Chapter {
    static final String ID = "scarab_yard";
    private static final int GO = 0, NIGHT = 1, PLAN = 2, BREAK = 3, YOURS = 4, RIDE = 5, CLIFF = 6, FIRE = 7, FRAME = 8;
    private static final int SECOND = 20, CAPTIVES = 21;
    private static final String GUARDS = "guards", TAKEN = "captives", HUNT = "hunt";
    private static final String COV = "map:objects/gear/covenant/military/", LAMP = "map:objects/levels/solo/070_waste/cov_portable_light/cov_portable_light";
    /** How far out the stakes are. */
    private static final int ROUND = 56;
    private Raised wall;
    private int seen;

    Yard(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Camps.get("camp_5") != null && Camps.get("tower_9") != null && Scarabs.missing().isEmpty();
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Heavy Metal";
    }

    @Override
    Vec3 wakes() {
        HaloScarab s = scarab();
        return step() >= FIRE ? home() : step() == RIDE && s != null ? s.position().add(0.0, 0.0, 0.0) : step() >= PLAN && place("look") != null ? place("look") : home();
    }

    @Override
    boolean fights() {
        return step() >= BREAK && step() < CLIFF;
    }

    @Override
    boolean chats() {
        return step() == GO && quiet();
    }

    private Vec3 home() {
        Vec3 base = place(Foothold.ID, "base");
        return base == null ? Vec3.atCenterOf(level.getRespawnData().pos()) : base;
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        if (!flag("met")) {
            flag("met", true);
            kept.putBoolean("has_driven", Saga.noted(level.getServer(), "scarab"));
        }
        gone();
        Vec3 yard = seeks();
        switch (step()) {
            case GO -> {
                goal("Go with the Arbiter to the Brutes' camp");
                company(all.getFirst(), true);
                if (yard == null) {
                    return true;
                }
                if (near(yard, 300.0) != null && builds(yard)) {
                    Vec3 look = look(yard);
                    mark(look.add(0.0, 2.5, 0.0), "Overlook");
                    if (near(look, 9.0) != null) {
                        step(NIGHT);
                    }
                } else {
                    mark(yard.add(0.0, 26.0, 0.0), "Brute camp");
                }
            }
            case NIGHT -> {
                goal("Watch the camp");
                if (!flag("saw_yard")) {
                    hour(14000L, 21500L, 17600L);
                }
                if (plays("yard", new Scout.Stand(throne(yard), 0.0f), "m05_yard")) {
                    hour(22900L, 23400L, 22950L); // they wait until they can see something
                    step(PLAN);
                }
            }
            case PLAN -> {
                goal("Listen to the plan");
                company(all.getFirst(), true);
                says("m05_plan");
                says("m05_ways");
                if (says(kept.getBooleanOr("has_driven", false) ? "m05_driven_before" : "m05_driven") && said("m05_ways") && quiet()) {
                    step(BREAK);
                }
            }
            case BREAK -> breaks(yard);
            case YOURS -> yours(yard);
            case RIDE -> rides(yard);
            case CLIFF -> {
                goal("Get Dunn back");
                Scout.Stand edge = cliff(yard);
                if (edge != null && plays("cliff", edge, "m05_cliff")) {
                    step(FIRE);
                }
            }
            case FIRE -> {
                goal("Rest at the base");
                if (!brought(home())) {
                    return true;
                }
                hour(15000L, 20000L, 18500L);
                Scout.Stand fire = fire();
                if (fire != null && plays("fire", fire, "m05_fire")) {
                    step(FRAME);
                }
            }
            default -> {
                Vec3 cave = cave();
                if (cave != null && plays("frame", new Scout.Stand(cave, 180.0f), "m05_frame")) {
                    hour(0L, 9000L, 200L);
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ where it is

    private Vec3 seeks() {
        Vec3 village = place(Broken.ID, "village"), base = home(), hill = place(Broken.ID, "hill");
        Vec3 from = village == null ? base : village;
        float on = hill == null ? 180.0f : yaw(hill, from);
        Vec3 yard = find("yard", from, on, 80.0f, 620, 900, 60);
        if (yard != null) {
            cliff(yard);
        }
        return yard;
    }

    /** Where the way out ends: an edge a good way on. */
    private Scout.Stand cliff(Vec3 yard) {
        Vec3 from = place(Broken.ID, "village");
        return edge("cliff", yard, from == null ? 0.0f : yaw(from, yard), 75.0f, 420, 640);
    }

    /** The side he comes from, as a quarter turn. */
    private Vec3 front(Vec3 yard) {
        Vec3 from = place(Broken.ID, "village");
        Vec3 way = (from == null ? home() : from).subtract(yard);
        return Math.abs(way.x) > Math.abs(way.z) ? new Vec3(Math.signum(way.x), 0.0, 0.0) : new Vec3(0.0, 0.0, Math.signum(way.z));
    }

    /** High ground on his side from which one sees all of it. */
    private Vec3 look(Vec3 yard) {
        if (place("look") == null) {
            Scout.Stand s = Scout.over(level, yard, 82.0, 125.0, front(yard));
            Vec3 front = front(yard);
            Vec3 at = s == null ? ground(yard.x + front.x * 95.0, yard.z + front.z * 95.0) : s.at();
            place("look", at == null ? yard : at);
        }
        return place("look");
    }

    /** Where their chieftain sits, and what he talks to. */
    private Vec3 throne(Vec3 yard) {
        Vec3 f = front(yard), at = yard.add(-f.z * 36.0 - f.x * 18.0, 0.0, f.x * 36.0 - f.z * 18.0), on = ground(at.x, at.z);
        return on == null ? at : on;
    }

    private Vec3 pen(Vec3 yard) {
        Vec3 f = front(yard), at = yard.add(f.z * 38.0, 0.0, -f.x * 38.0), on = ground(at.x, at.z);
        return on == null ? at : on;
    }

    /** All of the camp. @return whether it stands */
    private boolean builds(Vec3 yard) {
        if (flag("made_yard")) {
            return true;
        }
        if (!keeps(yard, 6) || !evens("yard", 44.0, 26.0)) {
            return false;
        }
        Vec3 f = front(yard);
        if (wall == null && !flag("made_wall")) {
            wall = new Raised(yard, f);
        }
        if (wall != null) {
            if (!wall.done()) {
                return false;
            }
            wall = null;
            flag("made_wall", true);
        }
        flag("made_yard", true);
        dev.halo3mc.frontier.SitePiece.treads(level, yard, 50);
        int turn = f.x > 0 ? 3 : f.x < 0 ? 1 : f.z > 0 ? 0 : 2;
        for (HaloScarab old : Scarabs.in(level)) {
            if (old.position().subtract(yard).horizontalDistance() < 90.0) {
                old.discard();
            }
        }
        // Its back, where one gets in, is to whoever comes, and its head to where it will go.
        Scout.Stand edge = cliff(yard);
        HaloScarab s = Scarabs.stand(level, yard.x, yard.z, edge == null ? yaw(f, Vec3.ZERO) : yaw(yard, edge.at()));
        if (s != null) {
            s.setQuiet(true);
            s.parks(true);
            kept.putString("scarab", s.getStringUUID());
        }
        Vec3 throne = throne(yard), pen = pen(yard);
        Pitch.props(level, Camps.get("tower_9"), throne.subtract(f.scale(14.0)), turn);
        Pitch.props(level, Camps.get("camp_5"), yard.add(f.scale(38.0)), turn);
        Pitch.loot(level, Camps.get("camp_5"), yard.add(f.scale(38.0)), turn);
        Quaternionf q = new Quaternionf();
        HaloProp console = HaloProp.set(level, "map:objects/gear/forerunner/forerunner_terminal_base/forerunner_terminal_base", throne.add(0.0, 0.0, 4.3), new Quaternionf().rotationY((float) Math.PI), -1);
        console.open(true);
        for (double[] l : new double[][] {{3.4, -1.0}, {-2.9, 2.6}, {1.2, -6.5}}) {
            HaloProp.set(level, LAMP, throne.add(l[0], 0.0, l[1]), q, -1);
        }
        Vec3 side = new Vec3(-f.z, 0.0, f.x);
        // Barriers about those they have brought here, open to the middle.
        for (int i = -3; i <= 3; i++) {
            Vec3 at = ground(pen.x - side.x * 7.0 + f.x * i * 3.0, pen.z - side.z * 7.0 + f.z * i * 3.0);
            if (at != null) {
                HaloProp.set(level, COV + "cov_barrier/cov_barrier", at, new Quaternionf().rotationY((float) Math.toRadians(-yaw(Vec3.ZERO, side))), -1);
            }
        }
        for (double[] l : new double[][] {{9.0, 9.0}, {-9.0, 9.0}, {9.0, -6.0}, {-9.0, -6.0}}) {
            Vec3 at = ground(pen.x + f.x * l[0] + side.x * l[1], pen.z + f.z * l[0] + side.z * l[1]);
            if (at != null) {
                HaloProp.set(level, LAMP, at, q, -1);
            }
        }
        dev.halo3mc.Halo3Mod.LOGGER.info("Heavy Metal: the camp is at {}, the pen at {}, the throne at {}", yard, pen, throne);
        return true;
    }

    /** Stakes all around it, a bone here and there, and one gate. A few of them a tick. */
    private final class Raised {
        private final Vec3 yard, front;
        private int next;

        Raised(Vec3 yard, Vec3 front) {
            this.yard = yard;
            this.front = front;
        }

        boolean done() {
            int all = 760;
            for (int i = 0; i < 40 && next < all; i++, next++) {
                double a = next * Math.PI * 2.0 / all, x = yard.x + Math.cos(a) * ROUND, z = yard.z + Math.sin(a) * ROUND;
                double ahead = Math.cos(a) * front.x + Math.sin(a) * front.z, aside = Math.abs(Math.cos(a) * front.z - Math.sin(a) * front.x) * ROUND;
                if (ahead > 0.0 && aside < 4.0) {
                    continue;
                }
                Vec3 g = ground(x, z);
                if (g == null || level.getBlockState(BlockPos.containing(g.x, g.y - 2.0, g.z)).is(Blocks.DARK_OAK_LOG)) {
                    continue; // the one before has done it
                }
                int h = (int) ((Math.floorMod((int) x * 31 + (int) z * 17, 7)) / 3) + 4;
                boolean post = ahead > 0.0 && aside < 5.6;
                for (int up = -2; up < (post ? 8 : h); up++) {
                    BlockPos at = BlockPos.containing(g.x, g.y + up, g.z);
                    level.setBlock(at, (post && up == 7 ? Blocks.BONE_BLOCK : Blocks.DARK_OAK_LOG).defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                if (!post && h > 5) {
                    level.setBlock(BlockPos.containing(g.x, g.y + h, g.z), Blocks.DARK_OAK_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            return next >= all;
        }
    }

    /** Whoever lives there, and whoever does not want to: as soon as somebody is near enough to see them. */
    private void peoples(Vec3 yard) {
        if (flag("made_people") || near(yard, 170.0) == null || !level.isPositionEntityTicking(BlockPos.containing(yard))) {
            return;
        }
        flag("made_people", true);
        Vec3 f = front(yard), side = new Vec3(-f.z, 0.0, f.x), pen = pen(yard), throne = throne(yard);
        comes(GUARDS, yard.add(f.scale(44.0)), 8.0, "brute_major", "grunt_major", "grunt", "grunt", "grunt", "jackal", "jackal");
        comes(GUARDS, throne, 9.0, "brute_captain", "brute", "brute", "grunt_heavy", "grunt_heavy");
        comes(GUARDS, pen.add(side.scale(9.0)), 6.0, "brute_bodyguard", "brute", "grunt", "grunt", "jackal_major");
        comes(GUARDS, yard.subtract(f.scale(40.0)), 9.0, "brute", "grunt_major", "grunt", "grunt", "jackal_sniper");
        if (all.size() > 1) {
            comes(GUARDS, yard.add(side.scale(30.0)), 9.0, "brute_ultra", "brute", "grunt_ultra", "grunt", "grunt");
        }
        left(GUARDS).forEach(m -> m.hold(m.position()));
        for (int i = 0; i < CAPTIVES; i++) {
            double across = (i % 7 - 3) * 2.1 + (level.getRandom().nextDouble() - 0.5) * 0.5, deep = (i / 7 - 1) * 2.4 + (level.getRandom().nextDouble() - 0.5) * 0.5;
            Vec3 at = ground(pen.x + f.x * across - side.x * deep, pen.z + f.z * across - side.z * deep);
            HaloMobEntity m = at == null ? null : joins(TAKEN, dev.halo3mc.combat.HaloWeapons.spawnFaction(level, i % 9 == 4 ? "marine_sgt" : i % 6 == 3 ? "odst" : "marine", at));
            if (m != null) {
                m.wield("");
                m.captive(true);
                m.turnTo(yaw(Vec3.ZERO, side) + (level.getRandom().nextFloat() - 0.5f) * 50.0f);
                m.setPersistenceRequired();
            }
        }
        HaloScarab s = scarab();
        if (s != null) {
            s.mans();
        }
    }

    private HaloScarab scarab() {
        String id = kept.getStringOr("scarab", "");
        return !id.isEmpty() && level.getEntity(UUID.fromString(id)) instanceof HaloScarab s ? s : null;
    }

    // ------------------------------------------------------------------ who goes with him

    /** Dunn is not anywhere, and Vance and Ruiz have their hill. */
    private void gone() {
        if (!flag("no_dunn")) {
            flag("no_dunn", true);
            gone("dunn");
        }
    }

    private HaloMobEntity company(ServerPlayer with, boolean along) {
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> behind(with, 14.0));
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
            if (along && (!he.joined() || he.distanceTo(with) > 120.0)) {
                he.join(with);
            }
        }
        return he;
    }

    // ------------------------------------------------------------------ in, and out again

    private void breaks(Vec3 yard) {
        goal("Get into the camp and take the Scarab's controls");
        peoples(yard);
        HaloScarab s = scarab();
        ServerPlayer lead = near(yard, 260.0);
        if (lead == null) {
            mark(yard.add(0.0, 26.0, 0.0), "Brute camp");
            return;
        }
        HaloMobEntity he = company(lead, near(pen(yard), 30.0) == null);
        Vec3 pen = pen(yard);
        if (he != null && near(yard, 70.0) != null && since % 100 == 0 && he.position().subtract(pen).horizontalDistance() > 12.0) {
            he.hold(he.position());
            he.order(pen); // that is what he is there for
        }
        also(Marks.Mark.at("pen", pen.add(0.0, 3.0, 0.0), Marks.Icon.PLACE, Marks.Tone.NORMAL, "Prisoners"));
        if (s == null) {
            if (since > 10 * SECOND && level.isPositionEntityTicking(BlockPos.containing(yard))) {
                flag("made_yard", false); // it has gone to pieces; they have another one
                builds(yard);
            }
            return;
        }
        mark(s.marker("fx_engine_core").add(0.0, 4.0, 0.0), s.crewed() > 0 ? "Scarab: " + s.crewed() + " aboard" : "Scarab");
        if (s.taken()) {
            step(YOURS);
        }
    }

    private void yours(Vec3 yard) {
        goal("Get everybody aboard");
        HaloScarab s = scarab();
        ServerPlayer lead = all.getFirst();
        HaloMobEntity he = company(lead, false);
        Vec3 pen = pen(yard);
        says("m05_yours");
        if (says("m05_yours") && !flag("freed")) {
            flag("freed", true);
            for (HaloMobEntity m : left(GUARDS)) {
                if (m.position().subtract(pen).horizontalDistance() < 24.0) {
                    m.kill(level);
                }
            }
            for (HaloMobEntity m : left(TAKEN)) {
                m.captive(false);
                m.wield("assault_rifle");
                m.hold(m.position());
                m.order(s == null ? pen : pen.add(s.position().subtract(pen).scale(0.6)));
            }
        }
        if (!said("m05_yours") || !says("m05_bite")) {
            return;
        }
        Vec3 f = front(yard), side = new Vec3(-f.z, 0.0, f.x);
        Vec3 at = ground(yard.x - side.x * 22.0, yard.z - side.z * 22.0);
        if (at == null || !plays("aboard", new Scout.Stand(at, yaw(Vec3.ZERO, side)), "m05_aboard")) {
            return;
        }
        boards(s, he);
        step(RIDE);
    }

    /** Some of them stand on its decks where one sees them, and the others are below. */
    private void boards(HaloScarab s, HaloMobEntity he) {
        if (s == null) {
            return;
        }
        s.parks(false);
        if (s.driver() != null) {
            s.driver().forceSetRotation(s.getYRot(), false, 8.0f, false);
        }
        float[][] spots = {{-5.5f, 13.0f, 5.0f}, {5.5f, 13.0f, 5.0f}, {-3.5f, 13.0f, 7.0f}, {3.5f, 13.0f, 7.0f}, {-6.0f, 19.0f, -4.0f}, {6.0f, 19.0f, -4.0f}, {-6.0f, 19.0f, 2.0f}, {6.0f, 19.0f, 2.0f},
                {-3.0f, 19.0f, 8.0f}, {3.0f, 19.0f, 8.0f}};
        List<HaloMobEntity> all = new ArrayList<>(left(TAKEN));
        int i = 0;
        for (HaloMobEntity m : all) {
            while (i < spots.length && !s.stands(m, spots[i][0], spots[i][1], spots[i][2])) {
                i++;
            }
            if (i < spots.length) {
                m.hold(m.position());
                m.freeWill(true);
                i++;
            } else {
                m.discard();
            }
        }
        if (he != null) {
            s.stands(he, 0.0f, 19.0f, -2.0f);
            he.hold(he.position());
        }
        person("ruiz", "marine", "assault_rifle", "Cpl. Ruiz", () -> s.position().add(0.0, 30.0, 0.0));
        if (person("ruiz") != null) {
            s.stands(person("ruiz"), 0.0f, 19.0f, 6.0f);
            person("ruiz").setPermanentlyInvulnerable(true);
            person("ruiz").hold(person("ruiz").position());
        }
    }

    /** Through the wall and on, with everything they have after him. */
    private void rides(Vec3 yard) {
        goal("Drive the Scarab to the cliffs");
        Scout.Stand edge = cliff(yard);
        HaloScarab s = scarab();
        if (edge == null) {
            return;
        }
        if (s == null || s.wrecked()) {
            if (since > 8 * SECOND && (s != null || near(edge.at(), 90.0) != null)) {
                step(CLIFF); // he has made his way without it
            }
            mark(edge.at().add(0.0, 6.0, 0.0), "Cliffs");
            return;
        }
        boolean drives = s.driver() != null;
        if (!drives) {
            mark(s.marker("fx_engine_core").add(0.0, 4.0, 0.0), "Scarab");
        } else {
            mark(edge.at().add(0.0, 12.0, 0.0), "Cliffs");
        }
        if (drives && s.pace().horizontalDistance() > 0.02) {
            says("m05_lever");
        }
        double out = s.position().subtract(yard).horizontalDistance(), to = s.position().subtract(edge.at()).horizontalDistance();
        int beat = count("beat");
        if (out > ROUND - 12 && beat == 0) {
            count("beat", 1);
            saysNext("m05_ride");
        }
        if (out > 120.0 && beat == 1) {
            count("beat", 2);
            hunts(s, edge, "ghosts", "choppers");
            saysNext("m05_ride");
        }
        if (out > 190.0 && beat == 2 && person("ruiz") != null) {
            count("beat", 3);
            says("m05_deck");
        }
        if (out > 260.0 && beat == 3) {
            count("beat", 4);
            hunts(s, edge, "wraith", "wraith");
            saysNext("m05_ride");
        }
        if (to < 170.0 || near(edge.at(), 80.0) != null) {
            says("m05_kept");
        }
        if (to < 62.0 && quiet() || near(edge.at(), 12.0) != null && said("m05_kept") && quiet()) {
            step(CLIFF);
        }
    }

    /** What comes after them, put down somewhere ahead. */
    private void hunts(HaloScarab s, Scout.Stand edge, String... loads) {
        Vec3 way = edge.at().subtract(s.position()).multiply(1, 0, 1).normalize(), ahead = s.position().add(way.scale(85.0));
        for (int i = 0; i < loads.length; i++) {
            ship(HUNT, "phantom", Team.COVENANT, ahead, yaw(Vec3.ZERO, way) + (i == 0 ? 55.0 : -55.0), 34.0, loads[i]);
        }
    }

    // ------------------------------------------------------------------ afterwards

    /** That night everybody is at the base. @return whether they are, and can see it */
    private boolean brought(Vec3 base) {
        if (!keeps(base, 4)) {
            return false;
        }
        if (!flag("home")) {
            flag("home", true);
            for (HaloMobEntity m : left(TAKEN)) {
                m.discard();
            }
            leaves(HUNT);
            leaves(GUARDS);
            for (ServerPlayer p : all) {
                Vec3 on = ground(base.x + level.getRandom().nextInt(7) - 3.0, base.z + level.getRandom().nextInt(7) + 4.0), at = on == null ? base : on;
                p.stopRiding();
                p.teleportTo(level, at.x, at.y + 0.1, at.z, java.util.Set.of(), p.getYRot(), 0.0f, true);
            }
            since = 1;
        }
        HaloMobEntity vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> ground(base.x + 5.0, base.z + 2.0));
        if (person("dunn") == null && flag("saw_cliff")) {
            person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> ground(base.x + 6.0, base.z + 3.0));
        }
        for (HaloMobEntity m : new HaloMobEntity[] {vance, person("dunn"), person("arbiter")}) {
            if (m != null && !m.holdsPost()) {
                m.setPermanentlyInvulnerable(true);
                m.hold(m.position());
            }
        }
        return since > 4 * SECOND;
    }

    /** A fire on even ground by the base. */
    private Scout.Stand fire() {
        if (place("fire") == null) {
            Scout.Stand s = Scout.stands(level, home(), 34.0, new Vec3(-6.0, 0.0, -6.0), new Vec3(6.0, 0.0, 8.0));
            if (s == null) {
                return null;
            }
            place("fire", Vec3.atBottomCenterOf(BlockPos.containing(s.at())));
            kept.putFloat("turn_fire", s.yaw());
        }
        if (!evens("fire", 6.0, 4.0)) {
            return null;
        }
        Vec3 at = place("fire");
        if (!flag("made_fire")) {
            flag("made_fire", true);
            level.setBlock(BlockPos.containing(at), Blocks.CAMPFIRE.defaultBlockState(), 3);
        }
        return new Scout.Stand(at, kept.getFloatOr("turn_fire", 0.0f));
    }

    private Raise hollow;

    /** A hollow far below the base with something tall and black in it. Nobody will ever find it. */
    private Vec3 cave() {
        Vec3 base = home(), at = new Vec3(Math.floor(base.x) + 0.5, Math.max(level.getMinY() + 20, base.y - 74.0), Math.floor(base.z) + 0.5);
        if (flag("made_cave")) {
            return at;
        }
        if (hollow == null) {
            hollow = new Raise(level, BlockPos.containing(at), 0, new BlockPos(-10, -2, -10), new BlockPos(10, 9, 12), (x, y, z) -> {
                double off = x * x / 64.0 + (y - 1.0) * (y - 1.0) / 42.0 + z * z / 90.0 + Math.sin(x * 1.3 + z * 0.7) * 0.10 + Math.cos(y * 1.1 + z * 1.9) * 0.08;
                int fx = Math.abs(x);
                if (z == -5 && y >= 0 && y <= 6 && fx <= 2) {
                    return fx == 2 || y == 0 || y == 6 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState();
                }
                if (y < 0) {
                    return (Math.floorMod(x * 7 + z * 13, 5) == 0 ? Blocks.GRAVEL : Blocks.DEEPSLATE).defaultBlockState();
                }
                if (off > 1.0) {
                    return (Math.floorMod(x * 31 + y * 17 + z * 11, 9) == 0 ? Blocks.TUFF : Blocks.DEEPSLATE).defaultBlockState();
                }
                if (y == 0 && (x == -5 && z == -2 || x == 5 && z == 2 || x == -4 && z == 5)) {
                    return Blocks.SOUL_LANTERN.defaultBlockState();
                }
                return Blocks.AIR.defaultBlockState();
            });
        }
        if (hollow.done()) {
            hollow = null;
            flag("made_cave", true);
            return at;
        }
        return null;
    }
}
