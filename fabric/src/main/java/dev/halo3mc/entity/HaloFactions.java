package dev.halo3mc.entity;

import dev.halo3mc.arms.Arms;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.motion.HaloMotions;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Everybody who fights: whose side he is on, how he looks, what is in his hands when nobody says otherwise, and how much
 * room he takes. How strong he is, how he thinks and what else he may carry is in Halo's own files ({@code Minds},
 * {@code HaloArsenal}, {@code Vigour}).
 *
 * <p>Every rank Halo has is one of its own. The heights are those of the models; the widths are narrower than the models,
 * so that they fit through doors, and shots go by the models' real shapes anyway.</p>
 */
public enum HaloFactions {
    GRUNT("grunt", Team.COVENANT, "plasma_pistol", 0.75f, 1.778f),
    GRUNT_MAJOR("grunt_major", Team.COVENANT, "plasma_pistol", 0.75f, 1.778f),
    GRUNT_ULTRA("grunt_ultra", Team.COVENANT, "plasma_pistol", 0.78f, 1.778f),
    GRUNT_HEAVY("grunt_heavy", Team.COVENANT, "fuel_rod_gun", 0.85f, 1.778f, Ability.GROWN_GUN),
    JACKAL("jackal", Team.COVENANT, "carbine", 0.70f, 2.235f, Ability.SHIELD_REGION),
    JACKAL_MAJOR("jackal_major", Team.COVENANT, "carbine", 0.70f, 2.235f, Ability.SHIELD_REGION),
    JACKAL_SNIPER("jackal_sniper", Team.COVENANT, "beam_rifle", 0.65f, 2.235f),
    ELITE("elite", Team.COVENANT, "plasma_rifle", 0.70f, 2.43f),
    ELITE_MAJOR("elite_major", Team.COVENANT, "plasma_rifle", 0.70f, 2.43f),
    ELITE_SPECOPS("elite_specops", Team.COVENANT, "needler", 0.70f, 2.282f),
    ELITE_STEALTH("elite_stealth", Team.COVENANT, "needler", 0.70f, 2.43f),
    /** Rtas 'Vadum. */
    ELITE_SPECOPS_COMMANDER("elite_specops_commander", Team.COVENANT, "energy_sword", 0.72f, 2.43f),
    /** Thel 'Vadam, without a helmet and so a little shorter than other Elites. */
    ARBITER("arbiter", Team.UNSC, "energy_sword", 0.75f, 2.282f),
    /** A Spartan who thinks for himself: the body matches are played in, as strong as a player and no stronger. */
    SPARTAN("spartan", "player_spartan", Team.UNSC, "assault_rifle", 0.60f, 1.90f),

    BRUTE("brute", Team.COVENANT, "spiker", 0.90f, 2.62f),
    BRUTE_MAJOR("brute_major", Team.COVENANT, "spiker", 0.90f, 2.62f),
    BRUTE_ULTRA("brute_ultra", Team.COVENANT, "spiker", 0.90f, 2.62f),
    BRUTE_CAPTAIN("brute_captain", Team.COVENANT, "brute_shot", 0.95f, 2.655f),
    BRUTE_CAPTAIN_MAJOR("brute_captain_major", Team.COVENANT, "brute_shot", 0.95f, 2.655f),
    BRUTE_CAPTAIN_ULTRA("brute_captain_ultra", Team.COVENANT, "brute_shot", 0.95f, 2.655f),
    BRUTE_STALKER("brute_stalker", Team.COVENANT, "spiker", 0.90f, 2.587f),
    BRUTE_BODYGUARD("brute_bodyguard", Team.COVENANT, "brute_shot", 0.95f, 2.655f),
    BRUTE_JUMPPACK("brute_jumppack", Team.COVENANT, "carbine", 0.90f, 2.576f),
    BRUTE_CHIEFTAIN("brute_chieftain", Team.COVENANT, "gravity_hammer", 1.00f, 2.884f),
    HUNTER("hunter", Team.COVENANT, "fuel_rod_gun", 1.60f, 3.81f, Ability.GROWN_GUN),
    DRONE("drone", Team.COVENANT, "plasma_pistol", 1.10f, 2.26f, Ability.FLYING),

