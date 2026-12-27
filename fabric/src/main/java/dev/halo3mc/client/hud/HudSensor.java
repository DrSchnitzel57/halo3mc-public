package dev.halo3mc.client.hud;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Row;
import dev.halo3mc.combat.HaloGear;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;

/** The dots of the motion tracker: whatever moves within reach, and where it last did. */
public final class HudSensor {
    /** Metres it reaches, which is what blocks are. */
    static final float REACH = 25.0f;
    /** Blocks a tick below which nobody is noticed: a crouching walk. */
    static final double STILL = 0.075;
    /** Seconds a dot lingers once its owner stands still. */
    private static final float LINGER = 1.4f;

    private static final class Dot {
        double x;
        double z;
        float seen;
        String colour;
        float size;
    }

    private static final Map<Integer, Dot> DOTS = new HashMap<>();
    private static long looked = Long.MIN_VALUE;
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();
    private static final Matrix3x2f TO = new Matrix3x2f();

    private HudSensor() {
    }

    static void clear() {
        DOTS.clear();
    }

    /**
     * Where something shows on the tracker, forward being up, in shares of its reach.
     *
     * @return right and down; null when it is out of reach
     */
    static float[] place(double dx, double dz, float yaw, double reach) {
        double turn = yaw * Mth.DEG_TO_RAD;
        double ahead = dx * -Math.sin(turn) + dz * Math.cos(turn);
        double right = dx * -Math.cos(turn) + dz * -Math.sin(turn);
        return Math.hypot(ahead, right) > reach ? null : new float[] {(float) (right / reach), (float) (-ahead / reach)};
    }

    /** Whether something this fast shows at all. */
    static boolean moves(double x, double z) {
        return x * x + z * z > STILL * STILL;
    }

    private static String colour(LocalPlayer self, Entity e) {
        if (e == self) {
            return "blip_self";
        }
        if (e instanceof HaloVehicleEntity v) {
            Entity driver = v.crew().at(0) != null ? v.crew().at(0) : v.getFirstPassenger();
            return driver == null ? null : colour(self, driver);
        }
        if (e instanceof HaloScarab) {
            return "blip_enemy";
        }
        if (Hands.hostile(self, e)) {
            return "blip_enemy";
        }
        return e instanceof Player || e instanceof HaloMobEntity ? "blip_friend" : e instanceof Monster ? "blip_enemy" : null;
    }

    private static void look(LocalPlayer self, ClientLevel level, float now) {
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity || e instanceof HaloVehicleEntity || e instanceof HaloScarab) || !e.isAlive() || e.isInvisible()
                    || e != self && (e.getVehicle() instanceof HaloVehicleEntity || self.getVehicle() == e)
                    || Math.abs(e.getY() - self.getY()) > REACH || e.distanceToSqr(self) > REACH * REACH * 1.3) {
                continue;
            }
            Vec3 v = e.getDeltaMovement();
            boolean moving = moves(e.getX() - e.xOld, e.getZ() - e.zOld) || !(e instanceof Player) && moves(v.x, v.z);
            if (e == self && self.getVehicle() != null) {
                moving = true;
            }
            if (!moving || e.isCrouching() && e instanceof Player) {
                continue;
            }
            String colour = colour(self, e);
            if (colour == null) {
                continue;
            }
            Dot d = DOTS.computeIfAbsent(e.getId(), k -> new Dot());
            d.x = e.getX();
            d.z = e.getZ();
            d.seen = now;
            d.colour = colour;
            d.size = e instanceof HaloScarab || e.getBbWidth() > 2.0f || e instanceof HaloVehicleEntity ? 1.8f
                    : e.getBbHeight() < 0.9f ? 0.6f : 1.0f;
        }
    }

    /** A jammer nearby fills it with things that are not there, as many and as far as its own files say. */
    private static void jam(LocalPlayer self, ClientLevel level, float now) {
        Row noise = null;
        for (Entity e : level.entitiesForRendering()) {
            if (e instanceof HaloGear gear && gear.kind().equals("radar_jammer") && gear.down()) {
                Row r = Row.first(Arms.get().body(gear.hullId()), "gear", "moition_tracker_noise");
                noise = r != null && e.distanceTo(self) < r.number("noise_radius") * Arms.BLOCKS ? r : noise;
            }
        }
        for (int i = 0; noise != null && i < noise.number("noise_count"); i++) {
            if (level.getRandom().nextInt(6) != 0) {
                continue;
            }
            double turn = level.getRandom().nextDouble() * Math.PI * 2.0;
            double far = Math.sqrt(level.getRandom().nextDouble()) * REACH;
            Dot d = DOTS.computeIfAbsent(-1000 - i, k -> new Dot());
            d.x = self.getX() + Math.cos(turn) * far;
            d.z = self.getZ() + Math.sin(turn) * far;
            d.seen = now;
            d.colour = "blip_enemy";
            d.size = 1.0f;
        }
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, LocalPlayer self, ClientLevel level, Vec3 at, float yaw, float now) {
        if (level.getGameTime() != looked) {
            looked = level.getGameTime();
            look(self, level, now);
            jam(self, level, now);
        }
        HaloTextures.Entry blips = HaloTextures.get("ui/chud/bitmaps/sensor_blips");
        HudFile file = HudFile.get();
        HudFile.Sheet sheet = file == null ? null : file.sheets.get("ui/chud/bitmaps/sensor_blips");
        if (sheet == null) {
            return;
        }
        float cx = skin.sensorX + canvas.wide * skin.safeX;
        float cy = skin.sensorY - HudFile.HIGH * skin.safeY;
        DOTS.values().removeIf(d -> now - d.seen > LINGER || now < d.seen);
        for (Dot d : DOTS.values()) {
            float[] p = place(d.x - at.x, d.z - at.z, yaw, REACH);
            if (p == null) {
                continue;
            }
            float age = Math.clamp((now - d.seen - 0.05f) / LINGER, 0.0f, 1.0f);
            // It spreads to twice its size as it fades.
            float r = skin.blipRadius * d.size * (1.0f + age);
            float[] s = sheet.sprite(3, 0);
            PAINT.set(HudCanvas.Kind.SENSOR, (1.0f - age) * (1.0f - age), 0xFF000000 | skin.colour(d.colour));
            TO.translation(cx + p[0] * skin.sensorRadius, cy + p[1] * skin.sensorRadius);
            canvas.quad(blips, false, TO, 0.0f, -r, -r, r, r, s[0], s[1], s[0] + s[2], s[1] + s[3], PAINT);
        }
    }
}
