package dev.halo3mc.story;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** The other half of mission 4: a village that Brutes come to every night, and who has been standing at its gate since he fell out of the sky. */
final class Gate extends Chapter {
    static final String ID = "arbiter_rally";
    private static final int SMOKE = 0, SIEGE = 1, MET = 2, WALK = 3;
    private static final int SECOND = 20, WAVES = 3;
    private static final String FOES = "siege";
    /** How far the fence goes to either side, and how wide the way through it is. */
    private static final int WING = 17, OPEN = 2;
    private Mob greets;

    Gate(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    static boolean can() {
        return Broken.can();
    }

    /** A village that is there already, when one is about as far as it should be. */
    static void seeks(ServerLevel level, Chapter of, Vec3 base, Vec3 hill) {
        BlockPos found = level.findNearestMapStructure(StructureTags.VILLAGE, BlockPos.containing(hill), 40, false);
        if (found == null) {
            return;
        }
        Vec3 at = Vec3.atBottomCenterOf(found);
        double far = at.subtract(hill).horizontalDistance();
        if (far > 280.0 && far < 1000.0 && at.subtract(base).horizontalDistance() > 260.0) {
            of.place("village", new Vec3(at.x, Scout.high(level, at.x, at.z), at.z));
            of.flag("real", true);
        }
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
        Vec3 gate = place("gate");
        return gate == null ? place(Broken.ID, "ship") : gate.subtract(out().scale(9.0));
    }

    @Override
    boolean fights() {
        return step() == SIEGE;
    }

    @Override
    boolean chats() {
        return false; // the Chief does not even know yet that he is alive
    }

    /** Out of the gate, towards whoever comes. */
    private Vec3 out() {
        return switch (count("faces")) {
            case 0 -> new Vec3(1.0, 0.0, 0.0);
            case 1 -> new Vec3(0.0, 0.0, 1.0);
            case 2 -> new Vec3(-1.0, 0.0, 0.0);
            default -> new Vec3(0.0, 0.0, -1.0);
        };
    }

    @Override
    boolean goesOn() {
        nods();
        if (all.isEmpty()) {
            return true;
        }
        Vec3 village = place(Broken.ID, "village"), ship = place(Broken.ID, "ship");
        if (village == null) {
            Vec3 from = all.getFirst().position();
            village = find("village", from, all.getFirst().getYRot(), 180.0f, 260, 480, 50);
            if (village == null) {
                return true;
            }
        }
        if (ship == null) {
            ship = all.getFirst().position();
        }
        if (!flag("made_gate")) {
            goal("Look for survivors: follow the smoke");
            mark(village.add(0.0, 18.0, 0.0), "Smoke");
            if (near(village, 330.0) != null) {
                builds(village, ship);
            }
            return true;
        }
        Vec3 gate = place("gate");
        HaloMobEntity he = arbiter(gate);
        switch (step()) {
            case SMOKE -> {
                goal("Look for survivors: follow the smoke");
                mark(gate.add(0.0, 12.0, 0.0), "Smoke");
                if (near(gate, 190.0) != null) {
                    shouts("m04_smoke");
                    step(SIEGE);
                }
            }
            case SIEGE -> {
                goal("Help whoever holds the gate");
                mark(gate.add(0.0, 7.0, 0.0), "Gate");
                if (near(gate, 75.0) != null) {
                    says("m04_gate");
                }
                if (waves(FOES, gate, 200.0, WAVES, 6, n -> comes(gate, n)) && quiet()) {
                    step(MET);
                }
            }
            case MET -> {
                goal("Meet the Arbiter at the gate");
                if (he != null) {
                    mark(he, 0.7f, "Arbiter");
                }
                if (near(gate, 9.0) == null && !flag("saw_arbiter") || since < 2 * SECOND) {
                    return true;
                }
                Scout.Stand stand = new Scout.Stand(gate.add(out().scale(4.5)), yaw(out(), Vec3.ZERO));
                // So much has been blown up there that they would stand in a hole.
                place("stage", gate.add(out().scale(6.0)));
                if (!flag("saw_arbiter") && !evens("stage", 4.6, 0.8)) {
                    return true;
                }
                if (greets == null && !flag("saw_arbiter")) {
                    greets(stand);
                }
                if (plays("arbiter", stand, "m04_arbiter")) {
                    goes();
                    if (he != null) {
                        he.turnTo(stand.yaw());
                    }
                    step(WALK);
                }
            }
            default -> {
                return walks(he, gate, village);
            }
        }
        return true;
    }

    private HaloMobEntity arbiter(Vec3 gate) {
        if (near(gate, 210.0) == null) {
            return person("arbiter");
        }
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> gate.subtract(out().scale(1.5)));
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
            if (step() < WALK && !he.holdsPost()) {
                he.hold(gate.add(out().scale(1.0)));
            }
        }
        return he;
    }

    /** One wave of them: over the field first, then out of the air, then with what they have left. */
    private boolean comes(Vec3 gate, int wave) {
        Vec3 field = gate.add(out().scale(34.0));
        float side = yaw(Vec3.ZERO, out());
        int players = all.size(), hard = dev.halo3mc.HaloDifficulty.current(level.getDifficulty()).ordinal();
        return switch (wave) {
            case 0 -> {
                var pack = comes(FOES, field, 11.0, "brute_major", "brute", "brute", "grunt_major", "grunt", "grunt", "grunt", "jackal", "jackal");
                pack.forEach(m -> m.order(gate));
                yield !pack.isEmpty();
            }
            case 1 -> {
                boolean any = ship(FOES, "phantom", Team.COVENANT, gate, side + 38.0, 44.0, "troops") | ship(FOES, "phantom", Team.COVENANT, gate, side - 40.0, 48.0, "brutes");
                yield any;
            }
            default -> {
                boolean any = ship(FOES, "phantom", Team.COVENANT, gate, side + 4.0, 50.0, "hunters") | ship(FOES, "phantom", Team.COVENANT, gate, side - 55.0, 46.0, "brutes");
                if (players > 2 || hard >= 2) {
                    any |= ship(FOES, "phantom", Team.COVENANT, gate, side + 58.0, 46.0, "troops");
                }
                yield any;
            }
        };
    }

    // ------------------------------------------------------------------ the village and its gate

    /** Has the village stand there, and puts a fence with a gate before the side he comes from. */
    private void builds(Vec3 village, Vec3 ship) {
        if (!keeps(village, 8)) {
            return;
        }
        if (place("gate") != null) {
            if (evens("gate", 11.0, 9.0)) {
                Vec3 out = out(), side = new Vec3(-out.z, 0.0, out.x), gate = place("gate").subtract(out.scale(5.0));
                fence(this, gate, out, side);
                burns(gate, out, side);
                place("gate", gate);
                flag("made_gate", true);
                dev.halo3mc.Halo3Mod.LOGGER.info("Broken Static: the gate is at {}", gate);
            }
            return;
        }
        if (!saga.kept(Broken.ID).getBooleanOr("real", false) && !flag("made_village")) {
            flag("made_village", true);
            var biome = level.getBiome(BlockPos.containing(village));
            String kind = biome.is(net.minecraft.tags.BiomeTags.HAS_VILLAGE_DESERT) ? "desert" : biome.is(net.minecraft.tags.BiomeTags.HAS_VILLAGE_SAVANNA) ? "savanna"
                    : biome.is(net.minecraft.tags.BiomeTags.HAS_VILLAGE_SNOWY) ? "snowy" : biome.is(net.minecraft.tags.BiomeTags.HAS_VILLAGE_TAIGA) ? "taiga" : "plains";
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                    String.format(java.util.Locale.ROOT, "place structure minecraft:village_%s %d %d %d", kind, (int) village.x, (int) village.y, (int) village.z));
            return;
        }
        Vec3 way = ship.subtract(village);
        int faces = Math.abs(way.x) > Math.abs(way.z) ? way.x > 0.0 ? 0 : 2 : way.z > 0.0 ? 1 : 3;
        count("faces", faces);
        Vec3 out = out(), side = new Vec3(-out.z, 0.0, out.x);
        // The first place beyond the last house where the ground is fairly even.
        double best = Double.MAX_VALUE;
        Vec3 gate = null;
        for (int far = 34; far < 96; far += 3) {
            for (int off = -18; off <= 18; off += 6) {
                Vec3 at = village.add(out.scale(far)).add(side.scale(off));
                double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
                int made = 0;
                for (int i = -WING; i <= WING; i += 2) {
                    for (int k = -6; k <= 10; k += 4) {
                        Vec3 g = ground(at.x + side.x * i + out.x * k, at.z + side.z * i + out.z * k);
                        if (g == null) {
                            made += 50;
                            continue;
                        }
                        if (Math.abs(i) < 10) {
                            low = Math.min(low, g.y);
                            high = Math.max(high, g.y);
                        }
                        made += natural(level.getBlockState(BlockPos.containing(g).below())) ? 0 : 1;
                    }
                }
                double bad = (high - low) * 1.4 + made * 3.0 + far * 0.12 + Math.abs(off) * 0.05;
                if (bad < best) {
                    best = bad;
                    gate = ground(at.x, at.z);
                }
            }
        }
        if (gate == null) {
            return;
        }
        // The ground before it is trodden flat; so the middle of that is some steps farther out.
        place("gate", Vec3.atBottomCenterOf(BlockPos.containing(gate)).add(out.scale(5.0)));
    }

    private static boolean natural(BlockState s) {
        return s.is(net.minecraft.tags.BlockTags.SUBSTRATE_OVERWORLD) || s.is(net.minecraft.tags.BlockTags.SAND) || s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK)
                || s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.TERRACOTTA);
    }

    private static void set(ServerLevel level, Vec3 at, int up, BlockState s) {
        level.setBlock(BlockPos.containing(at.x, at.y + up, at.z), s, 2);
    }

    /** Stakes, as high as somebody could reach, in a bow about the gate; and two strong posts with a beam over them. */
    static void fence(Chapter of, Vec3 gate, Vec3 out, Vec3 side) {
        ServerLevel level = of.level;
        var random = net.minecraft.util.RandomSource.create(BlockPos.containing(gate).asLong());
        for (int i = -WING; i <= WING; i++) {
            int a = Math.abs(i);
            Vec3 at = gate.add(side.scale(i)).subtract(out.scale(Math.round(a * a / 34.0)));
            Vec3 g = of.ground(at.x, at.z);
            if (g == null) {
                continue;
            }
            // Whatever grew there is gone; they needed the wood.
            for (int k = -3; k <= 6; k++) {
                Vec3 free = of.ground(at.x + out.x * k, at.z + out.z * k);
                for (int up = 0; free != null && up < 9; up++) {
                    BlockPos p = BlockPos.containing(free.x, free.y + up, free.z);
                    if (dev.halo3mc.frontier.SitePiece.grown(level.getBlockState(p)) && !level.getBlockState(p).isAir()) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            g = of.ground(at.x, at.z);
            if (a <= OPEN) {
                for (int k = -2; k <= 2; k++) {
                    Vec3 path = of.ground(at.x + out.x * k, at.z + out.z * k);
                    if (path != null && level.getBlockState(BlockPos.containing(path).below()).is(Blocks.GRASS_BLOCK)) {
                        level.setBlock(BlockPos.containing(path).below(), Blocks.DIRT_PATH.defaultBlockState(), 2);
                    }
                }
                continue;
            }
            if (a == OPEN + 1) {
                int top = (int) gate.y + 6;
                for (int y = (int) g.y - 1; y <= top; y++) {
                    level.setBlock(BlockPos.containing(at.x, y, at.z), Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState(), 2);
                }
                level.setBlock(BlockPos.containing(at.x, top + 1, at.z), Blocks.COBBLESTONE_WALL.defaultBlockState(), 2);
                continue;
            }
            int high = 3 + random.nextInt(2) + (a > WING - 3 ? -1 : 0);
            for (int up = -1; up < high; up++) {
                set(level, g, up, Blocks.SPRUCE_LOG.defaultBlockState());
            }
            set(level, g, high, Blocks.SPRUCE_FENCE.defaultBlockState());
            if (a % 5 == 0) {
                set(level, g.subtract(out), 2, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
                set(level, g.subtract(out), 1, Blocks.SPRUCE_FENCE.defaultBlockState());
                set(level, g.subtract(out), 0, Blocks.SPRUCE_FENCE.defaultBlockState());
            }
        }
        Direction.Axis axis = side.x != 0.0 ? Direction.Axis.X : Direction.Axis.Z;
        for (int i = -OPEN - 2; i <= OPEN + 2; i++) {
            BlockPos at = BlockPos.containing(gate.x + side.x * i, gate.y + 5, gate.z + side.z * i);
            if (Math.abs(i) != OPEN + 1) {
                level.setBlock(at, Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis), 2);
            }
            if (Math.abs(i) == 1) {
                level.setBlock(at.below(), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), 2);
            }
        }
    }

    /** What the last nights have left: burnt carts of hay out on the field, and smoke one sees from afar. */
    private void burns(Vec3 gate, Vec3 out, Vec3 side) {
        int[][] heaps = {{15, -11}, {24, 9}, {11, 14}};
        for (int[] h : heaps) {
            Vec3 g = ground(gate.x + out.x * h[0] + side.x * h[1], gate.z + out.z * h[0] + side.z * h[1]);
            if (g == null) {
                continue;
            }
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    Vec3 at = ground(g.x + x, g.z + z);
                    if (at != null && level.getRandom().nextInt(4) > 0) {
                        set(level, at, 0, (x == 0 && z == 0 ? Blocks.HAY_BLOCK : level.getRandom().nextBoolean() ? Blocks.COAL_BLOCK : Blocks.HAY_BLOCK).defaultBlockState());
                        set(level, at, -1, Blocks.COARSE_DIRT.defaultBlockState());
                    }
                }
            }
            set(level, g, 1, Blocks.CAMPFIRE.defaultBlockState().setValue(net.minecraft.world.level.block.CampfireBlock.SIGNAL_FIRE, true));
        }
        Vec3 g = ground(gate.x + out.x * heaps[1][0], gate.z + out.z * heaps[1][0]);
        if (g != null) {
            HaloProp.set(level, "map:levels/solo/010_jungle/fx/smoke/smoke_thick_large_windy_crash/smoke_thick_large_windy_crash", g, new Quaternionf(), -1);
        }
        Entity golem = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.EVENT);
        Vec3 in = ground(gate.x - out.x * 8.0 + side.x * 5.0, gate.z - out.z * 8.0 + side.z * 5.0);
        if (golem != null && in != null) {
            golem.setPos(in);
            level.addFreshEntity(golem);
        }
    }

    // ------------------------------------------------------------------ they know him there

    /** Somebody of the village stands by, and greets him as they always do. */
    private void greets(Scout.Stand stand) {
        Vec3 at = stand.in(2.2, -2.5), floor = ground(at.x, at.z);
        if (EntityTypes.VILLAGER.create(level, EntitySpawnReason.EVENT) instanceof Mob m) {
            m.setPos(floor == null ? at : floor);
            m.setNoAi(true);
            m.setPermanentlyInvulnerable(true);
            float yaw = yaw(at, stand.in(0.0, -2.2));
            m.snapTo(m.getX(), m.getY(), m.getZ(), yaw, 0.0f);
            m.setYHeadRot(yaw);
            m.setYBodyRot(yaw);
            level.addFreshEntity(m);
            greets = m;
        }
    }

    private void nods() {
        if (greets == null) {
            return;
        }
        long beat = level.getGameTime() % 46;
        greets.setXRot(beat < 6 || beat >= 12 && beat < 18 ? 42.0f : 0.0f);
        if (beat == 0) {
            level.playSound(null, greets.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.5f, 1.0f);
        }
    }

    /** He goes back to what he was doing. */
    private void goes() {
        if (greets != null) {
            greets.setNoAi(false);
            greets.setPermanentlyInvulnerable(false);
            greets.setXRot(0.0f);
            greets = null;
        }
    }

    @Override
    void ends() {
        goes();
    }

    /** From the gate to the middle of the village and a little on, as fast as they talk. @return false when all has been said */
    private boolean walks(HaloMobEntity he, Vec3 gate, Vec3 village) {
        goal("Walk with the Arbiter");
        if (he == null) {
            return true;
        }
        mark(he, 0.7f, "Arbiter");
        boolean with = near(he.position(), 14.0) != null;
        if (with && since > SECOND) {
            says("m04_walk");
        }
        Vec3 way = village.subtract(gate).multiply(1, 0, 1), side = new Vec3(-way.z, 0.0, way.x).normalize();
        double[][] spots = {{0.3, 0.0}, {0.62, 5.0}, {0.95, 0.0}, {1.2, -6.0}, {1.25, 6.0}, {0.95, 0.0}};
        int at = count("spot");
        Vec3 flat = gate.add(way.scale(spots[at][0])).add(side.scale(spots[at][1])), to = ground(flat.x, flat.z);
        if (!with) {
            he.hold(he.position());
        } else if (to != null) {
            if (he.position().subtract(to).horizontalDistance() < 3.5 || since % 400 == 399) {
                if (at < spots.length - 1) {
                    count("spot", at + 1);
                }
            } else if (since % 20 == 0) {
                he.march(to);
            }
        }
        return !(said("m04_walk") && quiet());
    }
}
