package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Mission 3, The Builder: the Forerunners' tower, the steps somebody has put around it a block at a time, and who that was. Humble Corner goes ahead up to
 * the top, and stops where there is something to see.
 *
 * <p>The tower is one of Halo's own, from the coast before its Citadel. Everything here is counted from the top of its deck, with the deck reaching out
 * along +x from the shaft.</p>
 */
final class Builder extends Chapter {
    static final String ID = "spire_meeting";
    private static final int TABLE = 0, GO = 1, MEET = 2, TOUR = 3, ASKED = 4;
    private static final int SECOND = 20;
    private static final String TOWER = "map:objects/levels/solo/100_citadel/tower/tower", STANDS = "halo3mc.tower";
    /** The deck's top over the middle of the model, and how high over the ground it lies. */
    private static final double DECK = -3.80;
    private static final int ABOVE = 2;
    /** The shaft as the steps go around it, how wide they are, and how high the top is. */
    private static final int X0 = -2, X1 = 13, Z0 = -6, Z1 = 5, WIDE = 3, TOP = 106;
    /** How far out the deck reaches. */
    private static final int END = 64;
    /** Where the steps go: a corner, how high it is, and the way from there on. */
    private static final List<int[]> WAY = way();
    /** The step at which he stops to show something. */
    private static final int[] STOPS = {34, 72, TOP};
    private static final String[] SHOWS = {"m03_pigs", "m03_village", "m03_top"};

    private Raise raise;

    Builder(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return true;
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "The Builder";
    }

    @Override
    Vec3 wakes() {
        Vec3 tower = place("tower");
        return step() < MEET || tower == null ? place(Foothold.ID, "base") : world(new Vec3(END - 8, 1, 0));
    }

    private int turned() {
        return count("turned");
    }

    /** A place of the tower in the world. */
    private Vec3 world(Vec3 at) {
        return place("tower").add(Raise.way(at, turned()));
    }

    // ------------------------------------------------------------------ the steps

    /** Every step of the way up, one after the other: x, y, z of its middle, and which way it rises (-1: it is level). */
    private static List<int[]> way() {
        List<int[]> out = new ArrayList<>();
        int y = 0;
        // One long flight along the deck first, so that the door stays free.
        for (int x = 22; x >= X0; x--) {
            out.add(new int[] {x, Math.min(++y, 24), Z1 + 2, 0});
        }
        y = 24;
        int side = 1;
        while (y < TOP) {
            int[] last = out.getLast();
            int[] to = switch (side) {
                case 1 -> new int[] {X0 - 2, Z1 + 2, 0, -1};
                case 2 -> new int[] {X0 - 2, Z0 - 2, 1, 0};
                case 3 -> new int[] {X1 + 2, Z0 - 2, 0, 1};
                default -> new int[] {X1 + 2, Z1 + 2, -1, 0};
            };
            // Level at the corner, then up to the next one.
            for (int i = last[0] == to[0] && last[2] == to[1] ? 1 : 0; i < 3; i++) {
                out.add(new int[] {to[0] + (i - 1) * to[2], y, to[1] + (i - 1) * to[3], -1});
            }
            int length = to[2] != 0 ? X1 - X0 : Z1 - Z0;
            int cx = to[0] + to[2], cz = to[1] + to[3];
            for (int i = 1; i < length && y < TOP; i++) {
                cx += to[2];
                cz += to[3];
                out.add(new int[] {cx, ++y, cz, to[2] < 0 ? 0 : to[2] > 0 ? 2 : to[3] < 0 ? 1 : 3});
            }
            side = side % 4 + 1;
        }
        return out;
    }

    private static final java.util.Map<Long, BlockState> STEPS = steps();

    private static long key(int x, int y, int z) {
        return BlockPos.asLong(x, y, z);
    }

    /** Rough work: what he had at hand, and never twice the same. */
    private static BlockState rough(int x, int y, int z) {
        int h = (x * 73428767 ^ y * 9122371 ^ z * 42331) >>> 3 & 15;
        return (h < 9 ? Blocks.COBBLESTONE : h < 12 ? Blocks.MOSSY_COBBLESTONE : h < 14 ? Blocks.ANDESITE : Blocks.STONE_BRICKS).defaultBlockState();
    }

