package dev.halo3mc.arms;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Halo 3's guns, shots, blows and bodies as its own files describe them ({@code arms.json}, written by
 * {@code converter/h3ek/armory.py}). Lengths and speeds here are in blocks, damage in Halo's vitality.
 */
public final class Arms {
    /** Blocks in one of Halo's world units. */
    public static final float BLOCKS = 3.048f;
    /** Halo's gravity, in blocks a second squared. */
    public static final float GRAVITY = 4.17f * BLOCKS;
    /** Minecraft health in one point of Halo vitality. */
    public static final float HEALTH = 20.0f / 45.0f;

    // ------------------------------------------------------------------ guns

    /** What one pull of the trigger does. */
    public enum Pull {
        /** Fires for as long as it is held. */
        SPEW,
        /** Fires once a pull; barrels that keep their fire bit go on while it is held. */
        LATCH,
        /** Fires at once, and charges the second barrel when held on. */
        LATCH_AUTOFIRE,
        /** Fires when a full charge is let go or runs out. */
        CHARGE,
        /** Fires the first barrel while the second charges. */
        SPEW_CHARGE;

        static Pull of(String name) {
            return switch (name) {
                case "latch", "latch_zoom", "latch_rocketlauncher" -> LATCH;
                case "latch_autofire" -> LATCH_AUTOFIRE;
                case "charge", "sword_charge" -> CHARGE;
                case "spew_charge" -> SPEW_CHARGE;
                default -> SPEW;
            };
        }
    }

    public static final class Trigger {
        public final Pull pull;
        public final int first;
        public final int second;
        /** Held for longer than this, a quick shot becomes a charge. */
        public final float autofire;
        public final float chargeSeconds;
        /** How long a full charge is held before it goes off by itself; 0 for as long as you like. */
        public final float chargedSeconds;
        /** Battery a held charge eats each second. */
        public final float chargedDrain;
        public final String overcharged;
        public final String chargingEffect;
        public final String chargingShake;
        public final float lockSeconds;
        public final float lockGrace;

        Trigger(Row r) {
            pull = Pull.of(r.text("behavior"));
            first = Math.max(0, r.whole("primary_barrel"));
            second = r.whole("secondary_barrel");
            autofire = r.in("autofire").number("autofire_time");
            Row c = r.in("charging");
            chargeSeconds = c.number("charging_time");
            chargedSeconds = c.number("charged_time");
            chargedDrain = c.number("charged_drain_rate");
            overcharged = c.text("overcharged_action");
            chargingEffect = c.path("charging_effect");
            chargingShake = c.path("charging_continuous_damage_response");
            lockSeconds = r.number("lock_on_hold_time");
            lockGrace = r.number("lock_on_grace_time");
        }
    }

    /** How a barrel strays: from the first angle to the second the longer it fires. */
    public record Stray(float least, float low, float high, float up, float down) {
        static Stray of(Row error, float least, float low, float high) {
            return new Stray(least, low, high, error.number("acceleration_time"), error.number("deceleration_time"));
        }

        public float angle(float worked) {
            return low + (high - low) * worked;
        }
    }

    public static final class Barrel {
        public final Set<String> flags;
        /** Shots a second when it starts and once it has spun up. */
        public final float rateLow;
        public final float rateHigh;
        public final float spinUp;
        public final float spinDown;
        public final int shotsLow;
        public final int shotsHigh;
        public final float recovery;
        /** Share of the recovery in which a new pull is remembered. */
        public final float softRecovery;
        public final int magazine;
        public final int roundsPerShot;
        public final int projectiles;
        public final String round;
        public final Stray stray;
        public final Stray strayInPairs;
        /** Damage of a shot when a gun is in each hand. */
        public final float pairDamage;
        public final float heat;
        public final float battery;
        public final int tracers;
        /** Where shots leave from, seen from the eye: forward, left, up. */
        public final float[][] offsets;
        /** Halo's marker shots leave from when it is not the usual muzzle. */
        public final String marker;
        /** The glow of the barrel after a shot fades in this time; feeds {@code illumination}. */
        public final float glowSeconds;
        /** The slide or pump is back in place after this long. */
        public final float ejectSeconds;
        /** Radians the view kicks: sideways and up. */
        public final float kickLow;
        public final float kickHigh;
        public final List<Firing> firings;
        public final String loudness;

        Barrel(Row r) {
            flags = r.flags("flags");
            Row f = r.in("firing");
            rateLow = f.pair("rounds_per_second", 0);
            rateHigh = Math.max(rateLow, f.pair("rounds_per_second", 1));
            spinUp = f.number("acceleration_time");
            spinDown = f.number("deceleration_time");
            shotsLow = (int) f.pair("shots_per_fire", 0);
            shotsHigh = Math.max(shotsLow, (int) f.pair("shots_per_fire", 1));
            recovery = f.number("fire_recovery_time");
            softRecovery = f.number("soft_recovery_fraction");
            magazine = r.whole("magazine");
            roundsPerShot = r.whole("rounds_per_shot");
            projectiles = Math.max(1, r.whole("projectiles_per_shot"));
            round = r.path("projectile");
            stray = Stray.of(r.in("firing_error"), r.number("minimum_error"), r.pair("error_angle", 0), r.pair("error_angle", 1));
            Row pair = r.in("dual_weapon_error");
            strayInPairs = pair.has("error_angle")
                    ? Stray.of(pair, pair.number("minimum_error"), pair.pair("error_angle", 0), pair.pair("error_angle", 1)) : stray;
            pairDamage = pair.number("dual_wield_damage_scale", 1.0f);
            heat = r.number("heat_generated_per_round");
            battery = r.number("age_generated_per_round");
            tracers = r.whole("rounds_between_tracers");
            var at = r.rows("first_person_offset");
            offsets = new float[at.size()][];
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = new float[] {at.get(i).pair("first_person_offset", 0) * BLOCKS,
                        at.get(i).pair("first_person_offset", 1) * BLOCKS, at.get(i).pair("first_person_offset", 2) * BLOCKS};
            }
            marker = r.text("optional_barrel_marker_name");
            glowSeconds = r.number("illumination_recovery_time");
            ejectSeconds = r.number("ejection_port_recovery_time");
            kickLow = r.pair("angle_change_per_shot", 0);
            kickHigh = r.pair("angle_change_per_shot", 1);
            firings = r.rows("firing_effects", Firing::new);
            loudness = r.text("firing_noise");
        }

