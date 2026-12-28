package dev.halo3mc.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Halo 3's characters as its own files describe them ({@code minds.json}, written by the converter from the
 * {@code character} and {@code style} tags): how far they see, when they run, how they use each weapon.
 *
 * <p>The records below carry the names the files use. Everything the files leave out is nought.</p>
 */
public final class Minds {
    /** Blocks in one of Halo's world units. */
    public static final float WU = 3.048f;

    /** Given in world units in the files, in blocks here. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.RECORD_COMPONENT, ElementType.PARAMETER, ElementType.FIELD, ElementType.METHOD})
    @interface Far { }

    /** From here to there. */
    public record Span(float low, float high) {
        public static final Span NONE = new Span(0.0f, 0.0f);

        public float roll(RandomSource random) {
            return low + (high - low) * random.nextFloat();
        }

        public float at(float share) {
            return Mth.lerp(Math.clamp(share, 0.0f, 1.0f), low, high);
        }

        public boolean holds(double value) {
            return value >= low && value <= high;
        }

        Span mix(Span other, float share) {
            return new Span(Mth.lerp(share, low, other.low), Mth.lerp(share, high, other.high));
        }
    }

    /** The mood a squad is in; files keep a row for each. */
    public enum Attitude { NORMAL, TIMID, AGGRESSIVE }

    public record General(Set<String> generalFlags, String type, int rank, String followerPositioning, @Far float maxLeaderDist,
                          @Far float absoluteMaxLeaderDist, float scariness, String defaultGrenadeType) { }

    public record Vitality(float softPingThresholdWithShields, float softPingThresholdNoShields, float softPingMinInterruptTime,
                           float hardPingThresholdWithShields, float hardPingThresholdNoShields, float hardPingMinInterruptTime,
                           float currentDamageDecayDelay, float currentDamageDecayTime, float recentDamageDecayDelay,
                           float recentDamageDecayTime, float stunThreshold, Span stunTimeBounds, float extendedShieldDamageThreshold,
                           float extendedBodyDamageThreshold, float normalBodyVitality, float normalShieldVitality,
                           float legendaryBodyVitality, float legendaryShieldVitality, float shieldRechargeDelayTime,
                           float shieldRechargeTime) { }

    public record Perception(Set<String> perceptionFlags, @Far float maxVisionDistance, float centralVisionAngle, float maxVisionAngle,
                             float peripheralVisionAngle, @Far float peripheralDistance, @Far float hearingDistance,
                             float noticeProjectileChance, float noticeVehicleChance, float perceptionTime,
                             @Far float firstAckSurpriseDistance) { }

    public record Movement(Set<String> movementFlags, @Far float pathfindingRadius, @Far float destinationRadius, float diveGrenadeChance,
                           String jumpHeight, Set<String> movementHints, @Far float walkDistance) { }

    public record Ready(Span readyTimeBounds) { }

    public record Engage(Set<String> flags, Span repositionBounds, float crouchDangerThreshold, float standDangerThreshold,
                         float fightDangerMoveThreshold) { }

    public record Charge(Set<String> chargeFlags, @Far float meleeConsiderRange, float meleeChance, @Far float meleeAttackRange,
                         @Far float meleeAbortRange, float meleeAttackTimeout, float meleeAttackDelayTimer, @Far Span meleeLeapRange,
                         float meleeLeapChance, @Far float idealLeapVelocity, @Far float maxLeapVelocity, float meleeLeapBallistic,
                         float meleeDelayTimer, float leaderAbandonedBerserkChance, Span shieldDownBerserkChance,
                         @Far Span shieldDownBerserkRanges, String berserkWeapon, float beserkCooldown, float brokenKamikazeChance,
                         @Far float perimeterRange, @Far float perimeterRangeClose, float perimeterDamageTimeout,
                         List<Limits> difficultyLimits) { }

    /** How many may lose their heads at once. */
    public record Limits(int maxBerserkCount, int minBerserkCount, int maxKamikazeCount) { }

    public record Evasion(float evasionDangerThreshold, float evasionDelayTimer, float evasionChance,
                          @Far float evasionProximityThreshold, float diveRetreatChance) { }

