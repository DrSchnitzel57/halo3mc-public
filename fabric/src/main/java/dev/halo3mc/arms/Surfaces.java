package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Material;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;

/** Which of Halo's materials each of Minecraft's blocks is, going by what it sounds like when walked on. */
public final class Surfaces {
    private static final Map<ResourceKey<BlockSoundSet>, String> BY_SOUND = new IdentityHashMap<>();

    static {
        put("hard_terrain_stone", BlockSoundSets.STONE, BlockSoundSets.DEEPSLATE, BlockSoundSets.TUFF, BlockSoundSets.BASALT, BlockSoundSets.CALCITE,
                BlockSoundSets.DRIPSTONE_BLOCK, BlockSoundSets.POINTED_DRIPSTONE, BlockSoundSets.NETHERRACK, BlockSoundSets.NETHER_ORE,
                BlockSoundSets.NETHER_GOLD_ORE, BlockSoundSets.GILDED_BLACKSTONE, BlockSoundSets.CORAL_BLOCK, BlockSoundSets.LODESTONE,
                BlockSoundSets.SULFUR, BlockSoundSets.POTENT_SULFUR, BlockSoundSets.SULFUR_SPIKE, BlockSoundSets.CINNABAR,
                BlockSoundSets.CHISELED_SOULSHALE);
        put("hard_terrain_ice", BlockSoundSets.ICE, BlockSoundSets.BLUE_ICE, BlockSoundSets.PACKED_ICE, BlockSoundSets.BRITTLE_ICE,
                BlockSoundSets.FROSTED_ICE, BlockSoundSets.ICE_CRYSTAL, BlockSoundSets.ICICLE);
        put("hard_terrain_concrete", BlockSoundSets.DEEPSLATE_BRICKS, BlockSoundSets.DEEPSLATE_TILES, BlockSoundSets.POLISHED_DEEPSLATE,
                BlockSoundSets.TUFF_BRICKS, BlockSoundSets.POLISHED_TUFF, BlockSoundSets.NETHER_BRICKS, BlockSoundSets.MUD_BRICKS,
                BlockSoundSets.RESIN_BRICKS, BlockSoundSets.DECORATED_POT);
        put("tough_terrain_grass", BlockSoundSets.GRASS, BlockSoundSets.WET_GRASS, BlockSoundSets.MOSS, BlockSoundSets.MOSS_CARPET, BlockSoundSets.NYLIUM);
        put("tough_terrain_dirt", BlockSoundSets.ROOTED_DIRT, BlockSoundSets.SOUL_SOIL, BlockSoundSets.PACKED_MUD);
        put("tough_terrain_mud", BlockSoundSets.MUD, BlockSoundSets.MUDDY_MANGROVE_ROOTS);
        put("tough_terrain_gravel", BlockSoundSets.GRAVEL, BlockSoundSets.SUSPICIOUS_GRAVEL);
        put("tough_terrain_sand", BlockSoundSets.SAND, BlockSoundSets.SOUL_SAND, BlockSoundSets.SUSPICIOUS_SAND);
        put("soft_terrain_snow", BlockSoundSets.SNOW, BlockSoundSets.POWDER_SNOW);
        put("tough_organic_wood", BlockSoundSets.WOOD, BlockSoundSets.BAMBOO_WOOD, BlockSoundSets.NETHER_WOOD, BlockSoundSets.CHERRY_WOOD,
                BlockSoundSets.LADDER, BlockSoundSets.SCAFFOLDING, BlockSoundSets.BAMBOO, BlockSoundSets.STEM, BlockSoundSets.HANGING_SIGN,
                BlockSoundSets.NETHER_WOOD_HANGING_SIGN, BlockSoundSets.BAMBOO_WOOD_HANGING_SIGN, BlockSoundSets.CHERRY_WOOD_HANGING_SIGN,
                BlockSoundSets.CHISELED_BOOKSHELF, BlockSoundSets.SHELF, BlockSoundSets.MANGROVE_ROOTS, BlockSoundSets.CREAKING_HEART);
        put("hard_metal_thick", BlockSoundSets.METAL, BlockSoundSets.IRON, BlockSoundSets.NETHERITE_BLOCK, BlockSoundSets.ANVIL, BlockSoundSets.ANCIENT_DEBRIS,
                BlockSoundSets.COPPER, BlockSoundSets.COPPER_BULB, BlockSoundSets.HEAVY_CORE, BlockSoundSets.VAULT, BlockSoundSets.TRIAL_SPAWNER,
                BlockSoundSets.SPAWNER);
        put("hard_metal_thin", BlockSoundSets.CHAIN, BlockSoundSets.LANTERN, BlockSoundSets.COPPER_GRATE, BlockSoundSets.COPPER_GOLEM_STATUE);
        put("brittle_glass", BlockSoundSets.GLASS, BlockSoundSets.AMETHYST_BLOCK, BlockSoundSets.AMETHYST_CLUSTER, BlockSoundSets.SMALL_AMETHYST_BUD,
                BlockSoundSets.MEDIUM_AMETHYST_BUD, BlockSoundSets.LARGE_AMETHYST_BUD, BlockSoundSets.FROGLIGHT, BlockSoundSets.SHROOMLIGHT,
                BlockSoundSets.DECORATED_POT_CRACKED);
        put("soft_organic_cloth", BlockSoundSets.WOOL, BlockSoundSets.COBWEB, BlockSoundSets.SPONGE, BlockSoundSets.WET_SPONGE, BlockSoundSets.STRAW_BED);
        put("tough_inorganic_rubber", BlockSoundSets.SLIME_BLOCK, BlockSoundSets.HONEY_BLOCK, BlockSoundSets.RESIN, BlockSoundSets.CANDLE);
        put("tough_organic_bone", BlockSoundSets.BONE_BLOCK, BlockSoundSets.DRIED_GHAST);
        put("soft_organic_plant", BlockSoundSets.CROP, BlockSoundSets.HARD_CROP, BlockSoundSets.VINE, BlockSoundSets.ROOTS, BlockSoundSets.LILY_PAD,
                BlockSoundSets.SWEET_BERRY_BUSH, BlockSoundSets.BAMBOO_SAPLING, BlockSoundSets.NETHER_WART, BlockSoundSets.NETHER_SPROUTS,
                BlockSoundSets.WEEPING_VINES, BlockSoundSets.CAVE_VINES, BlockSoundSets.SPORE_BLOSSOM,
                BlockSoundSets.AZALEA, BlockSoundSets.FLOWERING_AZALEA, BlockSoundSets.BIG_DRIPLEAF, BlockSoundSets.SMALL_DRIPLEAF,
                BlockSoundSets.HANGING_ROOTS, BlockSoundSets.PINK_PETALS, BlockSoundSets.LEAF_LITTER, BlockSoundSets.CACTUS_FLOWER,
                BlockSoundSets.CHERRY_SAPLING, BlockSoundSets.GLOW_LICHEN, BlockSoundSets.RED_SHRUB, BlockSoundSets.SHELF_MUSHROOM);
        put("soft_organic_plant_leafy", BlockSoundSets.AZALEA_LEAVES, BlockSoundSets.CHERRY_LEAVES, BlockSoundSets.POPLAR_LEAVES);
        put("tough_organic_flesh", BlockSoundSets.FUNGUS, BlockSoundSets.WART_BLOCK, BlockSoundSets.FROGSPAWN);
        put("tough_terrain_floodflesh", BlockSoundSets.SCULK, BlockSoundSets.SCULK_VEIN, BlockSoundSets.SCULK_SENSOR, BlockSoundSets.SCULK_CATALYST,
                BlockSoundSets.SCULK_SHRIEKER);
    }

