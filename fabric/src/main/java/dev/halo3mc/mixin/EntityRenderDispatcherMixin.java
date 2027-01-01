package dev.halo3mc.mixin;

import dev.halo3mc.client.render3d.HaloPlayerRenderer;
import dev.halo3mc.HaloSpartanMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.palette.PalettedTextureManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Supplier;

/**
 * Every player in Spartan mode (the default) is drawn as Master Chief in 26.3. The render
 * pass resolves the avatar renderer from the state's skin model through
 * {@code getRenderer(AvatarRenderState)}, so both dispatcher overloads are redirected
 * (state extraction alone keeps Steve). {@code /halo3 spartan off} leaves vanilla's own
 * renderer in charge again.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Shadow private BlockModelResolver blockModelResolver;
    @Shadow private ItemModelResolver itemModelResolver;
    @Shadow private MapRenderer mapRenderer;
    @Shadow private AtlasManager atlasManager;
    @Shadow private Font font;
    @Shadow @Final private Supplier<EntityModelSet> entityModels;
    @Shadow private EquipmentAssetManager equipmentAssets;
    @Shadow private PlayerSkinRenderCache playerSkinRenderCache;
    @Shadow private PalettedTextureManager palettedTextures;

    private final java.util.Map<HaloSpartanMode.Appearance, HaloPlayerRenderer> halo3mc$renderers =
            new java.util.EnumMap<>(HaloSpartanMode.Appearance.class);

    private HaloPlayerRenderer halo3mc$renderer(HaloSpartanMode.Appearance appearance) {
        var mesh = dev.halo3mc.client.render3d.Halo3Models.avatar(appearance);
        if (mesh == null && appearance != HaloSpartanMode.Appearance.SPARTAN) return null;
        return halo3mc$renderers.compute(appearance, (kind, current) -> {
            if (current != null && current.usesBody(mesh)) return current;
            EntityRenderDispatcher self = (EntityRenderDispatcher) (Object) this;
            ResourceManager resources = Minecraft.getInstance().getResourceManager();
            EntityModelSet models = entityModels.get();
            EntityRendererProvider.Context context = new EntityRendererProvider.Context(
                    self, blockModelResolver, itemModelResolver, mapRenderer,
                    resources, models, equipmentAssets, atlasManager, font,
                    playerSkinRenderCache, palettedTextures);
            return new HaloPlayerRenderer(context, kind);
        });
    }

    private HaloPlayerRenderer halo3mc$playerRenderer(AbstractClientPlayer player) {
        return HaloSpartanMode.isOn(player.getUUID()) ? halo3mc$renderer(HaloSpartanMode.who(player)) : null;
    }

    @Inject(method = "getRenderer(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
            at = @At("HEAD"), cancellable = true)
    private void halo3mc$useChiefForPlayers(Entity entity,
            CallbackInfoReturnable<EntityRenderer<?, ?>> cir) {
        if (entity instanceof AbstractClientPlayer player) {
            var renderer = halo3mc$playerRenderer(player);
            if (renderer != null) cir.setReturnValue(renderer);
        }
    }

    @Inject(method = "getRenderer(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)"
            + "Lnet/minecraft/client/renderer/entity/player/AvatarRenderer;",
            at = @At("HEAD"), cancellable = true)
    private void halo3mc$useChiefForAvatarStates(AvatarRenderState state,
            CallbackInfoReturnable<AvatarRenderer<?>> cir) {
        // the state only carries the entity id; resolve it back to the player for the flag
        Entity entity = Minecraft.getInstance().level == null ? null
                : Minecraft.getInstance().level.getEntity(state.id);
        if (entity instanceof AbstractClientPlayer player) {
            var renderer = halo3mc$playerRenderer(player);
            if (renderer != null) cir.setReturnValue(renderer);
        }
    }

    /** While a scene plays in the world, those who play in it are somebody else. */
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    private boolean halo3mc$onStage(boolean seen, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Entity who) {
        return seen && !dev.halo3mc.client.film.Film.hides(who);
    }
}