    private static java.util.Map<Long, BlockState> steps() {
        java.util.Map<Long, BlockState> out = new java.util.HashMap<>();
        Direction[] rises = {Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH};
        for (int[] s : WAY) {
            boolean level = s[3] < 0, along = s[3] == 0 || s[3] == 2;
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    if (!level && (along ? a : b) != 0) {
                        continue;
                    }
                    int x = s[0] + a, z = s[2] + b, y = s[1];
                    for (int up = 1; up <= 4; up++) {
                        out.putIfAbsent(key(x, y + up, z), Blocks.AIR.defaultBlockState());
                    }
                    out.put(key(x, y, z), level ? rough(x, y, z) : Blocks.COBBLESTONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, rises[s[3]]));
                    out.put(key(x, y - 1, z), rough(x, y - 1, z));
                }
            }
        }
        // Where he stops there is room, and a window that somebody took great care with.
        for (int i = 0; i < STOPS.length; i++) {
            int y = STOPS[i], x = X0 - 2, z = i == 0 ? Z0 - 2 : Z1 + 2, dz = i == 0 ? -1 : 1;
            if (i == 2) {
                // All of the top, around the head of the shaft and over it.
                for (int px = X0 - 5; px <= X1 + 5; px++) {
                    for (int pz = Z0 - 5; pz <= Z1 + 5; pz++) {
                        boolean rim = px == X0 - 5 || px == X1 + 5 || pz == Z0 - 5 || pz == Z1 + 5;
                        boolean hole = out.getOrDefault(key(px, y, pz), Blocks.STONE.defaultBlockState()).getBlock() instanceof StairBlock || opens(px, pz);
                        if (!hole) {
                            out.put(key(px, y, pz), rough(px, y, pz));
                        }
                        for (int up = 1; up <= 5; up++) {
                            out.put(key(px, y + up, pz), Blocks.AIR.defaultBlockState());
                        }
                        if (rim) {
                            out.put(key(px, y + 1, pz), (px + pz) % 4 == 0 ? rough(px, y + 1, pz) : Blocks.COBBLESTONE_WALL.defaultBlockState());
                        }
                    }
                }
                continue;
            }
            for (int px = x - 5; px <= x + 1; px++) {
                for (int k = -1; k <= 5; k++) {
                    int pz = z + k * dz;
                    out.put(key(px, y, pz), rough(px, y, pz));
                    out.putIfAbsent(key(px, y - 1, pz), rough(px, y - 1, pz));
                    for (int up = 1; up <= 4; up++) {
                        out.put(key(px, y + up, pz), Blocks.AIR.defaultBlockState());
                    }
                    if (px == x - 5 || k == 5) {
                        boolean post = px == x - 5 && (k == -1 || k == 5) || k == 5 && px == x + 1;
                        for (int up = 1; up <= 4; up++) {
                            out.put(key(px, y + up, pz), post || up == 1 || up == 4 ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.GLASS.defaultBlockState());
                        }
                    }
                }
            }
            out.put(key(x + 1, y + 1, z + 4 * dz), Blocks.LANTERN.defaultBlockState());
        }
        return out;
    }

    /** Where the last flight comes up through the floor of the top. */
    private static boolean opens(int x, int z) {
        for (int i = WAY.size() - 1; i > WAY.size() - 8; i--) {
            int[] s = WAY.get(i);
            if (s[3] >= 0 && Math.abs(x - s[0]) <= 1 && Math.abs(z - s[2]) <= 1 && s[1] < TOP) {
                return true;
            }
        }
        return false;
    }

    /** All that is built there. */
    private BlockState plan(int x, int y, int z) {
        BlockState step = STEPS.get(key(x, y, z));
        if (step != null) {
            return step;
        }
        if (x > END && Math.abs(z) <= 4) {
            // His steps up to the deck, rough ones, as far down as the ground is.
            int down = END + 1 - x;
            if (y == down) {
                return Blocks.COBBLESTONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
            }
            return y > down && y < down + 5 ? Blocks.AIR.defaultBlockState() : y < down && y >= down - 2 ? rough(x, y, z) : null;
        }
        // Halo's towers are only to be looked at. This one has to carry somebody.
        boolean leans = y >= -2 && y < 64 && Math.abs(z) <= 4 && x >= -48 + y / 2 && x <= -29 + y / 3;
        if (y == -1 && x >= -9 && x < END && Math.abs(z) <= 10) {
            int az = Math.abs(z);
            return az == 10 || x == -9 || x == END - 1 ? Citadel.of("forerunner_dark_plate") : az == 7 && Math.floorMod(x, 9) == 4 ? Blocks.SEA_LANTERN.defaultBlockState()
                    : Citadel.of(az == 7 || Math.floorMod(x, 9) == 0 ? "forerunner_metal" : az < 3 ? "forerunner_plate" : "forerunner_floor");
        }
        if (y >= 0 && y < TOP && x >= 0 && x <= 12 && z >= -4 && z <= 4 || leans) {
            return Blocks.BARRIER.defaultBlockState();
        }
        if (x >= -10 && x <= END && Math.abs(z) <= 12 && y >= 0 && y < 30) {
            return Blocks.AIR.defaultBlockState(); // nothing of a hill lies on the deck, and no tree
        }
        return null;
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        Vec3 base = place(Foothold.ID, "base");
        if (base == null) {
            base = Vec3.atCenterOf(level.getRespawnData().pos());
        }
        Vec3 tower = seek(base);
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
                if (near(her != null ? her.position() : base, her != null ? 7.0 : 16.0) != null || said("m03_table")) {
                    if (says("m03_table") && tower != null) {
                        step(GO);
                    }
                }
            }
            case GO -> {
                goal("Find the source of the signal");
                says("m03_goal");
                mark(tower.add(0.0, 60.0, 0.0), "Signal");
                ServerPlayer close = near(tower, 190.0);
                if (close != null && builds(tower)) {
                    says("m03_steps");
                    if (near(world(new Vec3(30.0, 1.0, 0.0)), 42.0) != null) {
                        step(MEET);
                    }
                }
            }
            case MEET -> {
                goal("Go to the door of the tower");
                builds(tower);
                Vec3 door = world(new Vec3(17.0, 1.0, 0.0));
                mark(door.add(0.0, 2.0, 0.0), "Door");
                if (!animals() || near(door, 7.0) == null && !flag("saw_corner")) {
                    return true;
                }
                if (plays("corner", new Scout.Stand(world(new Vec3(20.0, 1.0, 0.0)), 90.0f + turned() * 90.0f), "m03_corner")) {
                    step(TOUR);
                }
            }
            case TOUR -> tour();
            default -> {
                return asked(tower);
            }
        }
        return true;
    }

    /** Two valleys on from the base, and near a village if there is one that way. */
    private Vec3 seek(Vec3 base) {
        if (place("tower") != null) {
            return place("tower");
        }
        if (!flag("looked")) {
            flag("looked", true);
            Vec3 wreck = Wreck.of(level.getServer()).there() ? Wreck.of(level.getServer()).sill() : base.add(0.0, 0.0, -500.0);
            Vec3 on = base.add(base.subtract(wreck).multiply(1, 0, 1).normalize().scale(900.0));
            BlockPos village = level.findNearestMapStructure(StructureTags.VILLAGE, BlockPos.containing(on), 48, false);
            if (village != null && Vec3.atCenterOf(village).subtract(base).horizontalDistance() > 420.0 && Vec3.atCenterOf(village).subtract(base).horizontalDistance() < 1700.0) {
                place("village", Vec3.atCenterOf(village));
            }
            place("on", on);
        }
        Vec3 village = place("village");
        Vec3 found = village != null ? find("ground", village, yaw(village, base), 170.0f, 110, 190, 40) : find("ground", base, yaw(base, place("on")), 140.0f, 700, 1150, 48);
        if (found == null) {
            return null;
        }
        // The deck reaches towards whoever comes, and the windows look at the village.
        count("turned", Math.floorMod(Math.round((yaw(found, base) + 90.0f) / 90.0f), 4));
        place("tower", found.add(0.0, ABOVE, 0.0));
        return place("tower");
    }

    /** @return whether it stands there */
    private boolean builds(Vec3 tower) {
        if (flag("built") && since % 40 != 1) {
            return true;
        }
        BlockPos middle = BlockPos.containing(tower);
        if (!keeps(tower, 7)) {
            return false;
        }
        if (raise == null && !flag("built")) {
            if (!flag("level")) {
                // It lies on the highest ground there is under its deck.
                int high = Integer.MIN_VALUE;
                for (int x = -8; x <= END; x += 4) {
                    for (int z = -10; z <= 10; z += 5) {
                        Vec3 p = world(new Vec3(x, 0, z));
                        high = Math.max(high, Scout.high(level, p.x, p.z));
                    }
                }
                place("tower", new Vec3(tower.x, high + ABOVE, tower.z));
                flag("level", true);
                return false;
            }
            raise = new Raise(level, middle, turned(), new BlockPos(-50, -22, -14), new BlockPos(END + 22, TOP + 6, 14), this::plan);
        }
        if (level.getEntitiesOfClass(HaloProp.class, net.minecraft.world.phys.AABB.ofSize(tower, 8.0, 12.0, 8.0), p -> p.entityTags().contains(STANDS)).isEmpty()) {
            HaloProp p = HaloProp.set(level, TOWER, tower.subtract(0.0, DECK, 0.0), new Quaternionf().rotationY((float) Math.toRadians(-90.0 * turned())), -1);
            if (p != null) {
                p.addTag(STANDS);
            }
        }
        if (raise != null && raise.done()) {
            flag("built", true);
            raise = null;
        }
        return flag("built");
    }

    /** A pen below the first window: pigs, and one who is none. */
    private boolean animals() {
        if (flag("pen")) {
            return true;
        }
        Vec3 at = world(new Vec3(-20.0, 0.0, -24.0));
        Vec3 floor = ground(at.x, at.z);
        if (floor == null || !level.isPositionEntityTicking(BlockPos.containing(floor))) {
            return false;
        }
        flag("pen", true);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                if (Math.abs(x) == 6 || Math.abs(z) == 6) {
                    Vec3 g = ground(floor.x + x, floor.z + z);
                    level.setBlock(p.set((int) Math.floor(g.x), (int) g.y, (int) Math.floor(g.z)), Blocks.COBBLESTONE_WALL.defaultBlockState(), 3);
                    level.setBlock(p.move(0, 1, 0), Blocks.OAK_FENCE.defaultBlockState(), 3);
                }
            }
        }
        for (int i = 0; i < 6; i++) {
            Entity e = (i == 5 ? EntityTypes.CREEPER : EntityTypes.PIG).create(level, EntitySpawnReason.EVENT);
            Vec3 g = ground(floor.x + level.getRandom().nextInt(7) - 3, floor.z + level.getRandom().nextInt(7) - 3);
            if (e instanceof Mob m && g != null) {
                m.setPos(g);
                m.setPersistenceRequired();
                level.addFreshEntity(m);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ the tour

    private HaloMobEntity corner(Vec3 at) {
        HaloMobEntity c = person("corner", "monitor", "", Script.name("corner"), () -> at);
        if (c != null) {
            c.removeFreeWill();
            c.setPermanentlyInvulnerable(true);
            c.setNoGravity(true);
        }
        return c;
    }

    /** He floats some steps ahead of whoever is highest, and waits where there is something to see. */
    private void tour() {
        goal("Follow Humble Corner up the tower");
        int stop = count("stop");
        // How far up somebody is.
        int climbed = 0;
        for (ServerPlayer p : all) {
            Vec3 here = Raise.way(p.position().subtract(place("tower")), -turned());
            for (int i = climbed; i < WAY.size(); i++) {
                int[] s = WAY.get(i);
                if (Math.abs(here.x - s[0] - 0.5) < 5.0 && Math.abs(here.z - s[2] - 0.5) < 5.0 && Math.abs(here.y - s[1] - 1.0) < 2.5) {
                    climbed = i;
                }
            }
        }
        int until = 0;
        while (until < WAY.size() - 1 && WAY.get(until)[1] < STOPS[stop]) {
            until++;
        }
        until = Math.min(until + 2, WAY.size() - 1);
        int at = Math.min(Math.max(climbed + 7, count("at")), until);
        count("at", at);
        int[] s = WAY.get(at);
        boolean there = at == until;
        Vec3 to = !there ? new Vec3(s[0] + 0.5, s[1] + 2.9, s[2] + 0.5)
                : stop == 2 ? new Vec3(5.0, TOP + 3.0, 0.5) : new Vec3(X0 - 4.5, STOPS[stop] + 2.6, stop == 0 ? Z0 - 4.5 : Z1 + 5.5);
        to = world(to);
        HaloMobEntity c = corner(to);
        if (c == null) {
            return;
        }
        glides(c, to);
        mark(c, 0.5f, "Humble Corner");
        ServerPlayer with = near(c.position(), there ? 8.0 : 30.0);
        if (!there || with == null || Math.abs(with.getY() - c.getY()) > 5.0 || c.position().distanceTo(to) > 2.0) {
            return;
        }
        if (says(SHOWS[stop])) {
            if (stop == STOPS.length - 1) {
                step(ASKED);
            } else {
                count("stop", stop + 1);
            }
        }
    }

    /** Lets him float over there, looking at whoever is with him. */
    private void glides(HaloMobEntity c, Vec3 to) {
        Vec3 way = to.subtract(c.position());
        double far = way.length(), step = Math.min(far, far > 24.0 ? far : 0.16 + far * 0.03);
        double bob = Math.sin(level.getGameTime() * 0.08) * 0.008;
        Vec3 next = far < 0.05 ? c.position() : c.position().add(way.scale(step / far));
        ServerPlayer with = near(c.position(), 40.0);
        float yaw = far > 3.0 ? yaw(c.position(), to) : with == null ? c.getYRot() : yaw(c.position(), with.position());
        float turned = net.minecraft.util.Mth.approachDegrees(c.getYRot(), yaw, 9.0f);
        c.snapTo(next.x, next.y + bob, next.z, turned, 0.0f);
        c.setYHeadRot(turned);
        c.setYBodyRot(turned);
        c.setDeltaMovement(Vec3.ZERO);
    }

    /** Smoke in the valley, and he tells what he should not have told. @return false when all of it is over */
    private boolean asked(Vec3 tower) {
        goal("Listen to Humble Corner");
        Vec3 top = world(new Vec3(5.0, TOP + 1.0, 0.5));
        HaloMobEntity c = corner(top.add(0.0, 2.0, 0.0));
        if (c != null && !flag("saw_asked")) {
            glides(c, top.add(0.0, 2.0, 0.0));
            mark(c, 0.5f, "Humble Corner");
        }
        if (!flag("smoke")) {
            // Where the Brutes have been.
            Vec3 at = world(new Vec3(-125.0, 0.0, 28.0)), floor = ground(at.x, at.z);
            if (floor != null && level.isPositionEntityTicking(BlockPos.containing(floor))) {
                flag("smoke", true);
                HaloProp.set(level, "map:levels/solo/010_jungle/fx/smoke/smoke_thick_large_windy_crash/smoke_thick_large_windy_crash", floor, new Quaternionf(), -1);
            }
        }
        if (near(top, 14.0) == null && !flag("saw_asked")) {
            return true;
        }
        if (!plays("asked", new Scout.Stand(top, 90.0f + turned() * 90.0f), "m03_asked")) {
            return true;
        }
        if (c != null) {
            c.discard(); // he has so much to do
        }
        return false;
    }
}
