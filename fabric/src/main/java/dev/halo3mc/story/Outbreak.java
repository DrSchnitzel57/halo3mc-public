package dev.halo3mc.story;

import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Mission 8, Outbreak: out of Gorvane's cave with the Flood behind them, and then a night at the gate of his own base, while the wounded are flown out. He
 * takes the Scarab himself to close the way it comes through, and is back too late for those who have held the gate.
 */
final class Outbreak extends Chapter {
    static final String ID = "outbreak";
    private static final int OUT = 0, RIDGE = 1, DIG = 2, HOLD = 3, GO = 4, BACK = 5, MORNING = 6, ANSWER = 7;
    private static final int SECOND = 20, READY = 100 * SECOND, WAVES = 2;
    /** How long he has to burn the black frame, in ticks: two shots and a little. */
    private static final int BURNS = 64;
    private static final String FLOOD = "flood", WALL = "wall";
    /** Seconds after the first of it has come until each Pelican is away. */
    private static final int[] TRIPS = {70, 190, 330};
    private static final String[][] SQUAD = {{"reyes", "Cpl. Reyes", "assault_rifle"}, {"osei", "Pfc. Osei", "shotgun"}, {"lindqvist", "Pvt. Lindqvist", "battle_rifle"}, {"tanaka", "Pvt. Tanaka", "assault_rifle"}};
    private static final String[] AWAY = {"m08_first", "m08_second", "m08_third"};

    private HaloDropship lift;
    private final List<Creeper> helpers = new ArrayList<>();
    private Raise raise;

    Outbreak(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Foothold.can() && Scarabs.missing().isEmpty();
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "Outbreak";
    }

    @Override
    Vec3 wakes() {
        Vec3 gate = gate();
        return step() == OUT || step() == BACK ? place("cave") : gate == null || step() == GO ? place("ridge") : gate.subtract(out().scale(9.0));
    }

    @Override
    boolean fights() {
        return step() == OUT || step() == HOLD || step() == GO;
    }

    @Override
    boolean chats() {
        return false;
    }

    /** The middle of the gate of his base, which they have put up since the ground began to shake. */
    private Vec3 gate() {
        return place("gate");
    }

    /** Out of the gate. */
    private Vec3 out() {
        return switch (count("faces")) {
            case 0 -> new Vec3(1.0, 0.0, 0.0);
            case 1 -> new Vec3(0.0, 0.0, 1.0);
            case 2 -> new Vec3(-1.0, 0.0, 0.0);
            default -> new Vec3(0.0, 0.0, -1.0);
        };
    }

    // ------------------------------------------------------------------ the cave he dug

    private static Outbreak digs;

    /** Has the cave be there, asked for again and again by the mission before. @return where one comes out, or null while it is made */
    static Vec3 cave(ServerLevel over, Chapter of) {
        if (digs == null || digs.level != over || digs.saga != of.saga) {
            digs = new Outbreak(over, of.saga, of.saga.own(ID));
        }
        return digs.digs() ? digs.frame(3.0) : null;
    }

    private Vec3 frame(double x) {
        return place("cave").add(Raise.way(new Vec3(x, 0.0, 0.0), count("turned")));
    }

