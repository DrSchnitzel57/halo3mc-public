package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Camps;
import dev.halo3mc.frontier.Frontier;
import dev.halo3mc.frontier.Kind;
import dev.halo3mc.frontier.Site;
import dev.halo3mc.mark.Marks;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Mission 2, First Foothold: the Brutes hold the one good place to land. Two Marines sit behind their Pelican on the way; the big gun goes, then the
 * captain, then his beacon; and then the place has to be kept until the ships can come down.
 */
final class Foothold extends Chapter {
    static final String ID = "fob_drop";
    private static final int SEEK = 0, GO = 1, GUN = 2, CAPTAIN = 3, BEACON = 4, WALL = 5, WAVES = 6, HELD = 7, LAND = 8;
    private static final int SECOND = 20, READY = 180 * SECOND, WAVES_IN_ALL = 4;
    private static final String CAMP = "gun_1", CANNON = "objects/levels/shared/bfg/bfg", MAST = "/antennae_comm/antennae_comm", CORE = "fx_plasma_core";
    /** Blocks around the middle in which what somebody builds counts, and how high. */
    private static final int AROUND = 40, UP = 14, DOWN = 4;

    private CompletableFuture<BlockPos> looks;
    private final List<HaloDropship> ships = new ArrayList<>();
    /** Ticks nobody has been near while they came. */
    private int alone;
    /** What stood there before he built anything. */
    private BitSet stood;
    private final BitSet built = new BitSet();
    private int torn;

    Foothold(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    /** Whether the player's files have what it needs. */
    static boolean can() {
        return Camps.get(CAMP) != null && Dropships.ready("phantom") && Dropships.ready("pelican");
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "First Foothold";
    }

    @Override
    Vec3 wakes() {
        Vec3 base = place("base"), crash = place("crash");
        return step() >= WALL ? base : step() >= GUN && said("m02_marines") ? crash : null;
    }

    private Site site() {
        Vec3 base = place("base");
        return base == null ? null : Frontier.of(level).nearest(base, 24.0, s -> s.kind == Kind.BATTERY);
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        Vec3 base = place("base");
        if (step() == SEEK || base == null) {
            seek();
            return true;
        }
        Site s = site();
        if (s == null) {
            return true;
        }
        company(s);
        ServerPlayer here = near(base, 130.0);
        switch (step()) {
            case GO -> {
                goal("Reach the Brutes' landing site");
                mark(base.add(0.0, 10.0, 0.0), "Landing site");
                if (since > 40 && !said("m02_goal")) {
                    says("m02_goal");
                }
                if (here != null && near(base, 90.0) != null && s.held()) {
                    step(GUN);
                }
            }
            case GUN -> {
                goal("Destroy the anti-air gun: shoot its glowing core");
                HaloMobEntity boss = captain(s);
                if (boss != null && here != null) {
                    says("m02_captain");
                }
                says("m02_guns");
                HaloProp gun = cannon(base);
                if (gun == null) {
                    if (s.held() && here != null && level.isPositionEntityTicking(s.middle) && since > 60) {
                        step(CAPTAIN);
                    }
                    mark(base.add(0.0, 10.0, 0.0), "Landing site");
                } else if (gun.regionState("plasmacore").equals("destroyed")) {
                    step(CAPTAIN);
                } else {
                    Vec3 core = gun.spot(CORE);
                    mark(core == null ? gun.position().add(0.0, 18.0, 0.0) : core, "Anti-air gun");
                    fires(gun);
                }
            }
            case CAPTAIN -> {
                goal("Kill the Brute captain");
                HaloMobEntity boss = captain(s);
                if (boss != null) {
                    mark(boss, 0.7f, "Captain");
                } else if (kept.getBooleanOr("captain", false) && here != null && kept.getIntOr("lost_captain", 0) > 20) {
                    step(BEACON);
                } else {
                    mark(base.add(0.0, 10.0, 0.0), "Landing site");
                }
            }
            case BEACON -> {
                goal("Switch off the Brutes' beacon");
                says("m02_talking");
                HaloProp mast = mast(base);
                if (mast == null) {
                    step(WALL); // somebody has blown it up, which is as good
                } else {
                    if (!mast.use().equals("beacon")) {
                        mast.use("beacon");
                    }
                    mark(mast, 1.5f, "Beacon");
                }
            }
            case WALL -> wall(base, here);
            case WAVES -> waves(s, base);
            case HELD -> {
                goal("Meet the Marines");
                boolean any = kept.getIntOr("dirt", 0) + kept.getIntOr("other", 0) > 7;
                mark(base.add(0.0, 5.0, 0.0), "Landing site");
                if (says(any ? "m02_held" : "m02_held_bare") && here != null && since > 60) {
                    step(LAND);
                }
            }
            default -> {
                return lands(s, base);
            }
        }
        return true;
    }

    /** Where it is to be: far enough to be a way, before the ship's open end. */
    private void seek() {
        Wreck wreck = Wreck.of(level.getServer());
        Vec3 from = wreck.there() ? wreck.sill() : Vec3.atCenterOf(level.getRespawnData().pos());
        float yaw = wreck.there() ? wreck.yaw() : 0.0f;
        if (looks == null) {
            looks = Scout.looks(level, from, yaw, 75.0f, 430, 620, 56);
            return;
        }
        if (!looks.isDone()) {
            return;
        }
        BlockPos found = looks.join();
        if (place("base") == null) {
            Vec3 base = Vec3.atBottomCenterOf(found);
            // The gun's core can only be seen from one side: he comes from there.
            double seen = Math.toDegrees(Math.atan2(base.x - from.x, from.z - base.z)) - 50.0;
            Frontier.of(level).place(level, Kind.BATTERY, CAMP, Math.floorMod(Math.round(seen / 90.0), 4), found).tells(true);
            place("base", base);
            // The Pelican did not get all the way, and came down off the straight one.
            Vec3 way = base.subtract(from);
            looks = Scout.looks(level, from, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), 14.0f, (int) (way.horizontalDistance() * 0.45), (int) (way.horizontalDistance() * 0.62), 22);
            return;
        }
        Site crash = Frontier.of(level).place(level, Kind.WRECK, null, level.getRandom().nextInt(4), found);
        crash.tells(true);
        crash.holder = null;
        place("crash", Vec3.atBottomCenterOf(found));
        looks = null;
        step(GO);
        dev.halo3mc.Halo3Mod.LOGGER.info("First Foothold: the landing site is at {}, the Pelican at {}", place("base"), place("crash"));
    }

