package dev.halo3mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModel;
import dev.halo3mc.client.model.HaloModelDrawer;
import dev.halo3mc.client.model.HaloModelFeature;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.client.motion.HaloMachine;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A machine and the machines mounted on it: a tank with its cannon and its machine gun, a dropship with its turrets. */
public final class HaloAssembly {
    /** The hull or one of the turrets on it. */
    public static final class Part {
        public final HaloMachine machine;
        /** The marker on the hull it is mounted at; empty for the hull itself. */
        public final String mount;
        private final String key;
        private final Matrix4f offset = new Matrix4f();
        private HaloLook look;

        private Part(String key, HaloLook look, HaloObject.Worn worn) {
            this.key = key;
            this.look = look;
            mount = worn == null ? "" : worn.parentMarker();
            machine = new HaloMachine(look.model, look.object);
            if (worn != null && !worn.ownMarker().isEmpty()) {
                // It hangs by a marker of its own rather than by its origin.
                machine.update(0.0f);
                machine.place(new Matrix4f());
                if (machine.marker(worn.ownMarker(), offset) == null) {
                    offset.identity();
                }
                offset.invertAffine();
            }
            look.prepare();
        }

        public HaloLook look() {
            return look;
        }

        /**
         * Puts it in a given state of repair.
         *
         * @param key    the same as {@code states}, as short text; empty for whole
         * @param states region to "minor", "medium", "major" or "destroyed"
         */
        public void wear(String key, Map<String, String> states) {
            HaloLook worn = HaloLook.of(this.key, 0, key, states);
            if (worn != null) {
                look = worn;
            }
        }
    }

    public final Part hull;
    /** The hull first, then what it wears. */
    public final List<Part> parts = new ArrayList<>();
    private final Matrix4f spot = new Matrix4f();
    private Map<String, String> broken = Map.of();

    private HaloAssembly(String id, HaloLook look) {
        hull = new Part(id, look, null);
        parts.add(hull);
        HaloModels.Entry entry = HaloModels.entry(id);
        HaloObject.Variant variant = entry.object() == null ? null : entry.object().variant(entry.variant());
        if (variant == null || id.endsWith("@bare")) { // without whatever hangs on it, such as a pod's doors
            return;
        }
        for (HaloObject.Worn worn : variant.worn()) {
            if (worn.object().contains("weapons/turret/")) {
                continue; // a gun on a stand is a thing of its own
            }
            if (id.startsWith("map:") && (worn.object().endsWith(".weapon") || worn.object().endsWith(".equipment"))) {
                continue; // and so is one that lies on a crate
            }
            HaloLook other = HaloLook.of(worn.object());
            if (other != null && look.has(worn.parentMarker())) {
                parts.add(new Part(worn.object(), other, worn));
            }
        }
    }

    /** @return null while the resource packs lack it */
    public static HaloAssembly of(String id) {
        HaloLook look = HaloLook.of(id);
        return look == null ? null : new HaloAssembly(id, look);
    }

    /** The part mounted at a marker of the hull; the hull itself for an empty name; null when there is none. */
    public Part at(String mount) {
        for (Part part : parts) {
            if (part.mount.equals(mount)) {
                return part;
            }
        }
        return null;
    }

    /** Moves every part's own motions on. */
    public void update(float dt) {
        for (Part part : parts) {
            part.machine.update(dt);
        }
    }

    /** Puts the hull at {@code root} and everything else on its mount. */
    public void place(Matrix4f root) {
        hull.machine.place(root);
        mount();
    }

    /** The same with the hull's bones worked out elsewhere. */
    public void place(Matrix4f[] bones) {
        for (int i = 0; i < bones.length; i++) {
            hull.machine.bones[i].set(bones[i]);
        }
        mount();
    }

    /** Every part as it is now, for shots at it. */
    public List<dev.halo3mc.arms.Bodies.Shell> shells() {
        List<dev.halo3mc.arms.Bodies.Shell> out = new ArrayList<>(parts.size());
        for (Part part : parts) {
            var body = part.look.object == null ? null : dev.halo3mc.arms.Arms.get().bodies.get(part.look.object.key);
            if (body != null) {
                HaloMachine machine = part.machine;
                out.add(new dev.halo3mc.arms.Bodies.Shell(part.mount, body, name -> {
                    int bone = machine.skeleton.bone(name);
                    return bone < 0 ? null : machine.bones[bone];
                }));
            }
        }
        return out;
    }

    private void mount() {
        for (Part part : parts) {
            if (part != hull && hull.machine.marker(part.mount, spot) != null) {
                part.machine.place(spot.mul(part.offset));
            }
        }
    }

    /** Hands it over as it stands now, seen from a place, for a scene that is drawn by itself. */
    public void gather(List<HaloModelFeature.Submit> out, Vector3f from) {
        for (Part part : parts) {
            HaloLook look = part.look();
            Matrix4f[] bones = part.machine.bones;
            float[] palette = new float[look.model.nodes.length * 12];
            Matrix4f m = new Matrix4f();
            for (int i = 0; i < look.model.nodes.length; i++) {
                bones[i].mulAffine(look.model.inverseBind[i], m);
                int at = i * 12;
                palette[at] = m.m00();
                palette[at + 1] = m.m10();
                palette[at + 2] = m.m20();
                palette[at + 3] = m.m30() - from.x;
                palette[at + 4] = m.m01();
                palette[at + 5] = m.m11();
                palette[at + 6] = m.m21();
                palette[at + 7] = m.m31() - from.y;
                palette[at + 8] = m.m02();
                palette[at + 9] = m.m12();
                palette[at + 10] = m.m22();
                palette[at + 11] = m.m32() - from.z;
            }
            HaloInputs values = part.machine.values;
            if (look.hasSolid()) {
                out.add(new HaloModelFeature.Submit(look, palette, look.model.nodes.length, 240, 240, 1.0f, values, false));
            }
            if (look.hasClear()) {
                out.add(new HaloModelFeature.Submit(look, palette, look.model.nodes.length, 240, 240, 1.0f, values, true));
            }
        }
    }

    public void draw(PoseStack poseStack, SubmitNodeCollector collector, int light) {
        draw(poseStack, collector, light, part -> true);
    }

    public void draw(PoseStack poseStack, SubmitNodeCollector collector, int light, java.util.function.Predicate<Part> which) {
        for (Part part : parts) {
            if (!which.test(part)) {
                continue;
            }
            HaloModelDrawer.submit(part.look, poseStack, collector, light, part.machine.bones,
                    HaloModelDrawer.Show.PLAIN.withInputs(part.machine.values));
        }
    }

    /** Shows the panels that were bent and torn off, by region and Halo's word for how broken it is. */
    public void wear(Map<String, String> now) {
        if (now == broken) {
            return;
        }
        broken = now;
        String key = now.isEmpty() ? "" : new java.util.TreeMap<>(now).toString();
        for (Part part : parts) {
            part.wear(key, now.isEmpty() ? null : now);
        }
    }
}