    private boolean digs() {
        if (flag("made_cave") && gate() != null) {
            return true;
        }
        Vec3 gate = gate();
        if (gate == null) {
            Vec3 base = place(Foothold.ID, "base");
            if (base == null) {
                return false;
            }
            // Away from where he fell out of the sky: that is where nobody has looked yet.
            Wreck wreck = Wreck.of(level.getServer());
            Vec3 way = base.subtract(wreck.there() ? wreck.sill() : Vec3.ZERO);
            count("faces", Math.abs(way.x) > Math.abs(way.z) ? way.x > 0.0 ? 0 : 2 : way.z > 0.0 ? 1 : 3);
            gate = ground(base.x + out().x * 36.0, base.z + out().z * 36.0);
            if (gate == null) {
                keeps(base.add(out().scale(36.0)), 3);
                return false;
            }
            if (flag("made_cave")) { // from when it was a village that they held
                flag("made_cave", false);
                forgets("ridge");
                forgets("cave");
                flag("made_view", false);
            }
            place("gate", Vec3.atBottomCenterOf(BlockPos.containing(gate)));
        }
        Vec3 ridge = hill("ridge", gate, yaw(Vec3.ZERO, out()), 50.0f, 85, 150, 12);
        Vec3 cave = ridge == null ? null : find("cave", ridge, yaw(gate, ridge), 55.0f, 150, 260, 20);
        if (cave == null || !keeps(cave, 3)) {
            return false;
        }
        if (raise == null) {
            int turned = Math.floorMod(Math.round((yaw(cave, ridge) - 90.0f) / 90.0f), 4);
            count("turned", turned);
            kept.putFloat("cave_yaw", 90.0f + turned * 90.0f);
            raise = new Raise(level, BlockPos.containing(cave), turned, new BlockPos(-17, -6, -15), new BlockPos(16, 16, 15), Outbreak::rock);
        }
        if (!raise.done()) {
            return false;
        }
        raise = null;
        flag("made_cave", true);
        dev.halo3mc.Halo3Mod.LOGGER.info("Outbreak: the cave is at {}, the ridge at {}", cave, ridge);
        return true;
    }

    private static BlockState stone(int x, int y, int z, boolean deep) {
        int k = Math.floorMod((x * 73428767 ^ y * 9122371 ^ z * 42331) >>> 6, 20);
        if (deep) {
            return (k < 11 ? Blocks.NETHERRACK : k < 15 ? Blocks.BLACKSTONE : k < 17 ? Blocks.MAGMA_BLOCK : Blocks.BASALT).defaultBlockState();
        }
        return (k < 10 ? Blocks.STONE : k < 14 ? Blocks.ANDESITE : k < 17 ? Blocks.TUFF : k < 19 ? Blocks.MOSSY_COBBLESTONE : Blocks.NETHERRACK).defaultBlockState();
    }

    /** One comes out at x 3 and goes on along -x. */
    private static BlockState rock(int x, int y, int z) {
        double wild = Math.sin(x * 0.7 + z * 0.4) * 0.09 + Math.sin(y * 0.9 - z * 0.6) * 0.07;
        double outer = (x - 1) * (x - 1) / 225.0 + y * y / 205.0 + z * z / 190.0 + wild, inner = (x - 1) * (x - 1) / 150.0 + y * y / 140.0 + z * z / 118.0 + wild;
        if (x == 8 && Math.abs(z) <= 5 && y >= -1 && y <= 9) {
            boolean rim = Math.abs(z) == 5 || y == -1 || y == 9;
            return rim ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z);
        }
        if (y < 0) {
            return outer < 1.0 ? y == -1 && x < -3 ? Blocks.GRAVEL.defaultBlockState() : stone(x, y, z, x > -4) : null;
        }
        if (x < 0 && Math.abs(z) < 6.0 + Math.sin(y * 1.1 + x) * 0.8 && y < 8.0 - z * z * 0.08) {
            return Blocks.AIR.defaultBlockState();
        }
        if (inner < 1.0) {
            return y == 0 && Math.abs(z) == 8 && Math.floorMod(x, 6) == 2 ? Blocks.SOUL_LANTERN.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        return outer < 1.0 ? stone(x, y, z, inner < 1.25 && x > -5) : null;
    }

