package dev.halo3mc.client.forge;

import dev.halo3mc.client.frontier.FrontierClient;
import dev.halo3mc.client.menu.Picker;
import dev.halo3mc.mark.Marks;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** What somebody in the Forge has picked and is about to put down: every click puts one more where he looks. */
public final class ForgeHand {
    private static final double REACH = 140.0;
    private static String what = "", title = "";

    private ForgeHand() {
    }

    static void take(String thing, String name) {
        what = thing;
        title = name;
        Minecraft.getInstance().gui.setScreen(null);
    }

    public static boolean holds() {
        if (!what.isEmpty() && !ForgeList.may()) {
            what = "";
        }
        return !what.isEmpty();
    }

    /** @return whether the click was meant for this */
    public static boolean clicked() {
        if (!holds()) {
            return false;
        }
        FrontierClient.ask("forge", 0L, what);
        Picker.sound("button a");
        return true;
    }

    /** @return whether there was anything to put away */
    public static boolean drop() {
        if (!holds()) {
            return false;
        }
        what = "";
        Picker.sound("button b");
        return true;
    }

    /** What the visor says about it, or empty. */
    public static String prompt() {
        return holds() ? "\ue44a to place " + title + "\n\ue44e to stop" : "";
    }

    /** Where it would go, or null. */
    public static Marks.Mark mark(float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (!holds() || mc.player == null || mc.level == null) {
            return null;
        }
        Vec3 eye = mc.player.getEyePosition(partial);
        var hit = mc.level.clip(new ClipContext(eye, eye.add(mc.player.getViewVector(partial).scale(REACH)), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, mc.player));
        return hit.getType() == HitResult.Type.MISS ? null : Marks.Mark.at("forge", hit.getLocation().add(0.0, 0.3, 0.0), Marks.Icon.PLACE, Marks.Tone.NORMAL, title);
    }
}
