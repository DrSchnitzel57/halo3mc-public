package dev.halo3mc.client;

import net.minecraft.world.phys.Vec3;
import dev.halo3mc.client.fx.FxShots;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.arms.Arms;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.client.model.HaloObject;
import dev.halo3mc.client.motion.HaloBody;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.client.motion.HaloThing;
import dev.halo3mc.client.render3d.Halo3Mesh;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.render3d.Halo3MeshRenderer;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/** One creature or player on screen: a body, what it holds, and the values its armour glows by. */
public final class HaloActor {
    public final HaloBody body;
    public final Halo3Mesh mesh;
    /** Live values of the body and of the held weapon, by Halo's names. */
    public final HaloInputs values = new HaloInputs();
    public final HaloInputs weaponValues = new HaloInputs();
    public Halo3Mesh weapon;
    /** Where each bone of the weapon was drawn last, relative to the creature's feet. */
    public Matrix4f[] weaponBones;
    public final HaloObject object;
    private HaloThing thing;
    private String weaponId = "";
    private final Matrix4f grip = new Matrix4f();
    /** Free for the owner: the last states it saw. */
    String lastAct = "";
    /** Whether his pictures are there, and when somebody first wanted to see him. */
    boolean coloured;
    double seenFirst = Double.NaN;
    int lastShots = -1;
    int lastPing = -1;
    private int lastAmmo = -1;
    private float lastHeat;
    private HaloRide ride;
    private String seatLabel = "";
    /** What he was last told to do aboard. */
    private int told = -1;
    private final Matrix4f seat = new Matrix4f();
    public boolean reloading;
    /** How much of his left hand does something else than hold his gun, 0 to 1. */
    public float waves;
    public boolean swinging;
    /** What is broken off it, as last worked out. */
    Map<String, String> broken = Map.of();
    boolean bare;
    String stateKey = "";
    Map<String, String> states;
    private double firedAt = -10.0;
    private double drawnAt;

    private final String surfaces;
    /** Where the world was for him when he was drawn last. */
    public Vec3 drawnFrom;

    /** The folder of his body, which the shapes of his mouth lie beside; empty for whoever has no face. */
    public final String face;

    private HaloActor(Halo3Mesh mesh, HaloObject object, HaloMotions graph, Arms.Body made, String model) {
        face = model != null && model.contains("/characters/") ? model.substring(0, model.lastIndexOf('/')) : "";
        this.mesh = mesh;
        this.object = object;
        body = new HaloBody(graph, mesh.look().model);
        surfaces = made == null ? "" : made.surfaces;
        float hard = made == null ? 0.0f : made.unit.number("minimum_hard_landing_velocity");
        body.hardLanding = hard > 0.0f ? hard * Arms.BLOCKS : body.hardLanding;
    }

    /** @return null while the resource packs lack the creature or its motions */
    public static HaloActor of(String id) {
        Halo3Mesh mesh = Halo3Mesh.get(Identifier.fromNamespaceAndPath("halo3mc", "model3d/" + id));
        HaloModels.Entry entry = HaloModels.entry(id);
        HaloMotions graph = mesh == null || entry.object() == null ? null : HaloMotions.get(entry.object().animation);
        if (graph != null) {
            mesh.look().prepare();
        }
        return graph == null ? null : new HaloActor(mesh, entry.object(), graph, Arms.get().body(id), entry.modelPath());
    }

    /** Somebody who moves like all of his kind and looks like nobody else, if the files have that look. */
    public static HaloActor of(String guise, String id) {
        Halo3Mesh mesh = guise.isEmpty() ? null : Halo3Mesh.named(guise);
        HaloModels.Entry entry = HaloModels.entry(id);
        HaloMotions graph = mesh == null || entry.object() == null ? null : HaloMotions.get(entry.object().animation);
        if (graph == null) {
            return of(id);
        }
        mesh.look().prepare();
        HaloModels.Entry looks = HaloModels.entry(guise);
        return new HaloActor(mesh, entry.object(), graph, Arms.get().body(id), looks == null ? entry.modelPath() : looks.modelPath());
    }

