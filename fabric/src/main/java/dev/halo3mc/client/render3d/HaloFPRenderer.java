package dev.halo3mc.client.render3d;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.HaloClientState;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.client.motion.HaloHands;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.combat.HaloDual;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The view down your own arms. Each weapon brings its own first-person graph ({@link HaloHands}); what they do
 * is up to {@link Hands}.
 */
public final class HaloFPRenderer {

    /** One gun in the hands, and what was last seen of it. */
    private static final class Held {
        final String key;
        final HaloHands hands;
        final Halo3Mesh arms;
        final Halo3Mesh gun;
        final Matrix4f[] armBones;
        final Matrix4f[] gunBones;
        final HaloInputs values = new HaloInputs();
        boolean pair;
        /** Until when it waits for its pictures; 0 once it is up. */
        double waits;

        Held(String key, HaloMotions graph, Halo3Mesh arms, Halo3Mesh gun) {
            this.key = key;
            this.arms = arms;
            this.gun = gun;
            hands = new HaloHands(graph, arms.look().model, gun.look().model, gun.look().object);
            armBones = HaloPose.matrices(arms.boneCount());
            gunBones = HaloPose.matrices(gun.boneCount());
        }
    }

    private static Held held;
    /** The gun being lowered while its successor waits. */
    private static Held lowering;
    private static double lowerUntil;
    private static float lastYaw;
    private static float lastPitch;
    private static double lastNow = Double.NaN;
    /** The other hand of a pair, with a gun and moves of its own. */
    private static Held second;

    private HaloFPRenderer() {
    }

    /** Scale that makes a hand pass drawn at Minecraft's field of view frame the gun as Halo does. */
    public static float referenceProjectionScale(float verticalFov) {
        if (!Float.isFinite(verticalFov) || verticalFov <= 0.0f || verticalFov >= 179.0f) {
            return 1.0f;
        }
        return (float) (Math.tan(Math.toRadians(verticalFov * 0.5)) / FxModels.HANDS_HALF_HEIGHT);
    }

    /** Camera movement the current action asks for (melee swings, heavy reloads); false when there is none. */
    public static boolean camera(Matrix4f out) {
        return held != null && held.hands.camera(out);
    }

