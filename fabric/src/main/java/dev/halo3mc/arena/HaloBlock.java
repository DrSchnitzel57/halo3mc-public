package dev.halo3mc.arena;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A building block with one of Halo's own surfaces, in any of the shapes of {@link Form}. Halo's maps are built out of
 * them, and so can be anything else. Drawn by the client's {@code BlockLook}, not by Minecraft's models.
 */
public final class HaloBlock extends Block {
    /** What there is to build with, in the order the converter counts them. */
    public static final List<HaloBlock> ALL = new ArrayList<>();
    // One number in two digits: a single property with every shape would make each state know all the others.
    private static final int DIGIT = 37;
    private static final IntegerProperty HIGH = IntegerProperty.create("shape", 0, DIGIT - 1);
    private static final IntegerProperty LOW = IntegerProperty.create("detail", 0, DIGIT - 1);

    public final String name;
    public final String title;
    /** The kit's shader for its surface. */
    public final String look;
    /** Halo's name of what it is made of. */
    public final String material;
    public final int number;
    /** Whether it is grass, sand or rock rather than something somebody built. */
    public final boolean wild;
    /** Whether it is something soft, whose faces run into each other without edges. */
    public final boolean soft;

    private HaloBlock(Properties properties, JsonObject row, String material, int number) {
        super(properties);
        name = row.get("name").getAsString();
        title = row.get("title").getAsString();
        look = row.get("look").getAsString();
        this.material = material;
        this.number = number;
        soft = row.get("stuff").getAsString().equals("flesh");
        wild = material.startsWith("tough_terrain") || material.equals("hard_terrain_stone");
        registerDefaultState(with(Form.FULL));
    }

    static void register() {
        JsonArray rows;
        try (InputStream in = HaloBlock.class.getResourceAsStream("/halo_blocks.json")) {
            rows = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (IOException e) {
            throw new IllegalStateException("the list of Halo blocks is missing", e);
        }
        for (int i = 0; i < rows.size(); i++) {
            JsonObject row = rows.get(i).getAsJsonObject();
            ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, row.get("name").getAsString()));
            String stuff = row.get("stuff").getAsString();
            float hard = row.get("hard").getAsFloat();
            Properties p = Properties.of().setId(key).strength(hard, hard * 2.5f).dynamicShape().noOcclusion().sound(sound(stuff))
                    .isSuffocating((state, level, pos) -> form(state) == Form.FULL).isViewBlocking((state, level, pos, box) -> form(state) == Form.FULL)
                    .isRedstoneConductor((state, level, pos) -> form(state) == Form.FULL);
            if (!stuff.equals("wood") && !stuff.equals("grass") && !stuff.equals("sand") && !stuff.equals("flesh")) {
                p.requiresCorrectToolForDrops();
            }
            HaloBlock block = new HaloBlock(p, row, material(stuff), i);
            Registry.register(BuiltInRegistries.BLOCK, key, block);
            ALL.add(block);
            if (stuff.equals("flesh")) {
                net.fabricmc.fabric.api.registry.FlammableBlockRegistry.getDefaultInstance().add(block, 25, 40); // what the Flood leaves behind burns well
            }
            ResourceKey<net.minecraft.world.item.Item> item = ResourceKey.create(Registries.ITEM, key.identifier());
            Registry.register(BuiltInRegistries.ITEM, item, new HaloBlockItem(block, new net.minecraft.world.item.Item.Properties().setId(item).useBlockDescriptionPrefix()));
        }
    }

    private static ResourceKey<BlockSoundSet> sound(String stuff) {
        return switch (stuff) {
            case "metal" -> BlockSoundSets.METAL;
            case "grate" -> BlockSoundSets.COPPER_GRATE;
            case "wood" -> BlockSoundSets.WOOD;
            case "grass" -> BlockSoundSets.GRASS;
            case "sand" -> BlockSoundSets.SAND;
            case "flesh" -> BlockSoundSets.SLIME_BLOCK;
            case "concrete" -> BlockSoundSets.TUFF_BRICKS;
            default -> BlockSoundSets.STONE;
        };
    }

    private static String material(String stuff) {
        return switch (stuff) {
            case "metal" -> "hard_metal_thick";
            case "grate" -> "hard_metal_thin";
            case "wood" -> "tough_organic_wood";
            case "grass" -> "tough_terrain_grass";
            case "sand" -> "tough_terrain_sand";
            case "flesh" -> "tough_terrain_floodflesh_wet";
            case "concrete" -> "hard_terrain_concrete";
            default -> "hard_terrain_stone";
        };
    }

    // ------------------------------------------------------------------ the end of a level

    /** What has nothing at all behind it on one of Halo's maps holds, as Minecraft's bedrock does. */
    public static boolean holds(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        Terrain terrain = level instanceof Level l ? Terrain.known(l) : null;
        return terrain != null && terrain.map != null && terrain.map.covers(pos.getX(), pos.getY(), pos.getZ()) && !terrain.touched(pos.getX(), pos.getY(), pos.getZ())
                && terrain.map.last(pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    protected float getDestroyProgress(BlockState state, net.minecraft.world.entity.player.Player player, BlockGetter level, BlockPos pos) {
        return level instanceof Level l && holds(l, pos) ? 0.0f : super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    protected void onExplosionHit(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.world.level.Explosion explosion,
            java.util.function.BiConsumer<net.minecraft.world.item.ItemStack, BlockPos> drops) {
        if (!holds(level, pos)) {
            super.onExplosionHit(state, level, pos, explosion, drops);
        }
    }

    // ------------------------------------------------------------------ what one gets of it

    @Override
    protected List<net.minecraft.world.item.ItemStack> getDrops(BlockState state, net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        Float blast = params.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.EXPLOSION_RADIUS);
        return blast != null && params.getLevel().getRandom().nextFloat() > 1.0f / blast ? List.of() : List.of(HaloBlockItem.of(this, Shape.of(form(state)), 1));
    }

    @Override
    protected net.minecraft.world.item.ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState state, boolean data) {
        return HaloBlockItem.of(this, Shape.of(form(state)), 1);
    }

    // ------------------------------------------------------------------ shapes

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HIGH, LOW);
    }

    public BlockState with(Form form) {
        return stateDefinition.any().setValue(HIGH, form.number / DIGIT).setValue(LOW, form.number % DIGIT);
    }

    public static Form form(BlockState state) {
        int n = state.getValue(HIGH) * DIGIT + state.getValue(LOW);
        return n < Form.ALL.length ? Form.ALL[n] : Form.FULL;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return form(state).shape();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter getter, BlockPos pos, CollisionContext context) {
        Form form = form(state);
        // Where there are slopes people walk on the faces themselves.
        if (context instanceof EntityCollisionContext who && who.getEntity() != null && getter instanceof Level level
                && Terrain.carries(level, who.getEntity(), pos)) {
            return Shapes.empty();
        }
        return form.shape();
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state) {
        return form(state).shape();
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }

    @Override
    protected int getLightDampening(BlockState state) {
        return form(state) == Form.FULL ? 15 : 0;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return form(state) != Form.FULL;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return with(form(state).turned(switch (rotation) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 1;
            case CLOCKWISE_180 -> 2;
            case COUNTERCLOCKWISE_90 -> 3;
        }));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return mirror == Mirror.NONE ? state : with(form(state).mirrored(mirror == Mirror.FRONT_BACK));
    }
}
