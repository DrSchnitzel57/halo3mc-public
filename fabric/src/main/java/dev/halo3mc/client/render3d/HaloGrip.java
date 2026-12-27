package dev.halo3mc.client.render3d;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.motion.HaloHands;
import dev.halo3mc.combat.HaloEquipmentItem;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.vehicle.HaloVehicleItem;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The hands without a gun. Halo made no motions for that, so they borrow the pistol's: its blow for a bare fist, its
 * one-handed hold for the smaller things that are Halo's and for whatever Minecraft made that one hand can hold.
 */
final class HaloGrip {
    /** What stands in for the item of each kind. */
    private static final Map<String, String> GEAR = Map.ofEntries(
            Map.entry("bubble_shield", "bubbleshield"), Map.entry("grav_lift", "gravlift"), Map.entry("power_drainer", "powerdrain"));
    /** Blocks a thing measures at most in the hand, however large it is. */
    private static final float PALM = 0.30f;

    /** Arms moved the way some gun of Halo's moves them, without that gun. */
    private static final class Rig {
        private final String stand;
        private boolean elite;
        private HaloHands hands;
        private Halo3Mesh arms;
        private Halo3Mesh gun;
        private Matrix4f[] armBones;
        private Matrix4f[] gunBones;

        private Rig(String stand) {
            this.stand = stand;
        }

        boolean ready(boolean elite) {
            ItemStack stack = new ItemStack(HaloWeapons.get(stand));
            Halo3Mesh its = Halo3Models.firstPersonArms();
            Halo3Mesh weapon = Halo3Models.inHand(stack, elite);
            HaloMotions graph = Halo3Models.firstPersonMotions(stack, elite);
            if (its == null || weapon == null || graph == null) {
                return false;
            }
            if (hands == null || this.elite != elite || arms != its || gun != weapon) {
                this.elite = elite;
                arms = its;
                gun = weapon;
                hands = new HaloHands(graph, arms.look().model, gun.look().model, gun.look().object);
                armBones = HaloPose.matrices(arms.boneCount());
                gunBones = HaloPose.matrices(gun.boneCount());
            }
            return true;
        }

        /** There is no trigger: that finger bends as its neighbour does. */
        void close() {
            int hand = arms.bone("r_hand");
            if (hand < 0) {
                return;
            }
            Matrix4f like = new Matrix4f(armBones[hand]);
            Matrix4f to = new Matrix4f(armBones[hand]);
            for (String part : new String[] {"_low", "_mid", "_tip"}) {
                int from = arms.bone("r_middle" + part);
                int finger = arms.bone("r_index" + part);
                if (from < 0 || finger < 0) {
                    return;
                }
                Matrix4f bend = like.invertAffine(new Matrix4f()).mulAffine(armBones[from]);
                bend.setTranslation(arms.localMatrix(finger).getTranslation(new Vector3f()));
                like.set(armBones[from]);
                to.mulAffine(bend);
                armBones[finger].set(to);
            }
        }

        /** The left arm shrinks into where it hangs on. */
        void rightOnly() {
            Halo3Mesh.Bone[] all = arms.bones();
            for (int i = 0; i < armBones.length; i++) {
                if (all[i].name().startsWith("l_")) {
                    int on = i;
                    while (on >= 0 && all[on].name().startsWith("l_")) {
                        on = all[on].parent();
                    }
                    Vector3f at = on < 0 ? new Vector3f(0.0f, -4.0f, 1.0f) : armBones[on].getTranslation(new Vector3f());
                    armBones[i].translation(at).scale(0.0f);
                }
            }
        }

        /** Bends the hand and what it holds at the wrist. */
        void wrist(Matrix4f turn) {
            int hand = arms.bone("r_hand");
            if (hand < 0) {
                return;
            }
            Vector3f at = armBones[hand].getTranslation(new Vector3f());
            Matrix4f all = new Matrix4f().translation(at).mulAffine(turn).translate(-at.x, -at.y, -at.z);
            for (int i = 0; i < armBones.length; i++) {
                for (int up = i; up >= 0; up = arms.bones()[up].parent()) {
                    if (up == hand) {
                        all.mulAffine(armBones[i], armBones[i]);
                        break;
                    }
                }
            }
            for (Matrix4f bone : gunBones) {
                all.mulAffine(bone, bone);
            }
        }