    /** What is left of it in the morning. */
    private static BlockState rubble(int x, int y, int z) {
        BlockState was = rock(x, y, z);
        if (was == null) {
            return null;
        }
        double high = 6.0 - Math.hypot(x - 7, z) * 0.45 + Math.sin(x * 1.3 + z * 0.9) * 1.6;
        if (y >= 0 && y < high) {
            int k = Math.floorMod((x * 73428767 ^ y * 9122371 ^ z * 42331) >>> 6, 12);
            return (k == 0 ? Blocks.CRYING_OBSIDIAN : k == 1 ? Blocks.OBSIDIAN : k < 5 ? Blocks.COBBLESTONE : k < 8 ? Blocks.BLACKSTONE : k == 8 ? Blocks.MAGMA_BLOCK : Blocks.GRAVEL).defaultBlockState();
        }
        boolean gone = was.is(Blocks.NETHER_PORTAL) || was.is(Blocks.OBSIDIAN) || x > -6 && y > 4 + Math.sin(x * 0.9 + z * 1.4) * 2.0;
        return gone ? Blocks.AIR.defaultBlockState() : was;
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        if (!digs()) {
            goal("Stay where you are for a moment");
            return true;
        }
        Vec3 gate = gate(), ridge = place("ridge");
        if (gate == null) {
            return true;
        }
        scarab(ridge);
        palisade(gate);
        switch (step()) {
            case OUT -> leaves(ridge);
            case RIDGE -> {
                goal("Talk to the others on the ridge");
                mark(ridge.add(0.0, 3.0, 0.0), "Ridge");
                boolean even = evens("ridge", 8.0, 8.0);
                Vec3 at = ground(ridge.x, ridge.z);
                if (!even || at == null || near(ridge, 22.0) == null && !flag("saw_dusk")) {
                    return true;
                }
                hour(11800L, 13600L, 12300L);
                if (!opens(at, yaw(ridge, gate))) {
                    return true;
                }
                if (plays("dusk", new Scout.Stand(at, yaw(ridge, gate)), "m08_ridge")) {
                    gone("arbiter"); // he goes ahead
                    step(DIG);
                }
            }
            case DIG -> digsIn(gate);
            case HOLD -> holds(gate);
            case GO -> goes(gate, ridge);
            case BACK -> {
                goal("Get back to the base");
                mark(gate.add(0.0, 7.0, 0.0), "Base");
                if (!flag("made_ride")) {
                    flag("made_ride", true);
                    Vec3 cave = place("cave"), by = ground(frame(-34.0).x, frame(-34.0).z);
                    if (by != null) {
                        Dropships.machine(level, "warthog", by.add(0.0, 0.5, 0.0), yaw(cave, gate));
                    }
                    ruins(gate);
                }
                if (since > 7 * SECOND) {
                    says("m08_silent");
                }
                if (near(gate, 26.0) != null && since > 9 * SECOND && quiet()) {
                    step(MORNING);
                }
            }
            case MORNING -> {
                goal("Find Sergeant Vance");
                hour(22900L, 23900L, 23100L);
                if (!plays("morning", new Scout.Stand(gate, yaw(Vec3.ZERO, out())), "m08_morning")) {
                    return true;
                }
                HaloMobEntity dunn = person("dunn");
                if (dunn != null) {
                    dunn.hold(dunn.position());
                }
                step(ANSWER);
            }
            default -> {
                goal("The night is over");
                Scout.Stand high = Road.high(level, this);
                if (!falls() | high == null) {
                    return true;
                }
                return !plays("answer", high, "m08_answer");
            }
        }
        return true;
    }

    private int opened;