    @SafeVarargs
    private static void put(String material, ResourceKey<BlockSoundSet>... sounds) {
        for (ResourceKey<BlockSoundSet> s : sounds) {
            BY_SOUND.put(s, material);
        }
    }

    private static final Map<Block, String> KNOWN = new HashMap<>();

    private Surfaces() {
    }

    public static Material of(BlockState state) {
        String name;
        synchronized (KNOWN) {
            name = KNOWN.computeIfAbsent(state.getBlock(), b -> name(state));
        }
        return Arms.get().material(name);
    }

    public static Material of(FluidState fluid) {
        return Arms.get().material(fluid.is(FluidTags.LAVA) ? "liquid_thick" : "liquid_thin_water");
    }

    private static String name(BlockState state) {
        if (state.getBlock() instanceof dev.halo3mc.arena.HaloBlock halo) {
            return halo.material;
        }
        if (state.getBlock() instanceof LeavesBlock) {
            return "soft_organic_plant_leafy";
        }
        if (state.is(BlockTags.ICE)) {
            return "hard_terrain_ice";
        }
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        ResourceKey<BlockSoundSet> sound = state.getSounds().orElse(null);
        if (sound == BlockSoundSets.STONE && (id.contains("concrete") || id.contains("brick") || id.contains("terracotta")
                || id.contains("quartz") || id.contains("polished") || id.contains("smooth") || id.contains("tile"))) {
            return "hard_terrain_concrete";
        }
        if (sound == BlockSoundSets.GRASS && (id.contains("hay") || id.contains("bed"))) {
            return "soft_organic_cloth";
        }
        if (id.contains("dirt") || id.equals("farmland") || id.contains("clay")) {
            return "tough_terrain_dirt";
        }
        if (sound == BlockSoundSets.STONE && (id.contains("obsidian") || id.contains("redstone_block"))) {
            return "hard_terrain_stone";
        }
        return BY_SOUND.getOrDefault(sound, "hard_terrain_stone");
    }
}