    /** Puts a weapon in its hands; null or empty for bare hands or claws. */
    public void hold(String id, boolean dual) {
        String wanted = id == null ? "" : id;
        if (!wanted.equals(weaponId)) {
            weaponId = wanted;
            Identifier name = wanted.isEmpty() ? null : Identifier.tryBuild("halo3mc", "model3d/" + wanted);
            weapon = name == null ? null : Halo3Mesh.get(name);
            if (weapon != null) {
                weapon.look().prepare();
            }
            thing = weapon == null ? null : new HaloThing(weapon.look().model, weapon.look().object);
            weaponValues.clear();
            lastAmmo = -1;
        }
        HaloObject held = weapon == null ? null : weapon.look().object;
        body.take(held == null ? "unarmed" : dual ? "dual" : held.heldClass, held == null ? "any" : held.heldName);
    }

    /**
     * Puts it in a seat of a vehicle, or back on its feet.
     *
     * @param vehicle null on foot; else drawing starts from where the vehicle stands
     * @param doing   what he is up to there, or null when that is not known
     * @param scale   how much bigger than life the body is drawn
     * @return whether it sits
     */
    public boolean sit(HaloRide vehicle, int number, HaloCrew.Rider doing, float scale) {
        HaloVehicleSeats.Seat place = vehicle == null ? null : HaloVehicleSeats.seat(vehicle.id, number);
        if (place == null) {
            ride = null;
            seatLabel = "";
            told = -1;
            if (body.seat != null) {
                body.seat = null;
                body.release();
            }
            return false;
        }
        ride = vehicle;
        vehicle.seat(number, seat);
        seat.setTranslation(seat.m30() / scale, seat.m31() / scale, seat.m32() / scale);
        body.seat = seat;
        body.mode = place.label();
        body.push.set(vehicle.push);
        seatLabel = place.label();
        int now = doing == null ? -1 : doing.serial;
        if (now != told) {
            told = now;
            HaloMotions.Motion m = doing == null || doing.act.motion.isEmpty() ? null : body.graph.find(seatLabel, "any", "any", doing.act.motion);
            if (m == null) {
                body.release();
            } else if (doing.act == HaloCrew.Act.ENTER || doing.act == HaloCrew.Act.MELEE) {
                body.release();
                body.act(doing.act.motion);
            } else {
                body.perform(m, doing.act.motion, doing.act == HaloCrew.Act.GRAB ? 0.0f : 0.08f);
            }
        }
        return true;
    }

    /** Its gun just went off. */
    public void fired() {
        firedAt = drawnAt;
    }

    /** Whether the gun went off since the last look: a round is gone or it got hotter. */
    public boolean shotSince(int ammo, float heat) {
        boolean shot = lastAmmo >= 0 && (ammo < lastAmmo && lastAmmo - ammo <= 3 || heat > lastHeat + 0.005f);
        lastAmmo = ammo;
        lastHeat = heat;
        return shot;
    }

    /** Where his gun was when he let go of it, in the world but seen from where he stood; see {@link #drawnFrom}. */
    public Matrix4f letGo;

    /** Lets go of what he holds. */
    public void lets() {
        if (weapon != null && weaponBones != null) {
            float s = size;
            letGo = new Matrix4f().translation(0.0f, lifted * s, 0.0f).scale(s).mulAffine(grip);
        }
        hold(null, false);
    }

    /** How big he was drawn, and how far above his feet. */
    float size = 1.0f;
    float lifted;

    /** The kit's table of what his skin does when it meets something. */
    public String surfaces() {
        return surfaces;
    }

    public String weaponId() {
        return weaponId;
    }

    /**
     * Poses and draws everything. The pose stack stands at the creature's feet and is not turned.
     *
     * @param seed the creature's own number, for its shade of paint
     * @param fade 0 invisible, 1 solid
     */
    public void draw(PoseStack poseStack, SubmitNodeCollector collector, int light, double now, int seed, float fade,
                     String stateKey, Map<String, String> states) {
        body.update(now);
        drawPosed(poseStack, collector, light, now, seed, fade, stateKey, states);
    }