    MARINE("marine", Team.UNSC, "assault_rifle", 0.60f, 1.963f),
    MARINE_SGT("marine_sgt", Team.UNSC, "battle_rifle", 0.60f, 1.94f),
    ODST("odst", Team.UNSC, "battle_rifle", 0.62f, 1.946f),

    FLOOD("flood", Team.FLOOD, "smg", 0.80f, 1.994f),
    FLOOD_COMBAT_HUMAN("flood_combat_human", "flood", Team.FLOOD, "assault_rifle", 0.80f, 1.994f),
    FLOOD_COMBAT_ELITE("flood_combat_elite", Team.FLOOD, "plasma_rifle", 0.90f, 2.572f),
    /** The one Flood form whose old shield still works. */
    FLOOD_COMBAT_ELITE_SHIELDED("flood_combat_elite_shielded", "flood_combat_elite", Team.FLOOD, "plasma_rifle", 0.90f, 2.572f),
    FLOOD_COMBAT_BRUTE("flood_combat_brute", Team.FLOOD, "spiker", 1.00f, 2.614f),
    FLOOD_INFECTION("flood_infection", Team.FLOOD, null, 0.40f, 1.313f),
    FLOOD_CARRIER("flood_carrier", Team.FLOOD, null, 1.00f, 2.202f, Ability.CARRIER_EXPLOSION),
    FLOOD_PURE_STALKER("flood_pure_stalker", Team.FLOOD, null, 1.00f, 3.297f),
    FLOOD_PURE_RANGED("flood_pure_ranged", Team.FLOOD, "spiker", 1.10f, 2.768f, Ability.GROWN_GUN),
    FLOOD_PURE_TANK("flood_pure_tank", Team.FLOOD, null, 1.50f, 3.650f),

    SENTINEL("sentinel", Team.FORERUNNER, "sentinel_beam", 1.20f, 1.65f, Ability.FLYING, Ability.GROWN_GUN),
    /** He is nobody's enemy until somebody shoots him. */
    MONITOR("monitor", Team.FORERUNNER, null, 0.50f, 0.56f, Ability.FLYING, Ability.RETALIATES_ONLY),
    /** The same with his beam. */
    GUILTY_SPARK("guilty_spark", Team.FORERUNNER, null, 0.50f, 0.56f, Ability.FLYING, Ability.RETALIATES_ONLY);

    /** What sets somebody apart that Halo's files do not say in a way we read. */
    public enum Ability {
        FLYING,
        /** Bursts and lets infection forms out. */
        CARRIER_EXPLOSION,
        /** Has a shield on his arm that is a piece of the model of its own. */
        SHIELD_REGION,
        /** Never starts a fight. */
        RETALIATES_ONLY,
        /** His gun is part of his body: a Hunter's arm, a Sentinel's, the spines of a ranged form. */
        GROWN_GUN
    }

    /** Whose side somebody is on. */
    public enum Team { COVENANT, FLOOD, UNSC, FORERUNNER }

    /** How somebody goes about hurting someone. */
    public enum AttackMode {
        RANGED,
        /** With the gun that is part of him. */
        BUILT_IN_RANGED,
        /** With claws or fists. */
        MELEE,
        /** With a sword. */
        MELEE_LUNGER,
        /** With a hammer. */
        MELEE_SMASHER
    }

    private final String id;
    private final String modelId;
    private final Team team;
    private final String gun;
    private final float width;
    private final float height;
    private final Set<Ability> abilities;

    HaloFactions(String id, Team team, String gun, float width, float height, Ability... abilities) {
        this(id, id, team, gun, width, height, abilities);
    }

    HaloFactions(String id, String modelId, Team team, String gun, float width, float height, Ability... abilities) {
        this.id = id;
        this.modelId = modelId;
        this.team = team;
        this.gun = gun;
        this.width = width;
        this.height = height;
        this.abilities = abilities.length == 0 ? EnumSet.noneOf(Ability.class) : EnumSet.copyOf(Arrays.asList(abilities));
    }