    public record Cover(Span hideBehindCoverTime, float coverVitalityThreshold, float coverShieldFraction, float coverCheckDelay,
                        float emergeFromCoverWhenShieldFractionReachesThreshold, float coverDangerThreshold, float dangerUpperThreshold,
                        Span coverChance, Span shieldedCoverChance, @Far float proximitySelfPreserve, @Far float disallowCoverDistance,
                        @Far float proximityMeleeDistance, float unreachableEnemyDangerThreshold, float scaryTargetThreshold,
                        float shieldDepletedCoverChance, float vitalityFractionShieldEquipment, float recentDamageShieldEquipment) { }

    public record Retreat(Set<String> retreatFlags, float shieldThreshold, float scaryTargetThreshold, float dangerThreshold,
                          @Far float proximityThreshold, Span minMaxForcedCowerTimeBounds, Span minMaxCowerTimeoutBounds,
                          @Far float proximityAmbushThreshold, float awarenessAmbushThreshold, float leaderDeadRetreatChance,
                          float peerDeadRetreatChance, float secondPeerDeadRetreatChance, float fleeTimeout, float zigZagAngle,
                          float zigZagPeriod, float retreatGrenadeChance, String backupWeapon) { }

    public record Search(Set<String> searchFlags, Span searchTime, @Far float searchDistance, @Far Span uncoverDistanceBounds) { }

    public record PreSearch(Span minPresearchTime, Span maxPresearchTime, @Far float minCertaintyRadius, Span minSuppressingTime,
                            int maxSuppressCount) { }

    public record Vocalization(float characterSkipFraction, float lookCommentTime, float lookLongCommentTime) { }

    public record Boarding(Set<String> flags, @Far float maxDistance, @Far float abortDistance, @Far float maxSpeed, float boardTime) { }

    public record Combatform(@Far float berserkDistance, float berserkChance) { }

    public record Swarm(int scatterKilledCount, @Far float scatterRadius, float scatterTime, @Far float houndMinDistance,
                        @Far float houndMaxDistance, Span infectionTime, @Far float perlinOffsetScale, Span offsetPeriod,
                        float perlinIdleMovementThreshold, float perlinCombatMovementThreshold) { }

    public record Morph(@Far float distanceDamageOuterRadius, @Far float distanceDamageInnerRadius, float distanceDamageTime,
                        float distanceDamageResetTime, @Far Span throttleDistance, float protectDamageAmount, float protectTime,
                        float spewChance, Span spewFrequency, @Far float stealthMorphDistanceThreshold, float stealthMorphDamageThreshold,
                        @Far float stalkRangeMin, @Far float stalkRangeMax, @Far float stalkRangeHardMax, float stalkChargeChance,
                        @Far float rangedProximityDistance, float turtleDamageThreshold, Span turtleTime, @Far float turtleDistance,
                        @Far float turtleAbortDistance, @Far float groupMorphRange) { }

    public record Weapon(Set<String> weaponsFlags, String weapon, @Far float maximumFiringRange, @Far float minimumFiringRange,
                         @Far Span normalCombatRange, @Far float bombardmentRange, @Far float maxSpecialTargetDistance,
                         @Far Span timidCombatRange, @Far Span aggressiveCombatRange, Span firstBurstDelayTime, float surpriseDelayTime,
                         float surpriseFireWildlyTime, float deathFireWildlyChance, float deathFireWildlyTime, String specialFireMode,
                         String specialFireSituation, float specialFireChance, float specialFireDelay, Span dropWeaponLoaded,
                         Span normalAccuracyBounds, float normalAccuracyTime, Span heroicAccuracyBounds, float heroicAccuracyTime,
                         Span legendaryAccuracyBounds, float legendaryAccuracyTime) {
        public boolean is(String flag) {
            return weaponsFlags.contains(flag);
        }

        /** How far off it wants to be. */
        public Span range(Attitude attitude) {
            Span s = switch (attitude) {
                case TIMID -> timidCombatRange;
                case AGGRESSIVE -> aggressiveCombatRange;
                default -> normalCombatRange;
            };
            return s.high > 0.0f ? s : normalCombatRange;
        }
    }

