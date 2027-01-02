package dev.halo3mc.story;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Mission 9, Two Scarabs: the road to the citadel, those on it who have stopped believing, and what stands before its door. */
final class Road extends Chapter {
    static final String ID = "citadel_two_scarabs", ROOM = "control_room";
    private static final int TABLE = 0, DRIVE = 1, FIELD = 2, THINKS = 3, GROUND = 4, DOOR = 5;
    private static final int SECOND = 20;
    private static final String FOES = "foes", TURNED = "turned", FLOOD = "flood", ALLIES = "allies";
    static final String GATE = "halo3mc.gate";
    private static final String GRAND = "map:objects/gear/forerunner/forerunner_door_grand/forerunner_door_grand", RING = "map:objects/halograms/120_halo/haloring_alpha/haloring_alpha";

    private Raise raise;
    private Lane lane;
    private boolean laid;

    Road(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can(net.minecraft.server.MinecraftServer server) {
        return Foothold.can() && Scarabs.missing().isEmpty() && Arenas.level(server, ROOM) != null;
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Two Scarabs";
    }

    @Override
    Vec3 wakes() {
        Vec3 citadel = place("citadel");
        return switch (step()) {
            case TABLE -> base();
            case DRIVE -> place("woke") == null ? base() : place("woke");
            default -> citadel == null ? base() : world(0.0, 0.0, step() == FIELD ? 190.0 : 66.0);
        };
    }

    @Override
    boolean fights() {
        return step() >= FIELD && step() < DOOR;
    }

    private Vec3 base() {
        Vec3 base = place(Foothold.ID, "base");
        return base == null ? Vec3.atBottomCenterOf(level.getRespawnData().pos()) : base;
    }

    /** From the middle of the citadel, whose front looks along +z. */
    private Vec3 world(double x, double y, double z) {
        return place("citadel").add(Raise.way(new Vec3(x, y, z), count("turned")));
    }

    private Vec3 front() {
        return Raise.way(new Vec3(0.0, 0.0, 1.0), count("turned"));
    }

    // ------------------------------------------------------------------ what Humble Corner has built there

    private static Road lays;

    private static Road of(ServerLevel over, Chapter of) {
        if (lays == null || lays.level != over || lays.saga != of.saga) {
            lays = new Road(over, of.saga, of.saga.own(ID));
        }
        return lays;
    }

    /** High on the citadel, for a scene of the mission before: has it be there. Null while it is built. */
    static Scout.Stand high(ServerLevel over, Chapter of) {
        Road r = of(over, of);
        return r.builds() ? new Scout.Stand(r.world(0.0, 30.0, 6.0), yaw(Vec3.ZERO, r.front())) : null;
    }

    /** Before its gate, and whether somebody has gone through that; for the mission after. */
    static Vec3 gate(ServerLevel over, Chapter of) {
        Road r = of(over, of);
        return r.builds() ? r.world(0.0, 0.0, 42.0) : null;
    }

    /** Behind that gate, where the way down begins. */
    static Vec3 inside(ServerLevel over, Chapter of) {
        return of(over, of).world(0.0, 0.0, 27.0);
    }

    static boolean through(ServerLevel over, Chapter of, Vec3 at) {
        Road r = of(over, of);
        if (r.place("citadel") == null) {
            return false;
        }
        Vec3 in = Raise.way(at.subtract(r.place("citadel")), -r.count("turned"));
        return Citadel.through(in.x, in.y, in.z);
    }

    /** Opens its gate, or shuts it. */
    static void opens(ServerLevel over, Chapter of, boolean open) {
        Road r = of(over, of);
        if (r.builds()) {
            r.door(open);
        }
    }

    private boolean builds() {
        if (flag("made_citadel")) {
            return true;
        }
        Vec3 base = base(), village = place(Broken.ID, "village");
        float away = village == null ? 0.0f : yaw(village, base);
        int tries = count("tries");
        Vec3 found = find("citadel", base, away + tries * 47.0f, tries == 0 ? 80.0f : 25.0f, 620, 900, 62);
        if (found == null || !keeps(found, 7)) {
            return false;
        }
        if (raise == null && tries < 7 && Site.made(level, found, 72, 6)) {
            dev.halo3mc.Halo3Mod.LOGGER.info("Two Scarabs: somebody has built at {}, so it stands somewhere else", found);
            count("tries", tries + 1);
            forgets("citadel");
            return false;
        }
        if (raise == null) {
            Vec3 to = base.subtract(found).normalize();
            int best = 0;
            for (int t = 1; t < 4; t++) {
                best = Raise.way(new Vec3(0, 0, 1), t).dot(to) > Raise.way(new Vec3(0, 0, 1), best).dot(to) ? t : best;
            }
            count("turned", best);
            raise = new Raise(level, BlockPos.containing(found), best, new BlockPos(-Citadel.WIDE, -Citadel.DEEP, -Citadel.WIDE), new BlockPos(Citadel.WIDE, Citadel.HIGH, Citadel.FRONT), Citadel::at);
        }
        if (!raise.done()) {
            return false;
        }
        raise = null;
        flag("made_citadel", true);
        HaloProp.set(level, RING, world(0.0, 31.0, 0.0), new Quaternionf(), -1);
        door(false);
        dev.halo3mc.Halo3Mod.LOGGER.info("Two Scarabs: the citadel is at {}", found);
        return true;
    }

    private void door(boolean open) {
        Vec3 at = world(0.0, 0.0, Citadel.DOOR - 0.5);
        if (!level.isPositionEntityTicking(BlockPos.containing(at))) {
            return;
        }
        List<HaloProp> all = level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(at, 4.0, 4.0, 4.0), e -> e.entityTags().contains(GATE));
        HaloProp door = all.isEmpty() ? HaloProp.set(level, GRAND, at, new Quaternionf().rotationY((float) Math.toRadians(-count("turned") * 90.0)), -1) : all.getFirst();
        door.addTag(GATE);
        door.alone(false);
        door.move(open ? 1.0f : 0.0f);
    }