    /**
     * Draws arms and gun.
     *
     * @return whether anything replaced vanilla's hands
     */
    public static boolean render(Minecraft mc, PoseStack poseStack, SubmitNodeCollector collector, float partialTick,
                                 PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state) {
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !HaloSpartanMode.isOn(player)) {
            return false;
        }
        ItemStack stack = state == null ? player.getMainHandItem() : state.mainHandItem;
        if (!(stack.getItem() instanceof dev.halo3mc.combat.HaloWeaponItem)) {
            held = null;
            lowering = null;
            return false;
        }
        // The state's copy of the item can be a tick old; the player's own already has the new round count.
        if (player.getMainHandItem().getItem() == stack.getItem()) {
            stack = player.getMainHandItem();
        }
        double now = HaloAnimClock.frameSeconds(mc);
        boolean elite = HaloSpartanMode.isElite(player);
        take(stack, elite, now);
        if (held == null) {
            return false;
        }
        Held shown = lowering != null && now < lowerUntil ? lowering : held;
        if (shown == held) {
            lowering = null;
        }
        shown.pair = HaloDual.isDualWielding(player);
        shown.hands.dual = shown.pair && shown.hands.graph.holds("any", "dual");
        if (!shown.pair) {
            second = null;
        }
        if (shown == held && held.waits > 0.0) {
            // Arms of plain grey are no arms: they come up when they have their colours, which takes a moment the first time.
            if (now < held.waits && !(held.arms.look().prepare() & held.gun.look().prepare())) {
                return true;
            }
            held.waits = 0.0;
            held.hands.act("ready", 0.0f, 0.0f);
        }
        if (shown == held) {
            String rest = Hands.INSTANCE.right.rest();
            shown.hands.rest = shown.hands.knows(rest) ? rest : "idle";
            Hands.INSTANCE.right.values(shown.values);
        }
        move(player, shown.hands, now);
        shown.hands.update(now, shown.values);
        sounds(player, shown);
        if (HaloClientState.isScoped()) {
            return true; // Halo shows no gun through a scope
        }
        int light = playerState != null && playerState.avatarRenderState != null
                ? playerState.avatarRenderState.lightCoords : LightCoordsUtil.FULL_BRIGHT;
        shown.hands.fill(shown.arms.look().model, shown.armBones);
        shown.hands.fill(shown.gun.look().model, shown.gunBones);
        Held other = shown == held && shown.pair ? pairUp(player, elite, shown, now) : null;
        poseStack.pushPose();
        float scale = referenceProjectionScale(
                mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.hudFov);
        poseStack.scale(scale, scale, 1.0f);
        FxModels.begin(FxModels.HAND);
        dev.halo3mc.client.model.Shimmer.INSTANCE.around(FxModels.HAND, Halo3Models.avatar(HaloSpartanMode.who(player)).look().object,
                dev.halo3mc.HaloShields.seen(player), true, () -> dev.halo3mc.client.model.Camo.INSTANCE.under(
                dev.halo3mc.client.model.Camo.INSTANCE.over(player.getId(), player.isInvisible()), () -> {
            int team = dev.halo3mc.client.match.MatchClient.paint(player);
            Halo3MeshRenderer.as(0, null, HaloActor.painted(team), HaloActor.paint(team), () ->
                    Halo3MeshRenderer.renderInHand(shown.arms, poseStack, collector, light, shown.armBones));
            int flag = dev.halo3mc.client.match.MatchClient.burden(player);
            Halo3MeshRenderer.as(0, shown.values, HaloActor.painted(flag), HaloActor.paint(flag), () ->
                    Halo3MeshRenderer.renderInHand(shown.gun, poseStack, collector, light, shown.gunBones));
            if (other != null) {
                Halo3MeshRenderer.as(1, other.values, () ->
                        Halo3MeshRenderer.renderInHand(other.gun, poseStack, collector, light, other.gunBones));
            }
        }));
        FxModels.end();
        poseStack.popPose();
        return true;
    }

    /** Makes sure the hands hold this gun; a change lowers the old one first, as Halo does. */
    private static void take(ItemStack stack, boolean elite, double now) {
        Halo3Mesh arms = Halo3Models.firstPersonArms();
        Halo3Mesh gun = Halo3Models.inHand(stack, elite);
        HaloMotions graph = Halo3Models.firstPersonMotions(stack, elite);
        if (arms == null || gun == null || graph == null) {
            held = null;
            return;
        }
        String key = Halo3Models.weaponId(stack) + (elite ? "/elite" : "/spartan");
        if (held != null && held.key.equals(key) && held.gun == gun && held.arms == arms) {
            return;
        }
        Held old = held;
        held = new Held(key, graph, arms, gun);
        if (old != null && lowering == null && old.hands.act("put_away", 0.0f, 0.0f)) {
            lowering = old;
            lowerUntil = now + 0.14;
        }
        held.waits = now + 2.0;
    }

    /** Starts something the hands do; false when these have no such motion. */
    public static boolean act(boolean left, String what) {
        Held one = left ? second : held;
        if (one == null) {
            return false;
        }
        HaloHands hands = one.hands;
        if (what.startsWith("fire") && (hands.acting().startsWith("melee") || hands.acting().startsWith("throw"))) {
            return true;
        }
        return hands.act(what, 0.0f, (float) Math.random());
    }

    /** Breaks off whatever of that kind the hands are doing. */
    public static void stop(boolean left, String kind) {
        Held one = left ? second : held;
        if (one != null && one.hands.acting().startsWith(kind)) {
            one.hands.stop(one.hands.acting());
        }
    }

    /** How the body moves under the gun. */
    static void move(LocalPlayer player, HaloHands hands, double now) {
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        float dt = Double.isNaN(lastNow) ? 0.0f : (float) (now - lastNow);
        if (dt > 1e-4f && dt < 0.3f) {
            hands.turnSpeed = Mth.wrapDegrees(yaw - lastYaw) / dt;
            hands.pitchSpeed = -(pitch - lastPitch) / dt;
        } else if (dt != 0.0f) {
            hands.turnSpeed = 0.0f;
            hands.pitchSpeed = 0.0f;
        }
        lastYaw = yaw;
        lastPitch = pitch;
        lastNow = now;
        hands.pitch = -pitch;
        double vx = (player.getX() - player.xo) * 20.0;
        double vz = (player.getZ() - player.zo) * 20.0;
        double angle = Math.toRadians(yaw);
        hands.forward = (float) (-vx * Math.sin(angle) + vz * Math.cos(angle));
        hands.right = (float) (-vx * Math.cos(angle) - vz * Math.sin(angle));
        hands.stride = player.onGround() ? (float) Math.min(1.4, Math.hypot(vx, vz) / 6.5) : 0.0f;
    }

    private static void sounds(LocalPlayer player, Held shown) {
        for (HaloBody.Moment m : shown.hands.moments()) {
            if (m.sound() != null) {
                HaloSound.play(m.sound().path(), HaloSound.at(player.getX(), player.getEyeY(), player.getZ()), 1.0f, true, player.getId());
            }
        }
    }

    // ------------------------------------------------------------------ the second gun

    /**
     * The left hand and its gun. Halo made the moves of a pair for the right hand alone; the left does the same in a
     * mirror, each in its own time.
     */
    private static Held pairUp(LocalPlayer player, boolean elite, Held main, double now) {
        ItemStack stack = player.getOffhandItem();
        Halo3Mesh gun = Halo3Models.inHand(stack, elite);
        HaloMotions graph = Halo3Models.firstPersonMotions(stack, elite);
        if (gun == null || graph == null || !graph.holds("any", "dual")) {
            second = null;
            return null;
        }
        String key = Halo3Models.weaponId(stack) + (elite ? "/elite" : "/spartan");
        if (second == null || !second.key.equals(key) || second.gun != gun || second.arms != main.arms) {
            second = new Held(key, graph, main.arms, gun);
            second.hands.dual = true;
            second.hands.act("ready", 0.0f, 0.0f);
        }
        HaloHands hands = second.hands;
        hands.dual = true;
        String rest = Hands.INSTANCE.left.rest();
        hands.rest = hands.knows(rest) ? rest : "idle";
        Hands.INSTANCE.left.values(second.values);
        hands.pitch = main.hands.pitch;
        hands.pitchSpeed = main.hands.pitchSpeed;
        hands.forward = main.hands.forward;
        hands.stride = main.hands.stride;
        hands.turnSpeed = -main.hands.turnSpeed;
        hands.right = -main.hands.right;
        hands.update(now, second.values);
        sounds(player, second);
        hands.fill(second.arms.look().model, second.armBones);
        hands.fill(gun.look().model, second.gunBones);
        HaloModel arms = main.arms.look().model;
        for (int i = 0; i < main.armBones.length; i++) {
            String name = arms.nodes[i].name();
            int twin = name.startsWith("l_") ? arms.node("r_" + name.substring(2)) : -1;
            if (twin >= 0) {
                mirror(second.armBones[twin], arms.inverseBind[twin], arms.bind[i], main.armBones[i]);
            }
        }
        HaloModel model = gun.look().model;
        for (int i = 0; i < second.gunBones.length; i++) {
            mirror(second.gunBones[i], model.inverseBind[i], model.bind[i], second.gunBones[i]);
        }
        return second;
    }

    /** What moves the skin of a bone, seen in a mirror and put on a bone that lies there already. */
    private static void mirror(Matrix4f bone, Matrix4f inverseBind, Matrix4f bind, Matrix4f out) {
        Matrix4f skin = bone.mulAffine(inverseBind, new Matrix4f());
        // The same as a mirror before and after: two of them make a turn again, so nothing is drawn inside out.
        skin.m01(-skin.m01()).m02(-skin.m02()).m10(-skin.m10()).m20(-skin.m20()).m30(-skin.m30());
        skin.mulAffine(bind, out);
    }

    // ------------------------------------------------------------------ hands without a gun

    /** Whether vanilla leaves the player's arms, and what is in the first of them, to {@link HaloGrip} this frame. */
    private static boolean armsTaken;
    private static boolean itemTaken;

    public static boolean armsTaken() {
        return armsTaken;
    }

    public static boolean itemTaken() {
        return itemTaken;
    }

    /**
     * Suppresses vanilla hand/item submission inside Iris's early HandRenderer pass without advancing
     * animations or submitting Halo 3D models into Iris's G-buffer; Halo's FP rig draws natively right
     * after Iris finalizes the shaded frame in {@code GameRenderer.renderItemInHand}.
     */
    public static boolean suppressVanillaForIris(Minecraft mc, FirstPersonHandsAndItemsRenderState state) {
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !HaloSpartanMode.isOn(player)) {
            armsTaken = false;
            itemTaken = false;
            return false;
        }
        ItemStack stack = state == null ? player.getMainHandItem() : state.mainHandItem;
        if (stack.getItem() instanceof dev.halo3mc.combat.HaloWeaponItem) {
            boolean elite = HaloSpartanMode.isElite(player);
            if (Halo3Models.firstPersonArms() != null
                    && Halo3Models.inHand(stack, elite) != null
                    && Halo3Models.firstPersonMotions(stack, elite) != null) {
                armsTaken = true;
                itemTaken = true;
                return true;
            }
        }
        armsTaken = true;
        itemTaken = HaloGrip.holds(stack) || HaloGrip.grips(player, stack);
        return false;
    }

    /** Hands with nothing or something small of Halo's in them; and the same fist around ordinary tools. */
    public static void renderGrip(Minecraft mc, PoseStack poseStack, SubmitNodeCollector collector, float partialTick,
                                  PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state) {
        LocalPlayer player = mc.player;
        armsTaken = player != null && mc.level != null && HaloSpartanMode.isOn(player);
        itemTaken = false;
        if (!armsTaken) {
            return;
        }
        ItemStack stack = state == null ? player.getMainHandItem() : state.mainHandItem;
        itemTaken = HaloGrip.holds(stack);
        boolean tool = !itemTaken && HaloGrip.grips(player, stack);
        if (stack.isEmpty() || itemTaken || tool) {
            int light = playerState != null && playerState.avatarRenderState != null
                    ? playerState.avatarRenderState.lightCoords : LightCoordsUtil.FULL_BRIGHT;
            if (tool) {
                itemTaken = true;
                float height = state == null ? 1.0f : Mth.lerp(partialTick, state.oldMainHandHeight, state.mainHandHeight);
                HaloGrip.tool(mc, player, stack, HaloSpartanMode.isElite(player), poseStack, collector, light, HaloAnimClock.frameSeconds(mc), partialTick, height);
                return;
            }
            HaloGrip.render(mc, player, stack, HaloSpartanMode.isElite(player), poseStack, collector, light,
                    HaloAnimClock.frameSeconds(mc), partialTick);
        }
    }

    /** Fetches the models of everything in reach of the number keys, so switching never shows a half-loaded gun. */
    public static void fetch(LocalPlayer player) {
        boolean elite = HaloSpartanMode.isElite(player);
        Halo3Mesh arms = Halo3Models.firstPersonArms();
        if (arms != null) {
            arms.look().prepare(); // before he has anything in them
        }
        for (int slot = 0; slot < 9; slot++) {
            fetch(player.getInventory().getItem(slot), elite);
        }
        fetch(player.getOffhandItem(), elite);
    }

    private static void fetch(ItemStack stack, boolean elite) {
        Halo3Mesh world = Halo3Models.mesh(stack);
        Halo3Mesh near = Halo3Models.inHand(stack, elite);
        if (world != null && near != null) {
            world.look().prepare();
            near.look().prepare();
        }
    }

    /** New world or lost connection. */
    public static void reset() {
        HaloGrip.clear();
        held = null;
        second = null;
        lowering = null;
        lastNow = Double.NaN;
    }
}