    /** No wood stands between him and the village, nor about the Scarab; a few rows of it a tick. @return whether it is gone */
    private boolean opens(Vec3 ridge, float yaw) {
        if (flag("made_view")) {
            return true;
        }
        Scout.Stand stand = new Scout.Stand(ridge, yaw);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int row = 0; row < 6; row++, opened++) {
            int z = 34 - opened;
            if (z < -62) {
                flag("made_view", true);
                return true;
            }
            double low = z > 9 ? -26.0 : -9.0 + z * 0.35 * (z < 0 ? 1 : 0), high = z > 9 ? 4.0 : 9.0 - z * 0.35 * (z < 0 ? 1 : 0);
            for (double x = low; x <= high; x += 0.7) {
                Vec3 p = stand.in(x, z);
                int px = (int) Math.floor(p.x), pz = (int) Math.floor(p.z);
                if (Site.made(level, px, pz)) {
                    continue;
                }
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, px, pz);
                for (int y = top; y > top - 40; y--) {
                    BlockState s = level.getBlockState(at.set(px, y, pz));
                    if (!s.isAir() && !dev.halo3mc.frontier.SitePiece.grown(s)) {
                        break;
                    }
                    if (s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.LEAVES)) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
                    }
                }
            }
        }
        return false;
    }

    private void leaves(Vec3 ridge) {
        goal("Get to the ridge above your base");
        Vec3 cave = place("cave");
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> frame(-8.0));
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
            if (!he.joined() || he.distanceTo(all.getFirst()) > 110.0) {
                he.join(all.getFirst());
            }
        }
        if (!flag("made_bikes") && near(cave, 30.0) != null) {
            flag("made_bikes", true);
            for (int i = 0; i < Math.max(1, (all.size() + 1) / 2); i++) {
                Dropships.machine(level, "chopper", frame(-12.0 - i * 5.0).add(0.0, 0.5, 0.0), kept.getFloatOr("cave_yaw", 0.0f));
            }
        }
        if (since > 1.5 * SECOND) {
            shouts("m07_out");
        }
        // It is right behind them.
        for (ServerPlayer p : all) {
            if (p.position().subtract(frame(8.0)).horizontalDistance() < 8.0) {
                p.setPortalCooldown(60);
            }
        }
        if (since > 2 * SECOND && since % 30 == 0 && left(FLOOD).size() < 16 && near(cave, 170.0) != null) {
            String[] kinds = {"flood_combat_human", "flood_combat_elite", "flood_infection", "flood_infection", "flood_combat_brute"};
            for (int i = 0; i < 2; i++) {
                HaloMobEntity m = joins(FLOOD, HaloWeapons.spawnFaction(level, kinds[level.getRandom().nextInt(kinds.length)], frame(6.0).add(level.getRandom().nextInt(3) - 1.0, 0.1, level.getRandom().nextInt(3) - 1.0)));
                if (m != null) {
                    m.setPortalCooldown(200);
                    m.order(ridge);
                }
            }
        }
        mark(ridge.add(0.0, 6.0, 0.0), "Ridge");
        if (near(ridge, 26.0) != null && said("m07_out") && quiet()) {
            for (HaloMobEntity m : left(FLOOD)) {
                if (m.position().subtract(ridge).horizontalDistance() < 60.0) {
                    m.kill(level);
                }
            }
            leaves(FLOOD);
            step(RIDGE);
        }
    }

    // ------------------------------------------------------------------ the Scarab, and the way to the cave

    private HaloScarab machine() {
        String id = kept.getStringOr("scarab", "");
        return !id.isEmpty() && level.getEntity(UUID.fromString(id)) instanceof HaloScarab h && !h.isRemoved() ? h : null;
    }

    /** It stands on the ridge, as they have left it there, until he comes for it. */
    private void scarab(Vec3 ridge) {
        HaloScarab s = machine();
        if (s != null && s.stage() == HaloScarab.Stage.WRECK || s == null && flag("made_scarab") && step() == GO && since % 100 == 0 && near(ridge, 90.0) != null) {
            flag("made_scarab", false); // the Brutes had more than one
        }
        if (step() > GO || flag("made_scarab") || near(ridge, 150.0) == null || !keeps(ridge, 3)) {
            return;
        }
        flag("made_scarab", true);
        Vec3 gate = gate(), cave = place("cave");
        // Behind them and a little aside, already turned the way it will go.
        Vec3 back = ridge.subtract(gate).multiply(1, 0, 1).normalize(), side = new Vec3(-back.z, 0.0, back.x), at = ridge.add(back.scale(24.0)).add(side.scale(15.0));
        HaloScarab made = Scarabs.stand(level, at.x, at.z, yaw(at, cave));
        if (made != null) {
            made.setQuiet(true);
            kept.putString("scarab", made.getStringUUID());
        }
    }

    /** Back up to it, through what comes out of the cave, and then into the cave itself with all it has. */
    private void goes(Vec3 gate, Vec3 ridge) {
        HaloScarab s = machine();
        ServerPlayer driver = s == null ? null : s.driver();
        Vec3 cave = place("cave"), black = frame(8.0).add(0.0, 4.0, 0.0);
        people(gate);
        lifts(gate);
        if (flag("closed")) {
            goal("The portal is closed");
            if (says("m08_closed") && since > 5 * SECOND && plays("gate", new Scout.Stand(gate, yaw(Vec3.ZERO, out())), "m08_gate")) {
                leaves(FLOOD);
                for (String who : new String[] {"vance", "arbiter", "dunn", "reyes", "osei", "lindqvist", "tanaka"}) {
                    gone(who);
                }
                for (HaloMobEntity m : left(WALL)) {
                    m.discard();
                }
                Saga.notes(level.getServer(), "vance");
                step(BACK);
            }
            return;
        }
        if (s != null && !s.taken()) {
            s.take(null);
        }
        if (driver == null) {
            goal("Get to the Scarab on the ridge");
            if (s == null) {
                mark(ridge.add(0.0, 6.0, 0.0), "Scarab");
            } else {
                mark(s, 20.0f, "Scarab");
            }
        } else {
            goal("Bring the portal down with the Scarab's main gun");
            mark(black, "Portal");
            if (driver.position().distanceTo(cave) < 150.0) {
                says("m08_mouth");
            }
        }
        // It comes out of there without an end, and goes where the people are.
        if (since % (5 * SECOND) == 0 && left(FLOOD).size() < 20 && near(cave, 190.0) != null) {
            String[] kinds = {"flood_combat_human", "flood_combat_elite", "flood_infection", "flood_infection", "flood_combat_brute", "flood_combat_human"};
            for (int i = 0; i < 4; i++) {
                HaloMobEntity m = joins(FLOOD, HaloWeapons.spawnFaction(level, kinds[level.getRandom().nextInt(kinds.length)], frame(-10.0 - i * 2.0).add(level.getRandom().nextInt(5) - 2.0, 0.1, level.getRandom().nextInt(5) - 2.0)));
                if (m != null) {
                    m.order(driver == null ? gate : driver.position());
                }
            }
        }
        if (s != null && driver != null && s.beam() > 1.0f) {
            Vec3 eye = s.marker("primary_trigger"), to = black.subtract(eye), way = s.aims();
            double along = to.dot(way);
            if (along > 0.0 && along < 190.0 && to.subtract(way.scale(along)).length() < 9.0) {
                int burned = count("burned") + 1;
                count("burned", burned);
                if (burned % 9 == 1) {
                    blast(black.add(level.getRandom().nextDouble() * 6.0 - 3.0, level.getRandom().nextDouble() * 6.0 - 3.0, level.getRandom().nextDouble() * 6.0 - 3.0));
                }
                if (burned >= BURNS) {
                    flag("falls", true);
                }
            }
        }
        if (flag("falls") && falls()) {
            for (int i = 0; i < 7; i++) {
                blast(frame(10.0 - i * 3.0).add(0.0, 2.0 + i % 3 * 2.5, 0.0));
            }
            level.playSound(null, BlockPos.containing(cave), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 12.0f, 0.5f);
            for (HaloMobEntity m : left(FLOOD)) {
                if (m.position().distanceTo(cave) < 55.0) {
                    m.kill(level);
                }
            }
            flag("closed", true);
            since = 0;
        }
    }

    private void blast(Vec3 at) {
        dev.halo3mc.arms.Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, at, new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
    }

    // ------------------------------------------------------------------ who is at the gate

    /** Stakes in a bow before his base, with a way through them, as soon as somebody is close enough for it. */
    private void palisade(Vec3 gate) {
        if (flag("made_gate") || near(gate, 170.0) == null || !keeps(gate, 2)) {
            return;
        }
        flag("made_gate", true);
        Gate.fence(this, gate, out(), new Vec3(-out().z, 0.0, out().x));
    }

    /** What the night has left of it. Nothing that he has built himself is touched. */
    private void ruins(Vec3 gate) {
        var random = level.getRandom();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(gate.add(-18.0, -3.0, -18.0)), BlockPos.containing(gate.add(18.0, 9.0, 18.0)))) {
            BlockState s = level.getBlockState(p);
            boolean stake = s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.SPRUCE_FENCE) || s.is(Blocks.STRIPPED_SPRUCE_LOG) || s.is(Blocks.LANTERN) || s.is(Blocks.COBBLESTONE_WALL);
            double far = Vec3.atCenterOf(p).subtract(gate).horizontalDistance();
            if (stake && Math.sin(p.getX() * 1.7 + p.getZ() * 2.3) * 2.4 + 2.0 + far * 0.18 < p.getY() - gate.y + random.nextDouble()) {
                level.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    private void people(Vec3 gate) {
        if (near(gate, 120.0) == null) {
            return;
        }
        Vec3 side = new Vec3(-out().z, 0.0, out().x);
        HaloMobEntity vance = person("vance", "marine_sgt", "battle_rifle", "Sgt. Vance", () -> spot(gate, side, -3.0, 4.5)), dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> spot(gate, side, -4.5, -5.0)),
                arbiter = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> spot(gate, side, 2.0, -1.0));
        for (HaloMobEntity m : new HaloMobEntity[] {vance, dunn, arbiter}) {
            if (m != null) {
                m.setPermanentlyInvulnerable(true);
                if (!m.holdsPost()) {
                    m.hold(m.position());
                }
            }
        }
        // Those four have been with her since the first day.
        for (int i = 0; i < SQUAD.length; i++) {
            double aside = (i - 1.5) * 3.6;
            HaloMobEntity m = person(SQUAD[i][0], "marine", SQUAD[i][2], SQUAD[i][1], () -> spot(gate, side, -3.5, aside));
            if (m != null) {
                m.setPermanentlyInvulnerable(true);
                if (!m.holdsPost()) {
                    m.hold(m.position());
                }
            }
        }
        // And some more along the stakes; there are always a few more.
        int few = 3 + Math.min(4, all.size());
        List<HaloMobEntity> wall = left(WALL);
        if (wall.size() < 2 && since > 3 * SECOND || !flag("made_wall")) {
            flag("made_wall", true);
            for (int i = wall.size(); i < few; i++) {
                Vec3 at = spot(gate, side, -4.0 - i % 2, (i - few / 2) * 5.0 + 2.5);
                HaloMobEntity m = at == null ? null : joins(WALL, HaloWeapons.spawnFaction(level, i % 3 == 1 ? "odst" : "marine", at));
                if (m != null) {
                    if (i % 4 == 2) {
                        m.wield("shotgun");
                    }
                    m.hold(at);
                }
            }
        }
    }

    private Vec3 spot(Vec3 gate, Vec3 side, double ahead, double aside) {
        return ground(gate.x + out().x * ahead + side.x * aside, gate.z + out().z * ahead + side.z * aside);
    }

    // ------------------------------------------------------------------ before it comes

    private void digsIn(Vec3 gate) {
        people(gate);
        ServerPlayer here = near(gate, 45.0);
        if (here == null) {
            goal("Get down to the gate of your base");
            mark(gate.add(0.0, 7.0, 0.0), "Gate");
            return;
        }
        brings(gate);
        int past = count("ready");
        count("ready", ++past);
        int left = Math.max(0, (READY - past) / SECOND);
        goal("Dig in. Ring the bell when you are ready");
        mark(gate.add(0.0, 7.0, 0.0), String.format("%d:%02d", left / 60, left % 60));
        says("m08_dig");
        if (past > 30 * SECOND) {
            says("m08_pigs");
        }
        BlockPos bell = place("bell") == null ? null : BlockPos.containing(place("bell"));
        if (bell != null) {
            also(dev.halo3mc.mark.Marks.Mark.at("bell", Vec3.atCenterOf(bell).add(0.0, 1.0, 0.0), dev.halo3mc.mark.Marks.Icon.PLACE, dev.halo3mc.mark.Marks.Tone.NORMAL, "Bell"));
            if (past > 8 * SECOND && past < READY && level.getBlockEntity(bell) instanceof BellBlockEntity b && b.shaking) {
                count("ready", READY);
            }
        }
        if (past >= READY) {
            level.playSound(null, BlockPos.containing(gate), SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 3.0f, 0.8f);
            step(HOLD);
        }
    }

    /** What they have brought: guns that are good against it, things to build with, and a bell. */
    private void brings(Vec3 gate) {
        if (flag("made_things")) {
            return;
        }
        flag("made_things", true);
        Vec3 side = new Vec3(-out().z, 0.0, out().x);
        String[] guns = {"shotgun", "flamethrower", "rocket_launcher", "shotgun", "flamethrower", "assault_rifle", "missile_pod"};
        int i = 0;
        for (String gun : guns) {
            ItemStack stack = HaloGroundWeaponEntity.freshStack(gun);
            Vec3 at = spot(gate, side, -7.0, (i - 3) * 1.6);
            if (stack != null && !stack.isEmpty() && at != null) {
                level.addFreshEntity(HaloGroundWeaponEntity.create(level, at.x, at.y + 0.1, at.z, stack, HaloGroundWeaponEntity.MODE_LOOT, null, i * 40.0f));
            }
            i++;
        }
        for (int k = 0; k < 3; k++) {
            Vec3 at = spot(gate, side, -9.0, 6.0 + k);
            if (at == null) {
                continue;
            }
            BlockPos p = BlockPos.containing(at);
            level.setBlock(p, Blocks.BARREL.defaultBlockState().setValue(net.minecraft.world.level.block.BarrelBlock.FACING, Direction.UP), 3);
            if (level.getBlockEntity(p) instanceof BarrelBlockEntity b) {
                ItemStack[] things = k == 0 ? new ItemStack[] {new ItemStack(Items.DIRT, 64), new ItemStack(Items.DIRT, 64), new ItemStack(Items.DIRT, 64), new ItemStack(Items.DIRT, 64)}
                        : k == 1 ? new ItemStack[] {new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.SPRUCE_PLANKS, 64), new ItemStack(Items.LADDER, 32)}
                        : new ItemStack[] {new ItemStack(Items.BREAD, 32), new ItemStack(Items.TORCH, 64), new ItemStack(Items.TNT, 8), new ItemStack(Items.FLINT_AND_STEEL), new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_SHOVEL)};
                for (int n = 0; n < things.length; n++) {
                    b.setItem(n, things[n]);
                }
            }
        }
        Vec3 at = spot(gate, side, -5.0, 8.0);
        if (at != null) {
            level.setBlock(BlockPos.containing(at), Blocks.BELL.defaultBlockState(), 3);
            place("bell", at);
        }
    }

    // ------------------------------------------------------------------ the night

    private void holds(Vec3 gate) {
        people(gate);
        lifts(gate);
        creeps();
        int wave = count("wave_" + FLOOD);
        goal("Hold the gate with the others");
        mark(gate.add(0.0, 7.0, 0.0), "Gate");
        if (since % 100 == 0) {
            Vec3 in = gate.subtract(out().scale(4.0));
            left(FLOOD).forEach(m -> m.order(in));
        }
        if (wave > 1 && since % (37 * SECOND) == 12 * SECOND) {
            saysNext("m08_holding");
        }
        boolean over = waves(FLOOD, gate, 130.0, WAVES, 7, n -> comes(gate, n));
        // Nobody has to kill all of it: there is always more.
        if ((over || wave >= WAVES && since > 60 * SECOND) && quiet() && says("m08_go")) {
            step(GO);
        }
    }

    private boolean comes(Vec3 gate, int wave) {
        int more = Math.min(3, all.size() - 1);
        Vec3 field = gate.add(out().scale(58.0)), side = new Vec3(-out().z, 0.0, out().x);
        List<String> who = new ArrayList<>();
        switch (wave) {
            case 0 -> {
                add(who, "flood_infection", 6);
                add(who, "flood_combat_human", 3 + more);
                pigs(field);
                shouts("m08_contact");
            }
            default -> {
                add(who, "flood_combat_human", 6 + more);
                add(who, "flood_combat_brute", 2);
                add(who, "flood_infection", 9);
                add(who, "flood_carrier", 2);
                creepers(field.add(side.scale(34.0)));
                shouts("m08_armor");
            }
        }
        List<HaloMobEntity> all = comes(FLOOD, field, 17.0, who.toArray(String[]::new));
        all.forEach(m -> m.order(gate));
        return !all.isEmpty();
    }

    private static void add(List<String> to, String what, int many) {
        for (int i = 0; i < many; i++) {
            to.add(what);
        }
    }

    /** Something has happened to those pigs. */
    private void pigs(Vec3 field) {
        for (int i = 0; i < 5; i++) {
            Mob m = EntityTypes.ZOMBIFIED_PIGLIN.create(level, EntitySpawnReason.EVENT);
            Vec3 at = ground(field.x + level.getRandom().nextInt(17) - 8.0, field.z + level.getRandom().nextInt(17) - 8.0);
            if (m != null && at != null) {
                m.setPos(at.add(out().scale(-12.0)));
                m.finalizeSpawn(level, level.getCurrentDifficultyAt(m.blockPosition()), EntitySpawnReason.EVENT, null);
                level.addFreshEntity(m);
                m.setTarget(all.getFirst());
            }
        }
    }

    /** All of the green ones. */
    private void creepers(Vec3 from) {
        for (int i = 0; i < 26; i++) {
            Creeper c = EntityTypes.CREEPER.create(level, EntitySpawnReason.EVENT);
            Vec3 at = ground(from.x + level.getRandom().nextInt(21) - 10.0, from.z + level.getRandom().nextInt(21) - 10.0);
            if (c != null && at != null) {
                c.setPos(at);
                c.removeAllGoals(g -> true); // they are not here for him
                c.setPermanentlyInvulnerable(true);
                level.addFreshEntity(c);
                helpers.add(c);
            }
        }
    }

    private void creeps() {
        if (helpers.isEmpty()) {
            return;
        }
        helpers.removeIf(Entity::isRemoved);
        List<HaloMobEntity> flood = left(FLOOD);
        for (Creeper c : helpers) {
            if ((c.tickCount + c.getId()) % 8 != 0) {
                continue;
            }
            HaloMobEntity to = null;
            for (HaloMobEntity m : flood) {
                to = to == null || m.distanceToSqr(c) < to.distanceToSqr(c) ? m : to;
            }
            if (to == null) {
                if (c.tickCount > 30 * SECOND) {
                    c.discard();
                }
                continue;
            }
            if (c.distanceTo(to) < 3.0) {
                c.ignite();
            } else {
                c.getNavigation().moveTo(to, 1.35);
            }
        }
        if (helpers.size() < 9) {
            says("m08_bought");
        }
    }

    // ------------------------------------------------------------------ who is flown out

    private Vec3 pad(Vec3 gate) {
        if (place("pad") == null) {
            Vec3 in = gate.subtract(out().scale(34.0)), at = Dropships.zone(level, in, 0.0, 18.0);
            place("pad", at == null ? in : at);
        }
        return place("pad");
    }

    /** The wounded are flown out, whether he sees it or only hears of it. */
    private void lifts(Vec3 gate) {
        int trip = count("trip"), past = count("flown") + 1;
        count("flown", past);
        if (trip >= TRIPS.length) {
            return;
        }
        Vec3 pad = pad(gate);
        if (lift == null && past > (TRIPS[trip] - 45) * SECOND && near(pad, 150.0) != null) {
            lift = Dropships.send(level, "pelican", Team.UNSC, pad, yaw(Vec3.ZERO, out()) + 180.0f, Dropships.Load.of("", false), 22 * SECOND);
            if (lift != null) {
                lift.peaceful(true);
            }
        }
        if (past > TRIPS[trip] * SECOND) {
            lift = null;
            count("trip", trip + 1);
            says(AWAY[trip]);
        }
    }

    /** The cave falls in. @return whether it has */
    private boolean falls() {
        if (flag("made_rubble")) {
            return true;
        }
        Vec3 cave = place("cave");
        if (!keeps(cave, 3)) {
            return false;
        }
        if (raise == null) {
            raise = new Raise(level, BlockPos.containing(cave), count("turned"), new BlockPos(-17, -1, -15), new BlockPos(16, 16, 15), Outbreak::rubble);
        }
        if (raise.done()) {
            raise = null;
            flag("made_rubble", true);
        }
        return flag("made_rubble");
    }

    @Override
    void ends() {
        helpers.forEach(Entity::discard);
        helpers.clear();
    }
}