        void place(LocalPlayer player, double now) {
            HaloFPRenderer.move(player, hands, now);
            hands.update(now, REST);
            hands.moments(); // whatever the gun would have sounded like
            hands.fill(arms.look().model, armBones);
            hands.fill(gun.look().model, gunBones);
        }
    }

    private static final Rig FIST = new Rig("magnum");
    private static final Rig PALM_UP = new Rig("magnum");
    private static final Rig TOOL = new Rig("magnum");
    private static final ItemStackRenderState TOOL_LOOK = new ItemStackRenderState();
    private static Rig shown = PALM_UP;
    private static final HaloInputs REST = new HaloInputs();
    private static float swung;
    private static boolean other;
    /** How far the hands are up in view, 0 to 1. */
    private static float raised;
    private static double before = Double.NaN;

    /** A thing small enough to lie in a hand, or a small copy of one that is not. */
    private interface Trinket {
        /** Draws it with its middle at the origin. */
        void draw(PoseStack at, SubmitNodeCollector collector, int light, double now);
    }

    private static final Map<Item, Trinket> TRINKETS = new HashMap<>();

    private HaloGrip() {
    }

    static void clear() {
        TRINKETS.clear();
        FIST.hands = null;
        PALM_UP.hands = null;
        TOOL.hands = null;
        raised = 0.0f;
    }

    /** Whether an item is one of Halo's things without being a gun. */
    static boolean holds(ItemStack stack) {
        return !stack.isEmpty() && trinket(stack.getItem()) != null;
    }

