package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps;
import dev.halo3mc.frontier.Frontier;
import dev.halo3mc.frontier.Kind;
import dev.halo3mc.frontier.Site;
import dev.halo3mc.mark.Marks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Mission 4, Broken Static, up to the graves: a hill with a tower of the Covenant that drowns every voice, Brutes who do not want to hold it but to carry off
 * whoever comes, and what can be heard when it is quiet.
 */
final class Broken extends Chapter {
    static final String ID = "gorvane_relay";
    private static final int TABLE = 0, BELOW = 1, HILL = 2, PULL = 3, QUIET = 4, GRAVES = 5;
    private static final int SECOND = 20;
    private static final String CAMP = "tower_2", HULK = "phantom_2", CORE = "map:objects/gear/covenant/military/battery/battery", MAST = "map:objects/gear/covenant/military/antennae_comm/antennae_comm";
    private static final String CARBINE = "map:objects/weapons/rifle/covenant_carbine/covenant_carbine";
    private static final String SQUAD = "squad", SLOPE = "slope";
    /** Who was thrown over a shoulder and has not been seen to be free again. */
    private final List<HaloMobEntity> lost = new ArrayList<>();
    private int nextSnatch;

    Broken(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Camps.get(CAMP) != null && Camps.get(HULK) != null;
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Broken Static";
    }

    @Override
    Vec3 wakes() {
        Vec3 foot = place("foot");
        return step() < HILL || foot == null ? place(Foothold.ID, "base") : foot;
    }

    @Override
    boolean fights() {
        return step() == HILL || step() == PULL;
    }

