package dev.halo3mc.client.item;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.arena.Form;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.client.HaloActor;
import dev.halo3mc.client.model.BlockMaterials;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.render3d.Halo3Models;
import dev.halo3mc.combat.HaloWeapons;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Draws Halo's own models wherever Minecraft shows an item: in the bar, in a chest, in a frame, in somebody's hand. */
final class Things implements SpecialModelRenderer<Things.Shown> {
    enum Kind { GUN, THING, CREATURE, BLOCK }

    /**
     * What is shown.
     *
     * @param id    one of the library's names, or a block's
     * @param shape which form a block has
     * @param posed whether it is a picture rather than something lying in the world
     */
    record Shown(Kind kind, String id, int shape, boolean posed) {
    }

    static final Things INSTANCE = new Things();
    private static final Map<String, String> GEAR = Map.ofEntries(Map.entry("bubble_shield", "equipment_bubbleshield"), Map.entry("regenerator", "equipment_regenerator"),
            Map.entry("power_drainer", "equipment_powerdrain"), Map.entry("trip_mine", "equipment_trip_mine"), Map.entry("flare", "equipment_flare"),
            Map.entry("radar_jammer", "equipment_radar_jammer"), Map.entry("grav_lift", "equipment_gravlift"), Map.entry("deployable_cover", "equipment_deployable_cover"),
            Map.entry("auto_turret", "equipment_auto_turret"), Map.entry("active_camo", "equipment_active_camo"), Map.entry("invincibility", "equipment_invincibility"));
    private static final Map<String, HaloActor> ACTORS = new HashMap<>();
    private static final Map<Integer, HaloLook> BLOCKS = new HashMap<>();

    private Things() {
    }

    static void forget() {
        ACTORS.clear();
        BLOCKS.values().forEach(l -> l.model.release());
        BLOCKS.clear();
    }

    /** What an item of ours is in Halo, or null. */
    static Shown of(Item item, String id) {
        if (item instanceof net.minecraft.world.item.BlockItem b && b.getBlock() instanceof HaloBlock h) {
            return new Shown(Kind.BLOCK, h.name, 0, true);
        }
        String gun = Halo3Models.modelId(item);
        if (gun != null) {
            return new Shown(HaloWeapons.GRENADE_IDS.contains(gun) || gun.equals("oddball") || gun.equals("assault_bomb") || gun.equals("power_cell") ? Kind.THING : Kind.GUN, gun, 0, true);
        }
        if (GEAR.containsKey(id)) {
            return new Shown(Kind.THING, GEAR.get(id), 0, true);
        }
        if (id.equals("scarab_spawn_egg")) {
            return new Shown(Kind.THING, "scarab", 0, true);
        }
        if (id.endsWith("_spawn_egg")) {
            HaloFactions f = HaloFactions.byId(id.substring(0, id.length() - 10));
            return f.has(HaloFactions.Ability.RETALIATES_ONLY) ? new Shown(Kind.THING, f.modelId(), 0, true) // hovers far above its own feet
                    : new Shown(Kind.CREATURE, f.id(), 0, true);
        }
        return id.endsWith("_spawner") ? new Shown(Kind.THING, id.substring(0, id.length() - 8), 0, true) : null;
    }

    /** Its look, or null while the files lack it. */
    static HaloLook look(Shown s) {
        if (s.kind == Kind.BLOCK) {
            HaloBlock b = HaloBlock.ALL.stream().filter(x -> x.name.equals(s.id)).findFirst().orElse(null);
            return b == null ? null : BLOCKS.computeIfAbsent(b.number * 4096 + s.shape, k -> BlockMaterials.look(b, Form.ALL[s.shape]));
        }
        String model = s.kind == Kind.CREATURE ? HaloFactions.byId(s.id).modelId() : s.id;
        return HaloModels.entry(model) == null ? null : HaloLook.of(model);
    }

    @Override
    public Shown extractArgument(ItemStack stack) {
        return null; // HaloItemModel says what it is
    }

    @Override
    public void getExtents(Consumer<Vector3fc> to) {
        for (int i = 0; i < 8; i++) {
            to.accept(new Vector3f(i & 1, i >> 1 & 1, i >> 2));
        }
    }

    @Override
    public void submit(Shown s, PoseStack pose, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        HaloLook look = s == null ? null : look(s);
        if (look == null) {
            return;
        }
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        if (s.kind == Kind.BLOCK) {
            pose.translate(-0.5f, -0.5f, -0.5f);
            HaloModelDrawer.show(look, pose, collector, light, look.model.bind);
            pose.popPose();
            return;
        }
        if (s.kind == Kind.CREATURE) {
            HaloActor who = ACTORS.computeIfAbsent(s.id, id -> HaloActor.of(HaloFactions.byId(id).modelId()));
            if (who != null) {
                fit(who.mesh.look(), new Matrix4f().rotateX(0.12f).rotateY((float) Math.PI - 0.1f), s.posed ? 0.98f : 1.0f, pose);
                who.hold(HaloFactions.byId(s.id).weaponId(), false);
                who.draw(pose, collector, light, System.nanoTime() / 1.0e9, 0, 1.0f, "", null);
            }
            pose.popPose();
            return;
        }
        Matrix4f turn = s.kind == Kind.GUN ? s.posed ? new Matrix4f().rotateZ(-0.5f).rotateX(0.18f).rotateY((float) Math.PI * 0.5f - 0.28f)
                : new Matrix4f().rotateY((float) Math.PI * 0.5f) : new Matrix4f().rotateX(s.posed ? 0.42f : 0.0f).rotateY(s.id.equals("oddball") ? 0.35f : (float) Math.PI - 0.65f);
        fit(look, turn, 0.98f, pose);
        HaloModelDrawer.show(look, pose, collector, light, look.model.bind);
        pose.popPose();
    }

    /** Turns something about its middle and makes it as big as fits into one block, seen from the front. */
    private static void fit(HaloLook look, Matrix4f turn, float room, PoseStack pose) {
        float[] b = look.bounds();
        Vector3f low = new Vector3f(1.0e9f), high = new Vector3f(-1.0e9f), p = new Vector3f();
        for (int i = 0; i < 8; i++) {
            turn.transformPosition(p.set(b[(i & 1) * 3], b[(i >> 1 & 1) * 3 + 1], b[(i >> 2) * 3 + 2]));
            low.min(p);
            high.max(p);
        }
        float size = Math.max(high.x - low.x, high.y - low.y), scale = room / Math.max(0.01f, size);
        pose.scale(scale, scale, scale);
        pose.translate(-(low.x + high.x) * 0.5f, -(low.y + high.y) * 0.5f, -(low.z + high.z) * 0.5f);
        pose.mulPose(turn);
    }
}
