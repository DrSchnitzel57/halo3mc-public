package dev.halo3mc.far;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.Wilds;
import java.lang.reflect.Method;
import net.minecraft.world.level.Level;

/**
 * Distant Horizons draws the land beyond the chunks, and only ever that of ordinary worlds: in Halo's own places the blocks are there to be bumped into, and
 * what is seen is something else. It would build brown walls around them, keep a list for each of fifty maps, and have them all worked out from afar.
 */
public final class Far {
    private static Method inside;

    private Far() {
    }

    /** Whether its land belongs into a level: not into Halo's own places, but into the wilds, which are like any other world. */
    public static boolean sees(Level level) {
        return level.dimension() == Wilds.KEY || !level.dimension().identifier().getNamespace().equals(Halo3Mod.MOD_ID);
    }

    /** @param wrapper its own word for a level */
    public static boolean ours(Object wrapper) {
        try {
            if (inside == null) {
                inside = Class.forName("com.seibel.distanthorizons.api.interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject");
            }
            return inside.invoke(wrapper) instanceof Level level && !sees(level);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }
}
