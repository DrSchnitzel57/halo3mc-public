package dev.halo3mc.mixin;

import dev.halo3mc.HaloDestruction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class TerrainProgressMixin implements HaloDestruction.LevelOwner {
    @Unique private HaloDestruction.Progress halo3mc$cells;

    @Override
    public HaloDestruction.Progress halo3mc$progress() {
        if (halo3mc$cells == null) halo3mc$cells = new HaloDestruction.Progress();
        return halo3mc$cells;
    }

    // Level.setBlock calls this after the write, even without client notification.
    @Inject(method = "updatePOIOnBlockStateChange", at = @At("HEAD"))
    private void halo3mc$forgetReplacement(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
        // Land that is still being made is made on other threads, and nothing of ours is there yet.
        if (before == after || !((ServerLevel) (Object) this).getServer().isSameThread()) return;
        if (halo3mc$cells != null) halo3mc$cells.forget(pos);
        dev.halo3mc.physics.jolt.HaloJoltWorlds.onBlockChanged((ServerLevel) (Object) this, pos);
        dev.halo3mc.arena.Arenas.changed((ServerLevel) (Object) this, pos, before, after);
    }
}
