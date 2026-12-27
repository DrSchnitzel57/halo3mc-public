package dev.halo3mc.client.item;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Shape;
import dev.halo3mc.client.model.HaloLook;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Shows our items as the things they are in Halo. While the player's files lack one it stays the flat picture it was. */
public final class HaloItemModel implements ItemModel {
    private static final Supplier<Vector3fc[]> ROOM = () -> new Vector3fc[] {new Vector3f(0.0f), new Vector3f(1.0f)};
    // Where Minecraft holds its own blocks and flat items.
    private static final ItemTransform NONE = ItemTransform.NO_TRANSFORM;
    private static final ItemTransform BLOCK_GUI = at(30, 225, 0, 0, 0, 0, 0.625f), BLOCK_GROUND = at(0, 0, 0, 0, 3, 0, 0.25f),
            BLOCK_FRAME = at(0, 0, 0, 0, 0, 0, 0.5f), BLOCK_THIRD = at(75, 45, 0, 0, 2.5f, 0, 0.375f), BLOCK_FIRST = at(0, 45, 0, 0, 0, 0, 0.4f),
            FLAT_GROUND = at(0, 0, 0, 0, 2, 0, 0.5f), FLAT_THIRD = at(0, 0, 0, 0, 3, 1, 0.55f), FLAT_FIRST = at(0, -90, 25, 1.13f, 3.2f, 1.13f, 0.68f),
            FLAT_FRAME = at(0, 180, 0, 0, 0, 0, 1.0f);

    private final Things.Shown what;
    private final ItemModel otherwise;

    private HaloItemModel(Things.Shown what, ItemModel otherwise) {
        this.what = what;
        this.otherwise = otherwise;
    }

    private static ItemTransform at(float rx, float ry, float rz, float x, float y, float z, float size) {
        return new ItemTransform(new Vector3f(rx, ry, rz), new Vector3f(x, y, z).div(16.0f), new Vector3f(size));
    }

    public static void register() {
        ModelLoadingPlugin.register(all -> all.modifyItemModelAfterBake().register((model, context) -> {
            if (!context.itemId().getNamespace().equals(Halo3Mod.MOD_ID)) {
                return model;
            }
            var item = BuiltInRegistries.ITEM.getValue(context.itemId());
            Things.Shown shown = Things.of(item, context.itemId().getPath());
            return shown == null ? model : new HaloItemModel(shown, model);
        }));
    }

    /** The player's files changed. */
    public static void forget() {
        Things.forget();
    }

    @Override
    public void update(ItemStackRenderState state, ItemStack stack, ItemModelResolver resolver, ItemDisplayContext where, ClientLevel level, ItemOwner owner, int seed) {
        boolean block = what.kind() == Things.Kind.BLOCK;
        int shape = block ? Shape.of(stack).shown().number : 0;
        boolean posed = where == ItemDisplayContext.GUI || where == ItemDisplayContext.FIXED;
        Things.Shown now = new Things.Shown(what.kind(), what.id(), shape, posed);
        HaloLook look = Things.look(now);
        if (look == null) {
            otherwise.update(state, stack, resolver, where, level, owner, seed);
            return;
        }
        if (!look.ready()) {
            // Until all of it has been read it stays what it was, and Minecraft asks again.
            look.prepare();
            state.appendModelIdentityElement(now);
            state.setAnimated();
            otherwise.update(state, stack, resolver, where, level, owner, seed);
            return;
        }
        state.appendModelIdentityElement(now);
        var layer = state.newLayer();
        layer.setExtents(ROOM);
        layer.setUsesBlockLight(true);
        layer.setupSpecialModel(Things.INSTANCE, now);
        layer.setItemTransform(switch (where) {
            case GUI -> block ? BLOCK_GUI : NONE;
            case GROUND -> block ? BLOCK_GROUND : FLAT_GROUND;
            case FIXED -> block ? BLOCK_FRAME : FLAT_FRAME;
            case FIRST_PERSON_LEFT_HAND, FIRST_PERSON_RIGHT_HAND -> block ? BLOCK_FIRST : FLAT_FIRST;
            case THIRD_PERSON_LEFT_HAND, THIRD_PERSON_RIGHT_HAND -> block ? BLOCK_THIRD : FLAT_THIRD;
            default -> NONE;
        });
    }
}
