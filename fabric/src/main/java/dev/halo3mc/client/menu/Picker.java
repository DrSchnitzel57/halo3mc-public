package dev.halo3mc.client.menu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import dev.halo3mc.client.hud.HudCanvas;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.client.sound.HaloSound;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;

/**
 * Halo's own list to choose something from: what there is on the left, what that opens into beside it, and a picture and
 * some words about it on the right.
 */
public final class Picker {
    /**
     * Something to choose.
     *
     * @param about what it is, for the right side
     * @param icon  which of the game types' pictures it has, less than 0 for none
     * @param on    whether it is what is chosen now
     * @param of    what it opens into
     * @param act   what happens when it is taken; null when it only opens
     * @param photo a picture of it, by its file under {@code photo/}, or empty
     */
    public record Choice(String words, String about, int icon, boolean on, List<Choice> of, Runnable act, String photo) {
        public Choice(String words, String about, int icon, boolean on, List<Choice> of, Runnable act) {
            this(words, about, icon, on, of, act, "");
        }

        public static Choice of(String words, boolean on, Runnable act) {
            return new Choice(words, "", -1, on, List.of(), act);
        }
    }

    private final String title;
    private final Supplier<List<Choice>> choices;
    /** Whether there is more to do once something has been taken. */
    private final boolean stays;
    private final long opened = System.nanoTime();
    private int first;
    private int second = -1;
    private boolean done;

    public Picker(String title, Supplier<List<Choice>> choices, boolean stays) {
        this.title = title;
        this.choices = choices;
        this.stays = stays;
        List<Choice> all = all();
        for (int i = 0; i < all.size(); i++) {
            first = all.get(i).on ? i : first;
        }
    }

    private List<Choice> all() {
        List<Choice> all = choices.get();
        return all.isEmpty() ? List.of(new Choice("", "", -1, false, List.of(), null)) : all;
    }

    private Choice outer() {
        List<Choice> all = all();
        return all.get(Math.clamp(first, 0, all.size() - 1));
    }

    private Choice now() {
        Choice c = outer();
        return second >= 0 && second < c.of.size() ? c.of.get(second) : c;
    }

    /** Whether it has served its purpose. */
    public boolean done() {
        return done;
    }

    public static void sound(String what) {
        HaloSound.ui(Board.sound(what));
    }

    // ------------------------------------------------------------------ choosing

    private void take() {
        Choice c = outer();
        if (second < 0 && !c.of.isEmpty()) {
            second = 0;
            for (int i = 0; i < c.of.size(); i++) {
                second = c.of.get(i).on ? i : second;
            }
            sound("cursor sound left-right");
            return;
        }
        Choice it = now();
        if (it.act == null) {
            sound("error sound");
            return;
        }
        it.act.run();
        sound("button a");
        if (stays) {
            second = -1;
        } else {
            done = true;
        }
    }

    public void back() {
        sound("button b");
        if (second >= 0) {
            second = -1;
        } else {
            done = true;
        }
    }

