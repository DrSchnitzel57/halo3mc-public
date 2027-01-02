package dev.halo3mc.client.map;

import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.scarab.HaloScarab;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

/**
 * Props as big as a ship. Minecraft draws nothing that stands in blocks it has not built yet, and goes by the middle of the thing for that; but one
 * may well stand on such a ship, or look at it, while the land around its middle is still being built.
 */
public final class Giants {
    /** From this size on, in blocks. */
    private static final double BIG = 32.0;
    private static List<Entity> all = List.of();

    private Giants() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Giants::tick);
    }

    private static void tick(Minecraft mc) {
        List<Entity> now = null;
        if (mc.level != null) {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof HaloScarab || e instanceof HaloDropship || e instanceof HaloProp p && (p.what().contains("frigate") || p.getBoundingBox().getSize() > BIG)) {
                    now = now == null ? new ArrayList<>() : now;
                    now.add(e);
                }
            }
        }
        all = now == null ? List.of() : now;
    }

    /** Whether one of them has its middle there. */
    public static boolean at(BlockPos pos) {
        for (Entity e : all) {
            if (e.blockPosition().equals(pos)) {
                return true;
            }
        }
        return false;
    }
}