    public record Pattern(float rateOfFire, float targetTracking, float targetLeading, @Far float burstOriginRadius,
                          float burstOriginAngle, @Far Span burstReturnLength, float burstReturnAngle, Span burstDuration,
                          Span burstSeparation, float burstAngularVelocity, float weaponDamageModifier, float projectileError,
                          float maximumErrorAngle) {
        /** Between the clumsiest and the deadliest of hands. */
        public Pattern mix(Pattern best, float share) {
            return new Pattern(rateOfFire <= 0.0f || best.rateOfFire <= 0.0f ? (share < 0.5f ? rateOfFire : best.rateOfFire)
                    : Mth.lerp(share, rateOfFire, best.rateOfFire),
                    Mth.lerp(share, targetTracking, best.targetTracking), Mth.lerp(share, targetLeading, best.targetLeading),
                    Mth.lerp(share, burstOriginRadius, best.burstOriginRadius), Mth.lerp(share, burstOriginAngle, best.burstOriginAngle),
                    burstReturnLength.mix(best.burstReturnLength, share), Mth.lerp(share, burstReturnAngle, best.burstReturnAngle),
                    burstDuration.mix(best.burstDuration, share), burstSeparation.mix(best.burstSeparation, share),
                    Mth.lerp(share, burstAngularVelocity, best.burstAngularVelocity),
                    Mth.lerp(share, weaponDamageModifier > 0.0f ? weaponDamageModifier : 1.0f,
                            best.weaponDamageModifier > 0.0f ? best.weaponDamageModifier : 1.0f),
                    Mth.lerp(share, projectileError, best.projectileError), Mth.lerp(share, maximumErrorAngle, best.maximumErrorAngle));
        }
    }

    /** What puts anybody in danger, and how much of it that is; and how scary a player or a madman is. */
    public record Rules(float aiInfantryOnAiWeaponDamageScale, float aiVehicleOnAiWeaponDamageScale,
                        float aiPlayerVehicleOnAiWeaponDamageScale, float dangerBroadlyFacing, float dangerShootingNear,
                        float dangerShootingAt, float dangerExtremelyClose, float dangerShieldDamage, float dangerExetendedShieldDamage,
                        float dangerBodyDamage, float dangerExtendedBodyDamage, float scaryTargetThrehold, float scaryWeaponThrehold,
                        float playerScariness, float berserkingActorScariness, float kamikazeingActorScariness, float invincibleScariness,
                        float morphDelayRanged, float morphDelayTank, float morphDelayStalker, float minDeathTime,
                        @Far float projectileDistance, @Far float idleClumpDistance, @Far float dangerousClumpDistance) { }

    /** What a level of difficulty makes of them. */
    public record Level(float enemyDamage, float friendDamage, float infectionForms, float rateOfFire, float projectileError,
                        float burstError, float newTargetDelay, float burstSeparation, float targetLeading, float overchargeChance,
                        float specialFireDelay, float guidanceVsPlayer, float meleeDelayBase, float meleeDelayScale,
                        float grenadeChanceScale, float grenadeTimerScale, float playerVehicleRamChance) { }

    record Firing(String weapon, List<Pattern> firingPatterns) { }

    public record Grenade(String grenadeType, String trajectoryType, int minimumEnemyCount, @Far float enemyRadius,
                          @Far float grenadeIdealVelocity, @Far float grenadeVelocity, @Far Span grenadeRanges,
                          @Far float collateralDamageRadius, float grenadeChance, float grenadeThrowDelay, float grenadeUncoverChance,
                          float antiVehicleGrenadeChance, Span grenadeCount, float dontDropGrenadesChance) {
        /** The game's own name for it. */
        public String id() {
            return grenadeId(grenadeType);
        }
    }

    public record Use(String useWhen, String useHow, float easyNormal, float legendary) { }

    public record Equipment(String equipment, float relativeDropChance, List<Use> equipmentUse) { }

