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
    private static final int SECOND = 20, ETA = 240 * SECOND, WAVES_IN_ALL = 4;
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
    /** How many of those who come now shoot what bursts. */
    private int heavy;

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
        if (s == null || step() == GO && !flag("fresh") && s.done()) {
            // It is gone, or somebody begins this again after he has won it: everything is set up anew.
            forgets("base");
            forgets("crash");
            forgets("beds");
            step(SEEK);
            return true;
        }
        company(s);
        if (!flag("made_skull") && near(base, 60.0) != null && dev.halo3mc.combat.Skulls.lay(level, Kind.DROP, base, true)) {
            flag("made_skull", true); // the first of them, for whoever climbs about there
        }
        wounded(base);
        ServerPlayer here = near(base, 130.0);
        switch (step()) {
            case GO -> {
                Vec3 crash = place("crash");
                if (since > 40) {
                    says("m02_goal");
                }
                if (crash != null && !said("m02_marines") && here == null) {
                    goal("Find out who is at the crashed Pelican");
                    mark(crash.add(0.0, 6.0, 0.0), "Crashed Pelican");
                    if (said("m02_goal") && since > 20 * SECOND) {
                        says("m02_down");
                    }
                } else {
                    goal("Reach the anti-air gun on the ridge");
                    mark(base.add(0.0, 10.0, 0.0), "Anti-air gun");
                }
                if (here != null && near(base, 90.0) != null && (s.held() || s.done())) {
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
                    if ((s.held() || s.done()) && here != null && level.isPositionEntityTicking(s.middle) && since > 60) {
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
                } else if (!kept.getBooleanOr("captain", false) && since > 15 * SECOND && here != null) {
                    step(BEACON); // there was no room for him, or no time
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
            case WALL -> field(base, here);
            case WAVES -> waves(s, base);
            case HELD -> {
                goal("Meet the Marines");
                boolean any = kept.getIntOr("dirt", 0) > 7;
                mark(base.add(0.0, 5.0, 0.0), "Landing field");
                if (says("m02_clear") && (!any || says("m02_held")) && here != null && since > 60) {
                    step(LAND);
                }
            }
            default -> {
                return lands(s, base);
            }
        }
        return true;
    }

    private CompletableFuture<BlockPos> halfway(Vec3 from, Vec3 base) {
        Vec3 way = base.subtract(from);
        return Scout.looks(level, from, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), 14.0f, (int) (way.horizontalDistance() * 0.45), (int) (way.horizontalDistance() * 0.62), 22);
    }

    /** Where it is to be: far enough to be a way, before the ship's open end. */
    private void seek() {
        Wreck wreck = Wreck.of(level.getServer());
        Vec3 from = wreck.there() ? wreck.sill() : Vec3.atCenterOf(level.getRespawnData().pos());
        float yaw = wreck.there() ? wreck.yaw() : 0.0f;
        if (looks == null) {
            looks = place("base") == null ? Scout.looks(level, from, yaw, 75.0f, 430, 620, 56) : halfway(from, place("base"));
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
            Frontier.of(level).place(level, Kind.BATTERY, CAMP, Math.floorMod(Math.round(seen / 90.0), 4), found);
            Site first = Frontier.of(level).nearest(base, 24.0, x -> x.kind == Kind.BATTERY);
            first.tells(true);
            first.early(true);
            place("base", base);
            // The Pelican did not get all the way, and came down off the straight one.
            looks = halfway(from, base);
            return;
        }
        Site crash = Frontier.of(level).place(level, Kind.WRECK, null, level.getRandom().nextInt(4), found);
        crash.tells(true);
        crash.holder = null;
        place("crash", Vec3.atBottomCenterOf(found));
        forgets("beds");
        flag("fresh", true);
        step(GO);
        dev.halo3mc.Halo3Mod.LOGGER.info("First Foothold: the landing site is at {}, the Pelican at {}", place("base"), place("crash"));
    }

    // ------------------------------------------------------------------ Vance and Dunn

    /** They wait behind their Pelican, and come along; whoever has gone around them finds them at the base. */
    private void company(Site s) {
        Vec3 crash = place("crash"), base = place("base"), beds = crash == null || near(crash, 120.0) == null ? null : beds(crash, base);
        boolean met = said("m02_marines"), late = step() >= WALL;
        ServerPlayer lead = all.getFirst();
        ServerPlayer close = crash == null ? null : near(crash, 120.0);
        HaloMobEntity vance, dunn;
        if (!met && !late) {
            if (close == null || beds == null) {
                return;
            }
            Vec3 toward = lead.position().subtract(beds).multiply(1, 0, 1).normalize();
            vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> ground(beds.x + toward.x * 4.5 - toward.z * 1.4, beds.z + toward.z * 4.5 + toward.x * 1.4));
            dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> ground(beds.x + toward.x * 4.0 + toward.z * 1.6, beds.z + toward.z * 4.0 - toward.x * 1.6));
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

    /** Who lies there, and what of. Corporal Reyes is with them, and Osei, who has the bandages. */
    private static final String[][] HURT = {{"lindqvist", "Pvt. Lindqvist", "act_injured_gut:idle:var1", "act_injured_gut:idle:var2"},
            {"tanaka", "Pvt. Tanaka", "act_injured_ankle:idle:var1", "act_injured_ankle:idle:var2", "act_injured_ankle:idle:var3", "act_injured_ankle:idle:var4"},
            {"okafor", "Pvt. Okafor", "act_injured_shoulder:idle:var1"}, {"brandt", "Cpl. Brandt", "act_injured_gut:idle:var2", "act_injured_gut:idle:var1"}};
    private static final String[] TENDS = {"act_medic:idle:var0", "act_medic:idle:var1", "act_medic:idle:var2"};

    /** They lie behind their Pelican until the gun is out, and then in the middle of the field, where the ship comes down for them. */
    private void wounded(Vec3 base) {
        Vec3 crash = place("crash");
        boolean up = step() >= WALL;
        Vec3 middle = crash == null || near(up ? base : crash, 120.0) == null ? null : up ? base : beds(crash, base);
        if (middle == null || step() > WAVES && kept.getBooleanOr("landed", false)) {
            return;
        }
        ServerPlayer close = near(middle, 120.0);
        if (close == null) {
            return;
        }
        Vec3 by = crash == null ? new Vec3(1, 0, 0) : crash.subtract(base).multiply(1, 0, 1).normalize(), aside = new Vec3(-by.z, 0, by.x);
        for (int i = 0; i < HURT.length + 2; i++) {
            boolean hurt = i < HURT.length;
            String who = hurt ? HURT[i][0] : i == HURT.length ? "reyes" : "osei";
            String name = hurt ? HURT[i][1] : i == HURT.length ? "Cpl. Reyes" : "Pfc. Osei";
            // On the side of the gun that faces away from where they came, close together.
            double a = (i - 2.0) * 2.1, far = hurt ? 8.0 + i % 2 : i == HURT.length ? 5.5 : 9.4;
            Vec3 own = middle.add(by.scale(up ? far : far - 8.0)).add(aside.scale(hurt ? a : i == HURT.length ? 4.0 : -3.0));
            HaloMobEntity m = person(who, "marine", hurt ? "magnum" : "assault_rifle", name, () -> up ? from(base, by, close) : ground(own.x, own.z));
            if (m == null) {
                continue;
            }
            m.setPermanentlyInvulnerable(true);
            Vec3 to = ground(own.x, own.z);
            if (!up && to != null && !said("m02_marines") && m.position().distanceTo(to) > 6.0) {
                m.stage().stop();
                m.teleportTo(to.x, to.y, to.z);
                m.hold(to);
            }
            if (up && !kept.getBooleanOr("up_" + who, false)) {
                // Nobody sees them get here faster than they can walk: they come over the edge of the hill.
                if (m.position().distanceTo(base) > 75.0 && near(m.position(), 40.0) == null) {
                    Vec3 edge = from(base, by, close);
                    if (edge != null) {
                        m.stage().stop();
                        m.teleportTo(edge.x, edge.y, edge.z);
                    }
                }
                if (to == null || m.position().distanceTo(to) < 2.2 || since > 60 * SECOND) {
                    kept.putBoolean("up_" + who, true);
                } else if (since % 30 == 0) {
                    m.order(to);
                }
            } else if (hurt) {
                stays(m, java.util.Arrays.copyOfRange(HURT[i], 2, HURT[i].length));
            } else if (who.equals("osei")) {
                stays(m, TENDS);
            } else if (since % 60 == 0 && m.ordered() == null) {
                m.hold(m.position());
            }
        }
    }

    /** The most even spot beside the hole that the Pelican made, where one can lay somebody down. */
    private Vec3 beds(Vec3 crash, Vec3 base) {
        Vec3 known = place("beds"), best = null;
        if (known != null) {
            return known;
        }
        List<AABB> hulls = level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(crash, 110.0, 60.0, 110.0), p -> dev.halo3mc.physics.hull.Hulls.hasHull(p.what())).stream()
                .map(p -> p.getBoundingBox().inflate(1.0)).toList();
        double least = 1e9, toward = Math.atan2(base.z - crash.z, base.x - crash.x);
        for (double far = 15.0; far <= 39.0; far += 3.0) {
            for (int i = 0; i < 16; i++) {
                double a = toward + i * Math.PI / 8.0;
                Vec3 at = ground(crash.x + Math.cos(a) * far, crash.z + Math.sin(a) * far);
                if (at == null) {
                    return null; // the land there has not come yet
                }
                double rough = far * 0.12 + Math.abs(Math.sin((a - toward) / 2.0)) * 2.0;
                Vec3 here = at;
                rough += hulls.stream().anyMatch(h -> h.contains(here.add(0.0, 1.0, 0.0))) ? 30.0 : 0.0;
                for (int k = 0; k < 24; k++) {
                    double b = k * Math.PI / 4.0, r = 2.0 + k / 8 * 2.2;
                    Vec3 by = ground(at.x + Math.cos(b) * r, at.z + Math.sin(b) * r);
                    rough += by == null ? 4.0 : Math.min(4.0, Math.abs(by.y - at.y) * 1.3);
                    if (by != null && !level.noCollision(new AABB(by.x - 0.4, by.y + 0.2, by.z - 0.4, by.x + 0.4, by.y + 2.2, by.z + 0.4))) {
                        rough += 3.0;
                    }
                    rough += by != null && hulls.stream().anyMatch(h -> h.contains(by.add(0.0, 1.0, 0.0))) ? 2.5 : 0.0;
                }
                if (rough < least) {
                    least = rough;
                    best = at;
                }
            }
        }
        if (best != null) {
            place("beds", best);
            dev.halo3mc.Halo3Mod.LOGGER.info("First Foothold: the wounded lie at {}", best);
        }
        return best;
    }

    /** Where somebody who climbs the hill comes into sight. */
    private Vec3 from(Vec3 base, Vec3 by, ServerPlayer close) {
        for (double far = 44.0; far > 18.0; far -= 5.0) {
            Vec3 at = ground(base.x + by.x * far + level.getRandom().nextDouble() * 4.0, base.z + by.z * far + level.getRandom().nextDouble() * 4.0);
            if (at != null && at.distanceTo(close.position()) > 14.0) {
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
        }
    }

    // ------------------------------------------------------------------ keeping it

    /** The ship for the wounded is on its way, and so are the Brutes. */
    private void field(Vec3 base, ServerPlayer here) {
        if (!says("m02_beacon")) {
            return;
        }
        goal("Get ready. The Brutes want their gun back");
        mark(base.add(0.0, 5.0, 0.0), "Landing field");
        builds(base);
        if (says("m02_field") && here != null && since > 12 * SECOND) {
            kept.putInt("eta", ETA);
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
        if (kept.getIntOr("dirt", 0) > 5) {
            says("m02_wall");
        }
        ServerPlayer here = near(base, 110.0);
        int eta = kept.getIntOr("eta", 0);
        if (here != null && eta > 0) {
            kept.putInt("eta", --eta);
        }
        mark(base.add(0.0, 5.0, 0.0), eta > 0 ? String.format("%d:%02d", eta / SECOND / 60, eta / SECOND % 60) : "Clear the field");
        goal(eta > 0 ? "Keep the field clear until the medical ship lands" : "The ship is overhead. Clear the field");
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
        ships.removeIf(ship -> ship.isRemoved() || !ship.fightsOn() || since > 70 * SECOND); // one that hangs somewhere holds up nobody
        List<UUID> foes = foes();
        int before = foes.size();
        foes.removeIf(id -> level.getEntity(id) instanceof HaloMobEntity m ? !m.isAlive() : since > 15 * SECOND && level.getEntity(id) == null);
        if (foes.size() != before) {
            foes(foes);
        }
        if (since > 50 * SECOND && since % 40 == 0) {
            // Whoever has lost his way is not worth waiting for.
            for (UUID id : foes) {
                if (level.getEntity(id) instanceof HaloMobEntity m && near(m.position(), 64.0) == null) {
                    m.discard();
                }
            }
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
        // The next ones come whether all of them are dead or not, as long as it does not get too much; only the last have to be.
        boolean last = wave >= WAVES_IN_ALL;
        boolean through = wave == 0 || since > 14 * SECOND && (foes.isEmpty() && ships.isEmpty() || foes.size() <= 2 && since > (last ? 60 : 30) * SECOND
                || !last && foes.size() <= 5 && since > 55 * SECOND || since > 150 * SECOND);
        if (!through) {
            return;
        }
        if (last) {
            clear();
            kept.putInt("eta", 0);
            step(HELD);
            return;
        }
        if (wave == 0 ? since < 8 * SECOND : since < 20 * SECOND) {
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
        heavy = 0;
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
            dev.halo3mc.mind.Lines lines = dev.halo3mc.mind.Lines.take(level, base);
            HaloDropship ship = Dropships.send(level, "phantom", Team.COVENANT, zone, (float) Math.toDegrees(Math.atan2(-in.x, in.z)), Loads.of("phantom", loads[wave][i % loads[wave].length]), 60, mob -> {
                foes.add(mob.getUUID());
                if (mob.weaponId().equals("brute_shot") && ++heavy > 1) {
                    mob.wield("spiker"); // one of them at a time is enough for the first day
                }
                mob.order(base);
                lines.joins(mob);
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
