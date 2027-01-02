package dev.halo3mc.arms;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms.Body;
import dev.halo3mc.arms.Arms.Material;
import dev.halo3mc.arms.Arms.Skin;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.motion.HaloBones;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import dev.halo3mc.physics.hull.HullCarrier;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** What everything alive or driven is made of, and where on it a shot lands. */
public final class Bodies {
    /** Where a body's bones are; the game that draws it knows better than the one that only thinks. */
    public interface Poser {
        /**
         * Null when it cannot say.
         *
         * @param origin receives the point the bones are placed around
         */
        Function<String, Matrix4fc> bones(Entity entity, Body body, double[] origin);

        /** The same for a machine and the guns on it; null when it cannot say. */
        default List<Shell> shells(Entity entity, double[] origin) {
            return null;
        }
    }

    /**
     * One body of several that make up a machine.
     *
     * @param mount the marker it is mounted at; empty for the hull
     */
    public record Shell(String mount, Body body, Function<String, Matrix4fc> bones) {
    }

    /** Something people stand on, ride in and shoot to pieces: a hull with guns on it. */
    public interface Framed extends Wounded {
        /** Its frame as it is this moment, or null while its files are not there. */
        Frame frame(double[] origin);

        /** How far from where it stands anything of it may be, in any pose; less than 0 while nobody knows. Costs nothing, unlike the frame. */
        default float reaches() {
            return -1.0f;
        }

        /** Whether what is mounted at a marker is still there. */
        default boolean wears(String mount) {
            return !regionState(MOUNTED + mount).equals("gone");
        }
    }

    private static final Poser STANDING = Bodies::standing;
    private static volatile Poser drawn;

    private Bodies() {
    }

    /** How the client poses what it draws. */
    public static void setDrawn(Poser poser) {
        drawn = poser;
    }

    /** The game's id for what something is, or null for anything not of Halo's making. */
    public static String id(Entity e) {
        if (e instanceof HaloMobEntity mob) {
            return mob.faction().modelId();
        }
        if (e instanceof HaloScarab) {
            return "scarab";
        }
        if (e instanceof HaloVehicleEntity vehicle) {
            return vehicle.vehicleId();
        }
        if (e instanceof HullCarrier carrier) {
            return carrier.hullId();
        }
        if (e instanceof Player p && HaloSpartanMode.isOn(p)) {
            return HaloSpartanMode.isElite(p) ? "player_elite" : "player_spartan";
        }
        return null;
    }

    /** Its body, or null for Minecraft's own creatures. */
    public static Body of(Entity e) {
        String id = id(e);
        return id == null ? null : Arms.get().body(id);
    }

    /** Whether it is far too big for the rules made for creatures. */
    public static boolean huge(Entity e) {
        return e instanceof HaloScarab;
    }

    /** Marks a skin as belonging to something mounted on a machine: {@code @marker/skin}. */
    public static final char MOUNTED = '@';

    /** The marker of what a skin belongs to; empty for the machine itself. */
    public static String mount(String skin) {
        return skin.isEmpty() || skin.charAt(0) != MOUNTED ? "" : skin.substring(1, skin.indexOf('/'));
    }

    /** What Minecraft's own creatures are made of. */
    private static Skin plain(Entity e, boolean head) {
        String name;
        if (e instanceof LivingEntity) {
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            name = id.contains("skeleton") || id.equals("wither") || id.equals("bogged") || id.equals("stray") ? "tough_organic_bone"
                    : id.contains("golem") ? id.startsWith("snow") ? "soft_terrain_snow" : "hard_metal_thick"
                    : id.contains("slime") || id.contains("magma") || id.contains("sulfur") ? "soft_floodflesh"
                    : id.equals("shulker") ? "hard_terrain_stone"
                    : id.equals("enderman") || id.equals("endermite") || id.equals("ender_dragon") ? "soft_organic_flesh_elite"
                    : "soft_organic_flesh_human";
        } else {
            name = "tough_organic_wood";
        }
        return new Skin(head ? "head" : "body", Arms.get().material(name), head ? 1 : 0);
    }

