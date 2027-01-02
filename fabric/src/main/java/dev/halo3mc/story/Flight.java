package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The end of mission 10: a Warthog in a hall where none belongs, a road that falls behind it and that stops in the middle of the air, and what is left of a hill.
 * Counted from the middle of the citadel; it goes out of its back, along -z.
 */
final class Flight extends Chapter {
    static final String ID = "way_out";
    private static final int CAR = 0, RUN = 1, AFTER = 2;
    private static final int SECOND = 20;
    /** How high it goes, where the hall begins and ends, where the road does, and where the one that he builds comes down. */
    private static final int HIGH = 16, BACK = -47, OPEN = -118, EDGE = -326, DOWN = -446, LAST = -470, HALF = 7;
    private static final String FLOOD = "flood";
    private static final int QUIET = 2 | 16 | 32;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final net.minecraft.sounds.SoundEvent STONE = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(net.minecraft.resources.Identifier.withDefaultNamespace("block.stone.place"));

    private Raise raise;
    private double front = BACK;
    private int built = EDGE, wait;

    Flight(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can(ServerLevel level) {
        return Road.can(level.getServer());
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "The Control Room";
    }

    @Override
    Vec3 wakes() {
        return place(Road.ID, "citadel") == null ? null : step() == AFTER && place("look") != null ? place("look") : world(0.0, HIGH + 0.1, BACK - 8.0);
    }

    /** The hall may have fallen behind him by then; the first steps of it come back at once, and the rest before he gets another car. */
    @Override
    void floors() {
        for (int z = BACK - 2; step() < AFTER && z > BACK - 16; z--) {
            for (int x = -HALF; x <= HALF; x++) {
                set(x, HIGH - 1, z, plate(x, HIGH - 1, z));
                set(x, HIGH - 2, z, f("forerunner_base_floor"));
            }
        }
    }

    @Override
    double reach() {
        return 700.0;
    }

    @Override
    boolean fights() {
        return step() == RUN;
    }

    @Override
    boolean chats() {
        return false;
    }

    private int turned() {
        return saga.kept(Road.ID).getIntOr("turned", 0);
    }

    private Vec3 world(double x, double y, double z) {
        return place(Road.ID, "citadel").add(Raise.way(new Vec3(x, y, z), turned()));
    }

    private Vec3 local(Vec3 at) {
        return Raise.way(at.subtract(place(Road.ID, "citadel")), -turned());
    }

    private float ahead() {
        return yaw(Vec3.ZERO, Raise.way(new Vec3(0.0, 0.0, -1.0), turned()));
    }

    // ------------------------------------------------------------------ what there is of it

    private static Flight lays;

    private static Flight of(ServerLevel over, Chapter of) {
        if (lays == null || lays.level != over || lays.saga != of.saga) {
            lays = new Flight(over, of.saga, of.saga.own(ID));
        }
        return lays;
    }

    /** Has the hall and its road be there. @return whether they are */
    static boolean builds(ServerLevel over, Chapter of) {
        return of(over, of).builds();
    }

    /** Puts somebody into the hall. */
    static void brings(ServerPlayer p, ServerLevel over, Chapter of) {
        Flight f = of(over, of);
        Vec3 at = f.world(over.getRandom().nextInt(7) - 3.0, HIGH + 0.1, BACK - 5.0);
        p.stopRiding();
        p.teleportTo(over, at.x, at.y, at.z, java.util.Set.of(), f.ahead(), 0.0f, true);
        p.resetFallDistance();
    }

    private static BlockState f(String name) {
        return Citadel.of(name);
    }

    /** The road itself: plates one after the other, with light along their edges. */
    private static BlockState plate(int x, int y, int z) {
        int ax = Math.abs(x), k = Math.floorMod(z, 12);
        if (y == HIGH - 1) {
            return ax == HALF ? f("forerunner_dark_plate") : k == 0 ? f("forerunner_dark_plate") : ax == 3 ? f("forerunner_metal") : f("forerunner_floor");
        }
        if (y == HIGH - 2) {
            return ax == HALF && k > 3 && k < 9 ? Blocks.SEA_LANTERN.defaultBlockState() : ax < HALF ? f("forerunner_base_floor") : null;
        }
        return y == HIGH && ax == HALF && k != 0 ? f("forerunner_metal") : null;
    }

    private static BlockState at(int x, int y, int z) {
        int ax = Math.abs(x);
        if (ax <= HALF && z > EDGE && y >= HIGH - 2 && y <= HIGH) {
            BlockState s = plate(x, y, z);
            if (s != null && !(y == HIGH && z > OPEN)) {
                return s;
            }
        }
        if (z > OPEN) {
            // The hall: higher than it is wide, and a rib every eight steps.
            boolean in = ax <= HALF + 2 && y >= HIGH && y <= HIGH + 10 - Math.max(0, ax - 5) && z < BACK;
            if (in) {
                return y == HIGH + 9 && ax < 2 && Math.floorMod(z, 8) == 4 ? Blocks.SEA_LANTERN.defaultBlockState() : AIR;
            }
            if (ax <= HALF + 5 && y >= HIGH - 2 && y <= HIGH + 13) {
                boolean rib = Math.floorMod(z, 8) < 2;
                return !rib && y == HIGH + 2 && ax == HALF + 3 ? Blocks.SEA_LANTERN.defaultBlockState() : f(y < HIGH ? "forerunner_base_floor" : rib ? "forerunner_dark_plate" : y % 4 == 0 ? "forerunner_metal" : "forerunner_wall");
            }
            return null;
        }
        // No hill is in its way.
        return ax <= HALF + 3 && y >= HIGH - 2 && y < HIGH + 16 ? AIR : null;
    }

    private boolean builds() {
        if (flag("made_road")) {
            return true;
        }
        if (place(Road.ID, "citadel") == null || !flag("found_end")) {
            if (place(Road.ID, "citadel") != null) {
                Vec3 down = world(0.0, 0.0, DOWN);
                count("low", Math.max(Scout.high(level, down.x, down.z), level.getSeaLevel() + 1) - (int) Math.floor(place(Road.ID, "citadel").y));
                flag("found_end", true);
            }
            return false;
        }
        boolean there = true;
        for (int z = BACK - 20; z > EDGE - 40; z -= 72) {
            there &= keeps(world(0.0, 0.0, z), 4);
        }
        if (!there) {
            return false;
        }
        if (raise == null) {
            raise = new Raise(level, BlockPos.containing(place(Road.ID, "citadel")), turned(), new BlockPos(-HALF - 5, HIGH - 2, EDGE - 30), new BlockPos(HALF + 5, HIGH + 15, BACK), Flight::at);
        }
        if (!raise.done()) {
            return false;
        }
        raise = null;
        flag("made_road", true);
        return true;
    }

    /** One row of the one he builds while it is driven on: down to the land, without a step one would feel. */
    private void row(int z) {
        double t = Math.clamp((EDGE - z) / (double) (EDGE - DOWN), 0.0, 1.0), s = t * t * (3.0 - 2.0 * t);
        int y = (int) Math.round(HIGH + (count("low") - HIGH) * s);
        for (int x = -HALF; x <= HALF; x++) {
            int ax = Math.abs(x);
            set(x, y - 1, z, ax == HALF ? Blocks.GRASS_BLOCK.defaultBlockState() : ax == 3 ? f("forerunner_metal") : Math.floorMod(x * 31 + z * 17, 5) == 0 ? Blocks.GRASS_BLOCK.defaultBlockState() : f("forerunner_floor"));
            set(x, y - 2, z, Blocks.DIRT.defaultBlockState());
            for (int up = 0; up < 9; up++) {
                set(x, y + up, z, AIR);
            }
        }
    }

    private void set(int x, int y, int z, BlockState s) {
        BlockPos p = BlockPos.containing(world(x, y, z));
        if (level.getBlockState(p) != s) {
            level.setBlock(p, s, QUIET);
        }
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty() || place(Road.ID, "citadel") == null) {
            return place(Road.ID, "citadel") != null;
        }
        if (step() < AFTER && !builds()) {
            goal("Hold on");
            for (ServerPlayer p : all) {
                if (local(p.position()).y < HIGH - 6 && local(p.position()).horizontalDistance() < 400.0) {
                    p.teleportTo(level, world(0, HIGH + 0.1, BACK - 5).x, world(0, HIGH + 12.0, 0).y, world(0, 0, BACK - 5).z, java.util.Set.of(), ahead(), 0.0f, true);
                }
            }
            return true;
        }
        for (int z = BACK - 20; step() < AFTER && z > LAST - 40; z -= 72) {
            keeps(world(0.0, 0.0, z), 4);
        }
        return switch (step()) {
            case CAR -> {
                car();
                yield true;
            }
            case RUN -> {
                runs();
                yield true;
            }
            default -> after();
        };
    }