    /** How it drives. */
    public record Driving(String unit, String style, @Far float aiPathfindingRadius, @Far float aiDestinationRadius,
                          @Far float aiDecelerationDistanceworldUnits, @Far float aiTurningRadius, float aiMaxSteeringAngle,
                          float aiMaxSteeringDelta, float aiOversteeringScale, @Far float aiAvoidanceDistance, float aiMinUrgency,
                          float destinationBehindAngle, float skidScale, float aiThrottleMaximum, float aiGoalMinThrottleScale,
                          float aiTurnMinThrottleScale, float aiDirectionMinThrottleScale, float aiAccelerationScale,
                          float aiAllowableAimDeviationAngle, @Far float aiChargeTightAngleDistance, float aiChargeTightAngle,
                          float aiChargeRepeatTimeout, float aiChargeLookAheadTime, @Far float aiChargeConsiderDistance,
                          @Far float aiChargeAbortDistance, float aiCoverDamageThreshold, @Far float aiCoverMinDistance, float aiCoverTime,
                          @Far float aiCoverMinBoostDistance, int maxVehicleCharge, @Far float aiSideslipDistance,
                          float theoreticalMaxSpeed) { }

    /** Which behaviours a character has at all. */
    public record Style(Attitude attitude, boolean all, Set<String> can, Set<String> moves) {
        static final Style EVERYTHING = new Style(Attitude.NORMAL, true, Set.of(), Set.of());
    }

    /** One character, with whatever it takes over from its parents. */
    public final class Mind {
        public final String path;
        public final General general;
        public final Vitality vitality;
        public final Style style;
        public final List<Perception> perception;
        public final Movement movement;
        public final List<Ready> ready;
        public final List<Engage> engage;
        public final List<Charge> charge;
        public final List<Evasion> evasion;
        public final List<Cover> cover;
        public final List<Retreat> retreat;
        public final List<Search> search;
        public final List<PreSearch> preSearch;
        public final Vocalization vocalization;
        public final Boarding boarding;
        public final List<Combatform> combatform;
        public final Swarm swarm;
        public final Morph morph;
        public final List<Equipment> equipment;
        /** Voices, and how often each is given out. */
        public final Map<String, Float> voices = new LinkedHashMap<>();
        private final List<JsonObject> line = new ArrayList<>();
        private final Map<String, Weapon> weapons = new HashMap<>();
        private final Map<String, List<Pattern>> patterns = new HashMap<>();
        private final Map<String, Driving> driving = new HashMap<>();
        private final Map<String, Grenade> grenades = new HashMap<>();

        private Mind(String path) {
            this.path = path;
            for (String p = path; p != null && all.has(p); ) {
                JsonObject o = all.getAsJsonObject(p);
                line.add(o);
                p = o.has("parent") ? o.get("parent").getAsString() : null;
            }
            general = one("general", General.class);
            vitality = one("vitality", Vitality.class);
            perception = rows("perception", Perception.class);
            movement = one("movement", Movement.class);
            ready = rows("ready", Ready.class);
            engage = rows("engage", Engage.class);
            charge = rows("charge", Charge.class);
            evasion = rows("evasion", Evasion.class);
            cover = rows("cover", Cover.class);
            retreat = rows("retreat", Retreat.class);
            search = rows("search", Search.class);
            preSearch = rows("pre_search", PreSearch.class);
            vocalization = one("vocalization", Vocalization.class);
            boarding = one("boarding", Boarding.class);
            combatform = rows("combatform", Combatform.class);
            swarm = has("swarm") ? one("swarm", Swarm.class) : null;
            morph = has("morph") ? one("morph", Morph.class) : null;
            equipment = rows("equipment_definitions", Equipment.class);
            JsonObject styled = line.stream().filter(o -> o.has("style")).findFirst().orElse(null);
            style = styled == null ? Style.EVERYTHING : styles.getOrDefault(styled.get("style").getAsString(), Style.EVERYTHING);
            for (JsonElement v : block("voice")) {
                for (JsonElement e : v.getAsJsonObject().has("voices") ? v.getAsJsonObject().getAsJsonArray("voices") : new JsonArray()) {
                    JsonObject o = e.getAsJsonObject();
                    if (o.has("dialogue")) {
                        String name = o.get("dialogue").getAsString();
                        voices.put(name.substring(name.lastIndexOf('/') + 1).replaceAll("\\..*", ""), o.has("weight") ? o.get("weight").getAsFloat() : 1.0f);
                    }
                }
            }
        }

        private boolean has(String name) {
            return line.stream().anyMatch(o -> o.has(name));
        }