    /** What a named part of something is made of. */
    public static Skin skin(Entity e, String part) {
        Body body = of(e);
        String mount = mount(part);
        if (body != null && !mount.isEmpty()) {
            Body other = Frame.mounted(id(e), mount);
            return new Skin(part, other == null ? body.whole : other.skin(part.substring(mount.length() + 2)).material(), body.wholeSection);
        }
        return body == null ? plain(e, part.equals("head")) : body.skin(part);
    }

    /** What a blast finds of it. */
    public static Skin whole(Entity e) {
        Body body = of(e);
        return body == null ? plain(e, false) : new Skin("", body.whole, body.wholeSection);
    }

    public static float facing(Entity e, float partial) {
        return e instanceof LivingEntity living ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot) : e.getViewYRot(partial);
    }

    /** Whether shots can strike it at all. */
    public static boolean strikes(Entity e) {
        if (e instanceof HullCarrier) {
            return !e.isRemoved() && !e.isSpectator(); // Minecraft may not pick it, but there it stands
        }
        return e.isAlive() && e.isPickable() && !e.isSpectator() && (e instanceof LivingEntity || e.isAttackable());
    }

    /**
     * The first of these that a line meets.
     *
     * @param width how much wider than a point the shot is
     */
    public static Flight.Contact first(Level level, List<Entity> near, Vec3 from, Vec3 to, float width, Predicate<Entity> which) {
        Flight.Contact best = null;
        Hulls hulls = Hulls.of(level);
        for (Entity e : near) {
            if (!which.test(e) || hulls != null && hulls.bodyOf(e) != null) {
                continue;
            }
            best = nearer(best, meet(e, from, to, width));
        }
        if (hulls != null) {
            // These are far bigger than the boxes Minecraft looks them up by.
            for (Entity e : hulls.carriers()) {
                if (!far(e, from, to, width) && which.test(e)) {
                    best = nearer(best, meet(e, from, to, width));
                }
            }
        }
        return best;
    }

    /** Whether a line cannot come near something, whatever pose it is in: a base has hundreds of things in it, and there are many shots. */
    private static boolean far(Entity e, Vec3 from, Vec3 to, float width) {
        float reach = e instanceof Framed f ? f.reaches() : -1.0f;
        if (reach < 0.0f) {
            return false;
        }
        double wx = to.x - from.x, wy = to.y - from.y, wz = to.z - from.z, x = e.getX() - from.x, y = e.getY() - from.y, z = e.getZ() - from.z;
        double length = wx * wx + wy * wy + wz * wz, along = length < 1e-12 ? 0.0 : Math.clamp((x * wx + y * wy + z * wz) / length, 0.0, 1.0);
        x -= wx * along;
        y -= wy * along;
        z -= wz * along;
        reach += width;
        return x * x + y * y + z * z > reach * reach;
    }

    private static Flight.Contact nearer(Flight.Contact a, Flight.Contact b) {
        return b != null && (a == null || b.share() < a.share()) ? b : a;
    }

    /** Where a line enters one body, or null. */
    public static Flight.Contact meet(Entity e, Vec3 from, Vec3 to, float width) {
        if (e instanceof HullCarrier) {
            return plates(e, from, to, width);
        }
        AABB box = e.getBoundingBox();
        Body body = of(e);
        Solid solid = body == null ? null : Solid.get(body.solid);
        if (solid == null) {
            return box(e, box.inflate(width + 0.05), from, to);
        }
        double wide = Math.max(1.2, box.getXsize());
        AABB around = box.inflate(wide, wide * 0.6, wide);
        if (!around.contains(from) && around.clip(from, to).isEmpty()) {
            return null;
        }
        double[] origin = new double[3];
        Poser poser = e.level().isClientSide() && drawn != null ? drawn : STANDING;
        Function<String, Matrix4fc> bones = poser.bones(e, body, origin);
        if (bones == null && poser != STANDING) {
            bones = STANDING.bones(e, body, origin);
        }
        if (bones == null) {
            return box(e, box.inflate(width + 0.05), from, to);
        }
        String variant = Arms.get().variant(id(e));
        Vector3f start = new Vector3f((float) (from.x - origin[0]), (float) (from.y - origin[1]), (float) (from.z - origin[2]));
        Vector3f along = new Vector3f((float) (to.x - from.x), (float) (to.y - from.y), (float) (to.z - from.z));
        Solid.Meeting m = solid.meet(start, along, width, region -> body.permutation(variant, region, state(e, region)), bones);
        if (m == null) {
            return null;
        }
        Skin skin = body.skin(m.skin());
        return new Flight.Contact(m.share(), from.lerp(to, m.share()), new Vec3(m.normal().x, m.normal().y, m.normal().z),
                shielded(e, body, skin) ? body.shieldMaterial : skin.material(), e, m.skin(), m.region(), null, false);
    }

    /** Where a line enters a machine: by the very faces Halo's own shots strike. */
    private static Flight.Contact plates(Entity e, Vec3 from, Vec3 to, float width) {
        Hulls hulls = Hulls.of(e.level());
        if (!(e instanceof Framed machine)) {
            return plate(hulls, e, from, to);
        }
        double[] origin = new double[3];
        List<Shell> shells = null;
        float reach = 0.0f;
        Frame frame = machine.frame(origin);
        if (frame != null) {
            reach = frame.reach;
            double length = to.distanceToSqr(from);
            Vec3 middle = new Vec3(origin[0], origin[1], origin[2]);
            double along = length < 1e-12 ? 0.0 : Math.clamp(middle.subtract(from).dot(to.subtract(from)) / length, 0.0, 1.0);
            if (from.lerp(to, along).distanceToSqr(middle) > (reach + width) * (reach + width)) {
                return null;
            }
            if (e.level().isClientSide() && drawn != null) {
                shells = drawn.shells(e, origin);
            }
            if (shells == null) {
                shells = frame.pieces.stream().map(p -> new Shell(p.mount, p.body, p::bone)).toList();
            }
        }
        if (shells == null || shells.isEmpty()) {
            return plate(hulls, e, from, to);
        }
        Vector3f start = new Vector3f((float) (from.x - origin[0]), (float) (from.y - origin[1]), (float) (from.z - origin[2]));
        Vector3f way = new Vector3f((float) (to.x - from.x), (float) (to.y - from.y), (float) (to.z - from.z));
        Flight.Contact best = null;
        boolean any = false;
        for (Shell s : shells) {
            Solid solid = s.body() == null ? null : Solid.get(s.body().solid);
            if (solid == null || !machine.wears(s.mount())) {
                continue;
            }
            any |= s.mount().isEmpty();
            String variant = s.mount().isEmpty() ? Arms.get().variant(id(e)) : "default";
            String prefix = s.mount().isEmpty() ? "" : MOUNTED + s.mount() + "/";
            // Something so small and quick that weaves about one's feet is hit by whatever comes close.
            float wide = e instanceof dev.halo3mc.entity.HaloMobEntity one && one.faction() == dev.halo3mc.entity.HaloFactions.FLOOD_INFECTION ? width + 0.14f : width;
            Solid.Meeting m = solid.meet(start, way, wide, region -> s.body().permutation(variant, region,
                    machine.regionState(prefix + region)), s.bones());
            if (m == null && e instanceof dev.halo3mc.combat.HaloGear gear && gear.hollow()) {
                // From inside only its far wall is there, and that seen from behind.
                Solid.Meeting back = solid.meet(new Vector3f(start).add(way), new Vector3f(way).negate(), width,
                        region -> s.body().permutation(variant, region, "whole"), s.bones());
                m = back == null ? null : new Solid.Meeting(1.0f - back.share(), back.normal().negate(), back.skin(), back.bone(), back.region());
            }
            if (m != null && (best == null || m.share() < best.share())) {
                best = new Flight.Contact(m.share(), from.lerp(to, m.share()), new Vec3(m.normal().x, m.normal().y, m.normal().z),
                        s.body().skin(m.skin()).material(), e, prefix + m.skin(), prefix + m.region(), null, false);
            }
        }
        return any ? best : nearer(best, plate(hulls, e, from, to));
    }

    /** The same by the shapes people stand on, for want of anything better. */
    private static Flight.Contact plate(Hulls hulls, Entity e, Vec3 from, Vec3 to) {
        if (hulls == null || hulls.bodyOf(e) == null) {
            return box(e, e.getBoundingBox(), from, to);
        }
        var hit = hulls.world().hit(from.x, from.y, from.z, to.x - from.x, to.y - from.y, to.z - from.z, b -> b.owner() == e);
        return hit == null ? null : new Flight.Contact(hit.at(), from.lerp(to, hit.at()), new Vec3(hit.nx(), hit.ny(), hit.nz()),
                skin(e, hit.part().material()).material(), e, hit.part().material(), hit.part().region(), null, false);
    }

    private static Flight.Contact box(Entity e, AABB box, Vec3 from, Vec3 to) {
        Vec3 at = box.contains(from) ? from : box.clip(from, to).orElse(null);
        if (at == null) {
            return null;
        }
        Vec3 middle = box.getCenter();
        Vec3 out = new Vec3(at.x - middle.x, 0.0, at.z - middle.z);
        Vec3 normal = out.lengthSqr() < 1e-6 ? from.subtract(to).normalize() : out.normalize();
        double length = to.distanceTo(from);
        boolean head = e instanceof LivingEntity living && !(e instanceof ArmorStand)
                && at.y > e.getY() + living.getEyeHeight() - 0.28 && living.getEyeHeight() > 0.6;
        Skin skin = plain(e, head);
        Body body = of(e);
        Material material = body == null ? skin.material() : shielded(e, body, null) ? body.shieldMaterial : body.whole;
        return new Flight.Contact(length < 1e-9 ? 0.0 : at.distanceTo(from) / length, at, normal, material, e,
                head ? "head" : "body", "", null, false);
    }

    /** Whether a hit there meets an energy shield first. */
    public static boolean shielded(Entity e, Body body, Skin skin) {
        if (skin != null) {
            Arms.Section s = body.section(skin.section());
            if (s != null && s.flags.contains("ignores_shields")) {
                return false;
            }
        }
        return e instanceof Wounded w && w.shieldLeft() > 0.0f || e instanceof Player p && shields(p);
    }

    private static boolean shields(Player p) {
        return p.level().isClientSide() ? dev.halo3mc.HaloSpartanMode.isOn(p) : dev.halo3mc.HaloShields.raw(p.getUUID()) > 0.0f;
    }

    private static String state(Entity e, String region) {
        return e instanceof Wounded w ? w.regionState(region) : "whole";
    }

    /** A creature whose parts break one by one. */
    public interface Wounded {
        /** Halo's name for how broken a region of it is: whole, minor, medium, major, destroyed. */
        String regionState(String region);

        /** Halo points left in its shield. */
        float shieldLeft();
    }

    // ------------------------------------------------------------------ standing still

    private record Stance(String graph, String model, String mode, String held) {
    }

    private record Bones(HaloSkeleton skeleton, Matrix4f[] at) {
    }

    private static final Map<Stance, Bones> STANCES = new ConcurrentHashMap<>();
    private static final Bones NOWHERE = new Bones(null, null);

    /** Close enough for whoever does not draw it: ready to fight, turned the right way. */
    private static Function<String, Matrix4fc> standing(Entity e, Body body, double[] origin) {
        if (e.isPassenger() || body.graph.isEmpty()) {
            return null;
        }
        String held = "unarmed";
        if (e instanceof HaloMobEntity mob) {
            Arms.Weapon w = mob.weaponId().isEmpty() ? null : Arms.get().weapon(HaloWeaponItem.kitId(mob.weaponId()));
            held = w == null ? held : w.held;
        } else if (e instanceof LivingEntity living && living.getMainHandItem().getItem() instanceof HaloWeaponItem item) {
            Arms.Weapon w = Arms.get().weapon(item.weaponId());
            held = w == null ? held : w.held;
        }
        Bones bones = STANCES.computeIfAbsent(new Stance(body.graph, body.model, e.isCrouching() ? "crouch" : "combat", held),
                Bodies::pose);
        if (bones == NOWHERE) {
            return null;
        }
        origin[0] = e.getX();
        origin[1] = e.getY();
        origin[2] = e.getZ();
        float scale = e instanceof LivingEntity living ? living.getScale() : 1.0f;
        Matrix4f root = new Matrix4f().translation(0.0f, body.raised * scale, 0.0f).rotateY((float) Math.toRadians(180.0 - facing(e, 1.0f))).scale(scale);
        return name -> {
            int i = bones.skeleton.bone(name);
            return i < 0 ? null : root.mulAffine(bones.at[i], new Matrix4f());
        };
    }

    private static Bones pose(Stance s) {
        HaloMotions graph = HaloMotions.get(s.graph);
        HaloBones model = HaloBones.get(s.model);
        if (graph == null || model == null) {
            return NOWHERE;
        }
        HaloSkeleton skeleton = HaloSkeleton.of(graph, model);
        HaloPose pose = new HaloPose(skeleton);
        HaloMotions.Motion idle = null;
        for (String mode : new String[] {s.mode, "combat", "any"}) {
            for (String held : new String[] {s.held, "rifle", "unarmed", "any"}) {
                idle = idle == null ? graph.find(mode, held, "any", "idle") : idle;
            }
        }
        if (idle != null) {
            pose.play(idle, 0.0f);
        } else {
            pose.rest();
        }
        Matrix4f[] at = HaloPose.matrices(skeleton.size());
        pose.place(new Matrix4f(), at);
        return new Bones(skeleton, at);
    }

    public static void clear() {
        STANCES.clear();
        Frame.clear();
    }

    // ------------------------------------------------------------------ places on a body

    /** A place on something, in its own terms, so that it can be found again once that has moved. */
    public static Vec3 hold(Entity on, Vec3 world) {
        HullWorld.Body hull = hull(on);
        if (hull != null) {
            Vector3d v = hull.pose.toLocal(new Vector3d(world.x, world.y, world.z));
            return new Vec3(v.x, v.y, v.z);
        }
        return world.subtract(on.position()).yRot((float) Math.toRadians(facing(on, 1.0f)));
    }

    public static Vec3 held(Entity on, Vec3 kept, float partial) {
        HullWorld.Body hull = hull(on);
        if (hull != null) {
            Vector3d v = hull.pose.toWorld(new Vector3d(kept.x, kept.y, kept.z));
            return new Vec3(v.x, v.y, v.z);
        }
        return on.getPosition(partial).add(kept.yRot((float) -Math.toRadians(facing(on, partial))));
    }

    private static HullWorld.Body hull(Entity on) {
        Hulls hulls = on instanceof HullCarrier ? Hulls.of(on.level()) : null;
        return hulls == null ? null : hulls.bodyOf(on);
    }

    /** The point shots at it should go for, above its feet. */
    public static float middle(Entity e) {
        return e.getBbHeight() * (e instanceof LivingEntity ? 0.62f : 0.5f);
    }
}
