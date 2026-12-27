package dev.halo3mc.match;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;

/** What makes somebody faster, tougher or easier to see in a match. Things left {@code unchanged} are what they were before. */
public final class Traits {
    /** Changes nothing. */
    public static final Traits SAME = new Traits(Map.of());

    private final Map<String, String> said;

    /** How much of a blow he takes: 1 for all of it, 0 for nothing. */
    public final float takes;
    /** How many times the usual shield he has. */
    public final float shields;
    public final float recharge;
    /** Whether a shot to the head is a shot like any other to him. */
    public final boolean hardHead;
    /** How much of what he does to others comes back to him. */
    public final float drains;
    public final float deals;
    public final boolean growsGrenades;
    public final boolean mayTake;
    public final boolean endless;
    /** What he starts with, in the kit's names; {@code none} for nothing, empty when nobody has said. */
    public final String first;
    public final String second;
    /** Less than 0 for as many as usual. */
    public final int grenades;
    public final float speed;
    public final float gravity;
    /** 0 not at all, 1 as a passenger, 2 at the wheel. */
    public final int vehicles;
    /** 0 not at all, 1 to be seen through. */
    public final float camo;
    /** 0 nobody sees where he is, 1 his own team, 2 everybody. */
    public final int waypoint;
    /** The colour everybody of his kind has, or empty. */
    public final String colour;
    /** How far his motion tracker sees, in blocks; 0 for not at all. */
    public final float tracker;
    /** Whether it sees those who stand still. */
    public final boolean trackerSeesAll;

    private Traits(Map<String, String> said) {
        this.said = said;
        String resists = say("damage_resistance", "100 percent");
        takes = resists.equals("invulnerable") ? 0.0f : 100.0f / Math.max(1.0f, MatchFile.number(resists, 100.0f));
        shields = MatchFile.number(say("shield_multiplier", "1x"), 1.0f);
        recharge = share("shield_recharge_rate", 1.0f);
        hardHead = say("headshot_immunity", "").startsWith("immune");
        drains = share("vampirism", 0.0f);
        deals = share("damage_modifier", 1.0f);
        growsGrenades = say("recharging_grenades", "").equals("enabled");
        mayTake = !say("weapon_pickup", "").equals("disallowed");
        endless = say("infinite_ammo", "").equals("enabled");
        first = say("initial_primary_weapon", "");
        second = say("initial_secondary_weapon", "");
        grenades = (int) MatchFile.number(say("initial_grenade_count", ""), -1.0f);
        speed = share("speed_multiplier", 1.0f);
        gravity = share("gravity_multiplier", 1.0f);
        String rides = say("vehicle_usage", "full");
        vehicles = rides.equals("none") ? 0 : rides.startsWith("passenger") ? 1 : 2;
        camo = switch (say("active_camo_setting", "off")) {
            case "poor" -> 0.5f;
            case "good" -> 0.8f;
            case "invisible" -> 1.0f;
            default -> 0.0f;
        };
        waypoint = switch (say("waypoint_setting", "allies")) {
            case "off" -> 0;
            case "all" -> 2;
            default -> 1;
        };
        String forced = say("forced_change_color_setting", "off");
        colour = forced.equals("off") ? "" : forced;
        String sees = say("motion_tracker_settings", "moving bipeds moving vehicles");
        tracker = sees.equals("off") ? 0.0f : MatchFile.number(say("motion_tracker_range", "25 meters"), 25.0f);
        trackerSeesAll = sees.startsWith("all");
    }

    static Traits of(JsonObject groups) {
        Map<String, String> said = new HashMap<>();
        for (Map.Entry<String, JsonElement> g : groups.entrySet()) {
            for (Map.Entry<String, JsonElement> e : g.getValue().getAsJsonObject().entrySet()) {
                String v = e.getValue().getAsString();
                if (!v.equals("unchanged")) {
                    said.put(e.getKey(), v);
                }
            }
        }
        return new Traits(said);
    }

    private String say(String name, String otherwise) {
        return said.getOrDefault(name, otherwise);
    }

    private float share(String name, float otherwise) {
        String v = said.get(name);
        return v == null ? otherwise : MatchFile.number(v, otherwise * 100.0f) / 100.0f;
    }

    /** These, and wherever the others say something, that. */
    public Traits over(Traits more) {
        if (more == null || more.said.isEmpty() || more == this) {
            return this;
        }
        if (said.isEmpty()) {
            return more;
        }
        Map<String, String> all = new HashMap<>(said);
        all.putAll(more.said);
        return new Traits(all);
    }
}