    /** The road from his base to the gate. @return whether one can drive on it */
    private boolean paves() {
        if (lane == null) {
            Vec3 base = base(), far = world(0.0, 0.0, 190.0), to = far.subtract(base).multiply(1, 0, 1).normalize(), from = base.add(to.scale(46.0));
            lane = new Lane(level, List.of(new Vec3(from.x, Scout.high(level, from.x, from.z), from.z), far, world(0.0, 0.0, 64.0)));
            laid = flag("made_lane");
        }
        if (!lane.knows()) {
            return false;
        }
        if (!laid && lane.done()) {
            laid = true;
            flag("made_lane", true);
        }
        return laid;
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        boolean ready = builds() && paves();
        Vec3 base = base();
        if (step() > TABLE && !ready) {
            goal("Get ready");
            return true;
        }
        if (step() > TABLE && step() < DOOR) {
            company(all.getFirst());
        }
        switch (step()) {
            case TABLE -> {
                goal("Talk to Commander Adeyemi at the base");
                HaloMobEntity her = Commander.stands(this, base);
                HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> ground(base.x + 4.0, base.z - 3.0));
                if (he != null) {
                    he.setPermanentlyInvulnerable(true);
                    if (!he.holdsPost()) {
                        he.hold(he.position());
                    }
                }
                HaloMobEntity dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> ground(base.x - 6.0, base.z - 4.0));
                if (dunn != null) {
                    dunn.setPermanentlyInvulnerable(true);
                    if (!dunn.holdsPost()) {
                        dunn.hold(dunn.position());
                    }
                    if (!said("m09_switch") && quiet() && near(dunn.position(), 6.0) != null && since > count("dunn_spoke") + 25 * SECOND) {
                        count("dunn_spoke", since);
                        saysNext("m08_dunn"); // since she is gone
                    }
                }
                mark(her != null ? her.position().add(0.0, 2.4, 0.0) : base.add(0.0, 5.0, 0.0), her != null ? "Adeyemi" : "Base");
                if (her != null && near(her.position(), 60.0) != null) {
                    HaloMobEntity c = corner(her.position().add(1.8, 2.0, 1.4));
                    if (c != null) {
                        glides(c, her.position().add(1.8, 2.0, 1.4));
                    }
                }
                if (near(her != null ? her.position() : base, her != null ? 7.0 : 16.0) != null || said("m09_switch")) {
                    if (says("m09_switch")) {
                        goal("Get ready. Everything that drives is on its way");
                        if (ready) {
                            gone("corner");
                            gone("dunn"); // he drives one of them
                            cars();
                            step(DRIVE);
                        }
                    }
                }
            }
            case DRIVE -> drives();
            case FIELD -> field();
            case THINKS -> {
                goal("Get to the gate");
                for (HaloScarab s : List.copyOf(Scarabs.in(level))) {
                    if (since > 3 * SECOND && s.position().subtract(world(24.0, 0.0, 120.0)).horizontalDistance() < 75.0) {
                        s.discard(); // what is left of them would lie in the picture
                    }
                }
                Scout.Stand stand = since < 4 * SECOND ? null : even("hillside", 24.0, 120.0);
                if (stand != null && !flag("made_hole")) {
                    flag("made_hole", true);
                    hole(stand);
                }
                if (stand != null && since > 5 * SECOND && plays("thinks", stand, "m09_thinks")) {
                    step(GROUND);
                }
            }
            case GROUND -> {
                goal("Hold the ground before the gate");
                Vec3 at = world(0.0, 0.0, 90.0);
                mark(at.add(0.0, 4.0, 0.0), "Hold");
                helps();
                if (waves(FLOOD, at, 170.0, 3, 5, n -> comes(at, n)) && quiet()) {
                    step(DOOR);
                }
            }
            default -> {
                goal("Get to the gate");
                mark(world(0.0, 6.0, 41.0), "Gate");
                if (near(world(0.0, 0.0, 52.0), 34.0) == null && !flag("saw_gates")) {
                    return true;
                }
                door(true);
                return !plays("gates", new Scout.Stand(world(0.0, 0.0, 49.0), yaw(front(), Vec3.ZERO)), "m09_door");
            }
        }
        return true;
    }

    /** A way in that nobody has built: crooked, and it comes out of the ground. */
    private void hole(Scout.Stand stand) {
        Vec3 side = stand.in(1.0, 0.0).subtract(stand.in(0.0, 0.0));
        var portal = net.minecraft.world.level.block.Blocks.NETHER_PORTAL.defaultBlockState().setValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS,
                Math.abs(side.x) > Math.abs(side.z) ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
        for (int x = -4; x <= 4; x++) {
            Vec3 at = stand.in(x, -14.0);
            for (int y = -1; y <= 8; y++) {
                boolean rim = Math.abs(x) == 4 || y < 0 || y == 8;
                var block = rim ? (Math.floorMod(x * 7 + y * 3, 5) == 0 ? net.minecraft.world.level.block.Blocks.CRYING_OBSIDIAN : net.minecraft.world.level.block.Blocks.OBSIDIAN).defaultBlockState() : portal;
                level.setBlock(BlockPos.containing(at.x, stand.at().y + y, at.z), block, 2 | 16 | 32);
            }
            for (int out = 1; out < 9; out++) {
                Vec3 before = stand.in(x, -14.0 + out);
                for (int y = 0; y < 9; y++) {
                    level.setBlock(BlockPos.containing(before.x, stand.at().y + y, before.z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
                }
            }
        }
    }

    /** A place for a scene on ground that has been evened out for it. */
    private Scout.Stand even(String name, double x, double z) {
        if (place(name) == null) {
            Vec3 at = world(x, 0.0, z), g = ground(at.x, at.z);
            if (g == null) {
                return null;
            }
            place(name, g);
        }
        if (!evens(name, 8.0, 7.0)) {
            return null;
        }
        Vec3 at = place(name), floor = ground(at.x, at.z);
        return floor == null ? null : new Scout.Stand(floor, yaw(Vec3.ZERO, Raise.way(new Vec3(1.0, 0.0, 0.0), count("turned"))));
    }

    /** What stands at the beginning of the road. */
    private void cars() {
        Vec3 way = lane.way(0);
        float yaw = yaw(Vec3.ZERO, way);
        String[] kinds = {"warthog", "scorpion", "gauss_hog", "warthog", "mongoose", "warthog"};
        int many = Math.min(kinds.length, 2 + all.size());
        for (int i = 0; i < many; i++) {
            Vec3 at = lane.spot(6.0 + i * 9.0);
            Dropships.machine(level, kinds[i], at.add(-way.z * (i % 2 == 0 ? 2.0 : -2.0), 0.6, way.x * (i % 2 == 0 ? 2.0 : -2.0)), yaw);
        }
    }

    private HaloMobEntity company(ServerPlayer with) {
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> behind(with, 14.0));
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
            if (!he.joined() || he.distanceTo(with) > 140.0) {
                he.join(with);
            }
        }
        return he;
    }

    // ------------------------------------------------------------------ along the road

    private void drives() {
        goal("Follow the road to the citadel");
        says("m09_goal");
        double long_ = lane.length(), far = 0.0;
        for (ServerPlayer p : all) {
            double a = lane.along(p.position());
            if (lane.spot(a).subtract(p.position()).horizontalDistance() < 90.0) {
                far = Math.max(far, a);
            }
        }
        mark(far < long_ * 0.5 && near(place("citadel"), 260.0) == null ? lane.spot(Math.min(long_ - 1, far + 130.0)).add(0.0, 5.0, 0.0) : world(0.0, 34.0, 0.0), "Citadel");
        double share = far / long_;
        for (int i = 1; i <= 3; i++) {
            if (share > 0.22 * i && count("woken") < i) {
                count("woken", i);
                place("woke", lane.spot(long_ * 0.22 * i));
            }
        }
        // The first ones have not heard it yet.
        camp("camp_a", 0.2, share, at -> {
            guard(FOES, at, 8.0, "brute_major", "brute", "brute", "grunt_major", "grunt", "grunt", "jackal").forEach(m -> m.hold(m.position()));
            ship(FOES, "phantom", Team.COVENANT, at, yaw(Vec3.ZERO, lane.way(long_ * 0.2)) + 20.0, 60.0, "choppers");
        });
        if (share > 0.27) {
            says("m09_speech");
        }
        camp("camp_b", 0.46, share, at -> yields(at, 5));
        List<HaloMobEntity> turned = left(TURNED);
        if (said("m09_speech") && quiet() && !turned.isEmpty() && near(turned.getFirst().position(), 32.0) != null) {
            for (HaloMobEntity m : turned) {
                lays(m);
            }
            says("m09_room");
        }
        if (share > 0.54 && said("m09_room")) {
            says("m09_spoke");
        }
        // Those who have, fight for themselves; against the same thing.
        camp("camp_c", 0.68, share, at -> {
            for (HaloMobEntity m : comes("sides", at, 7.0, "brute_major", "brute", "brute", "brute_bodyguard", "brute")) {
                m.befriend();
                m.hold(m.position());
            }
            Vec3 from = at.add(lane.way(long_ * 0.68).scale(20.0)).add(new Vec3(-lane.way(0).z, 0.0, lane.way(0).x).scale(26.0));
            comes(FLOOD, from, 9.0, "flood_combat_human", "flood_combat_human", "flood_combat_elite", "flood_infection", "flood_infection", "flood_infection", "flood_combat_human", "flood_carrier").forEach(m -> m.order(at));
        });
        List<HaloMobEntity> sides = left("sides");
        if (!sides.isEmpty() && left(FLOOD).size() < 3 && near(sides.getFirst().position(), 12.0) != null && quiet()) {
            if (count("next_m09_brutes") < 1) {
                saysNext("m09_brutes");
            } else if (says("m09_home")) {
                saysNext("m09_brutes");
            }
        }
        if (near(world(0.0, 0.0, 110.0), 165.0) != null) {
            leaves(FOES);
            step(FIELD);
        }
    }

    private void camp(String name, double share, double now, java.util.function.Consumer<Vec3> who) {
        double long_ = lane.length();
        if (flag("made_" + name) || (share - now) * long_ > 120.0) {
            return;
        }
        Vec3 on = lane.spot(long_ * share), way = lane.way(long_ * share), at = ground(on.x - way.z * 9.0, on.z + way.x * 9.0);
        if (at == null || !level.isPositionEntityTicking(BlockPos.containing(at))) {
            return;
        }
        flag("made_" + name, true);
        if (now < share + 0.08) {
            who.accept(at);
        }
    }

    /** They stand by the road and wait for who comes. */
    private void yields(Vec3 at, int many) {
        for (HaloMobEntity m : comes(TURNED, at, 5.0, java.util.stream.Stream.of("brute_captain", "brute", "brute", "brute_major", "brute").limit(many).toArray(String[]::new))) {
            m.befriend();
            m.removeFreeWill();
            m.setPermanentlyInvulnerable(true);
            m.turnTo(yaw(m.position(), lane.spot(lane.along(m.position()) - 20.0)));
        }
    }

    private void lays(HaloMobEntity m) {
        if (m.entityTags().contains("halo3mc.laid")) {
            return;
        }
        m.addTag("halo3mc.laid");
        m.wield("");
        Vec3 at = m.position().add(Vec3.directionFromRotation(0.0f, m.getYRot()).scale(1.1));
        ItemStack gun = HaloGroundWeaponEntity.freshStack(level.getRandom().nextInt(4) == 0 ? "brute_shot" : "spiker");
        if (!gun.isEmpty()) {
            level.addFreshEntity(HaloGroundWeaponEntity.create(level, at.x, at.y + 0.1, at.z, gun, HaloGroundWeaponEntity.MODE_LOOT, null, level.getRandom().nextFloat() * 360.0f));
        }
    }

    // ------------------------------------------------------------------ both of them

    private HaloScarab scarab(String name) {
        String id = kept.getStringOr(name, "");
        return !id.isEmpty() && level.getEntity(UUID.fromString(id)) instanceof HaloScarab s ? s : null;
    }

    private void field() {
        goal("Bring down both Scarabs");
        if (!flag("put_scarabs")) {
            if (!keeps(world(0.0, 0.0, 110.0), 5)) {
                return;
            }
            flag("put_scarabs", true);
            for (int i = 0; i < 2; i++) {
                Vec3 at = world(i == 0 ? -40.0 : 40.0, 0.0, 104.0);
                HaloScarab s = Scarabs.stand(level, at.x, at.z, yaw(Vec3.ZERO, front()));
                if (s != null) {
                    s.mans();
                    s.wars(i == 0);
                    kept.putString("scarab_" + i, s.getStringUUID());
                }
            }
            arms();
            saga.setDirty();
            return;
        }
        says("m09_scarabs");
        helps();
        int standing = 0;
        for (int i = 0; i < 2; i++) {
            HaloScarab s = scarab("scarab_" + i);
            if (flag("down_" + i)) {
                continue;
            }
            if (s != null && !s.wrecked() && !s.isRemoved() && !s.taken()) {
                standing++;
                if (s.stage() == HaloScarab.Stage.DYING) {
                    count("seen_" + i, 1);
                }
                Marks.Mark m = Marks.Mark.at("scarab" + i, s.marker("fx_engine_core").add(0.0, 4.0, 0.0), Marks.Icon.TARGET, Marks.Tone.ENEMY, "Scarab");
                also(m);
            } else if (s != null) {
                flag("down_" + i, true);
            } else if (since > 15 * SECOND && level.isPositionEntityTicking(BlockPos.containing(world(0.0, 0.0, 104.0)))) {
                flag("down_" + i, count("seen_" + i) > 0); // it has gone to pieces while nobody looked
                if (!flag("down_" + i)) {
                    flag("put_scarabs", false); // it never came
                }
            }
        }
        if (flag("down_0") || flag("down_1")) {
            for (int i = 0; i < 2; i++) {
                HaloScarab s = scarab("scarab_" + i);
                if (s != null && !s.wrecked() && !s.wars()) {
                    s.wars(true); // the battle goes on about the other one
                }
            }
            if (!(flag("down_0") && flag("down_1"))) {
                shouts("m09_one");
            }
        }
        if (flag("down_0") && flag("down_1") && standing == 0) {
            step(THINKS);
        }
    }

    /** Where the road comes out, with what one needs for it. */
    private void arms() {
        String[] guns = {"rocket_launcher", "spartan_laser", "rocket_launcher", "missile_pod", "battle_rifle", "sniper_rifle"};
        for (int i = 0; i < guns.length; i++) {
            Vec3 at = world(-4.0 + i * 1.6, 0.0, 176.0), g = ground(at.x, at.z);
            ItemStack stack = HaloGroundWeaponEntity.freshStack(guns[i]);
            if (g != null && !stack.isEmpty()) {
                level.addFreshEntity(HaloGroundWeaponEntity.create(level, g.x, g.y + 0.1, g.z, stack, HaloGroundWeaponEntity.MODE_LOOT, null, i * 30.0f));
            }
        }
        ship(ALLIES, "pelican", Team.UNSC, world(0.0, 0.0, 180.0), yaw(Vec3.ZERO, front()) + 12.0, 14.0, "scorpion");
        ship(ALLIES, "pelican", Team.UNSC, world(0.0, 0.0, 180.0), yaw(Vec3.ZERO, front()) - 40.0, 26.0, "hornet");
    }

    /** More of the Commander's, as long as it takes. */
    private void helps() {
        if (since % (70 * SECOND) == 40 * SECOND && left(ALLIES).size() < 8) {
            ship(ALLIES, "pelican", Team.UNSC, world(0.0, 0.0, 150.0), yaw(Vec3.ZERO, front()) + level.getRandom().nextInt(80) - 40.0, 20.0, step() == GROUND ? "marines" : count("help") % 2 == 0 ? "odst" : "warthog");
            count("help", count("help") + 1);
        }
    }

    /** Out of the hill, and now it goes around. */
    private boolean comes(Vec3 at, int wave) {
        Vec3 side = Raise.way(new Vec3(1.0, 0.0, 0.0), count("turned"));
        List<String> who = new ArrayList<>(List.of("flood_combat_human", "flood_combat_human", "flood_combat_elite", "flood_infection", "flood_infection", "flood_infection"));
        who.addAll(wave == 0 ? List.of("flood_combat_human", "flood_carrier") : wave == 1 ? List.of("flood_combat_brute", "flood_combat_brute", "flood_pure_stalker") : List.of("flood_pure_tank", "flood_combat_brute", "flood_pure_ranged", "flood_combat_elite"));
        String[] kinds = who.toArray(String[]::new);
        boolean any = false;
        for (int s : new int[] {-1, 1}) {
            List<HaloMobEntity> some = comes(FLOOD, at.add(side.scale(s * 62.0)), 12.0, kinds);
            some.forEach(m -> m.order(at));
            any |= !some.isEmpty();
        }
        return any;
    }
}