        /** Whether holding the trigger lets it fire again once it has recovered. */
        public boolean goesOn() {
            return flags.contains("don_t_clear_fire_bit_after_recovering");
        }

        /** Seconds between two shots at this share of its full speed; 0 when only its recovery counts. */
        public float gap(float spin) {
            float rate = rateLow + (rateHigh - rateLow) * spin;
            return rate <= 0.0f ? 0.0f : 1.0f / rate;
        }
    }

    /** What a shot of a barrel looks and feels like; some change with how many have been fired in a row. */
    public static final class Firing {
        public final int from;
        public final int to;
        public final String effect;
        public final String misfire;
        public final String empty;
        public final String emptyKind;
        public final String shake;

        Firing(Row r) {
            from = r.whole("shot_count_lower_bound");
            to = r.whole("shot_count_upper_bound");
            effect = r.path("firing_effect");
            misfire = r.path("misfire_effect");
            empty = r.path("empty_effect");
            emptyKind = r.text("empty_effect").endsWith(".sound") ? "sound" : "effect";
            shake = r.path("firing_damage");
        }
    }

    public static final class Magazine {
        public final int loaded;
        /** Rounds carried on top of those in the gun. */
        public final int spareAtFirst;
        public final int spare;
        public final int reloaded;
        /** Seconds until the new rounds are in, or 0 when the hands decide. */
        public final float reloadSeconds;
        /** Whether rounds go in one at a time. */
        public final boolean single;

        Magazine(Row r) {
            loaded = r.whole("rounds_loaded_maximum");
            spareAtFirst = Math.max(0, r.whole("rounds_total_initial") - loaded);
            spare = r.whole("rounds_total_maximum");
            reloaded = Math.max(1, r.whole("rounds_reloaded"));
            reloadSeconds = r.number("reload_time");
            single = r.flags("flags").contains("every_round_must_be_chambered");
        }
    }

    /** How far off a target may be and still draw shots or slow the aim: angle in radians, reach in blocks. */
    public record Help(float angle, float reach, float falloff) {
    }

    /** One swing: what it does to whom it hits, and what the swinger feels. */
    public record Swing(String hurt, String feel) {
        static Swing of(Row r, String name) {
            return new Swing(r.path(name + "_damage"), r.path(name + "_response"));
        }

        public boolean any() {
            return !hurt.isEmpty();
        }
    }

    public static final class Weapon {
        public final String path;
        public final Set<String> flags;
        /** How it is held: rifle, pistol, missile, hammer, ... */
        public final String held;
        public final String name;
        public final float cooledAt;
        public final float overheatsAt;
        public final float heatLoss;
        public final float overheatedLoss;
        public final String overheated;
        public final String overheatedShake;
        public final float readySeconds;
        /** How much of somebody under active camouflage a shot shows. */
        public final float shows;
        public final int zooms;
        public final float zoomLow;
        public final float zoomHigh;
        public final float zoomSeconds;
        public final Help shotHelp;
        public final Help aimHelp;
        public final boolean helpOnlyZoomed;
        /** What it locks on to: "", human or plasma. */
        public final String tracks;
        public final List<Trigger> triggers;
        public final List<Barrel> barrels;
        public final List<Magazine> magazines;
        public final float swingAngle;
        public final float swingReach;
        public final Swing[] swings;
        public final Swing lunge;
        public final Swing emptySwing;
        public final Swing clang;
        public final float batteryPerSwing;
        public final String surfaces;
        public final float slowsForward;
        public final float slowsSideways;
        public final String kind;
        /** How much anybody fears whoever holds it. */
        public final float scary;
        public final Row row;

        Weapon(String path, Row r) {
            this.path = path;
            row = r;
            flags = r.flags("flags");
            held = r.text("weapon_class");
            name = r.text("weapon_name");
            kind = r.text("weapon_type");
            scary = r.number("ai_scariness");
            cooledAt = r.number("heat_recovery_threshold");
            overheatsAt = r.number("overheated_threshold");
            heatLoss = r.number("heat_loss_per_second");
            overheatedLoss = r.number("overheated_heat_loss_per_second", heatLoss);
            overheated = r.path("overheated");
            overheatedShake = r.path("overheated_damage_effect");
            readySeconds = r.number("ready_time");
            shows = r.number("active_camo_ding");
            zooms = r.whole("magnification_levels");
            zoomLow = r.pair("magnification_range", 0);
            zoomHigh = r.pair("magnification_range", 1);
            zoomSeconds = r.number("weapon_zoom_time");
            Row a = r.in("weapon_aim_assist");
            shotHelp = new Help(a.number("autoaim_angle"), a.number("autoaim_range") * BLOCKS, a.number("autoaim_falloff_range") * BLOCKS);
            aimHelp = new Help(a.number("magnetism_angle"), a.number("magnetism_range") * BLOCKS, a.number("magnetism_falloff_range") * BLOCKS);
            helpOnlyZoomed = r.flags("secondary_flags").contains("magnitizes_only_when_zoomed");
            String tracking = r.in("tracking").text("tracking_type");
            tracks = tracking.startsWith("no") ? "" : tracking.replace("_tracking", "");
            triggers = r.rows("new_triggers", Trigger::new);
            barrels = r.rows("barrels", Barrel::new);
            magazines = r.rows("magazines", Magazine::new);
            Row m = r.in("melee_damage_parameters");
            swingAngle = m.pair("damage_pyramid_angles", 0);
            swingReach = m.number("damage_pyramid_depth") * BLOCKS;
            Swing one = Swing.of(m, "1st_hit_melee");
            Swing two = Swing.of(m, "2nd_hit_melee");
            Swing three = Swing.of(m, "3rd_hit_melee");
            swings = new Swing[] {one, two.any() ? two : one, three.any() ? three : two.any() ? two : one};
            lunge = Swing.of(m, "lunge_melee");
            emptySwing = Swing.of(m, "empty_melee");
            clang = Swing.of(m, "clang_melee");
            batteryPerSwing = r.number("external_aging_amount");
            surfaces = r.text("surfaces");
            slowsForward = r.number("forward_movement_penalty");
            slowsSideways = r.number("sideways_movement_penalty");
        }

        /** The magazine shots come out of, or null for guns that run on a battery. */
        public Magazine magazine() {
            return magazines.isEmpty() || magazines.getFirst().loaded <= 0 ? null : magazines.getFirst();
        }

        public boolean runsOnBattery() {
            return magazine() == null;
        }

        public boolean canPair() {
            return flags.contains("can_be_dual_wielded");
        }

        public boolean heavy() {
            return flags.contains("support_weapon");
        }

        public boolean blade() {
            return flags.contains("melee_only");
        }

        /** Seconds between two shots with the trigger held, for whoever only needs a pace. */
        public float pace() {
            if (barrels.isEmpty()) {
                return 1.0f;
            }
            Barrel b = barrels.getFirst();
            int shots = Math.max(1, b.shotsHigh);
            return (Math.max(0, shots - (b.recovery > 0.0f ? 1 : 0)) * b.gap(1.0f) + b.recovery) / shots;
        }
    }

    // ------------------------------------------------------------------ shots

    /** What a shot does where it strikes. */
    public enum Act {
        IMPACT(15), FIZZLE(16), PIERCE(17), ATTACH(18), BOUNCE(19), DUD(20);

        /** Which row of Halo's surface effects goes with it. */
        public final int row;

        Act(int row) {
            this.row = row;
        }

        static Act of(String name) {
            return switch (name) {
                case "fizzle" -> FIZZLE;
                case "overpenetrate" -> PIERCE;
                case "attach" -> ATTACH;
                case "bounce" -> BOUNCE;
                case "bounce_dud", "fizzle_ricochet" -> DUD;
                default -> IMPACT;
            };
        }
    }

    /**
     * What a shot does on one material: usually {@code usual}, and {@code maybe} when chance, angle and speed allow.
     *
     * @param low  the least angle between path and surface, in radians, for {@code maybe}
     * @param along share of the speed along the surface lost by striking it
     * @param into share of the speed into the surface lost by striking it
     */
    public record Response(Act usual, Act maybe, boolean onlyUnits, boolean neverUnits, float chance, float low, float high,
                           float slowest, float fastest, float noise, float entry, float reach, float along, float into) {
        static Response of(Row r) {
            Set<String> flags = r.flags("response_flags");
            return new Response(Act.of(r.text("default_response")), Act.of(r.text("potential_response")),
                    flags.contains("only_against_units_except_giants") || flags.contains("only_against_units"),
                    flags.contains("never_against_units_except_giants") || flags.contains("never_against_units"),
                    r.number("chance_fraction"), r.pair("between", 0), r.pair("between", 1),
                    r.pair("and", 0) * BLOCKS, r.pair("and", 1) * BLOCKS, r.number("angular_noise"), r.number("initial_friction"),
                    r.number("maximum_distance") * BLOCKS, r.number("parallel_friction"), r.number("perpendicular_friction"));
        }
    }

    /** When the countdown of a shot starts. */
    public enum Fuse { AT_ONCE, AFTER_BOUNCE, AT_REST }

    /** A shot that splits into a cone of pellets. */
    public record Cone(int around, int rings, float power, float angle) {
    }

    public static final class Round {
        public final String path;
        public final Set<String> flags;
        public final Fuse fuse;
        public final float arming;
        public final float timerLow;
        public final float timerHigh;
        public final float slowest;
        public final float reach;
        public final float startSpeed;
        public final float endSpeed;
        public final float speedFrom;
        public final float speedTo;
        public final float gravity;
        public final float waterGravity;
        public final float fullUntil;
        public final float leastFrom;
        public final float turnLow;
        public final float turnHigh;
        public final float leading;
        public final float width;
        public final float botSpeed;
        public final float botSpeedLegendary;
        public final Cone cone;
        public final String burstAirborne;
        public final String burstGround;
        public final String fuseEffect;
        public final String flyby;
        public final String surfaces;
        /** Plays wherever it strikes, on top of what the surface does. */
        public final String hitEffect;
        public final float surfaceReach;
        public final String impactHurt;
        public final String burstHurt;
        public final String attachedHurt;
        /** For one put into a machine by hand. */
        public final String boardingHurt;
        public final float boardingSeconds;
        public final int combines;
        public final float combineSeconds;
        public final String combineEffect;
        public final String combineHurt;
        public final String combineAttachedHurt;
        /** How far away anybody would rather be from it. */
        public final float dangerRadius;
        /** How far its end is heard. */
        public final String loudness;
        private final Map<String, Response> responses = new HashMap<>();
        private final Map<Material, Response> known = new ConcurrentHashMap<>();

        Round(String path, Row r) {
            this.path = path;
            flags = r.flags("flags");
            fuse = switch (r.text("detonation_timer_starts")) {
                case "after_first_bounce", "after_first_bounce_off_any_surface" -> Fuse.AFTER_BOUNCE;
                case "when_at_rest" -> Fuse.AT_REST;
                default -> Fuse.AT_ONCE;
            };
            arming = r.number("arming_time");
            timerLow = r.pair("timer", 0);
            timerHigh = r.pair("timer", 1);
            slowest = r.number("minimum_velocity") * BLOCKS;
            float farthest = Math.max(r.number("maximum_range"), r.number("bounce_maximum_range"));
            reach = farthest * BLOCKS;
            startSpeed = r.number("initial_velocity") * BLOCKS;
            endSpeed = r.number("final_velocity", r.number("initial_velocity")) * BLOCKS;
            speedFrom = r.pair("acceleration_range", 0) * BLOCKS;
            speedTo = r.pair("acceleration_range", 1) * BLOCKS;
            gravity = r.number("air_gravity_scale") * GRAVITY;
            waterGravity = r.number("water_gravity_scale") * GRAVITY;
            fullUntil = r.pair("air_damage_range", 0) * BLOCKS;
            leastFrom = r.pair("air_damage_range", 1) * BLOCKS;
            turnLow = r.number("guided_angular_velocity_lower");
            turnHigh = r.number("guided_angular_velocity_upper");
            leading = r.number("targeted_leading_fraction");
            width = r.number("collision_radius") * BLOCKS;
            botSpeed = r.number("ai_velocity_scale_normal", 1.0f);
            botSpeedLegendary = r.number("ai_velocity_scale_legendary", 1.0f);
            var cones = r.rows("conical_spread");
            cone = cones.isEmpty() ? null : new Cone(Math.max(1, cones.getFirst().whole("yaw_count")),
                    Math.max(1, cones.getFirst().whole("pitch_count")), cones.getFirst().number("distribution_exponent"),
                    cones.getFirst().number("spread"));
            burstAirborne = r.path("detonation_effect_airborne");
            burstGround = r.path("detonation_effect_ground");
            fuseEffect = r.path("detonation_started");
            flyby = r.path("flyby_sound");
            surfaces = r.text("surfaces");
            hitEffect = r.path("impact_effect");
            surfaceReach = r.number("material_effect_radius") * BLOCKS;
            impactHurt = r.path("impact_damage");
            burstHurt = r.path("detonation_damage");
            attachedHurt = r.path("attached_detonation_damage");
            boardingHurt = r.path("boarding_detonation_damage");
            boardingSeconds = r.number("boarding_detonation_time");
            combines = r.whole("super_det_projectile_count");
            combineSeconds = r.number("super_det_time");
            combineEffect = r.path("super_detonation");
            combineHurt = r.path("super_detonation_damage");
            combineAttachedHurt = r.path("super_attached_detonation_damage");
            dangerRadius = r.number("danger_radius") * BLOCKS;
            loudness = r.text("detonation_noise");
            for (Row row : r.rows("material_responses")) {
                responses.put(row.text("material_name"), Response.of(row));
            }
        }

        /** How fast it is on the whole over a distance, blocks a second; most slow down on their way. */
        public double overall(double far) {
            double near = Math.min(far, speedFrom);
            double time = near / Math.max(1.0, startSpeed);
            double span = Math.min(far, speedTo) - near;
            if (span > 0.0 && speedTo > speedFrom) {
                double end = startSpeed + (endSpeed - startSpeed) * span / (speedTo - speedFrom);
                time += span / Math.max(1.0, (startSpeed + end) * 0.5);
            }
            time += Math.max(0.0, far - Math.max(speedTo, near)) / Math.max(1.0, endSpeed > 0.0f ? endSpeed : startSpeed);
            return time <= 0.0 ? startSpeed : far / time;
        }

        /** Whether it is where it is going the moment it leaves the barrel. */
        public boolean instant() {
            return flags.contains("travels_instantaneously");
        }

        public boolean guided() {
            return turnHigh > 0.0f || turnLow > 0.0f;
        }

        /** Whether it goes off rather than just striking. */
        public boolean bursts() {
            return !burstHurt.isEmpty() || !burstGround.isEmpty() || !burstAirborne.isEmpty();
        }

        public Response on(Material material) {
            return known.computeIfAbsent(material, m -> {
                for (Material at = m; at != null; at = at.parent) {
                    Response r = responses.get(at.name);
                    if (r != null) {
                        return r;
                    }
                }
                return responses.getOrDefault("default_material", new Response(Act.IMPACT, Act.IMPACT, false, false,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
            });
        }

        /** How fast it goes after so many blocks. */
        public float speedAfter(float travelled) {
            if (startSpeed == endSpeed) {
                return startSpeed;
            }
            float share = speedTo > speedFrom ? Math.clamp((travelled - speedFrom) / (speedTo - speedFrom), 0.0f, 1.0f)
                    : travelled >= speedFrom ? 1.0f : 0.0f;
            return startSpeed + (endSpeed - startSpeed) * share;
        }

        /** How much of its damage it still does after so many blocks, 0 to 1 of the way to its best. */
        public float strengthAfter(float travelled) {
            return !flags.contains("damage_scales_based_on_distance") || leastFrom <= fullUntil ? 1.0f
                    : 1.0f - Math.clamp((travelled - fullUntil) / (leastFrom - fullUntil), 0.0f, 1.0f);
        }
    }

    // ------------------------------------------------------------------ blows

    /** What a blow makes the screen do. */
    public record Flash(String type, float seconds, float most, String fade, float alpha, float red, float green, float blue) {
        static Flash of(Row r) {
            return new Flash(r.text("type"), r.number("duration"), r.number("maximum_intensity"), r.text("fade_function"),
                    r.pair("color", 0), r.pair("color", 1), r.pair("color", 2), r.pair("color", 3));
        }
    }

    /** A short push and turn of the view, and a longer tremble. */
    public record Jolt(float seconds, String fade, float turn, float push, float jitterLow, float jitterHigh, float shakeSeconds,
                       String shakeFade, float shakeMove, float shakeTurn, String wobble, float wobbleSeconds, float wobbleShare) {
        static Jolt of(Row push, Row shake) {
            return new Jolt(push.number(push.has("impulse_duration") ? "impulse_duration" : "duration"), push.text("fade_function"),
                    push.number("rotation"), push.number("pushback") * BLOCKS, push.pair("jitter", 0) * BLOCKS,
                    push.pair("jitter", 1) * BLOCKS, shake.number("shake_duration"), shake.text("falloff_function"),
                    shake.number("random_translation") * BLOCKS, shake.number("random_rotation"), shake.text("wobble_function"),
                    shake.number("wobble_function_period"), shake.number("wobble_weight"));
        }

        public boolean any() {
            return seconds > 0.0f || shakeSeconds > 0.0f;
        }
    }

    public static final class Hurt {
        public final String path;
        public final float inner;
        public final float outer;
        public final float core;
        public final float least;
        public final float most;
        public final float mostHigh;
        public final float spikeReach;
        public final float spike;
        public final Set<String> flags;
        /** What armour asks about: bullet_slow, plasma_fast, explosion_large, ... */
        public final String kind;
        public final String against;
        public final String category;
        public final String side;
        /** How hard it throws, in blocks a second. */
        public final float shove;
        public final float shakeReach;
        public final float empReach;
        public final float stunReach;
        public final float riders;
        public final float ridersLeast;
        public final float ridersMost;
        public final Flash flashShielded;
        public final Flash flashHurt;
        public final String shake;
        public final Jolt jolt;
        public final String label;

        Hurt(String path, Row r) {
            this.path = path;
            inner = r.pair("radius", 0) * BLOCKS;
            outer = r.pair("radius", 1) * BLOCKS;
            core = r.number("aoe_core_radius") * BLOCKS;
            least = r.number("damage_lower_bound");
            most = r.pair("damage_upper_bound", 0);
            mostHigh = r.pair("damage_upper_bound", 1);
            spikeReach = r.number("aoe_spike_radius") * BLOCKS;
            spike = r.number("aoe_spike_damage_bump");
            flags = r.flags("flags");
            kind = r.text("general_damage");
            against = r.text("specific_damage");
            category = r.text("category");
            side = r.text("side_effect");
            shove = r.number("instantaneous_acceleration") * BLOCKS;
            shakeReach = r.number("shake_radius") * BLOCKS;
            empReach = r.number("emp_radius") * BLOCKS;
            stunReach = r.number("ai_stun_radius") * BLOCKS;
            riders = r.number("rider_direct_damage_scale");
            ridersMost = r.number("rider_maximum_transfer_damage_scale");
            ridersLeast = r.number("rider_minimum_transfer_damage_scale");
            Flash shielded = null;
            Flash hurt = null;
            for (Row a : r.rows("player_responses")) {
                Flash f = Flash.of(a.in("screen_flash"));
                if (a.text("response_type").equals("shielded")) {
                    shielded = f;
                } else {
                    hurt = f;
                }
            }
            flashShielded = shielded;
            flashHurt = hurt;
            shake = r.path("damage_response");
            jolt = Jolt.of(r, r);
            label = r.text("custom_response_label");
        }

        /** Whether it reaches everything around rather than what it strikes. */
        public boolean wide() {
            return outer > 0.0f;
        }

        public boolean headshots() {
            return flags.contains("can_cause_headshots");
        }

        /** Halo points it does at this strength, 0 to 1. */
        public float points(float strength) {
            return least + (most - least) * strength;
        }

        /** Halo points its blast does this far from its middle. */
        public float pointsAt(double distance) {
            if (distance >= outer) {
                return 0.0f;
            }
            float strength = outer <= inner || distance <= inner ? 1.0f : 1.0f - (float) ((distance - inner) / (outer - inner));
            return points(strength) + (distance <= spikeReach ? spike : 0.0f);
        }
    }

    /** What a shot, blow or blast feels like by itself, without hurting anybody. */
    public static final class Shake {
        /**
         * Where on the visor a hit shows that it came from.
         *
         * @param size  how much of the picture it reaches over
         * @param inner how strong it is in its middle, and {@code outer} everywhere else
         */
        public record Glow(float seconds, String fade, float size, float inner, float outer, int colour) {
            static Glow of(Row r) {
                float strength = r.pair("flash_color", 0);
                int rgb = Math.round(r.pair("flash_color", 1) * 255.0f) << 16 | Math.round(r.pair("flash_color", 2) * 255.0f) << 8
                        | Math.round(r.pair("flash_color", 3) * 255.0f);
                Glow g = new Glow(r.number("duration"), r.text("fade_function"), r.number("size"), r.number("inner_scale") * strength,
                        r.number("outer_scale") * strength, rgb);
                return g.seconds <= 0.0f || g.size <= 0.0f ? null : g;
            }
        }

        public record Part(String who, Jolt jolt, float reach, Glow glow) {
            /** Whether it is meant for somebody whose shield holds, or no longer does. */
            public boolean suits(boolean shielded) {
                return !who.equals(shielded ? "unshielded" : "shielded");
            }
        }

        public final List<Part> parts;

        Shake(Row r) {
            parts = r.rows("classes", c -> new Part(c.text("type"), Jolt.of(c.in("camera_impulse"), c.in("camera_shake")),
                    r.number("shake_radius") * BLOCKS, Glow.of(c.in("directional_flash"))));
        }
    }

    /**
     * Something an effect does besides being seen: it hurts, or throws out shots of its own.
     *
     * @param hurt  what it does to everyone near, or empty
     * @param round what it throws out, or empty
     * @param from  seconds after the effect starts
     * @param length for how long; 0 for once
     * @param at    where on the effect's host: normal, forward, ...
     * @param rings around, rings, power and angle of a cone everything of that moment spreads over; or empty
     */
    public record Deed(String hurt, String round, float from, float length, String at, float slow, float fast, float cone, float[] rings) {
        static List<Deed> list(com.google.gson.JsonArray rows) {
            List<Deed> out = new ArrayList<>();
            for (var e : rows) {
                Row r = new Row(e.getAsJsonObject());
                float[] rings = new float[r.has("rings") ? 4 : 0];
                for (int i = 0; i < rings.length; i++) {
                    rings[i] = r.pair("rings", i);
                }
                out.add(new Deed(r.text("hurt"), r.text("round"), r.number("from"), r.number("for"), r.text("at"),
                        r.pair("speed", 0) * BLOCKS, r.pair("speed", 1) * BLOCKS, r.number("cone"), rings));
            }
            return out;
        }
    }

    // ------------------------------------------------------------------ bodies

    /** What something is made of. More exact ones have a coarser parent that answers for them. */
    public static final class Material {
        public final String name;
        public Material parent;
        private final String parentName;
        private final String general;
        private final String specific;
        private final float friction;
        private final float restitution;

        Material(String name, Row r) {
            this.name = name;
            friction = r.number("friction");
            restitution = r.number("restitution");
            parentName = r.text("parent");
            general = r.text("general_armor");
            specific = r.text("specific_armor");
        }

        /** How it rubs and how it bounces, its own or its family's. */
        public float friction() {
            return friction > 0.0f ? friction : parent != null ? parent.friction() : 0.8f;
        }

        public float restitution() {
            return restitution > 0.0f ? restitution : parent != null ? parent.restitution() : 0.2f;
        }

        public boolean is(String other) {
            for (Material m = this; m != null; m = m.parent) {
                if (m.name.equals(other)) {
                    return true;
                }
            }
            return false;
        }

        /** What a thing's armour is called in the damage tables. */
        String armour(boolean exact) {
            for (Material m = this; m != null; m = m.parent) {
                String a = exact ? m.specific : m.general;
                if (!a.isEmpty()) {
                    return a;
                }
            }
            return "";
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Something that happens to a body when one of its parts has lost enough. */
    public static final class Consequence {
        /** Share of the part left when it happens. */
        public final float below;
        public final Set<String> flags;
        public final String region;
        public final String state;
        public final String effect;
        public final String exactEffect;
        public final String marker;
        public final String hurt;
        public final String label;
        /** Whether only blows with that label set it off, or only ones without. */
        public final boolean onlyLabelled;
        public final boolean neverLabelled;
        /** Whether it takes a blast, or a hit on the part itself. */
        public final boolean onlyBlasts;
        public final boolean onlyHits;
        public final float delay;
        public final String delayEffect;
        public final String delayMarker;
        public final float skipped;
        /** A second region that changes with it. */
        public final String otherRegion;
        public final String otherState;
        /** The marker of something mounted there that goes with it. */
        public final String child;

        Consequence(Row r) {
            below = r.number("damage_threshold");
            flags = r.flags("flags");
            region = r.text("region");
            state = r.text("new_state");
            effect = r.path("transition_effect_generic");
            exactEffect = r.path("transition_effect_specific");
            marker = r.text("effect_marker_name");
            hurt = r.in("damage_effect").path("transition_damage_effect");
            label = r.text("custom_response_label");
            onlyLabelled = r.text("custom_response_behavior").equals("plays_if_labels_match");
            neverLabelled = r.text("custom_response_behavior").equals("plays_if_labels_differ");
            onlyBlasts = r.text("response_type").equals("receives_area_effect_damage");
            onlyHits = r.text("response_type").equals("receives_local_damage");
            delay = r.number("response_delay");
            delayEffect = r.path("delay_effect");
            delayMarker = r.text("delay_effect_marker_name");
            skipped = r.number("skip_fraction");
            otherRegion = r.text("region_secondary");
            otherState = r.text("new_state_secondary");
            child = r.text("destroyed_child_object_marker_name");
        }
    }

    public static final class Section {
        public final String name;
        public final Set<String> flags;
        /** Share of the body's vitality this part can take before it is done for. */
        public final float vitality;
        public final List<Consequence> then;
        public final float stunSeconds;
        public final float healSeconds;

        Section(Row r) {
            name = r.text("name");
            flags = r.flags("flags");
            vitality = r.number("vitality_percentage");
            then = r.rows("instant_responses", Consequence::new);
            stunSeconds = r.number("stun_time");
            healSeconds = r.number("recharge_time");
        }

        public boolean headshots() {
            return flags.contains("heatshottable");
        }
    }

    /** What a shot strikes on a body. */
    public record Skin(String name, Material material, int section) {
    }

    /**
     * A place on a body that draws shots and locks, and stands for one of its parts when a blast goes off nearby.
     *
     * @param section the part, or below zero
     */
    public record Mark(String marker, float size, int section, Set<String> locks, float lockReach) {
    }

    /**
     * What sudden changes of speed do to a body, and what being run into by it does to others.
     *
     * @param scale   how much harder than usual it hits
     * @param friends the same for its own side
     * @param game    change of speed from which a machine's blow hurts and at which it hurts most, and those shares
     * @param stop    the same for running into the world
     */
    public record Knock(float scale, float friends, float[] game, float[] stop) {
        public static final Knock USUAL = new Knock(1.0f, 1.0f, new float[] {1.5f, 4.5f, 0.1f, 1.0f}, new float[] {7.0f, 14.0f, 0.1f, 1.0f});

        static Knock of(Row r) {
            return r.has("game") ? new Knock(r.number("scale"), r.number("friends"), row(r, "game"), row(r, "abs")) : null;
        }

        private static float[] row(Row r, String key) {
            JsonArray a = r.json().getAsJsonArray(key);
            float[] out = new float[a.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = a.get(i).getAsFloat();
            }
            return out;
        }

        private static float share(float[] by, float change) {
            return change < by[0] ? 0.0f : by[2] + (by[3] - by[2]) * Math.min(1.0f, (change - by[0]) / Math.max(1.0e-3f, by[1] - by[0]));
        }

        /** The share of a blow it takes when a machine changes its speed by this much, world units a second. */
        public float game(float change) {
            return share(game, change);
        }

        /** The share it takes when the world does. */
        public float stop(float change) {
            return share(stop, change);
        }
    }

    public static final class Body {
        public final String key;
        /** What it does when it touches things: kit path of its surface effects, or empty. */
        public final String surfaces;
        public final Knock knock;
        /** The same while it boosts, or null when that makes no difference. */
        public final Knock boostKnock;
        /** Size, eyes, jump, throw and so on, in Halo's own units. */
        public final Row unit;
        /** For equipment that was let go: how long it lasts, what sets it off and the space it works in. */
        public final Row gear;
        /** For what people drive: its seats, cameras, engines and how fast it aims. */
        public final Row machine;
        /** How far above the ground its origin is: some are built around their middle. */
        public final float raised;
        public final float vitality;
        public final float healAfter;
        public final float healSeconds;
        /** Share of its vitality it can win back by itself. */
        public final float healShare;
        public final float shield;
        public final Material shieldMaterial;
        public final float shieldAfter;
        public final float shieldSeconds;
        public final String shieldGone;
        public final String shieldBack;
        /** What blasts and falls count as striking. */
        public final Material whole;
        public final int wholeSection;
        public final Set<String> flags;
        public final List<Section> sections;
        public final List<Mark> marks;
        /** Kit path of the solid shots hit, or empty. */
        public final String solid;
        public final String model;
        public final String graph;
        final Map<String, Skin> skins = new HashMap<>();
        final Map<String, String> regions;
        final Map<String, Map<String, Map<String, String>>> variants = new HashMap<>();

        Body(String key, Row r, Arms arms) {
            this.key = key;
            surfaces = r.text("surfaces");
            Knock own = Knock.of(r.in("knock"));
            knock = own == null ? Knock.USUAL : own;
            boostKnock = Knock.of(r.in("boost_knock"));
            unit = r.in("unit");
            machine = r.in("machine");
            gear = r.in("gear");
            raised = unit.number("centred") > 0.0f ? unit.number("radius") * BLOCKS : 0.0f;
            Row d = r.in("damage");
            flags = d.flags("flags");
            Row b = d.in("body");
            vitality = b.number("maximum_vitality");
            healAfter = b.number("stun_time");
            healSeconds = b.number("recharge_time");
            healShare = b.number("recharge_fraction", 1.0f);
            Row s = d.in("shield");
            shield = s.number("maximum_shield_vitality");
            shieldMaterial = arms.material(s.text("global_shield_material_name"));
            shieldAfter = s.number("stun_time");
            shieldSeconds = s.number("recharge_time");
            shieldGone = s.path("shield_depleted_effect");
            shieldBack = s.path("shield_recharging_effect");
            whole = arms.material(d.text("global_indirect_material_name"));
            wholeSection = d.whole("indirect_damage_section");
            sections = d.rows("damage_sections", Section::new);
            marks = r.rows("targets", t -> new Mark(t.text("marker_name"), t.number("size") * BLOCKS, t.whole("damage_section"),
                    t.in("lock_on_data").flags("flags"), t.in("lock_on_data").number("lock_on_distance") * BLOCKS));
            for (Row m : r.rows("materials")) {
                String exact = m.text("global_material_name");
                skins.put(m.text("material_name"), new Skin(m.text("material_name"),
                        exact.isEmpty() ? whole : arms.material(exact), m.whole("damage_section")));
            }
            solid = r.text("solid");
            model = r.text("model");
            graph = r.text("graph");
            regions = r.in("whole").texts();
            for (var v : r.in("variants").json().entrySet()) {
                variants.put(v.getKey(), new Row(v.getValue().getAsJsonObject()).all(Row::texts));
            }
        }

        public Skin skin(String name) {
            Skin s = skins.get(name);
            return s != null ? s : new Skin(name, whole, wholeSection);
        }

        /** Which of its parts goes by a name, or -1. */
        public int part(String name) {
            for (int i = 0; i < sections.size(); i++) {
                if (sections.get(i).name.equals(name)) {
                    return i;
                }
            }
            return -1;
        }

        /** Something of the material a part is made of; the whole body's where nothing says. */
        public Skin of(int section) {
            Skin whole = new Skin("", this.whole, section);
            for (Skin s : skins.values()) {
                if (s.section() == section && s.material() == this.whole) {
                    return whole;
                }
            }
            return skins.values().stream().filter(s -> s.section() == section).findFirst().orElse(whole);
        }

        public Section section(int index) {
            return index >= 0 && index < sections.size() ? sections.get(index) : null;
        }

        /** The permutation a region shows in a variant and state of damage; null when it shows nothing. */
        public String permutation(String variant, String region, String state) {
            Map<String, String> states = variants.getOrDefault(variant, variants.getOrDefault("default", Map.of())).get(region);
            String plain = regions.get(region);
            String found = states == null ? null : states.getOrDefault(state, states.get("whole"));
            if (found == null) {
                found = plain;
            }
            return found == null || found.isEmpty() ? null : found;
        }
    }

    // ------------------------------------------------------------------ all of it

    public final Map<String, Weapon> weapons;
    public final Map<String, Round> rounds;
    public final Map<String, Hurt> hurts;
    public final Map<String, Shake> shakes;
    public final Map<String, Material> materials;
    public final Map<String, Body> bodies;
    /** Halo's camera paths: rows of forwards, left, up in blocks and the angle they look up at. */
    public final Map<String, float[][]> tracks = new HashMap<>();
    /** Effects that do more than show. */
    public final Map<String, List<Deed>> deeds = new HashMap<>();
    /** Movement, aiming, falling, grenades and difficulty. */
    public final Row rules;
    private final Map<String, String> ids;
    private final Map<String, String[]> whose = new HashMap<>();
    private final Map<String, Map<String, Float>> armour = new HashMap<>(), tilted = new HashMap<>();
    private final Material plain;

    Arms(Row all) {
        materials = new HashMap<>();
        for (var e : all.in("materials").json().entrySet()) {
            materials.put(e.getKey(), new Material(e.getKey(), new Row(e.getValue().getAsJsonObject())));
        }
        plain = materials.computeIfAbsent("default_material", n -> new Material(n, new Row(new com.google.gson.JsonObject())));
        for (Material m : materials.values()) {
            m.parent = m == plain ? null : materials.getOrDefault(m.parentName, plain);
        }
        weapons = new HashMap<>();
        for (var e : all.in("weapons").json().entrySet()) {
            weapons.put(e.getKey(), new Weapon(e.getKey(), new Row(e.getValue().getAsJsonObject())));
        }
        for (var e : all.in("tracks").json().entrySet()) {
            var list = e.getValue().getAsJsonArray();
            float[][] rows = new float[list.size()][4];
            for (int i = 0; i < rows.length; i++) {
                for (int k = 0; k < 4; k++) {
                    rows[i][k] = list.get(i).getAsJsonArray().get(k).getAsFloat() * (k < 3 ? BLOCKS : 1.0f);
                }
            }
            tracks.put(e.getKey(), rows);
        }
        rounds = new HashMap<>();
        for (var e : all.in("rounds").json().entrySet()) {
            rounds.put(e.getKey(), new Round(e.getKey(), new Row(e.getValue().getAsJsonObject())));
        }
        hurts = new HashMap<>();
        for (var e : all.in("hurts").json().entrySet()) {
            hurts.put(e.getKey(), new Hurt(e.getKey(), new Row(e.getValue().getAsJsonObject())));
        }
        shakes = all.in("shakes").all(Shake::new);
        bodies = new HashMap<>();
        for (var e : all.in("bodies").json().entrySet()) {
            bodies.put(e.getKey(), new Body(e.getKey(), new Row(e.getValue().getAsJsonObject()), this));
        }
        ids = held(all.in("ids").texts());
        for (var e : all.in("whose").json().entrySet()) {
            var pair = e.getValue().getAsJsonArray();
            whose.put(e.getKey(), new String[] {pair.get(0).getAsString(), pair.get(1).getAsString()});
        }
        if (!all.rows("armour").isEmpty()) {
            armour.putAll(all.rows("armour").getFirst().all(Row::numbers));
            tilted.putAll(all.rows("armour").getLast().all(Row::numbers)); // the one of the Tilt skull
        }
        for (var e : all.in("effects").json().entrySet()) {
            deeds.put(e.getKey(), Deed.list(e.getValue().getAsJsonArray()));
        }
        rules = all.in("rules");
    }

    /** The game's own ids of guns and the kit's paths of them. */
    public Map<String, String> ids() {
        return ids;
    }

    /** The gun behind one of the game's own ids, or null. */
    public Weapon weapon(String id) {
        String path = ids.get(id);
        return weapons.get(path == null ? id : path);
    }

    /** The body behind one of the game's own ids, or null. */
    public Body body(String id) {
        String[] pair = whose.get(id);
        return bodies.get(pair == null ? id : pair[0]);
    }

    /** Which variant of its body one of the game's own ids is. */
    public String variant(String id) {
        String[] pair = whose.get(id);
        return pair == null ? "" : pair[1];
    }

    public Material material(String name) {
        Material m = materials.get(name);
        return m == null ? plain : m;
    }

    /** How much of a blow a material lets through. */
    public float share(Hurt hurt, Material material) {
        return share(hurt, material, false);
    }

    /** @param tilt whether the Tilt skull is on, and it is one of them who is hit */
    public float share(Hurt hurt, Material material, boolean tilt) {
        String broad = material.armour(false);
        String exact = material.armour(true);
        float out = 1.0f;
        for (String kind : new String[] {hurt.kind, hurt.against}) {
            Map<String, Float> row = (tilt ? tilted : armour).get(kind);
            if (row != null) {
                out *= row.getOrDefault(broad, 1.0f) * (exact.isEmpty() ? 1.0f : row.getOrDefault(exact, 1.0f));
            }
        }
        return out;
    }

    private static volatile Arms loaded;

    /** What is ours and handled like something of Halo's. */
    private static Map<String, String> held(Map<String, String> ids) {
        Map<String, String> all = new java.util.HashMap<>(ids);
        if (all.containsKey("assault_bomb")) {
            all.put("power_cell", all.get("assault_bomb"));
        }
        return all;
    }

    /** The armoury; empty when the player's own files have not been converted. */
    public static Arms get() {
        Arms a = loaded;
        if (a == null) {
            synchronized (Arms.class) {
                a = loaded;
                if (a == null) {
                    a = read();
                    loaded = a;
                }
            }
        }
        return a;
    }

    /** Reads everything again; after the converted files changed. */
    public static void clear() {
        loaded = null;
        Solid.clear();
        Perch.clear();
        Touches.clear();
        Bodies.clear();
    }

    static void use(Arms arms) {
        loaded = arms;
    }

    public static Arms parse(String json) {
        return new Arms(new Row(JsonParser.parseString(json).getAsJsonObject()));
    }

    private static Arms read() {
        try {
            byte[] file = HaloFiles.read("arms.json");
            if (file != null) {
                return parse(new String(file, StandardCharsets.UTF_8));
            }
            Halo3Mod.LOGGER.warn("No Halo 3 arms found; guns do nothing until the converter has run");
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("Could not read Halo 3's arms", e);
        }
        return parse("{}");
    }
}