    /** The team whose colours what he carries has, less than 0 for its own. */
    public int burden = -1;

    private static final Map<Integer, Map<String, String>> PAINTS = new java.util.concurrent.ConcurrentHashMap<>();

    /** The colours of a team as one of the states a body can be in; null for none. */
    public static Map<String, String> paint(int team) {
        return team < 0 ? null : PAINTS.computeIfAbsent(team, t -> Map.of(dev.halo3mc.entity.HaloMobEntity.PAINT, Integer.toString(t)));
    }

    public static String painted(int team) {
        return team < 0 ? "" : "paint" + team;
    }

    /** The same in the pose somebody else has given him. */
    void drawPosed(PoseStack poseStack, SubmitNodeCollector collector, int light, double now, int seed, float fade,
                   String stateKey, Map<String, String> states) {
        drawnAt = now;
        float since = (float) (now - firedAt);
        weaponValues.set("illumination", Math.clamp(1.0f - since / 0.12f, 0.0f, 1.0f)).set("primary_barrel_firing", since < 0.15f ? 1.0f : 0.0f)
                .set("primary_barrel_firing_single", since < 0.15f ? 1.0f : 0.0f)
                .set("primary_ejection_port", Math.clamp(1.0f - since / 0.1f, 0.0f, 1.0f));
        boolean bend = body.laid;
        body.laid = false;
        if (ride != null && bend) {
            ride.hold(body);
        }
        weaponBones = null;
        if (thing != null && body.marker(object.rightHand, grip) != null) {
            weaponBones = thing.place(grip, weaponValues);
            if (bend) {
                body.hold(weapon.look().model, weaponBones, body.reaching() * (1.0f - waves));
            }
        }
        Halo3MeshRenderer.as(seed, values, stateKey, states, () ->
                Halo3MeshRenderer.renderPosed(mesh, poseStack, collector, light, body.bones, fade));
        if (weaponBones != null) {
            Halo3MeshRenderer.as(seed, weaponValues, painted(burden), paint(burden), () ->
                    Halo3MeshRenderer.renderPosed(weapon, poseStack, collector, light, weaponBones, fade));
        }
    }

    /** Above this a creature runs rather than walks, blocks a second. */
    private static final double WALKS = 4.2;

    private void touch(int what, double x, double y, double z) {
        if (!surfaces.isEmpty()) {
            FxShots.touch(surfaces, what, FxShots.under(new Vec3(x, y, z)), new FxImpact(new Vec3(x, y + 0.02, z), new Vec3(0.0, 1.0, 0.0),
                    new Vec3(body.vx, 0.0, body.vz), 1.0f, 1.0f));
        }
    }

    /** Plays this picture's footfalls, cries and blows where they are made. */
    public void sound(int entityId, double x, double y, double z, float strength) {
        for (HaloBody.Moment m : body.moments()) {
            if (m.sound() != null) {
                HaloSound.play(m.sound().path(), HaloSound.at(x, y, z), strength, false, entityId);
            } else if (m.touch() >= 0) {
                touch(m.touch(), x, y, z);
            } else if (m.mark() == HaloMotions.Mark.LEFT_FOOT || m.mark() == HaloMotions.Mark.RIGHT_FOOT) {
                double speed = Math.hypot(body.vx, body.vz);
                if (body.ground && body.seat == null && !body.mode.equals("crouch")) {
                    double side = (m.mark() == HaloMotions.Mark.LEFT_FOOT ? 0.16 : -0.16);
                    double turn = Math.toRadians(body.facing);
                    touch(speed > WALKS ? Touches.RUN : speed > 0.4 ? Touches.WALK : Touches.SHUFFLE,
                            x + Math.cos(turn) * side, y, z + Math.sin(turn) * side);
                }
            }
        }
    }
}