    @Override
    boolean chats() {
        return step() >= GRAVES && quiet();
    }

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        Vec3 base = place(Foothold.ID, "base");
        if (base == null) {
            base = Vec3.atCenterOf(level.getRespawnData().pos());
        }
        boolean ready = seeks(base);
        Vec3 hill = place("hill"), foot = place("foot");
        if (!flag("dunn")) {
            flag("dunn", true);
            gone("dunn"); // they have carried him off
            gone("vance");
        }
        switch (step()) {
            case TABLE -> {
                goal("Talk to Commander Adeyemi at the base");
                Commander.stands(this, base);
                HaloMobEntity her = person("adeyemi");
                if (her != null) {
                    mark(her, 0.6f, "Adeyemi");
                } else {
                    mark(base.add(0.0, 5.0, 0.0), "Base");
                }
                if (near(her != null ? her.position() : base, her != null ? 7.0 : 16.0) != null || said("m04_goal")) {
                    if (says("m04_goal") && ready) {
                        step(BELOW);
                    }
                }
            }
            case BELOW -> {
                goal("Meet Sergeant Vance below the jamming tower");
                HaloMobEntity vance = squad(hill, foot);
                if (near(foot, 230.0) != null) {
                    sets(hill, foot);
                }
                if (vance == null) {
                    mark(foot.add(0.0, 4.0, 0.0), "Vance");
                    return true;
                }
                mark(vance, 0.6f, "Vance");
                if ((near(vance.position(), 11.0) != null || said("m04_vance")) && says("m04_vance")) {
                    step(HILL);
                }
            }
            case HILL -> {
                goal("Take the hill");
                says("m04_hill");
                squad(hill, foot);
                carries(hill, foot);
                mark(hill.add(0.0, 15.0, 0.0), "Jammer");
                HaloProp core = core(hill);
                if (core != null && near(core.position(), 15.0) != null && near(core.position(), 15.0).getY() > hill.y - 6.0) {
                    step(PULL);
                }
            }
            case PULL -> {
                goal("Ride the tower's lift up, and pull out its glowing core");
                says("m04_pull");
                squad(hill, foot);
                carries(hill, foot);
                HaloProp core = core(hill);
                if (core == null) {
                    if (since > 3 * SECOND && level.isPositionEntityTicking(BlockPos.containing(hill))) {
                        out(hill); // somebody has shot it to pieces, which is as good
                    }
                    return true;
                }
                if (!core.use().equals("core")) {
                    core.use("core");
                }
                mark(core, 1.2f, "Core");
            }
            case QUIET -> {
                squad(hill, foot);
                carries(hill, foot);
                if (!says("m04_tapping")) {
                    goal("Listen");
                    return true;
                }
                if (!lost.isEmpty()) {
                    goal("Free the Marines they have taken");
                    return true;
                }
                step(GRAVES);
            }
            default -> {
                return graves(hill);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ where it is

    private boolean seeks(Vec3 base) {
        Vec3 tower = place(Builder.ID, "tower");
        // Off to the side of the way there, so that it is country he does not know.
        float on = tower == null ? 0.0f : yaw(base, tower) + (level.getSeed() % 2 == 0 ? 95.0f : -95.0f);
        Vec3 hill = hill("hill", base, on, 75.0f, 480, 860, 15);
        if (hill == null) {
            return false;
        }
        if (place("foot") == null) {
            Vec3 way = base.subtract(hill).multiply(1, 0, 1).normalize(), at = hill.add(way.scale(92.0));
            place("foot", new Vec3(at.x, Scout.high(level, at.x, at.z), at.z));
        }
        if (!flag("village")) {
            flag("village", true);
            Gate.seeks(level, this, base, hill);
        }
        Vec3 village = place("village");
        if (village == null) {
            village = find("village", hill, yaw(base, hill), 120.0f, 420, 640, 56);
            if (village == null) {
                return false;
            }
        }
        // Their ship came down some way before it.
        double far = Math.clamp(village.subtract(hill).horizontalDistance() - 170.0, 120.0, 900.0);
        return find("ship", hill, yaw(hill, village), 12.0f, (int) far, (int) far + 50, 20) != null;
    }

    /** What stands on the hill, and who waits on the way up. */
    private void sets(Vec3 hill, Vec3 foot) {
        if (flag("made_hill") || !keeps(hill, 4) || !evens("hill", 17.0, 17.0)) {
            return;
        }
        flag("made_hill", true);
        Site s = Frontier.of(level).place(level, Kind.LOOKOUT, CAMP, Math.floorMod(Math.round(yaw(hill, foot) / 90.0f), 4), BlockPos.containing(hill));
        s.tells(true);
        Vec3 way = foot.subtract(hill).multiply(1, 0, 1).normalize(), aside = new Vec3(-way.z, 0.0, way.x);
        guard(SLOPE, hill.add(way.scale(50.0)).add(aside.scale(9.0)), 7.0, "brute", "grunt", "grunt", "jackal");
        guard(SLOPE, hill.add(way.scale(28.0)).add(aside.scale(-8.0)), 8.0, "brute_major", "brute", "grunt_major", "grunt", "grunt");
        for (HaloMobEntity m : left(SLOPE)) {
            m.hold(m.position());
        }
    }

    private HaloProp prop(Vec3 near, double reach, String end) {
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(near, reach * 2, 80.0, reach * 2), e -> e.what().endsWith(end))) {
            return p;
        }
        return null;
    }

    /** What glows in the tower's head; it is put there as soon as the tower stands. */
    private HaloProp core(Vec3 hill) {
        HaloProp pod = prop(hill, 24.0, "/cov_watchtower_pod");
        if (pod == null) {
            return null;
        }
        if (!flag("made_core")) {
            flag("made_core", true);
            Quaternionf turn = new Quaternionf(pod.turn());
            org.joml.Vector3f in = turn.transform(new org.joml.Vector3f(-2.4f, 0.5f, 0.0f));
            HaloProp core = HaloProp.set(level, CORE, pod.position().add(in.x, in.y, in.z), turn, -1);
            core.use("core");
            // So many masts that one sees from afar what it is for.
            for (int i = 0; i < 3; i++) {
                double a = i * Math.PI * 2.0 / 3.0 + 0.5;
                Vec3 at = ground(pod.getX() + Math.cos(a) * 8.5, pod.getZ() + Math.sin(a) * 8.5);
                if (at != null) {
                    HaloProp.set(level, MAST, at, new Quaternionf().rotationY((float) a), -1);
                }
            }
        }
        return prop(pod.position(), 5.0, "/battery/battery");
    }

    // ------------------------------------------------------------------ the Marines