    // ------------------------------------------------------------------ Vance and Dunn

    /** They wait behind their Pelican, and come along; whoever has gone around them finds them at the base. */
    private void company(Site s) {
        Vec3 crash = place("crash"), base = place("base");
        boolean met = said("m02_marines"), late = step() >= WALL;
        ServerPlayer lead = all.getFirst();
        ServerPlayer close = crash == null ? null : near(crash, 120.0);
        HaloMobEntity vance, dunn;
        if (!met && !late) {
            if (close == null) {
                return;
            }
            vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> beside(crash, lead, 1.5));
            dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> beside(crash, lead, -1.8));
            if (vance != null && dunn != null) {
                for (HaloMobEntity m : List.of(vance, dunn)) {
                    m.setPermanentlyInvulnerable(true);
                    if (m.ordered() == null && !m.joined() && since % 40 == 0) {
                        m.hold(m.position());
                    }
                }
                also(Marks.Mark.on("marines", vance, "", 0.6f, Marks.Icon.PLACE, Marks.Tone.NORMAL, "Marines"));
                if (near(vance.position(), 15.0) != null) {
                    shouts("m02_marines");
                }
            }
            return;
        }
        ServerPlayer with = near(base, 200.0) != null ? near(base, 200.0) : lead;
        vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> behind(with, 26.0));
        dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> behind(with, 28.0));
        for (HaloMobEntity m : new HaloMobEntity[] {vance, dunn}) {
            if (m != null) {
                m.setPermanentlyInvulnerable(true);
                if (!m.joined() || m.distanceTo(with) > 110.0) {
                    m.join(with);
                }
            }
        }
        if (step() < CAPTAIN && met) {
            says("m02_gun");
        }
        if (step() == GO && met && vance != null && dunn != null && quiet() && near(place("base"), 140.0) == null) {
            double walked = with.position().subtract(crash).horizontalDistance();
            if (walked > 70.0 && dunn.distanceTo(with) < 14.0) {
                says("m02_statue");
            }
            if (walked > 150.0 && vance.distanceTo(with) < 14.0) {
                says("m02_asleep");
            }
        }
    }

    /** Behind what lies there, as seen by him. */
    private Vec3 beside(Vec3 crash, ServerPlayer from, double aside) {
        Vec3 away = crash.subtract(from.position()).multiply(1, 0, 1).normalize();
        for (double far = 9.0; far < 20.0; far += 2.0) {
            Vec3 at = ground(crash.x + away.x * far - away.z * aside, crash.z + away.z * far + away.x * aside);
            if (at != null && level.noCollision(new AABB(at.x - 0.5, at.y + 0.1, at.z - 0.5, at.x + 0.5, at.y + 2.1, at.z + 0.5))) {
                return at;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the gun, the captain, the beacon

    private HaloProp prop(Vec3 near, double reach, String end) {
        for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(near, reach * 2, 60.0, reach * 2), e -> e.what().endsWith(end))) {
            return p;
        }
        return null;
    }

    private HaloProp cannon(Vec3 base) {
        return prop(base, 12.0, CANNON);
    }

    private HaloProp mast(Vec3 base) {
        return prop(base, 50.0, MAST);
    }

    /** As Halo has them: it shoots at the sky, so that one sees from afar what it is, and then has to open for a while to cool, which bares its core. */
    private void fires(HaloProp gun) {
        int beat = (int) (level.getGameTime() % 260);
        gun.alone(false);
        gun.frail(2.5f); // Halo gives one rockets for it, or a Warthog
        if (beat == 0) {
            Vec3 at = gun.position().add(0.0, 22.0, 0.0), up = Vec3.directionFromRotation(-58.0f, level.getRandom().nextFloat() * 360.0f);
            Shots.of(level).show("objects/levels/shared/bfg/fx/firing_fx/firing", null, at, up, up);
        } else if (beat == 35 || beat == 225) {
            gun.open(beat == 35);
        }
    }

    /** Who shouts there; he is one of those who came with the place. */
    private HaloMobEntity captain(Site s) {
        if (!s.held() || kept.getBooleanOr("captain", false) && person("captain") == null && near(s.at(), 130.0) != null) {
            kept.putInt("lost_captain", person("captain") == null ? kept.getIntOr("lost_captain", 0) + 1 : 0);
            return person("captain");
        }
        HaloMobEntity boss = person("captain", "brute_captain_major", "brute_shot", "Brute Captain", () -> ground(s.at().x + 9.0, s.at().z + 9.0));
        if (boss != null && !kept.getBooleanOr("captain", false)) {
            kept.putBoolean("captain", true);
            var life = boss.getAttribute(Attributes.MAX_HEALTH);
            life.setBaseValue(life.getBaseValue() * 2.2);
            boss.setHealth(boss.getMaxHealth());
            boss.hold(boss.position());
        }
        return boss;
    }

    @Override
    boolean fights() {
        return step() == WAVES;
    }

    @Override
    void uses(ServerPlayer p, HaloProp what) {
        if (step() == BEACON && what.use().equals("beacon")) {
            what.use("");
            Shots.of(level).heard("sound/device_machines/terminals/activation", what.position());
            shouts("m02_beacon");
            step(WALL);
        } else if (step() == WALL && what.use().equals("begin")) {
            what.use("");
            kept.putInt("ready", READY);
        }
    }

    // ------------------------------------------------------------------ keeping it

    private void wall(Vec3 base, ServerPlayer here) {
        HaloProp mast = mast(base);
        if (!says("m02_beacon")) {
            return;
        }
        says("m02_wall");
        int past = kept.getIntOr("ready", 0);
        if (here != null) {
            kept.putInt("ready", ++past);
        }
        builds(base);
        int left = Math.max(0, (READY - past) / SECOND);
        goal("Dig in before they come. Build walls, or anything else");
        mark(base.add(0.0, 5.0, 0.0), String.format("%d:%02d", left / 60, left % 60));
        if (mast != null && past > 20 * SECOND && !mast.use().equals("begin") && left > 5) {
            mast.use("begin");
        }
        if (past >= READY) {
            if (mast != null) {
                mast.use("");
            }
            step(WAVES);
        }
    }

    /** Counts what somebody has put there, and what of that is gone again. */
    private void builds(Vec3 base) {
        if (since % 40 != 0) {
            return;
        }
        BlockPos m = BlockPos.containing(base);
        int wide = AROUND * 2 + 1, high = UP + DOWN;
        if (!Scout.there(level, m.getX() - AROUND, m.getZ() - AROUND, m.getX() + AROUND, m.getZ() + AROUND)) {
            return;
        }
        boolean first = stood == null;
        BitSet now = new BitSet(wide * wide * high);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < wide * wide * high; i++) {
            at.set(m.getX() + i % wide - AROUND, m.getY() + i / wide / wide - DOWN, m.getZ() + i / wide % wide - AROUND);
            BlockState s = level.getBlockState(at);
            boolean solid = !s.isAir() && !s.canBeReplaced();
            now.set(i, solid);
            if (first || stood.get(i)) {
                continue;
            }
            if (solid && !built.get(i)) {
                built.set(i);
                String what = s.is(BlockTags.SUBSTRATE_OVERWORLD) || s.is(BlockTags.DIRT) ? "dirt" : "other";
                kept.putInt(what, kept.getIntOr(what, 0) + 1);
                saga.setDirty();
            } else if (!solid && built.get(i)) {
                built.clear(i);
                torn += step() == WAVES ? 1 : 0;
            }
        }
        if (first) {
            stood = now;
        }
    }

    private List<UUID> foes() {
        List<UUID> out = new ArrayList<>();
        for (String id : kept.getStringOr("foes", "").split(" ")) {
            if (!id.isEmpty()) {
                out.add(UUID.fromString(id));
            }
        }
        return out;
    }

    private void foes(List<UUID> now) {
        kept.putString("foes", String.join(" ", now.stream().map(UUID::toString).toList()));
        saga.setDirty();
    }

    private void waves(Site s, Vec3 base) {
        int wave = kept.getIntOr("wave", 0);
        builds(base);
        ServerPlayer here = near(base, 110.0);
        mark(base.add(0.0, 5.0, 0.0), "Hold");
        goal("Hold the landing site");
        if (here == null) {
            // He has died, or run: they wait, and then begin that one again.
            if (++alone == 60 * SECOND) {
                clear();
                kept.putInt("wave", Math.max(0, wave - 1));
                kept.putBoolean("sent", false);
            }
            return;
        }
        alone = 0;
        ships.removeIf(ship -> ship.isRemoved() || !ship.fightsOn());
        List<UUID> foes = foes();
        int before = foes.size();
        foes.removeIf(id -> level.getEntity(id) instanceof HaloMobEntity m ? !m.isAlive() : since > 15 * SECOND && level.getEntity(id) == null);
        if (foes.size() != before) {
            foes(foes);
        }
        if (foes.size() <= 3 && since > 20 * SECOND) {
            for (UUID id : foes) {
                if (level.getEntity(id) instanceof HaloMobEntity m) {
                    also(Marks.Mark.on("foe" + id, m, "", 0.4f, Marks.Icon.TARGET, Marks.Tone.ENEMY, ""));
                    if (since % 100 == 0) {
                        m.order(here.position());
                    }
                }
            }
        }
        if (torn >= 2) {
            says("m02_through");
        }
        boolean through = wave == 0 || ships.isEmpty() && since > 14 * SECOND && (foes.isEmpty() || foes.size() <= 2 && since > 75 * SECOND);
        if (!through) {
            return;
        }
        if (wave >= WAVES_IN_ALL) {
            clear();
            step(HELD);
            return;
        }
        if (wave == 0 ? since < 6 * SECOND : since < 20 * SECOND) {
            return;
        }
        if (sends(base, here, wave, foes)) {
            kept.putInt("wave", wave + 1);
            since = 0;
            saga.setDirty();
        }
    }

    /** Takes away whoever is left of them. */
    private void clear() {
        for (UUID id : foes()) {
            if (level.getEntity(id) instanceof HaloMobEntity m && near(m.position(), 60.0) == null) {
                m.discard();
            }
        }
        foes(List.of());
        ships.clear();
    }

    /** From where he looks, from behind him, from his left and from his right, never twice the same. */
    private boolean sends(Vec3 base, ServerPlayer here, int wave, List<UUID> foes) {
        String[] sides = {"m02_front", "m02_behind", "m02_left", "m02_right"};
        float[] turns = {0.0f, 180.0f, -90.0f, 90.0f};
        boolean last = wave == WAVES_IN_ALL - 1;
        int from = wave == 0 ? 0 : 1 + (int) Math.floorMod(level.getSeed() + wave, 3L);
        for (int i = 0; i < 4 && said(sides[from]); i++) {
            from = (from + 1) % 4;
        }
        String[][] loads = {{"grunts"}, {"troops"}, {"ghosts", "troops"}, {"brutes", "troops"}};
        int players = (int) all.stream().filter(p -> p.position().subtract(base).horizontalDistance() < 150.0).count();
        int hard = dev.halo3mc.HaloDifficulty.current(level.getDifficulty()).ordinal();
        int many = Math.min(3, loads[wave].length + (players > 2 ? 1 : 0) + (hard >= 2 && wave > 0 && loads[wave].length < 2 ? 1 : 0));
        boolean any = false;
        for (int i = 0; i < many; i++) {
            double a = Math.toRadians(here.getYRot() + turns[from] + (i == 0 ? 0.0 : i == 1 ? 110.0 : -110.0));
            Vec3 zone = Dropships.zone(level, base.add(-Math.sin(a) * 46.0, 0.0, Math.cos(a) * 46.0), 0.0, 14.0);
            if (zone == null) {
                continue;
            }
            Vec3 in = base.subtract(zone);
            HaloDropship ship = Dropships.send(level, "phantom", Team.COVENANT, zone, (float) Math.toDegrees(Math.atan2(-in.x, in.z)), Loads.of("phantom", loads[wave][i % loads[wave].length]), 60, mob -> {
                foes.add(mob.getUUID());
                mob.order(base);
            });
            if (ship != null) {
                ships.add(ship);
                any = true;
            }
        }
        if (any) {
            foes(foes);
            shouts(last ? "m02_last" : sides[from]);
        }
        return any;
    }

    // ------------------------------------------------------------------ the ships come down

    /** The Commander herself comes down with the first ship. @return false when all of it is over */
    private boolean lands(Site s, Vec3 base) {
        goal("Meet the Marines");
        if (kept.getBooleanOr("landed", false)) {
            return ridge(s, base);
        }
        int dirt = kept.getIntOr("dirt", 0), other = kept.getIntOr("other", 0);
        String words = dirt + other <= 7 ? "landing_bare" : dirt >= other ? "landing" : "landing_other";
        Scout.Stand stand = Scout.stands(level, base, 46.0, new Vec3(-32.0, 0.0, -8.0), new Vec3(10.0, 0.0, 22.0));
        ServerPlayer lead = all.getFirst();
        Runnable then = () -> {
            kept.putBoolean("landed", true);
            kept.putBoolean("said_m02_signal", true);
            saga.setDirty();
        };
        if (stand == null || !Campaign.cutscenesEnabled(level.getServer()) || CutsceneSpec.get(words) == null) {
            says("m02_meets");
            says(words.replace("landing", "m02_landing"));
            if (says("m02_signal")) {
                then.run();
            }
            return true;
        }
        if (Cutscene.watching(lead)) {
            return true;
        }
        Scout.mows(level, stand, new Vec3(-32.0, 0.0, -8.0), new Vec3(10.0, 0.0, 22.0));
        hour(500L, 11000L, 10300L); // whoever held it through the night sees them in the light
        for (ServerPlayer p : all) {
            if (p.position().distanceToSqr(stand.at()) < 120.0 * 120.0) {
                p.stopRiding();
                Vec3 to = stand.in(-7.0 - p.getRandom().nextDouble() * 2.0, 1.5 + p.getRandom().nextDouble() * 2.0), floor = ground(to.x, to.z);
                p.teleportTo(level, to.x, (floor == null ? to : floor).y + 0.1, to.z, java.util.Set.of(), stand.yaw() - 90.0f, 0.0f, true);
            }
        }
        Cutscene.play(lead, words, stand.at(), stand.yaw(), -1, then);
        return true;
    }

    /** Far away somebody watches their lights. */
    private boolean ridge(Site s, Vec3 base) {
        Scout.Stand stand = Scout.over(level, base, 60.0, 105.0);
        if (!kept.getBooleanOr("watched", false) && stand != null && Campaign.cutscenesEnabled(level.getServer())) {
            hour(12300L, 13000L, 12450L);
            Scout.mows(level, stand, new Vec3(-5.0, 0.0, -9.0), new Vec3(5.0, 0.0, 11.0));
            Cutscene.play(all.getFirst(), "ridge", stand.at(), stand.yaw(), -1, () -> {
                kept.putBoolean("watched", true);
                saga.setDirty();
            });
            return true;
        }
        s.tells(false);
        Frontier.of(level).won(level, s);
        Site crash = Frontier.of(level).nearest(place("crash"), 24.0, x -> x.kind == Kind.WRECK);
        if (crash != null) {
            crash.tells(false);
            crash.holder = Team.UNSC;
        }
        return false;
    }

}