        /** The nearest block of that name up the line. */
        private JsonArray block(String name) {
            for (JsonObject o : line) {
                if (o.has(name) && o.get(name).isJsonArray()) {
                    return o.getAsJsonArray(name);
                }
            }
            return new JsonArray();
        }

        private <R extends Record> List<R> rows(String name, Class<R> kind) {
            List<R> out = new ArrayList<>();
            for (JsonElement e : block(name)) {
                out.add(read(kind, e.isJsonObject() ? e.getAsJsonObject() : new JsonObject()));
            }
            if (out.isEmpty()) {
                out.add(read(kind, new JsonObject()));
            }
            return List.copyOf(out);
        }

        private <R extends Record> R one(String name, Class<R> kind) {
            return rows(name, kind).getFirst();
        }

        public boolean is(String flag) {
            return general.generalFlags.contains(flag);
        }

        /** Whether it does this at all. */
        public boolean can(String behaviour) {
            return style.all || style.can.contains(behaviour);
        }

        /** The row for one thing wherever up the line it stands. */
        private JsonObject find(String block, String key, String value) {
            for (JsonObject o : line) {
                if (o.has(block)) {
                    for (JsonElement e : o.getAsJsonArray(block)) {
                        JsonObject row = e.getAsJsonObject();
                        if (row.has(key) && row.get(key).getAsString().contains(value)) {
                            return row;
                        }
                    }
                }
            }
            return null;
        }

        /** How it uses a weapon ({@code objects/weapons/...}); null when its files do not say. */
        public synchronized Weapon weapon(String path) {
            return weapons.computeIfAbsent(path, p -> {
                JsonObject row = find("weapons", "weapon", p + ".");
                return row == null ? null : read(Weapon.class, row);
            });
        }

        /** How it fires a weapon, from clumsiest to deadliest. */
        public synchronized List<Pattern> firing(String path) {
            return patterns.computeIfAbsent(path, p -> {
                JsonObject row = find("firing_pattern", "weapon", p + ".");
                return row == null ? List.of() : read(Firing.class, row).firingPatterns;
            });
        }

        /** How it drives a vehicle or anything else it sits in. */
        public synchronized Driving driving(String path) {
            return driving.computeIfAbsent(path, p -> {
                JsonObject row = find("vehicle", "unit", p + ".");
                return row == null ? null : read(Driving.class, row);
            });
        }

        /** How it throws a kind of grenade. */
        public synchronized Grenade grenade(String type) {
            return grenades.computeIfAbsent(type, t -> {
                JsonObject row = find("grenades", "grenade_type", t);
                return row == null ? null : read(Grenade.class, row);
            });
        }

        /** The kind it carries. */
        public Grenade grenade() {
            String type = switch (general.defaultGrenadeType) {
                case "human_grenade" -> "human_fragmentation";
                default -> general.defaultGrenadeType;
            };
            return type.isEmpty() || type.equals("none") ? null : grenade(type);
        }

        @Override
        public String toString() {
            return path;
        }
    }

    /** The game's name for a kind of grenade in the files. */
    static String grenadeId(String type) {
        return switch (type) {
            case "human_fragmentation", "human_grenade" -> "frag_grenade";
            case "covenant_plasma" -> "plasma_grenade";
            case "brute_claymore" -> "spike_grenade";
            case "firebomb" -> "firebomb_grenade";
            default -> "";
        };
    }

    /** The row for a mood; files with one row mean it for all of them. */
    public static <T> T row(List<T> rows, Attitude attitude) {
        return rows.get(Math.min(rows.size() - 1, attitude.ordinal()));
    }