    /** Vance, Ruiz and three more wait below the hill, and go up with him. @return Vance, if he is here */
    private HaloMobEntity squad(Vec3 hill, Vec3 foot) {
        ServerPlayer close = near(foot, 190.0) != null ? near(foot, 190.0) : near(hill, 190.0);
        if (close == null) {
            return null;
        }
        Vec3 from = step() <= BELOW ? foot : null;
        HaloMobEntity vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> from != null ? ground(from.x, from.z) : behind(close, 24.0));
        HaloMobEntity ruiz = person("ruiz", "marine", "assault_rifle", "Cpl. Ruiz", () -> from != null ? ground(from.x + 3.0, from.z + 1.5) : behind(close, 26.0));
        if (vance == null || ruiz == null) {
            return vance;
        }
        if (!flag("made_squad")) {
            flag("made_squad", true);
            comes(SQUAD, foot, 6.0, "marine", "marine", "marine").get(0).wield("sniper_rifle");
            left(SQUAD).forEach(m -> m.hold(m.position()));
            vance.hold(vance.position());
            ruiz.hold(ruiz.position());
        }
        vance.setPermanentlyInvulnerable(true);
        ruiz.setPermanentlyInvulnerable(true);
        List<HaloMobEntity> all = new ArrayList<>(left(SQUAD));
        all.add(vance);
        all.add(ruiz);
        for (HaloMobEntity m : all) {
            if (step() >= GRAVES) {
                if (!m.holdsPost()) {
                    m.hold(hill); // somebody has to stay there, or they come back
                }
            } else if (step() >= HILL && !m.taken() && !m.joined()) {
                m.join(close);
            }
        }
        return vance;
    }

    /** They are not there for the hill. Every now and then one of them makes for a Marine, and off with him. */
    private void carries(Vec3 hill, Vec3 foot) {
        List<HaloMobEntity> brutes = level.getEntitiesOfClass(HaloMobEntity.class, AABB.ofSize(hill, 260.0, 120.0, 260.0), m -> m.isAlive() && m.faction().id().startsWith("brute") && m.team() == Team.COVENANT);
        boolean any = false;
        for (HaloMobEntity m : brutes) {
            if (m.snatch() == null) {
                continue;
            }
            any = true;
            HaloMobEntity whom = m.snatch().whom();
            if (m.snatch().has()) {
                shouts("m04_prisoners");
                if (!lost.contains(whom)) {
                    lost.add(whom);
                }
            }
        }
        for (HaloMobEntity whom : List.copyOf(lost)) {
            if (whom.taken()) {
                also(Marks.Mark.on("lost" + whom.getId(), whom, "", 0.8f, Marks.Icon.PLACE, Marks.Tone.STORY, "Free him"));
                continue;
            }
            lost.remove(whom);
            if (!whom.isAlive()) {
                continue;
            }
            if (whom == person("ruiz") && !said("m04_saved")) {
                shouts("m04_saved");
            } else if (whom == person("vance") && !said("m04_saved_vance")) {
                shouts("m04_saved_vance");
            } else {
                whom.brain().speech.cry("thnk_plr_mc", "thnk");
            }
            nextSnatch = since + 9 * SECOND;
        }
        if (any || step() > PULL || since < nextSnatch || since % 10 != 0) {
            return;
        }
        HaloMobEntity whom = !said("m04_saved") ? person("ruiz") : !said("m04_saved_vance") ? person("vance") : left(SQUAD).stream().findAny().orElse(null);
        if (whom == null || whom.taken() || near(whom.position(), 45.0) == null) {
            return;
        }
        HaloMobEntity by = null;
        double far = 30.0;
        for (HaloMobEntity m : brutes) {
            double d = m.distanceTo(whom);
            if (d < far && m.brain().status() != dev.halo3mc.mind.Brain.Status.IDLE) {
                far = d;
                by = m;
            }
        }
        if (by != null) {
            Vec3 back = hill.subtract(foot).multiply(1, 0, 1).normalize(), to = ground(hill.x + back.x * 42.0, hill.z + back.z * 42.0);
            by.snatches(whom, to == null ? hill : to);
            nextSnatch = since + 14 * SECOND;
        }
    }

    // ------------------------------------------------------------------ quiet

    @Override
    void uses(ServerPlayer p, HaloProp what) {
        if (step() == PULL && what.use().equals("core")) {
            Vec3 at = what.position();
            what.use("");
            what.discard();
            Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, at.add(0.0, 0.8, 0.0), new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
            out(place("hill"));
        }
    }

    /** No light in it any more, and no lift. */
    private void out(Vec3 hill) {
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(hill, 50.0, 80.0, 50.0), e -> e.what().endsWith("/antennae_comm"))) {
            Shots.of(level).show("fx/scenery_fx/destruction/emp_drain_small/emp_drain_small", null, p.position().add(0.0, 4.0, 0.0), new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
        }
        shouts("m04_tapping");
        step(QUIET);
    }

    /** Their ship, and five graves somebody has dug by it. @return false when they have been found */
    private boolean graves(Vec3 hill) {
        Vec3 ship = place("ship");
        squad(hill, place("foot"));
        goal("Follow the Arbiter's signal");
        mark(ship.add(0.0, 6.0, 0.0), "Signal");
        if (near(hill, 45.0) == null) {
            says("m04_quiet");
        }
        if (near(ship, 210.0) != null && !flag("made_ship")) {
            if (!keeps(ship, 4) || !evens("ship", 9.0, 16.0)) {
                return true;
            }
            flag("made_ship", true);
            Site s = Frontier.of(level).place(level, Kind.HULK, HULK, 0, BlockPos.containing(ship));
            s.tells(true);
            s.holder = null;
            digs(ship);
        }
        if (!flag("made_ship") || near(ship, 24.0) == null && !said("m04_graves")) {
            return true;
        }
        if (!says("m04_graves")) {
            return true;
        }
        Site s = Frontier.of(level).nearest(ship, 24.0, x -> x.kind == Kind.HULK);
        if (s != null) {
            s.tells(false);
        }
        return false;
    }

    /** Five in a row, each with the gun of whoever lies there. */
    private void digs(Vec3 ship) {
        Vec3 village = place("village"), way = (village == null ? new Vec3(0.0, 0.0, 1.0) : village.subtract(ship)).multiply(1, 0, 1).normalize();
        boolean alongX = Math.abs(way.x) > Math.abs(way.z);
        int sx = way.x < 0.0 ? -1 : 1, sz = way.z < 0.0 ? -1 : 1;
        for (int i = 0; i < 5; i++) {
            double x = Math.floor(ship.x + way.x * 21.0) + (alongX ? 0 : (i - 2) * 3), z = Math.floor(ship.z + way.z * 21.0) + (alongX ? (i - 2) * 3 : 0);
            Vec3 head = ground(x + 0.5, z + 0.5);
            if (head == null) {
                continue;
            }
            int y = (int) head.y;
            for (int k = 0; k < 3; k++) {
                BlockPos at = BlockPos.containing(x + (alongX ? k * sx : 0), y, z + (alongX ? 0 : k * sz));
                level.setBlock(at.below(), (k == 1 ? Blocks.COARSE_DIRT : Blocks.ROOTED_DIRT).defaultBlockState(), 2);
                level.setBlock(at, Blocks.COBBLESTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), 2);
                if (k > 0) {
                    level.setBlock(at, (k == 1 ? Blocks.AIR : i % 2 == 0 ? Blocks.POPPY : Blocks.OXEYE_DAISY).defaultBlockState(), 2);
                    if (k == 2) {
                        level.setBlock(at.below(), Blocks.PODZOL.defaultBlockState(), 2);
                    }
                }
                level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), 2);
            }
            // Stuck into the stone, muzzle down.
            HaloProp.set(level, CARBINE, new Vec3(x + 0.5, y + 1.55, z + 0.5), new Quaternionf().rotationY((float) (alongX ? 0.0 : Math.PI / 2.0)).rotateZ((float) (-Math.PI / 2.0 + 0.12 * (i - 2))), -1);
        }
        level.setBlock(BlockPos.containing(ship.x + way.x * 24.0, ground(ship.x + way.x * 24.0, ship.z + way.z * 24.0).y, ship.z + way.z * 24.0), Blocks.LANTERN.defaultBlockState(), 3);
    }
}
