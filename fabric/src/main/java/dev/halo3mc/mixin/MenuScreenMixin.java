package dev.halo3mc.mixin;

import dev.halo3mc.client.menu.MainMenu;
import dev.halo3mc.client.menu.MenuLetters;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a menu is laid out or drawn, the game's letters are Halo's; and the people in Halo's lobbies are not blurred. */
@Mixin(Screen.class)
abstract class MenuScreenMixin {
    @Mutable
    @Shadow
    @Final
    protected Font font;
    @Shadow
    @Final
    protected Minecraft minecraft;
    @Unique
    private Font halo3mc$before;

    @Unique
    private void halo3mc$change() {
        if (halo3mc$before == null && MenuLetters.on((Screen) (Object) this)) {
            halo3mc$before = minecraft.font;
            font = MenuLetters.font();
            ((MinecraftFontAccessor) minecraft).halo3mc$font(font);
        }
    }

    @Unique
    private void halo3mc$back() {
        if (halo3mc$before != null) {
            ((MinecraftFontAccessor) minecraft).halo3mc$font(halo3mc$before);
            halo3mc$before = null;
        }
    }

    @Inject(method = "init(II)V", at = @At("HEAD"))
    private void halo3mc$laying(int width, int height, CallbackInfo ci) {
        halo3mc$change();
    }

    @Inject(method = "init(II)V", at = @At("RETURN"))
    private void halo3mc$laid(int width, int height, CallbackInfo ci) {
        halo3mc$back();
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"))
    private void halo3mc$drawing(GuiGraphicsExtractor gui, int mouseX, int mouseY, float part, CallbackInfo ci) {
        halo3mc$change();
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("RETURN"))
    private void halo3mc$drawn(GuiGraphicsExtractor gui, int mouseX, int mouseY, float part, CallbackInfo ci) {
        halo3mc$back();
    }

    @Inject(method = "extractBlurredBackground", at = @At("HEAD"), cancellable = true)
    private void halo3mc$sharp(GuiGraphicsExtractor gui, CallbackInfo ci) {
        if (minecraft.level == null && MainMenu.ready()) {
            ci.cancel();
        }
    }
}