    /** Draws the hands with nothing or one of Halo's small things in them. */
    static void render(Minecraft mc, LocalPlayer player, ItemStack stack, boolean elite, PoseStack poseStack, SubmitNodeCollector collector,
                       int light, double now, float partialTick) {
        float dt = Double.isNaN(before) || now < before ? 0.0f : (float) Math.min(0.1, now - before);
        before = now;
        Trinket thing = stack.isEmpty() ? null : trinket(stack.getItem());
        Rig rig = thing == null ? FIST : PALM_UP;
        if (!rig.ready(elite)) {
            return;
        }
        HaloHands hands = rig.hands;
        if (rig != shown) {
            shown = rig;
            hands.dual = rig == PALM_UP;
            hands.act("ready", 0.0f, 0.0f);
            raised = 0.0f;
        }
        float swing = player.getSwingAnimation(partialTick);
        boolean struck = swing > 0.0f && (swing < swung || swung == 0.0f);
        swung = swing;
        if (thing == null && struck && (!hands.acting().startsWith("melee") || hands.progress() > 0.4f)) {
            other = !other;
            hands.act(other ? "melee_strike_1" : "melee_strike_2", 0.0f, 0.0f);
        }
        boolean up = thing != null || hands.acting().startsWith("melee") && hands.progress() < 0.55f;
        raised = Math.clamp(raised + dt * (up ? 9.0f : -4.0f), 0.0f, 1.0f);
        rig.place(player, now);
        if (raised <= 0.0f) {
            return;
        }
        if (thing != null) {
            // Only one hand is asked for.
            rig.rightOnly();
        } else {
            rig.close();
        }
        poseStack.pushPose();
        float scale = HaloFPRenderer.referenceProjectionScale(mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.hudFov);
        poseStack.scale(scale, scale, 1.0f);
        float low = 1.0f - raised;
        poseStack.translate(0.0f, -0.35f * low * low, 0.0f);
        Halo3MeshRenderer.renderInHand(rig.arms, poseStack, collector, light, rig.armBones);
        if (thing != null) {
            poseStack.pushPose();
            poseStack.mulPose(rig.gunBones[0]);
            poseStack.translate(0.0f, 0.05f, -0.06f);
            HaloModelDrawer.inHand(() -> thing.draw(poseStack, collector, light, now));
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    // ------------------------------------------------------------------ Minecraft's own things

    /** Whether one fist is enough for it; bows, maps, shields and what is looked through keep Minecraft's own hold. */
    static boolean grips(LocalPlayer player, ItemStack stack) {
        if (stack.isEmpty() || stack.has(DataComponents.MAP_ID) || stack.getItem() instanceof ProjectileWeaponItem || player.getMainArm() != HumanoidArm.RIGHT) {
            return false;
        }
        return switch (stack.getUseAnimation()) {
            case NONE, EAT, DRINK -> true;
            default -> false;
        };
    }

    /** Draws the right hand with an ordinary item in its fist. */
    static void tool(Minecraft mc, LocalPlayer player, ItemStack stack, boolean elite, PoseStack poseStack, SubmitNodeCollector collector, int light,
                     double now, float partialTick, float height) {
        if (!TOOL.ready(elite)) {
            return;
        }
        shown = TOOL;
        HaloHands hands = TOOL.hands;
        hands.dual = true;
        TOOL.place(player, now);
        TOOL.close();
        TOOL.rightOnly();
        mc.getItemModelResolver().updateForLiving(TOOL_LOOK, stack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, player);
        poseStack.pushPose();
        float scale = HaloFPRenderer.referenceProjectionScale(mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.hudFov);
        poseStack.scale(scale, scale, 1.0f);
        float low = 1.0f - Math.clamp(height, 0.0f, 1.0f);
        poseStack.translate(0.04f, -0.04f - 0.45f * low, 0.0f);
        // The whole arm strikes, out of an elbow that is never in sight.
        float swing = player.getSwingAnimation(partialTick);
        if (swing > 0.0f) {
            float quick = Mth.sin(Mth.sqrt(swing) * Mth.PI);
            poseStack.translate(ELBOW.x - 0.05f * quick, ELBOW.y + 0.06f * Mth.sin(Mth.sqrt(swing) * Mth.TWO_PI), ELBOW.z - 0.08f * Mth.sin(swing * Mth.PI));
            poseStack.mulPose(new Matrix4f().rotateY(0.2f * quick).rotateX(-0.04f * quick).rotateZ(0.1f * quick));
            poseStack.translate(-ELBOW.x, -ELBOW.y, -ELBOW.z);
            TOOL.wrist(new Matrix4f().rotateY(0.2f * quick).rotateX(-0.8f * quick).rotateZ(0.2f * quick));
        }
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            // To the mouth, and a bite now and then.
            float left = player.getUseItemRemainingTicks() - partialTick + 1.0f;
            float in = 1.0f - (float) Math.pow(Math.clamp(left / Math.max(1, stack.getUseDuration(player)), 0.0f, 1.0f), 27.0);
            float bite = left / Math.max(1, stack.getUseDuration(player)) < 0.8f ? Math.abs(Mth.cos(left / 4.0f * Mth.PI) * 0.02f) : 0.0f;
            poseStack.translate(-0.10f * in, -0.01f * in + bite, 0.03f * in);
            poseStack.mulPose(new Matrix4f().rotateY(0.12f * in));
            TOOL.wrist(new Matrix4f().rotateX(0.35f * in).rotateY(0.3f * in));
        }
        Halo3MeshRenderer.renderInHand(TOOL.arms, poseStack, collector, light, TOOL.armBones);
        poseStack.mulPose(TOOL.gunBones[0]);
        // Tools stand in the fist, whole blocks are held from the side, the rest is small.
        boolean block = TOOL_LOOK.usesBlockLight(), tool = !block && (stack.has(DataComponents.TOOL) || stack.has(DataComponents.WEAPON));
        if (block) {
            poseStack.translate(-0.03f, -0.02f, -0.02f);
            poseStack.mulPose(new Matrix4f().rotateX(0.1f).rotateY(0.15f));
        } else if (tool) {
            poseStack.translate(-0.01f, 0.04f, -0.03f);
            poseStack.mulPose(new Matrix4f().rotateX(1.15f).rotateZ(0.1f));
        } else {
            poseStack.mulPose(new Matrix4f().rotateX(1.45f));
        }
        float size = block ? 0.42f : tool ? 0.45f : 0.38f;
        poseStack.scale(-size, -size, size);
        poseStack.mulPose(new Matrix4f().rotateX((float) (-Math.PI / 2.0)).rotateY((float) Math.PI));
        TOOL_LOOK.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, 0);
        poseStack.popPose();
    }