    static String snake(String name) {
        StringBuilder out = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isUpperCase(c)) {
                out.append('_').append(Character.toLowerCase(c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    static <R extends Record> R read(Class<R> kind, JsonObject json) {
        RecordComponent[] parts = kind.getRecordComponents();
        Object[] values = new Object[parts.length];
        Class<?>[] types = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) {
            RecordComponent part = parts[i];
            Class<?> type = types[i] = part.getType();
            JsonElement v = json.get(snake(part.getName()));
            float scale = part.isAnnotationPresent(Far.class) ? WU : 1.0f;
            if (type == float.class) {
                values[i] = v == null ? 0.0f : v.getAsFloat() * scale;
            } else if (type == int.class) {
                values[i] = v == null ? 0 : v.getAsInt();
            } else if (type == String.class) {
                values[i] = v == null ? "" : v.getAsString();
            } else if (type == Span.class) {
                values[i] = v == null ? Span.NONE : new Span(v.getAsJsonArray().get(0).getAsFloat() * scale, v.getAsJsonArray().get(1).getAsFloat() * scale);
            } else if (type == Set.class) {
                Set<String> set = new HashSet<>();
                if (v != null) {
                    v.getAsJsonArray().forEach(e -> set.add(e.getAsString()));
                }
                values[i] = Set.copyOf(set);
            } else if (type == List.class) {
                Class<R> of = (Class<R>) ((java.lang.reflect.ParameterizedType) part.getGenericType()).getActualTypeArguments()[0];
                List<Object> list = new ArrayList<>();
                if (v != null) {
                    v.getAsJsonArray().forEach(e -> list.add(read(of, e.getAsJsonObject())));
                }
                values[i] = List.copyOf(list);
            } else {
                throw new IllegalStateException(kind + "." + part.getName());
            }
        }
        try {
            var constructor = kind.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static volatile Minds loaded;

    public final Rules rules;
    private final Map<String, Level> levels = new java.util.concurrent.ConcurrentHashMap<>();
    private final JsonObject all;
    private final JsonObject ids;
    final JsonObject speech;
    final JsonObject voices;
    /** Halo's three letters for a voice, by which a level knows who is to say a line. */
    final JsonObject letters;
    private final Map<String, Style> styles = new HashMap<>();
    private final Map<String, Mind> known = new HashMap<>();

    Minds(JsonObject json) {
        all = part(json, "characters");
        ids = part(json, "ids");
        speech = part(json, "speech");
        voices = part(json, "voices");
        letters = part(json, "letters");
        rules = read(Rules.class, part(json, "rules"));
        part(part(json, "rules"), "difficulty").entrySet().forEach(e -> levels.put(e.getKey(), read(Level.class, e.getValue().getAsJsonObject())));
        for (Map.Entry<String, JsonElement> e : part(json, "styles").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            Set<String> can = new HashSet<>();
            Set<String> moves = new HashSet<>();
            if (o.has("can")) {
                o.getAsJsonArray("can").forEach(x -> can.add(x.getAsString()));
            }
            if (o.has("moves")) {
                o.getAsJsonArray("moves").forEach(x -> moves.add(x.getAsString()));
            }
            styles.put(e.getKey(), new Style(Attitude.NORMAL, o.has("all") && o.get("all").getAsBoolean(), Set.copyOf(can), Set.copyOf(moves)));
        }
    }

    private static JsonObject part(JsonObject json, String name) {
        return json.has(name) ? json.getAsJsonObject(name) : new JsonObject();
    }

    /** The mind behind one of the game's ids; one that takes everything as it comes when the files are missing. */
    public synchronized Mind mind(String id) {
        // Nobody wrote a mind for the player's own kind; whoever is one of them thinks like the Arbiter.
        return known.computeIfAbsent(id, i -> new Mind(ids.has(i) ? ids.get(i).getAsString()
                : i.equals("spartan") && ids.has("arbiter") ? ids.get("arbiter").getAsString() : "ai/generic"));
    }

    public Level level(dev.halo3mc.HaloDifficulty tier) {
        return levels.computeIfAbsent(tier.name().toLowerCase(java.util.Locale.ROOT), n -> read(Level.class, new JsonObject()));
    }

    public boolean empty() {
        return all.size() == 0;
    }

    public static Minds get() {
        Minds m = loaded;
        if (m == null) {
            synchronized (Minds.class) {
                m = loaded;
                if (m == null) {
                    loaded = m = read();
                }
            }
        }
        return m;
    }

    /** Reads everything again; after the converted files changed. */
    public static void clear() {
        loaded = null;
        Speech.clear();
    }

    private static Minds read() {
        try {
            byte[] file = HaloFiles.read("minds.json");
            if (file != null) {
                return new Minds(JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject());
            }
        } catch (Exception e) {
            Halo3Mod.LOGGER.warn("Halo's characters cannot be read", e);
        }
        return new Minds(new JsonObject());
    }
}