    public String id() {
        return id;
    }

    public Team team() {
        return team;
    }

    public boolean isFlood() {
        return team == Team.FLOOD;
    }

    public boolean isUnsc() {
        return team == Team.UNSC;
    }

    /** Whether he comes with the monsters: a peaceful world has none of him. Sentinels and Monitors do not. */
    public boolean hostileToPlayer() {
        return team == Team.COVENANT || team == Team.FLOOD;
    }

    /** Whether it goes for players of its own accord. A Sentinel does: it was made to keep armed people out. */
    public boolean fightsPlayers() {
        return !isUnsc() && !has(Ability.RETALIATES_ONLY);
    }

    public AttackMode attackMode() {
        if (gun == null) {
            return AttackMode.MELEE;
        }
        return switch (gun) {
            case "gravity_hammer" -> AttackMode.MELEE_SMASHER;
            case "energy_sword" -> AttackMode.MELEE_LUNGER;
            default -> has(Ability.GROWN_GUN) ? AttackMode.BUILT_IN_RANGED : AttackMode.RANGED;
        };
    }

    /** What the converted library calls his model. */
    public String modelId() {
        return modelId;
    }

    /** What he holds, or null for nothing. */
    public String weaponId() {
        return has(Ability.GROWN_GUN) ? null : gun;
    }

    /** Which gun the one that is part of him is like, or null. */
    public String builtInWeaponId() {
        return has(Ability.GROWN_GUN) ? gun : null;
    }

    public float hitboxWidth() {
        return width;
    }

    public float hitboxHeight() {
        return height;
    }

    public boolean has(Ability ability) {
        return abilities.contains(ability);
    }

    /**
     * Whether the two fight when they meet. The Flood fights everybody; Forerunner machines fight the Flood and the
     * Covenant and leave people alone; a Monitor fights nobody.
     */
    public boolean hostileTo(HaloFactions other) {
        return other != null && !has(Ability.RETALIATES_ONLY) && !other.has(Ability.RETALIATES_ONLY) && hostile(team, other.team);
    }

    static boolean hostile(Team one, Team other) {
        return one != other && !(one == Team.FORERUNNER && other == Team.UNSC || one == Team.UNSC && other == Team.FORERUNNER);
    }

    /** How fast it runs, or flies, in blocks a second: as fast as its running motion covers the ground. */
    public float runs() {
        Arms.Body body = Arms.get().body(modelId);
        if (body == null) {
            return 5.0f;
        }
        float flies = body.unit.in("flight").number("max_velocity") * Arms.BLOCKS;
        if (has(Ability.FLYING)) {
            return flies > 0.0f ? flies : 6.0f;
        }
        HaloMotions graph = body.graph.isEmpty() ? null : HaloMotions.get(body.graph);
        if (graph == null) {
            return 5.0f;
        }
        Arms.Weapon weapon = weaponId() == null ? null : Arms.get().weapon(HaloWeaponItem.kitId(weaponId()));
        String held = weapon == null ? "unarmed" : graph.nearest(weapon.held);
        for (String how : new String[] {"move_front", "walk_front"}) {
            HaloMotions.Motion m = graph.find("combat", held, weapon == null ? "any" : weapon.name, how);
            m = m == null ? graph.anywhere(how) : m;
            if (m != null && m.speed() > 0.3f) {
                return m.speed();
            }
        }
        return 3.0f;
    }

    /** A Grunt when nobody is called that. */
    public static HaloFactions byId(String id) {
        return Arrays.stream(values()).filter(f -> f.id.equals(id)).findFirst().orElse(GRUNT);
    }

    public static boolean isKnown(String id) {
        return Arrays.stream(values()).anyMatch(f -> f.id.equals(id));
    }

    /** Everybody, in the order above, which is that of the spawn eggs. */
    public static List<String> ids() {
        return Arrays.stream(values()).map(HaloFactions::id).toList();
    }
}