    private static final Vector3f ELBOW = new Vector3f(0.30f, -0.35f, -0.10f);

    // ------------------------------------------------------------------ what lies in the hand

    private static Trinket trinket(Item item) {
        if (item instanceof HaloGrenadeItem g) {
            return mesh(item, g.grenadeId());
        }
        if (item instanceof HaloEquipmentItem e) {
            return mesh(item, "equipment_" + GEAR.getOrDefault(e.equipmentId(), e.equipmentId()));
        }
        if (item instanceof HaloVehicleItem v) {
            return machine(item, v.vehicleId());
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(item);
        if (!id.getNamespace().equals("halo3mc") || !id.getPath().endsWith("_spawn_egg")) {
            return null;
        }
        String who = id.getPath().substring(0, id.getPath().length() - "_spawn_egg".length());
        return who.equals("scarab") ? machine(item, who) : HaloFactions.isKnown(who) ? somebody(item, HaloFactions.byId(who).modelId()) : null;
    }

    private static Trinket mesh(Item item, String id) {
        Trinket known = TRINKETS.get(item);
        Halo3Mesh mesh = known != null ? null : Halo3Mesh.get(Identifier.fromNamespaceAndPath("halo3mc", "model3d/" + id));
        if (mesh == null) {
            return known;
        }
        mesh.look().prepare();
        float[] b = mesh.bounds();
        float size = fit(b);
        Matrix4f middle = new Matrix4f().scale(size).translate(-(b[0] + b[3]) * 0.5f, -(b[1] + b[4]) * 0.5f, -(b[2] + b[5]) * 0.5f);
        Matrix4f[] bones = mesh.composeSkeleton(middle, Map.of());
        Trinket out = (at, collector, light, now) -> Halo3MeshRenderer.renderInHand(mesh, at, collector, light, bones);
        TRINKETS.put(item, out);
        return out;
    }

    private static float fit(float[] b) {
        return Math.min(1.0f, PALM / Math.max(0.01f, Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2]))));
    }

    private static Trinket machine(Item item, String id) {
        Trinket known = TRINKETS.get(item);
        HaloAssembly whole = known != null ? null : HaloAssembly.of(id);
        Halo3Mesh hull = whole == null ? null : Halo3Mesh.get(Identifier.fromNamespaceAndPath("halo3mc", "model3d/" + id));
        if (hull == null) {
            return known;
        }
        whole.place(new Matrix4f());
        float[] b = hull.bounds();
        float size = 0.36f / Math.max(0.01f, Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2])));
        Trinket out = (at, collector, light, now) -> {
            at.translate(0.0f, -0.035f, 0.0f);
            at.scale(size, size, size);
            at.mulPose(new Matrix4f().rotationY((float) (now * 0.6 % (Math.PI * 2.0))));
            at.translate(-(b[0] + b[3]) * 0.5f, -b[1], -(b[2] + b[5]) * 0.5f);
            whole.draw(at, collector, light);
        };
        TRINKETS.put(item, out);
        return out;
    }

    private static Trinket somebody(Item item, String id) {
        Trinket known = TRINKETS.get(item);
        HaloActor actor = known != null ? null : HaloActor.of(id);
        if (actor == null) {
            return known;
        }
        float[] b = actor.mesh.bounds();
        float size = 0.32f / Math.max(0.01f, b[4] - b[1]);
        actor.body.mode = "combat";
        actor.hold(null, false);
        Trinket out = (at, collector, light, now) -> {
            at.translate(0.0f, -0.035f, 0.0f);
            at.scale(size, size, size);
            at.mulPose(new Matrix4f().rotationY((float) (now * 0.6 % (Math.PI * 2.0))));
            actor.draw(at, collector, light, now, 0, 1.0f, "", null);
        };
        TRINKETS.put(item, out);
        return out;
    }
}
