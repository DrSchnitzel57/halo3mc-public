package dev.halo3mc.arena;

import dev.halo3mc.HaloComponents;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

/** The shapes to build with. One Halo block can be put down in any of them; which one is up to whoever holds it. */
public enum Shape {
    FULL(""), SLAB("Slab"), STAIRS("Stairs"), SLOPE("Slope"), LOW_SLOPE("Low Slope"), HIGH_SLOPE("High Slope"), CORNER("Slope Corner"),
    INNER_CORNER("Inner Slope Corner"), WALL("Panel"), THICK_WALL("Thick Panel"), WEDGE("Wedge"), CURVE("Curve"), CURVE_END("Curve End"), POST("Post"), BEAM("Beam");

    private static final Map<Integer, Shape> KNOWN = new HashMap<>();
    /** How it is called behind the name of the block; empty for the whole block. */
    public final String title;

    Shape(String title) {
        this.title = title;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** What somebody's block is going to be. */
    public static Shape of(ItemStack stack) {
        return values()[Math.clamp(stack.getOrDefault(HaloComponents.SHAPE, 0), 0, values().length - 1)];
    }

    public ItemStack on(ItemStack stack) {
        if (this == FULL) {
            stack.remove(HaloComponents.SHAPE);
        } else {
            stack.set(HaloComponents.SHAPE, ordinal());
        }
        return stack;
    }

    /** What a block of some form is, whichever way it is turned. */
    public static Shape of(Form form) {
        if (KNOWN.isEmpty()) {
            for (Shape s : values()) {
                for (Direction face : Direction.values()) {
                    for (int i = 0; i < 64 * 8; i++) {
                        Form f = s.form(face, ((i & 3) + 0.5) / 4.0, ((i >> 2 & 3) + 0.5) / 4.0, ((i >> 4 & 3) + 0.5) / 4.0, (i >> 6) * 45.0f + 10.0f);
                        KNOWN.putIfAbsent(f.number, s);
                    }
                }
            }
        }
        return KNOWN.getOrDefault(form.number, FULL);
    }

    /** How it looks in the hand. */
    public Form shown() {
        return this == CURVE || this == WEDGE || this == CURVE_END ? form(Direction.UP, 0.1, 0.1, 0.9, 135.0f) : form(Direction.UP, 0.1, 0.1, 0.1, 180.0f);
    }

    /**
     * The way it is put down.
     *
     * @param face the side of the other block it is put against
     * @param x    where in the new block it was pointed at, 0 to 1 each way
     * @param yaw  where whoever builds looks
     */
    public Form form(Direction face, double x, double y, double z, float yaw) {
        double turn = Math.toRadians(yaw), lookX = -Math.sin(turn), lookZ = Math.cos(turn);
        boolean top = face == Direction.DOWN || face != Direction.UP && y > 0.5;
        boolean alongX = Math.abs(lookX) > Math.abs(lookZ);
        // Towards the far end, and to the side he looks a little.
        int east = lookX > 0 ? 1 : 0, south = lookZ > 0 ? 1 : 0;
        int side = top ? 1 : 0;
        int against = switch (face) {
            case NORTH -> 3;
            case SOUTH -> 2;
            case WEST -> 5;
            case EAST -> 4;
            default -> alongX ? x < 0.5 ? 4 : 5 : z < 0.5 ? 2 : 3;
        };
        Form out = switch (this) {
            case FULL -> Form.FULL;
            case SLAB -> Form.lean(side, 2, 2, 2, 2);
            case SLOPE -> slope(side, alongX, alongX ? east : south, 0, 4);
            case LOW_SLOPE -> slope(side, alongX, alongX ? east : south, 0, 2);
            case HIGH_SLOPE -> slope(side, alongX, alongX ? east : south, 2, 4);
            case CORNER -> corner(side, east, south, 4, 0);
            case INNER_CORNER -> corner(side, 1 - east, 1 - south, 0, 4);
            case WALL -> Form.lean(against, 1, 1, 1, 1);
            case THICK_WALL -> Form.lean(against, 2, 2, 2, 2);
            case WEDGE -> upright(x, z, 4, 0);
            case CURVE -> bent(face, x, z, lookX, lookZ, against);
            case CURVE_END -> upright(x, z, 3, 0);
            case STAIRS -> {
                int eighths = 0;
                for (int i = 0; i < 8; i++) {
                    int ex = i & 1, ey = i >> 1 & 1, ez = i >> 2;
                    if (ey == (top ? 1 : 0) || (alongX ? ex == east : ez == south)) {
                        eighths |= 1 << i;
                    }
                }
                yield Form.parts(eighths);
            }
            case POST -> {
                int c = (x < 0.5 ? 0 : 1) + (z < 0.5 ? 0 : 4);
                yield Form.parts(1 << c | 1 << c + 2);
            }
            case BEAM -> {
                int eighths = 0;
                for (int i = 0; i < 8; i++) {
                    int ex = i & 1, ey = i >> 1 & 1, ez = i >> 2;
                    // Along the way he looks across: like a lintel in front of him.
                    if (ey == (top ? 1 : 0) && (alongX ? ex == (x < 0.5 ? 0 : 1) : ez == (z < 0.5 ? 0 : 1))) {
                        eighths |= 1 << i;
                    }
                }
                yield Form.parts(eighths);
            }
        };
        return out == null ? Form.FULL : out;
    }

    private static Form slope(int side, boolean alongX, int far, int low, int high) {
        int near = far == 1 ? low : high, end = far == 1 ? high : low;
        return alongX ? Form.lean(side, near, end, near, end) : Form.lean(side, near, near, end, end);
    }

    private static Form corner(int side, int east, int south, int own, int others) {
        int[] d = {others, others, others, others};
        d[east + 2 * south] = own;
        return Form.lean(side, d[0], d[1], d[2], d[3]);
    }

    /** Fills the upright corner that was pointed at: so deep there, so deep at the other end of the same side. */
    private static Form upright(double x, double z, int own, int other) {
        boolean east = x >= 0.5;
        int side = z < 0.5 ? 2 : 3;
        return Form.lean(side, east ? other : own, east ? own : other, east ? other : own, east ? own : other);
    }

    /** A long piece of a curve: nearly whole, a little less deep on the side he looks away from. */
    private static Form bent(Direction face, double x, double z, double lookX, double lookZ, int against) {
        boolean first = against == 2 || against == 3 ? x < 0.5 : z < 0.5;
        return Form.lean(against, first ? 4 : 3, first ? 3 : 4, first ? 4 : 3, first ? 3 : 4);
    }
}
