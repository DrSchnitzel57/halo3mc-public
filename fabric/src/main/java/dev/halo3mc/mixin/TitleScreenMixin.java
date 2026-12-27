package dev.halo3mc.mixin;

import dev.halo3mc.client.menu.MainMenu;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** With Halo's menu there, Minecraft's name, joke and version make way for it. */
@Mixin(TitleScreen.class)
abstract class TitleScreenMixin {
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/LogoRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IF)V"))
    private void halo3mc$logo(LogoRenderer logo, GuiGraphicsExtractor gui, int width, float alpha) {
        if (!MainMenu.ready()) {
            logo.extractRenderState(gui, width, alpha);
        }
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/SplashRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/client/gui/Font;F)V"))
    private void halo3mc$splash(SplashRenderer splash, GuiGraphicsExtractor gui, int width, Font font, float alpha) {
        if (!MainMenu.ready()) {
            splash.extractRenderState(gui, width, font, alpha);
        }
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"))
    private void halo3mc$version(GuiGraphicsExtractor gui, Font font, String text, int x, int y, int colour) {
        if (!MainMenu.ready()) {
            gui.text(font, text, x, y, colour);
        }
    }
}
