package dev.halo3mc.vehicle;

/** What Halo's machines are for: which seat shoots what, which have a horn, and which guns come off their stands. */
public final class Machines {
    private Machines() {
    }

    /** Where whoever drives a Scarab stands: a place on it, not a machine of its own. */
    public static final String HELM = "scarab_helm";

    public static boolean isHelm(String id) {
        return HELM.equals(id);
    }

    /** Whether it is a gun on a stand, or a place on something larger, rather than something to drive. */
    public static boolean isStaticTurret(String id) {
        return isPortableTurret(id) || "shade".equals(id) || isHelm(id);
    }

    /** Whether somebody strong enough can tear it off and carry it. */
    public static boolean isPortableTurret(String id) {
        return !torn(id).isEmpty();
    }

    /** What he then has in his hands, or "". */
    public static String torn(String id) {
        return switch (id) {
            case "warthog_turret" -> "detached_turret";
            case "plasma_turret" -> "plasma_cannon";
            case "missile_turret" -> "missile_pod";
            default -> "";
        };
    }

    /** The stand such a gun belongs on, or "". */
    public static String stand(String weaponId) {
        return switch (weaponId) {
            case "detached_turret" -> "warthog_turret";
            case "plasma_cannon" -> "plasma_turret";
            case "missile_pod" -> "missile_turret";
            default -> "";
        };
    }

    /** @param aboard how many are in it; a driver alone works the gun behind him himself */
    public static boolean mayFireTurret(String id, int seat, int aboard) {
        return switch (id) {
            case "warthog", "gauss_hog", "prowler" -> seat == 1 || seat == 0 && aboard < 2;
            case "scorpion", "wraith" -> seat == 0 || seat == 1;
            case "elephant" -> seat == 1;
            case "ghost", "banshee", "chopper", "hornet", "shade", "warthog_turret", "plasma_turret", "missile_turret", HELM -> seat == 0;
            default -> false;
        };
    }

    /** Whether a rider has his hands free to shoot what he brought. */
    public static boolean mayFireHeldWeapon(String id, int seat) {
        return switch (id) {
            case "mongoose" -> seat == 1;
            case "hornet" -> seat == 1 || seat == 2;
            case "prowler" -> seat == 2 || seat == 3;
            default -> false;
        };
    }

    /** Whether its driver has a second trigger. */
    public static boolean hasSecondary(String id) {
        return "banshee".equals(id) || "hornet".equals(id);
    }

    public static boolean hasHorn(String id) {
        return !horn(id).isEmpty();
    }

    public static String horn(String id) {
        return switch (id) {
            case "warthog", "gauss_hog" -> "sound/vehicles/warthog/warthog_horn/warthog_horn";
            case "mongoose" -> "sound/vehicles/mongoose/mongoose_horn/mongoose_horn";
            case "elephant" -> "sound/vehicles/behemoth/behemoth_horn/behemoth_horn";
            default -> "";
        };
    }
}
