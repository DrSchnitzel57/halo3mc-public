package dev.halo3mc.match;

import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.arena.Roads;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** What a match is about. */
abstract class Mode {
    /**
     * Something everybody sees through walls.
     *
     * @param kind  names its picture: flag, ball, hill, bomb, player ...
     * @param team  whose it is, or less than 0
     * @param who   the seat it hangs over, or null
     * @param share how far something has come, 0 to 1, less than 0 for nothing to show
     */
    record Mark(String kind, Vec3 at, int team, Seat who, float share, String label) {
    }

    /**
     * Something a bot might do.
     *
     * @param worth how much it matters: 1 is wandering about, 10 is winning the match
     * @param near  how close he has to come
     * @param stays whether he stays there once he has come
     */
    record Task(String name, Vec3 at, float worth, float near, boolean stays) {
    }

    /**
     * A place on the ground that everybody sees.
     *
     * @param shape 1 sphere, 2 cylinder, 3 box
     * @param team  whose it is, or less than 0
     */
    record Place(Vec3 at, int shape, float wide, float deep, float up, float down, float turn, int team) {
        static Place of(Thing t, int team) {
            return new Place(t.at(), t.shape() == 0 ? 2 : t.shape(), t.wide(), t.deep(), t.up(), t.down(), t.yaw(), team);
        }
    }

    final Match match;
    /** Whether whoever asks what there is to do would drive there. */
    boolean wheels;

    Mode(Match match) {
        this.match = match;
    }

    /** Whether the map has what it takes. */
    boolean fits() {
        return true;
    }

    void begin() {
    }

    /** Whether the land is there on which it begins. */
    boolean ready() {
        return true;
    }

    void tick() {
    }

    /** The round is over: whatever was put into the map goes again. */
    void end() {
    }

    void died(Seat victim, Seat killer, Feats.How how) {
    }

    /** One of Halo's creatures died here. */
    void slain(dev.halo3mc.entity.HaloMobEntity who, Seat killer, net.minecraft.world.damagesource.DamageSource source) {
    }

    /** Whether everybody's enemy is somebody who has no place in the match. */
    boolean foe(net.minecraft.world.entity.LivingEntity who) {
        return false;
    }

    /** A line that says how it stands, where points do not. */
    String note() {
        return "";
    }

    /** He is back, or somebody new is. */
    void back(Seat seat) {
    }

    /** Where somebody comes into the game, or null for wherever is best on the map. */
    Spawns.Place start(Seat seat, boolean first) {
        return null;
    }

    /** Whether a bot who comes in goes on without a body, because nobody is there to see him. */
    boolean unseen(Seat seat, Spawns.Place at) {
        return false;
    }

    /** Where whoever has no body looks on from, or null for above the middle of the map. */
    Vec3 looks(Seat seat) {
        return null;
    }

    /** Whether somebody who comes late still gets in, and whether bots take the places of those who go. */
    boolean open() {
        return true;
    }

    /** Ticks that what somebody left behind lies about. */
    int lies() {
        return 600;
    }

    /** Blocks within which a bot takes on another one he has no quarrel with. */
    double shy() {
        return 1.0e6;
    }

    /** How much of what bots do to each other counts. */
    float between() {
        return 1.0f;
    }

    /** Ticks until whatever everybody waits for, or less than 0 for the end of the round. */
    int clock() {
        return -1;
    }

    /** What somebody is allowed besides what the match gives everybody. */
    Traits traits(Seat seat) {
        return Traits.SAME;
    }

    /** What speaks for or against coming back at a place, besides the usual. */
    double pull(Seat seat, Vec3 at) {
        return 0.0;
    }

    /** Whether one of the map's zones for coming back counts just now. */
    boolean zone(Thing zone) {
        return zone.name().equals(match.rules.kind + "_respawn_zone");
    }

    void marks(Seat viewer, List<Mark> out) {
    }

    void tasks(Seat bot, List<Task> out) {
    }

    void places(List<Place> out) {
    }

