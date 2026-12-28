package dev.halo3mc.frontier;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.forge.Forge;
import dev.halo3mc.scarab.HaloScarabGameTest;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Places out in the world, from the first look at one to losing it again, and those who are only passing by. */
public class FrontierGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.teleportTo(at.x, at.y, at.z);
        p.setNoGravity(true);
        p.setPermanentlyInvulnerable(true);
        return p;
    }

    private static void leave(ServerLevel level, Vec3 at, ServerPlayer... players) {
        level.getEntitiesOfClass(Entity.class, new AABB(at, at).inflate(200.0), e -> e instanceof HaloMobEntity || e instanceof HaloVehicleEntity || e instanceof HaloProp || e instanceof HaloDropship)
                .forEach(Entity::discard);
        for (ServerPlayer p : players) {
            level.getServer().getPlayerList().remove(p);
        }
    }

    private static void kill(ServerLevel level, Set<UUID> all) {
        for (UUID id : Set.copyOf(all)) {
            if (level.getEntity(id) instanceof HaloMobEntity m) {
                m.setPermanentlyInvulnerable(false);
                m.kill(level);
            }
        }
    }

    /** Nobody looks for long: wherever there is land, something of Halo's stands within a short flight. */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void theWorldIsFullOfPlaces(GameTestHelper helper) {
        var all = helper.getLevel().registryAccess();
        var settings = all.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var biomes = MultiNoiseBiomeSource.createFromPreset(all.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        var ground = new NoiseBasedChunkGenerator(biomes, settings);
        var set = all.lookupOrThrow(Registries.STRUCTURE_SET).getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath("halo3mc", "sites"))).value();
        var spread = (RandomSpreadStructurePlacement) set.placement();
        LevelHeightAccessor high = LevelHeightAccessor.create(-64, 384);
        int land = 0, found = 0, wide = 12;
        long spent = 0;
        double farthest = 0;
        for (long seed : new long[] {1752201921921078088L, -5208813975773584311L, 42L}) {
            var state = RandomState.createForTesting(all.lookupOrThrow(Registries.NOISE), seed, settings.value());
            var climate = state.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED);
            for (int i = 0; i < wide * wide; i++) {
                ChunkPos chunk = spread.getPotentialStructureChunk(seed, (i % wide - wide / 2) * spread.spacing(), (i / wide - wide / 2) * spread.spacing());
                if (Math.abs(chunk.x()) < 8 && Math.abs(chunk.z()) < 8) {
                    continue;
                }
                int top = ground.getFirstOccupiedHeight(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ(), Heightmap.Types.WORLD_SURFACE_WG, high, state);
                boolean dry = top >= ground.getSeaLevel();
                land += dry ? 1 : 0;
                long now = System.nanoTime();
                for (var entry : set.structures()) {
                    var start = entry.structure().value().generate(entry.structure(), Level.OVERWORLD, all, ground, biomes, climate, state, helper.getLevel().getServer().getStructureTemplateManager(), seed,
                            chunk, high, entry.structure().value().biomes()::contains);
                    if (start != null && !start.getPieces().isEmpty()) {
                        found++;
                        BlockPos middle = ((SitePiece) start.getPieces().getFirst()).middle;
                        farthest = Math.max(farthest, Math.max(Math.abs(middle.getX() - chunk.getMiddleBlockX()), Math.abs(middle.getZ() - chunk.getMiddleBlockZ())));
                        break;
                    }
                }
                spent += System.nanoTime() - now;
            }
        }
        int cells = 3 * wide * wide;
        String what = found + " places in " + cells + " regions, " + land + " of them on land, up to " + farthest + " blocks off, " + spent / 1000 / cells + " us each";
        System.out.println("SITES " + what);
        helper.assertTrue(found > land * 0.85, what);
        helper.assertTrue(farthest <= 70.0, what); // farther out the game would cut them off
        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 3600)
    public void aPlaceIsTakenHeldAndLost(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = HaloScarabGameTest.arena(helper, 11);
        Vec3 at = Vec3.atBottomCenterOf(middle);
        ServerPlayer p = player(helper, at.add(40.0, 1.0, 0.0));
        Frontier f = Frontier.of(level);
        Site s = f.place(level, Kind.LOOKOUT, "tower_4", 1, middle);
        int[] step = new int[1];
        long[] since = new long[1];
        helper.onEachTick(() -> {
            long t = helper.getTick() - since[0];
            int was = step[0];
            switch (step[0]) {
                case 0 -> {
                    if (s.built && s.manned) {
                        helper.assertTrue(s.foes.size() >= 4, "somebody holds it, " + s.foes.size());
                        helper.assertTrue(level.getEntitiesOfClass(HaloProp.class, new AABB(at, at).inflate(40.0)).size() > 3, "and there is something there to hold");
                        helper.assertTrue(s.known.contains(p.getUUID()), "whoever sees it knows of it");
                        p.teleportTo(at.x + 2.0, at.y + 1.0, at.z + 2.0);
                        step[0]++;
                    }
                }
                case 1 -> {
                    helper.assertTrue(!s.ours() && s.taking == 0.0f, "nobody takes it from under them");
                    if (t > 100) {
                        kill(level, s.foes);
                        step[0]++;
                    }
                }
                case 2 -> {
                    if (s.ours()) {
                        helper.assertTrue(t > 180, "it takes a while, " + t);
                        helper.assertTrue(s.level == 1 && s.orders == 1 && f.taken > 0, s.level + " " + s.orders);
                        helper.assertTrue(level.getEntitiesOfClass(HaloProp.class, new AABB(at, at).inflate(30.0)).stream().anyMatch(e -> e.use().equals("radio")), "a base has a radio");
                        Site again = Site.read(s.write());
                        helper.assertTrue(again != null && again.ours() && again.level == 1 && again.known.equals(s.known) && again.middle.equals(s.middle), "and is still ours tomorrow");
                        Bases.attack(level, s);
                        helper.assertTrue(s.fighting(), "it can be attacked");
                        step[0]++;
                    }
                }
                case 3 -> {
                    // Whoever comes is dealt with.
                    if (t % 40 == 0) {
                        for (HaloMobEntity m : level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(120.0), x -> x.isAlive() && x.faction().team() == Team.COVENANT
                                && !(x.getVehicle() instanceof HaloDropship) && !(x.getVehicle() instanceof HaloVehicleEntity v && v.hooked()))) {
                            m.kill(level);
                        }
                    }
                    if (!s.fighting()) {
                        helper.assertTrue(s.ours() && s.level == 2, "it has held and is the stronger for it, " + s.level);
                        f.lose(level, s, List.of());
                        helper.assertTrue(!s.ours() && s.level == 0 && !s.name().startsWith("Outpost"), s.name());
                        step[0]++;
                    }
                }
                default -> { }
            }
            since[0] = was == step[0] ? since[0] : helper.getTick();
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(step[0] == 4, "step " + step[0] + ": " + f.describe(at));
            leave(level, at, p);
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 2400)
    public void aPatrolComesPastAndGoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos here = helper.absolutePos(BlockPos.ZERO).offset(3000, 0, 9000);
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                level.getChunk((here.getX() >> 4) + x, (here.getZ() >> 4) + z);
                level.setChunkForced((here.getX() >> 4) + x, (here.getZ() >> 4) + z, true);
            }
        }
        Vec3 at = new Vec3(here.getX() + 0.5, Pitch.ground(level, here.getX(), here.getZ()), here.getZ() + 0.5);
        ServerPlayer p = player(helper, at);
        Frontier f = Frontier.of(level);
        boolean[] sent = new boolean[1];
        double[] first = {-1.0}, least = {1000.0};
        helper.onEachTick(() -> {
            long t = helper.getTick();
            List<HaloMobEntity> all = level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(140.0), m -> m.isAlive() && m.entityTags().contains(Patrols.TAG));
            if (t == 30) {
                p.setGameMode(GameType.CREATIVE); // they leave him alone
                sent[0] = Patrols.of(level).send(Patrols.Kind.SQUAD, p);
                helper.assertTrue(sent[0], "there is room for a squad on open land");
            } else if (t == 32) {
                helper.assertTrue(all.size() >= 3, "a squad, " + all.size());
                first[0] = all.stream().mapToDouble(m -> m.position().distanceTo(at)).min().orElse(0.0);
                helper.assertTrue(first[0] > 34.0, "from afar, " + first[0]);
            } else if (t > 32 && t % 20 == 0) {
                least[0] = Math.min(least[0], all.stream().mapToDouble(m -> m.position().distanceTo(at)).min().orElse(1000.0));
            }
            if (t == 1500) {
                helper.assertTrue(least[0] < first[0] - 10.0, "they come closer, " + first[0] + " to " + least[0] + "; " + Patrols.of(level).describe());
                p.teleportTo(at.x + 400.0, at.y + 40.0, at.z);
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getTick() > 1560, "in time");
            List<HaloMobEntity> left = level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(140.0), m -> m.isAlive() && m.entityTags().contains(Patrols.TAG));
            helper.assertTrue(left.isEmpty(), "nobody is left behind: " + left.stream().map(m -> m.getType().toShortString() + " " + m.position() + " in " + m.getVehicle()).toList()
                    + "; " + Patrols.of(level).describe());
            f.bed(at, 1.0);
            leave(level, at, p);
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 200)
    public void aBaseTakesWhatItCanUse(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = HaloScarabGameTest.arena(helper, 13);
        ServerPlayer p = player(helper, Vec3.atBottomCenterOf(middle).add(2.0, 1.0, 2.0));
        Frontier f = Frontier.of(level);
        Site s = f.place(level, Kind.CAMP, "camp_1", 0, middle);
        helper.runAfterDelay(20, () -> {
            f.capture(level, s);
            helper.assertTrue(s.level == 1 && s.orders == 1, "a new base");
            helper.assertTrue("none".equals(Bases.supply(p, "minecraft:iron_ingot")) && "nowhere".equals(Bases.supply(p, "minecraft:dirt")), "nothing comes of nothing");
            p.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 64));
            helper.assertTrue(Bases.supply(p, "minecraft:iron_ingot") == null, "it takes iron");
            helper.assertTrue(s.level == 2 && s.orders == 6 && s.given == 256, "and is the stronger for it: " + s.level + " " + s.orders + " " + s.given);
            helper.assertTrue(p.getInventory().countItem(net.minecraft.world.item.Items.IRON_INGOT) == 0, "all of it");
            p.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_INGOT, 9));
            helper.assertTrue(Bases.supply(p, "minecraft:netherite_ingot") == null && s.level == 3, "up to a point");
            helper.assertTrue(p.getInventory().countItem(net.minecraft.world.item.Items.NETHERITE_INGOT) == 6, "and no more than it can use");
            helper.assertTrue("full".equals(Bases.supply(p, "minecraft:netherite_ingot")), "then it has enough");
            for (String feat : List.of("root", "contact", "borrowed", "power", "horizon", "survivors", "village", "beachhead", "call", "supplies", "tank", "hold", "three", "scarab", "leader")) {
                helper.assertTrue(level.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("halo3mc", "war/" + feat)) != null, feat + " is there");
            }
            var beachhead = level.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("halo3mc", "war/beachhead"));
            helper.assertTrue(p.getAdvancements().getOrStartProgress(beachhead).isDone(), "the first base is remembered");
            leave(level, Vec3.atBottomCenterOf(middle), p);
            helper.succeed();
        });
    }

    @GameTest(structure = EMPTY, maxTicks = 700)
    public void aLeaderLeavesWhatNobodyElseHas(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = HaloScarabGameTest.arena(helper, 18);
        Vec3 at = Vec3.atBottomCenterOf(middle);
        ServerPlayer p = player(helper, at.add(30.0, 1.0, 0.0));
        p.setGameMode(GameType.CREATIVE);
        Site s = Frontier.of(level).place(level, Kind.CAMP, "camp_3", 0, middle);
        s.boss = 1;
        Leaders.Leader who = Leaders.of(s);
        boolean[] killed = new boolean[1];
        helper.onEachTick(() -> {
            if (s.bossId != null && !killed[0] && helper.getTick() > 100 && level.getEntity(s.bossId) instanceof HaloMobEntity mob) {
                helper.assertTrue(mob.getMaxHealth() > 1.5f * dev.halo3mc.combat.HaloWeapons.spawnFaction(level, who.who(), at.add(0.0, 40.0, 0.0)).getMaxHealth(), "he takes more than others");
                Site again = Site.read(s.write());
                helper.assertTrue(again.boss == 1 && mob.getUUID().equals(again.bossId), "he is still there tomorrow");
                mob.setLastHurtByPlayer(p, 100);
                mob.kill(level);
                killed[0] = true;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(killed[0] && Leaders.of(s) == null, "he is gone for good");
            var guns = level.getEntitiesOfClass(dev.halo3mc.combat.HaloGroundWeaponEntity.class, new AABB(at, at).inflate(40.0), g -> dev.halo3mc.arms.Trophies.of(g.getItem()) != null);
            helper.assertTrue(guns.size() == 1 && dev.halo3mc.arms.Trophies.of(guns.getFirst().getItem()).id().equals(who.trophy()), "and what he had lies there, " + guns.size());
            guns.forEach(Entity::discard);
            leave(level, at, p);
        });
    }

    @GameTest(structure = EMPTY)
    public void trophiesAreGunsOfTheirOwn(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        for (var t : dev.halo3mc.arms.Trophies.all()) {
            var stack = dev.halo3mc.arms.Trophies.stack(t.id());
            var gun = dev.halo3mc.arms.Guns.of(stack);
            var like = dev.halo3mc.arms.Guns.of(new net.minecraft.world.item.ItemStack(stack.getItem()));
            helper.assertTrue(gun != null && gun != like && gun.path.equals(like.path) && gun == dev.halo3mc.arms.Guns.of(stack.copy()), t.id() + " is made once and for all");
            helper.assertTrue(stack.getHoverName().getString().equals(t.title()), t.id());
            if (gun.magazine() == null) {
                continue;
            }
            helper.assertTrue(dev.halo3mc.arms.Guns.state(stack).ammo() == gun.magazine().loaded, t.id() + " comes loaded");
            // On the workbench it stays what it is and is full again.
            stack.set(dev.halo3mc.HaloComponents.WEAPON_STATE, new dev.halo3mc.HaloComponents.WeaponState(0, 0, 0.0f, 0));
            var with = java.util.stream.Stream.of(net.minecraft.world.item.Items.IRON_INGOT, net.minecraft.world.item.Items.AMETHYST_SHARD, net.minecraft.world.item.Items.COPPER_INGOT)
                    .map(i -> net.minecraft.world.item.crafting.CraftingInput.of(2, 1, List.of(stack, new net.minecraft.world.item.ItemStack(i))))
                    .map(in -> level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, in, level).map(r -> r.value().assemble(in)))
                    .flatMap(java.util.Optional::stream).findFirst().orElse(net.minecraft.world.item.ItemStack.EMPTY);
            helper.assertTrue(dev.halo3mc.arms.Trophies.of(with) == t, t.id() + " is still itself, " + with);
            var full = dev.halo3mc.arms.Guns.state(with);
            helper.assertTrue(full.ammo() == gun.magazine().loaded && full.reserve() == gun.magazine().spare, t.id() + " is full again, " + full);
        }
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void whatWasTakenBeforeStaysTaken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID who = UUID.randomUUID();
        var row = new net.minecraft.nbt.CompoundTag();
        row.putString("status", "CLAIMED");
        row.putString("key", "7,9");
        row.putInt("tx", 70000);
        row.putInt("ty", 71);
        row.putInt("tz", 90000);
        var lost = row.copy();
        lost.putString("status", "UNCLAIMED");
        lost.putInt("tx", 80000);
        var unlock = new net.minecraft.nbt.CompoundTag();
        unlock.putString("site", "7,9");
        unlock.putString("player", who.toString());
        var rows = new net.minecraft.nbt.ListTag();
        rows.add(row);
        rows.add(lost);
        var unlocks = new net.minecraft.nbt.ListTag();
        unlocks.add(unlock);
        var all = new net.minecraft.nbt.CompoundTag();
        all.put("rows", rows);
        all.put("unlocks", unlocks);
        level.getDataStorage().set(Frontier.Old.TYPE, new Frontier.Old(all));
        Frontier f = Frontier.of(level);
        int taken = f.taken;
        f.bring(level);
        Site s = f.nearest(new Vec3(70000, 71, 90000), 40.0, Site::ours);
        helper.assertTrue(s != null && s.known.contains(who) && f.taken == taken + 1, "an outpost from an older version is still his");
        helper.assertTrue(f.nearest(new Vec3(80000, 71, 90000), 40.0, x -> true) == null, "and nothing else is");
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void homesAreLeftAlone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(bed.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(bed, net.minecraft.world.level.block.Blocks.BED.red().defaultBlockState());
        ServerPlayer p = player(helper, Vec3.atBottomCenterOf(bed.above()));
        p.setRespawnPosition(new ServerPlayer.RespawnConfig(net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), bed, 0.0f, 0.0f), false), false);
        Frontier f = Frontier.of(level);
        f.beds(level);
        Vec3 at = Vec3.atCenterOf(bed);
        helper.assertTrue(Patrols.quiet(f, at.add(40.0, 0.0, 0.0)), "it is quiet around a bed");
        helper.assertTrue(!f.bed(at.add(80.0, 0.0, 0.0), Patrols.HOME) , "but not everywhere");
        level.getServer().getPlayerList().remove(p);
        f.beds(level);
        helper.assertTrue(f.bed(at, 2.0), "also while he is away");
        level.setBlockAndUpdate(bed, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        f.beds(level);
        helper.assertTrue(!f.bed(at, 2.0), "until the bed is gone");
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void villagesHaveFriendsAndFoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
        HaloMobEntity grunt = dev.halo3mc.combat.HaloWeapons.spawnFaction(level, "grunt", at), marine = dev.halo3mc.combat.HaloWeapons.spawnFaction(level, "marine", at);
        IronGolem golem = net.minecraft.world.entity.EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        LivingEntity villager = net.minecraft.world.entity.EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        golem.setPos(at);
        villager.setPos(at);
        helper.assertTrue(grunt.foe(villager) && grunt.foe((LivingEntity) golem), "the Covenant come for them");
        helper.assertTrue(!marine.foe(villager) && !marine.foe((LivingEntity) golem), "Marines do not");
        helper.assertTrue(golem.canAttack(grunt) && !golem.canAttack(marine), "and golems know who is who");
        grunt.discard();
        marine.discard();
        helper.succeed();
    }

    @GameTest(structure = EMPTY, maxTicks = 300)
    public void theForgeWaitsForTheWord(GameTestHelper helper) {
        if (!HaloScarabGameTest.ready(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = HaloScarabGameTest.arena(helper, 12);
        Vec3 at = Vec3.atBottomCenterOf(middle);
        ServerPlayer p = player(helper, at.add(0.0, 3.0, -30.0));
        p.setYRot(0.0f);
        p.setXRot(8.0f);
        p.setGameMode(GameType.CREATIVE);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(Forge.ask(p, "hold") && Forge.ask(p, "battle skirmish"), "two sides stand there");
            helper.assertTrue(Forge.ask(p, "crewed ghost"), "and a Ghost with somebody in it");
        });
        helper.runAfterDelay(90, () -> {
            List<HaloMobEntity> all = level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(80.0));
            helper.assertTrue(all.size() >= 12, "everybody is there, " + all.size());
            helper.assertTrue(all.stream().allMatch(m -> m.getTarget() == null && m.getHealth() == m.getMaxHealth()), "and nobody does anything");
            Forge.ask(p, "go");
        });
        boolean[] fought = {false};
        helper.onEachTick(() -> fought[0] |= helper.getTick() > 95 && helper.getTick() < 260
                && level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(80.0)).stream().anyMatch(m -> m.getTarget() != null));
        helper.runAfterDelay(260, () -> {
            helper.assertTrue(fought[0], "now they fight");
            Forge.ask(p, "clear");
            helper.assertTrue(level.getEntitiesOfClass(HaloMobEntity.class, new AABB(at, at).inflate(80.0)).isEmpty(), "and then it is over");
            leave(level, at, p);
            helper.succeed();
        });
    }
}