    private double first() {
        return all.stream().mapToDouble(p -> local(p.position()).z).min().orElse(0.0);
    }

    private double last() {
        return all.stream().filter(p -> local(p.position()).z > LAST - 30).mapToDouble(p -> local(p.position()).z).max().orElse(0.0);
    }

    private void car() {
        goal("Get into the Warthog");
        if (!flag("made_car")) {
            if (since < 10) {
                return;
            }
            flag("made_car", true);
            front = BACK;
            built = EDGE;
            wait = 0;
            for (HaloVehicleEntity v : level.getEntitiesOfClass(HaloVehicleEntity.class, AABB.ofSize(world(0.0, HIGH, -180.0), 700.0, 80.0, 700.0), v -> v.entityTags().contains("halo3mc.way_out"))) {
                List.copyOf(v.crew().seated()).forEach(e -> {
                    if (e != null && !(e instanceof ServerPlayer)) {
                        e.discard();
                    }
                });
                v.discard();
            }
            int cars = 1 + (all.size() - 1) / 2;
            for (int i = 0; i < cars; i++) {
                HaloVehicleEntity v = Dropships.machine(level, "warthog", world(i % 2 == 0 ? 2.5 : -2.5, HIGH + 0.5, BACK - 20.0 - i * 7.0), ahead());
                if (v != null) {
                    v.addTag("halo3mc.way_out");
                    if (i == 0) {
                        rides(v);
                    }
                }
            }
            for (int i = 0; i < 9; i++) {
                HaloMobEntity m = joins(FLOOD, HaloWeapons.spawnFaction(level, i % 3 == 0 ? "flood_combat_elite" : "flood_combat_human", world(level.getRandom().nextInt(11) - 5.0, HIGH + 0.1, OPEN - 14.0 - i * 21.0)));
                if (m != null) {
                    m.setPersistenceRequired();
                }
            }
        }
        for (HaloVehicleEntity v : cars()) {
            also(dev.halo3mc.mark.Marks.Mark.at("car" + v.getId(), v.position().add(0.0, 2.6, 0.0), dev.halo3mc.mark.Marks.Icon.GEM, dev.halo3mc.mark.Marks.Tone.STORY, "Warthog"));
        }
        shouts("m10_car");
        if (first() < BACK - 34.0 || since > 45 * SECOND) {
            step(RUN);
        }
    }

