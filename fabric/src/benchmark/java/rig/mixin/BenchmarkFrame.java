package rig.mixin;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rig.MapBenchmark;

@Mixin(GameRenderer.class)
abstract class BenchmarkFrame {
    @Inject(method = "render", at = @At("RETURN"))
    private void afterRender(CallbackInfo callback) {
        MapBenchmark.frame();
    }
}