    /** Where people can get to a place of the map: there, or the floor nearest to it. Some of Bungie's marks lie below the floor or beside it. */
    Vec3 floor(Vec3 at) {
        Roads roads = Roads.of(match.level);
        if (roads == null) {
            return at;
        }
        int node = roads.near(at, 1.5);
        for (double off = 0.5; node < 0 && off <= 8.0; off += 0.5) {
            node = roads.near(at.add(0.0, off, 0.0), 1.5);
            node = node < 0 ? roads.near(at.add(0.0, -off, 0.0), 1.5) : node;
        }
        for (double wide = 3.0; node < 0 && wide <= 15.0; wide += 3.0) {
            node = roads.near(at, wide);
        }
        Vec3 there = node < 0 ? at : roads.at(node);
        return Math.hypot(there.x - at.x, there.z - at.z) < 1.0 && Math.abs(there.y - at.y) < 0.8 ? at : there;
    }

    /** Whether it is over although nobody has enough points. */
    boolean done() {
        return false;
    }

    /** Whether time may run out just now. */
    boolean mayEnd() {
        return true;
    }

    /** A player reaches for what lies before him. @return whether it was something of the game's */
    boolean use(Seat seat) {
        return false;
    }

    /** Somebody lets go of what he carries. */
    void drop(Seat seat) {
    }

    /** Whether something that lies about belongs to the game and stays. */
    boolean keeps(dev.halo3mc.combat.HaloGroundWeaponEntity thing) {
        return false;
    }

    /** Whether his hands are full with something that is no weapon. */
    boolean carries(Seat seat) {
        return false;
    }

    static Mode of(Match match) {
        return switch (match.rules.kind) {
            case "ctf" -> new Flags(match);
            case "oddball" -> new Skull(match);
            case "koth" -> new King(match);
            case "infection" -> new Plague(match);
            case "assault" -> new Bombs(match);
            case "territories" -> new Land(match);
            case "juggernaut" -> new Beast(match);
            case "vip" -> new Escort(match);
            case "firefight" -> new Siege(match);
            case Royale.KIND -> new Royale(match);
            default -> new Slayer(match);
        };
    }

    /** Nothing but killing each other. */
    static final class Slayer extends Mode {
        Slayer(Match match) {
            super(match);
        }

        @Override
        void died(Seat victim, Seat killer, Feats.How how) {
            Variant r = match.rules;
            if (killer == null || killer == victim) {
                match.points(victim, killer == null && !how.own() ? 0 : r.whole("suicide_points", 0));
                return;
            }
            if (killer.friend(victim)) {
                match.points(killer, r.whole("betrayal_points", 0));
                return;
            }
            int n = r.whole("kill_points", 1) + (match.leads(victim) ? r.whole("leader_kill_points", 0) : 0);
            n += switch (how) {
                case BEHIND -> r.whole("assassination_bonus_points", 0);
                case HEAD, SNIPER -> r.whole("headshot_bonus_points", 0);
                case MELEE, SWORD, HAMMER -> r.whole("melee_bonus_points", 0);
                case STUCK -> r.whole("sticky_bonus_points", 0);
                case SPLATTER -> r.whole("splatter_bonus_points", 0);
                default -> 0;
            };
            match.points(killer, n);
            match.points(victim, r.whole("death_points", 0));
            for (Seat s : match.helpers(victim, killer)) {
                match.points(s, r.whole("assist_points", 0));
            }
        }

        @Override
        Traits traits(Seat seat) {
            String leader = match.rules.text("leader_player_traits_name");
            return !leader.isEmpty() && !leader.equals("unchanged") && match.leads(seat) ? match.file.traits(leader) : Traits.SAME;
        }

        @Override
        void marks(Seat viewer, List<Mark> out) {
            for (Seat s : match.seats) {
                if (s != viewer && s.alive() && s.traits.waypoint == 2 && !s.friend(viewer)) {
                    out.add(new Mark("leader", s.body.position(), s.team, s, -1.0f, ""));
                }
            }
        }
    }
}