    private List<HaloVehicleEntity> cars() {
        return level.getEntitiesOfClass(HaloVehicleEntity.class, AABB.ofSize(world(0.0, HIGH, -80.0), 90.0, 40.0, 90.0), v -> v.entityTags().contains("halo3mc.way_out"));
    }

    /** Dunn has the gun, and the Arbiter the seat beside him who drives. */
    private void rides(HaloVehicleEntity v) {
        gone("dunn");
        gone("arbiter");
        HaloMobEntity dunn = person("dunn", "marine", "assault_rifle", "Pvt. Dunn", () -> v.position()), he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> v.position());
        int seat = 1;
        for (HaloMobEntity m : new HaloMobEntity[] {dunn, he}) {
            if (m != null) {
                m.setPermanentlyInvulnerable(true);
                while (seat < 4 && !v.crew().take(m, seat, HaloCrew.Act.SIT)) {
                    seat++;
                }
                seat++;
            }
        }
    }

    private void runs() {
        goal("Drive");
        double first = first(), last = last();
        mark(world(0.0, count("low") + 6.0, DOWN), "Out");
        if (first < -236.0) {
            shouts("m10_road");
        }
        // It builds as far ahead as one can brake, and never farther.
        while (first < EDGE + 46 && built > LAST && built > first - 62.0) {
            row(built--);
            if (built % 7 == 0) {
                Vec3 at = world(0.0, HIGH + (count("low") - HIGH) * 0.5, built);
                level.playSound(null, BlockPos.containing(at), STONE, SoundSource.BLOCKS, 2.0f, 0.7f);
            }
        }
        // And it falls behind them, as fast as somebody drives who does not turn around.
        if (++wait > 2 * SECOND) {
            front = Math.min(front - 0.52, last + 52.0);
        }
        int done = count("fallen") == 0 ? BACK : count("fallen");
        while (done - 6 > front && done > LAST) {
            falls(done);
            done -= 6;
            count("fallen", done);
        }
        for (ServerPlayer p : List.copyOf(all)) {
            Vec3 at = local(p.position());
            double way = at.z < EDGE ? Math.min(HIGH, count("low")) : HIGH;
            if (at.z > LAST && at.y < way - 12.0 && p.isAlive()) {
                p.stopRiding();
                p.hurtServer(level, level.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            }
        }
        if (first < DOWN + 4.0) {
            leaves(FLOOD);
            step(AFTER);
            return;
        }
        // Whoever wakes up where it has all fallen gets another one.
        if (done < BACK - 20 && first > BACK - 30.0) {
            flag("made_road", false);
            flag("made_car", false);
            count("fallen", 0);
            for (int z = EDGE; z > built; z--) {
                for (int x = -HALF; x <= HALF; x++) {
                    for (int y = Math.min(HIGH, count("low")) - 3; y <= Math.max(HIGH, count("low")) + 1; y++) {
                        BlockPos p = BlockPos.containing(world(x, y, z));
                        BlockState s = level.getBlockState(p);
                        if (s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s == f("forerunner_floor") || s == f("forerunner_metal")) {
                            level.setBlock(p, AIR, QUIET);
                        }
                    }
                }
            }
            left(FLOOD).forEach(net.minecraft.world.entity.Entity::discard);
            step(CAR);
        }
    }

    /** Six rows of it let go. */
    private void falls(int from) {
        var random = level.getRandom();
        for (int z = from; z > from - 6; z--) {
            boolean his = z <= EDGE;
            for (int x = -HALF - 5; x <= HALF + 5; x++) {
                for (int y = his ? Math.min(HIGH, count("low")) - 3 : HIGH - 2; y <= (his ? Math.max(HIGH, count("low")) + 1 : HIGH + 13); y++) {
                    BlockPos p = BlockPos.containing(world(x, y, z));
                    BlockState s = level.getBlockState(p);
                    if (s.isAir() || his && (Math.abs(x) > HALF || z < DOWN)) {
                        continue;
                    }
                    if (random.nextInt(y < HIGH ? 9 : 26) == 0) {
                        FallingBlockEntity b = FallingBlockEntity.fall(level, p, s);
                        b.disableDrop();
                        b.setDeltaMovement((random.nextDouble() - 0.5) * 0.25, 0.05 + random.nextDouble() * 0.12, (random.nextDouble() - 0.5) * 0.25);
                    }
                    level.setBlock(p, AIR, QUIET);
                }
            }
        }
        Vec3 at = world(random.nextInt(11) - 5.0, HIGH, from - 3.0), up = new Vec3(0.0, 1.0, 0.0);
        if (from % 12 == BACK % 12) {
            Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, at, up, up);
            level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0f, 0.5f + random.nextFloat() * 0.2f);
        }
    }

    // ------------------------------------------------------------------ and afterwards

    /** A flat green field, and the rest of it gone. */
    private static BlockState field(int x, int y, int z) {
        if (z < BACK - 1) {
            return Math.abs(x) <= HALF + 5 && at(x, y, z) != null ? AIR : null;
        }
        boolean was = Citadel.at(x, y, z) != null;
        if (!was) {
            return null;
        }
        return y >= 0 ? AIR : y == -1 ? Blocks.GRASS_BLOCK.defaultBlockState() : y > -5 ? Blocks.DIRT.defaultBlockState() : null;
    }

    private boolean after() {
        goal("It is over");
        Vec3 citadel = place(Road.ID, "citadel");
        keeps(citadel, 7);
        if (!flag("made_field")) {
            if (raise == null) {
                raise = new Raise(level, BlockPos.containing(citadel), turned(), new BlockPos(-Citadel.WIDE, -5, EDGE - 2), new BlockPos(Citadel.WIDE, Citadel.HIGH, Citadel.FRONT), Flight::field);
            }
            boolean done = raise.done();
            if (done) {
                raise = null;
                flag("made_field", true);
                for (HaloProp p : level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(citadel, 150.0, 140.0, 150.0))) {
                    p.discard();
                }
                List<BlockPos> wet = new ArrayList<>();
                for (int i = 0; i < 260; i++) {
                    Vec3 at = ground(citadel.x + level.getRandom().nextInt(70) - 35, citadel.z + level.getRandom().nextInt(70) - 35);
                    if (at != null && level.getBlockState(BlockPos.containing(at).below()).is(Blocks.GRASS_BLOCK)) {
                        wet.add(BlockPos.containing(at));
                    }
                }
                wet.forEach(p -> level.setBlock(p, (level.getRandom().nextInt(7) == 0 ? Blocks.POPPY : Blocks.SHORT_GRASS).defaultBlockState(), QUIET));
            }
        }
        Vec3 look = hill("look", citadel, 0.0f, 180.0f, 95, 165, 9);
        if (look == null || !flag("made_field") || !keeps(look, 3) || !evens("look", 7.0, 7.0)) {
            return true;
        }
        Vec3 at = ground(look.x, look.z);
        if (at == null || since < 3 * SECOND && !flag("saw_after")) {
            return true;
        }
        hour(1000L, 9000L, 6000L);
        if (!plays("after", new Scout.Stand(at, yaw(look, citadel)), "m10_after")) {
            return true;
        }
        gone("dunn");
        gone("arbiter");
        return false;
    }

    @Override
    void ends() {
        left(FLOOD).forEach(net.minecraft.world.entity.Entity::discard);
    }
}
