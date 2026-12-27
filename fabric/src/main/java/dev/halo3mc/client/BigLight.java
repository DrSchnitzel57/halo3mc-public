package dev.halo3mc.client;

import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/**
 * How bright it is around something big. Minecraft asks for the light at one point, and when a hillside swallows
 * that one the whole machine turns black. This looks around it in many places and lets the answer drift.
 */
public final class BigLight {
    private static final double[] SPREAD = {-1.0, 0.0, 1.0};
    private static final double[] RISE = {0.15, 0.55, 1.0};
    private float block = Float.NaN;
    private float sky;
    private float blockGoal;
    private float skyGoal;
    private long tick = Long.MIN_VALUE;
    private long shown;

    /**
     * @param foot the middle of its underside
     * @param wide how far it reaches to each side
     * @param high how tall it is
     */
    public int around(Level level, Vec3 foot, double wide, double high) {
        long now = System.nanoTime();
        if (level.getGameTime() != tick) {
            tick = level.getGameTime();
            look(level, foot, wide, high);
        }
        float follow = Float.isNaN(block) ? 1.0f : 1.0f - (float) Math.exp(-(now - shown) / 1.0e9 * 5.0);
        block = Float.isNaN(block) ? blockGoal : block + (blockGoal - block) * follow;
        sky += (skyGoal - sky) * follow;
        shown = now;
        return LightCoordsUtil.smoothPack(Math.round(block * 16.0f), Math.round(sky * 16.0f));
    }

    private void look(Level level, Vec3 foot, double wide, double high) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int open = 0;
        float allBlock = 0.0f;
        float allSky = 0.0f;
        float mostSky = 0.0f;
        for (double up : RISE) {
            for (double x : SPREAD) {
                for (double z : SPREAD) {
                    at.set(foot.x + x * wide, foot.y + up * high, foot.z + z * wide);
                    if (!level.isLoaded(at) || level.getBlockState(at).getLightDampening() >= 15) {
                        continue;
                    }
                    float s = level.getBrightness(LightLayer.SKY, at);
                    allBlock += level.getBrightness(LightLayer.BLOCK, at);
                    allSky += s;
                    mostSky = Math.max(mostSky, s);
                    open++;
                }
            }
        }
        if (open > 0) {
            blockGoal = allBlock / open;
            // Under open sky it is lit like the ground around it, whatever small corner of it is dug in.
            skyGoal = (allSky / open + mostSky) * 0.5f;
        }
    }
}