    /** @return whether it had a use for that key */
    public boolean key(int k) {
        int step = k == InputConstants.KEY_DOWN || k == InputConstants.KEY_S ? 1 : k == InputConstants.KEY_UP || k == InputConstants.KEY_W ? -1 : 0;
        if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_BACKSPACE || k == InputConstants.KEY_LEFT || k == InputConstants.KEY_A) {
            back();
        } else if (step != 0) {
            if (second >= 0) {
                second = Math.floorMod(second + step, Math.max(1, outer().of.size()));
            } else {
                first = Math.floorMod(first + step, all().size());
            }
            sound("cursor sound up-down");
        } else if (k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER || k == InputConstants.KEY_SPACE || k == InputConstants.KEY_RIGHT
                || k == InputConstants.KEY_D) {
            take();
        } else {
            return false;
        }
        return true;
    }

    /** From which one on either list shows, when it has more than fit. It stays put while what is chosen can be seen, so that the mouse can follow. */
    private int outerFrom, innerFrom;

    private static int from(int before, int chosen, int count, int fit) {
        return count <= fit ? 0 : Math.clamp(Math.clamp(before, chosen - fit + 1, chosen), 0, count - fit);
    }

    private int outerFrom(int fit) {
        return outerFrom = from(outerFrom, first, all().size(), fit);
    }

    private int innerFrom(int fit) {
        return innerFrom = from(second < 0 ? 0 : innerFrom, Math.max(0, second), outer().of.size(), fit);
    }

    /** Which of a list's rows a place is on, or -1. */
    public static int under(Board board, String list, int count, float wide, float high, float x, float y) {
        Board.Lines l = board == null ? null : board.list(list);
        return l == null ? -1 : under(board, l, l.rows, count, wide, high, x, y);
    }

    /** The same for a list whose rows are not all where the file has them. */
    public static int under(Board board, Board.Lines l, float[][] rows, int count, float wide, float high, float x, float y) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        float[] c = board.corner(l, target.width, target.height);
        for (int i = 0; i < Math.min(count, rows.length); i++) {
            float left = c[0] + rows[i][0], top = c[1] + rows[i][1];
            if (x >= left - 20.0f && x < left + wide && y >= top && y < top + high) {
                return i;
            }
        }
        return -1;
    }

    private int outerUnder(float x, float y) {
        Board b = Board.of("select");
        int at = under(b, "category", all().size(), 262.0f, 26.0f, x, y);
        return at < 0 ? -1 : at + outerFrom(b.list("category").rows.length);
    }

    private int innerUnder(float x, float y) {
        Board b = Board.of("select");
        int count = outer().of.size(), at = under(b, "subitem", count, 238.0f, 26.0f, x, y);
        return at < 0 ? -1 : at + innerFrom(b.list("subitem").rows.length);
    }

    /** The mouse is somewhere else, in the board's own measure. */
    public void moved(float x, float y) {
        int one = outerUnder(x, y), two = innerUnder(x, y);
        if (one >= 0 && (one != first || second >= 0)) {
            if (one != first) {
                sound("cursor sound up-down");
            }
            first = one;
            second = -1;
        } else if (two >= 0 && two != second) {
            second = two;
            sound("cursor sound up-down");
        }
    }

    public void clicked(float x, float y) {
        int one = outerUnder(x, y), two = innerUnder(x, y);
        if (one >= 0) {
            first = one;
            second = -1;
            take();
        } else if (two >= 0) {
            second = two;
            take();
        } else {
            back();
        }
    }

    public void scrolled(double by) {
        if (by != 0.0) {
            key(by > 0.0 ? InputConstants.KEY_UP : InputConstants.KEY_DOWN);
        }
    }

    // ------------------------------------------------------------------ how it looks

    public void draw(RenderTarget target, HudCanvas canvas, float now) {
        Board board = Board.of("select");
        if (board != null) {
            board.draw(target, canvas, "to", (System.nanoTime() - opened) / 1.0e9f, now, facts);
        }
    }

    private final Board.Facts facts = new Board.Facts() {
        @Override
        public String words(Board.Piece p) {
            return switch (p.name) {
                case "title" -> title;
                case "description" -> now().about.isEmpty() ? outer().about : now().about;
                default -> "";
            };
        }

        private String photo() {
            return now().photo.isEmpty() ? outer().photo : now().photo;
        }

        @Override
        public boolean shows(Board.Piece p) {
            return List.of("background", "title").contains(p.name);
        }

        @Override
        public boolean shows(String group, Board.Piece p) {
            if (group.equals("base")) {
                return shows(p);
            }
            if (!photo().isEmpty()) {
                return group.equals("map_image") && !p.name.equals("category_image");
            }
            return group.equals("gametype_image") && (p.name.equals("description") || now().icon >= 0);
        }

        @Override
        public HaloTextures.Entry picture(Board.Piece p) {
            return p.name.equals("map_image") && !photo().isEmpty() ? HaloTextures.get("photo/" + photo()) : null;
        }

        @Override
        public int sprite(Board.Piece p) {
            return p.name.equals("flavor_image") ? now().icon : p.frame;
        }

        @Override
        public boolean shows(Board.Piece p, Board.Row r) {
            return !List.of("corrupt_file", "list_subarrow").contains(p.name) && !(p.says.equals("locked") || p.says.equals("new") || p.says.equals("corrupt_file"));
        }

        @Override
        public List<Board.Row> rows(Board.Lines list) {
            List<Choice> all = all();
            boolean one = list.of.equals("category");
            List<Choice> of = one ? all : list.of.equals("subitem") ? outer().of : List.of();
            int from = one ? outerFrom(list.rows.length) : innerFrom(list.rows.length);
            List<Board.Row> out = new ArrayList<>();
            for (int i = 0; from + i < of.size() && i < list.rows.length; i++) {
                Choice c = of.get(from + i);
                boolean chosen = one ? from + i == first && second < 0 : from + i == second;
                out.add(new Board.Row((c.on ? "\u2022 " : "") + c.words, chosen, one || c.act != null || !c.of.isEmpty(), 100.0f, list.rows[i][0], list.rows[i][1]));
            }
            return out;
        }
    };
}
