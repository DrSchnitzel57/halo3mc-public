package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Material;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;

/** Which of Halo's materials each of Minecraft's blocks is, going by what it sounds like when walked on. */
public final class Surfaces {
    private static final Map<SoundType, String> BY_SOUND = new IdentityHashMap<>();

    static {
        put("hard_terrain_stone", SoundType.STONE, SoundType.DEEPSLATE, SoundType.TUFF, SoundType.BASALT, SoundType.CALCITE,
                SoundType.DRIPSTONE_BLOCK, SoundType.POINTED_DRIPSTONE, SoundType.NETHERRACK, SoundType.NETHER_ORE,
                SoundType.NETHER_GOLD_ORE, SoundType.GILDED_BLACKSTONE, SoundType.CORAL_BLOCK, SoundType.LODESTONE,
                SoundType.SULFUR, SoundType.POTENT_SULFUR, SoundType.SULFUR_SPIKE, SoundType.CINNABAR);
        put("hard_terrain_concrete", SoundType.DEEPSLATE_BRICKS, SoundType.DEEPSLATE_TILES, SoundType.POLISHED_DEEPSLATE,
                SoundType.TUFF_BRICKS, SoundType.POLISHED_TUFF, SoundType.NETHER_BRICKS, SoundType.MUD_BRICKS,
                SoundType.RESIN_BRICKS, SoundType.DECORATED_POT);
        put("tough_terrain_grass", SoundType.GRASS, SoundType.WET_GRASS, SoundType.MOSS, SoundType.MOSS_CARPET, SoundType.NYLIUM);
        put("tough_terrain_dirt", SoundType.ROOTED_DIRT, SoundType.SOUL_SOIL, SoundType.PACKED_MUD);
        put("tough_terrain_mud", SoundType.MUD, SoundType.MUDDY_MANGROVE_ROOTS);
        put("tough_terrain_gravel", SoundType.GRAVEL, SoundType.SUSPICIOUS_GRAVEL);
        put("tough_terrain_sand", SoundType.SAND, SoundType.SOUL_SAND, SoundType.SUSPICIOUS_SAND);
        put("soft_terrain_snow", SoundType.SNOW, SoundType.POWDER_SNOW);
        put("tough_organic_wood", SoundType.WOOD, SoundType.BAMBOO_WOOD, SoundType.NETHER_WOOD, SoundType.CHERRY_WOOD,
                SoundType.LADDER, SoundType.SCAFFOLDING, SoundType.BAMBOO, SoundType.STEM, SoundType.HANGING_SIGN,
                SoundType.NETHER_WOOD_HANGING_SIGN, SoundType.BAMBOO_WOOD_HANGING_SIGN, SoundType.CHERRY_WOOD_HANGING_SIGN,
                SoundType.CHISELED_BOOKSHELF, SoundType.SHELF, SoundType.MANGROVE_ROOTS, SoundType.CREAKING_HEART);
        put("hard_metal_thick", SoundType.METAL, SoundType.IRON, SoundType.NETHERITE_BLOCK, SoundType.ANVIL, SoundType.ANCIENT_DEBRIS,
                SoundType.COPPER, SoundType.COPPER_BULB, SoundType.HEAVY_CORE, SoundType.VAULT, SoundType.TRIAL_SPAWNER,
                SoundType.SPAWNER);
        put("hard_metal_thin", SoundType.CHAIN, SoundType.LANTERN, SoundType.COPPER_GRATE, SoundType.COPPER_GOLEM_STATUE);
        put("brittle_glass", SoundType.GLASS, SoundType.AMETHYST, SoundType.AMETHYST_CLUSTER, SoundType.SMALL_AMETHYST_BUD,
                SoundType.MEDIUM_AMETHYST_BUD, SoundType.LARGE_AMETHYST_BUD, SoundType.FROGLIGHT, SoundType.SHROOMLIGHT,
                SoundType.DECORATED_POT_CRACKED);
        put("soft_organic_cloth", SoundType.WOOL, SoundType.COBWEB, SoundType.SPONGE, SoundType.WET_SPONGE, SoundType.STRAW_BED);
        put("tough_inorganic_rubber", SoundType.SLIME_BLOCK, SoundType.HONEY_BLOCK, SoundType.RESIN, SoundType.CANDLE);
        put("tough_organic_bone", SoundType.BONE_BLOCK, SoundType.DRIED_GHAST);
        put("soft_organic_plant", SoundType.CROP, SoundType.HARD_CROP, SoundType.VINE, SoundType.ROOTS, SoundType.LILY_PAD,
                SoundType.SWEET_BERRY_BUSH, SoundType.BAMBOO_SAPLING, SoundType.NETHER_WART, SoundType.NETHER_SPROUTS,
                SoundType.WEEPING_VINES, SoundType.TWISTING_VINES, SoundType.CAVE_VINES, SoundType.SPORE_BLOSSOM,
                SoundType.AZALEA, SoundType.FLOWERING_AZALEA, SoundType.BIG_DRIPLEAF, SoundType.SMALL_DRIPLEAF,
                SoundType.HANGING_ROOTS, SoundType.PINK_PETALS, SoundType.LEAF_LITTER, SoundType.CACTUS_FLOWER,
                SoundType.CHERRY_SAPLING, SoundType.GLOW_LICHEN, SoundType.RED_SHRUB, SoundType.SHELF_MUSHROOM);
        put("soft_organic_plant_leafy", SoundType.AZALEA_LEAVES, SoundType.CHERRY_LEAVES, SoundType.POPLAR_LEAVES);
        put("tough_organic_flesh", SoundType.FUNGUS, SoundType.WART_BLOCK, SoundType.FROGSPAWN);
        put("tough_terrain_floodflesh", SoundType.SCULK, SoundType.SCULK_VEIN, SoundType.SCULK_SENSOR, SoundType.SCULK_CATALYST,
                SoundType.SCULK_SHRIEKER);
    }

    private static void put(String material, SoundType... sounds) {
        for (SoundType s : sounds) {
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
        SoundType sound = state.getSoundType();
        if (sound == SoundType.STONE && (id.contains("concrete") || id.contains("brick") || id.contains("terracotta")
                || id.contains("quartz") || id.contains("polished") || id.contains("smooth") || id.contains("tile"))) {
            return "hard_terrain_concrete";
        }
        if (sound == SoundType.GRASS && (id.contains("hay") || id.contains("bed"))) {
            return "soft_organic_cloth";
        }
        if (id.contains("dirt") || id.equals("farmland") || id.contains("clay")) {
            return "tough_terrain_dirt";
        }
        if (sound == SoundType.STONE && (id.contains("obsidian") || id.contains("redstone_block"))) {
            return "hard_terrain_stone";
        }
        return BY_SOUND.getOrDefault(sound, "hard_terrain_stone");
    }
}
