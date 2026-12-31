package dev.halo3mc.match;

import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Bodies;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** How people die in a match, and the medals whoever did it gets for it. */
final class Feats {
    /** How somebody died, as the medals see it. */
    enum How {
        GUN("kill", ""), HEAD("kill", ""), SNIPER("kill (sniper)", "sniper kill"), SHOTGUN("kill", ""), SWORD("kill", ""), HAMMER("kill", ""),
        LASER("kill (spartan laser)", "laser kill"), MELEE("kill (melee)", "bash kill"), BEHIND("kill (st. melee)", "bashbehind kill"),
        STUCK("kill (sticky grenade)", "stickygrenade kill"), GRENADE("kill", ""), FLAME("kill (flame)", "flame kill"), ROCKET("kill", ""),
        SPLATTER("kill (collision)", "splatter"), TURRET("kill", ""), FALL("kill (falling)", ""), OTHER("kill", "");

        /** What the feed says, and the medal for it by itself. */
        final String says;
        final String medal;

        How(String says, String medal) {
            this.says = says;
            this.medal = medal;
        }

        /** Whether nobody else had a hand in it when nobody is named. */
        boolean own() {
            return this == FALL;
        }
    }

    /** How long after one kill another one still counts as the same go, in ticks. */
    private static final int QUICK = 80;

    private Feats() {
    }

    static How how(LivingEntity victim, DamageSource source) {
        if (!(source instanceof Blow b)) {
            return source.is(DamageTypeTags.IS_FALL) || source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD) ? How.FALL
                    : source.is(DamageTypeTags.IS_FIRE) ? How.FLAME : How.OTHER;
        }
        String p = b.hurt.path;
        if (b.kind() == Blow.Kind.CRASH) {
            return b.getDirectEntity() instanceof dev.halo3mc.vehicle.HaloVehicleEntity || b.getEntity() != null ? How.SPLATTER : How.FALL;
        }
        if (p.contains("spartan_laser")) {
            return How.LASER;
        }
        if (p.contains("energy_blade") || p.contains("energy_sword")) {
            return How.SWORD;
        }
        if (p.contains("gravity_hammer")) {
            return How.HAMMER;
        }
        if (b.kind() == Blow.Kind.MELEE) {
            return b.behind ? How.BEHIND : How.MELEE;
        }
        if (p.contains("firebomb") || p.contains("flame") || b.kind() == Blow.Kind.FLAME) {
            return How.FLAME;
        }
        if (p.contains("grenade") && !p.contains("brute_shot")) {
            // One that hung on to him.
            return dev.halo3mc.arms.Shots.of((net.minecraft.server.level.ServerLevel) victim.level()).stuckTo(victim) ? How.STUCK : How.GRENADE;
        }
        if (p.contains("/vehicles/")) {
            return How.TURRET;
        }
        if (p.contains("rocket_launcher") || p.contains("flak_cannon") || p.contains("missile_pod") || p.contains("brute_shot")) {
            return How.ROCKET;
        }
        if (p.contains("sniper_rifle") || p.contains("beam_rifle")) {
            return How.SNIPER;
        }
        if (p.contains("shotgun")) {
            return How.SHOTGUN;
        }
        return b.toTheHead(Bodies.of(victim)) ? How.HEAD : How.GUN;
    }

    /** Hands out whatever a kill is worth. Told in the order the announcer should say it. */
    static void reward(Match match, Seat killer, Seat victim, How how, boolean carrier) {
        List<String> all = new ArrayList<>();
        long now = match.now();
        if (!how.medal.isEmpty()) {
            all.add(how.medal);
        }
        if (how != How.FALL && victim != null && lunges(victim, killer)) {
            all.add("bulltrue");
        }
        if (!killer.alive()) {
            all.add("from the grave");
        }
        if (victim != null && victim.spree >= 5) {
            all.add("broke killing spree");
        }
        killer.spree++;
        killer.best = Math.max(killer.best, killer.spree);
        killer.quick = now - killer.lastKill <= QUICK ? killer.quick + 1 : 1;
        killer.lastKill = now;
        if (killer.quick >= 2) {
            all.add("multikill x" + Math.min(10, killer.quick));
        }
        if (killer.spree % 5 == 0 && killer.spree <= 40) {
            all.add(killer.spree + " in a row");
        }
        String sort = switch (how) {
            case SNIPER -> "sniper";
            case SHOTGUN -> "shotgun";
            case SPLATTER -> "splatter";
            case SWORD -> killer.zombie ? "" : "sword";
            default -> "";
        };
        streak(killer, sort, 10, sort + " ", "x", all);
        if (match.rules.kind.equals("infection")) {
            streak(killer, killer.zombie ? "zombie" : "survivor", 15, killer.zombie ? "zombie kill " : "survivor kill x", killer.zombie ? "x" : "", all);
        }
        for (String feat : all) {
            match.feat(killer, victim, feat);
        }
        if (carrier) {
            match.feat(killer, victim, switch (match.rules.kind) {
                case "ctf" -> "kill flag carrier";
                case "oddball" -> "ball carrier kill";
                case "assault" -> "bomb carrier kill";
                default -> "";
            });
        }
        if (match.teams > 0) {
            wipe(match, killer);
        }
        // Whoever holds the wheel has his part in what his gunner does.
        if (killer.alive() && killer.body.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && v.crew().seat(killer.body) > 0) {
            Seat drives = match.seat(v.crew().at(0));
            if (drives != null && drives != killer && drives.friend(killer)) {
                match.feat(drives, killer, "driver assist");
                MatchNet.tell(match, drives, "assist (to driver)", drives, killer);
                MatchNet.tell(match, killer, "assist (to driver)", drives, killer);
            }
        }
    }

    /** Whether he died with a sword in his hand, on his way to whoever killed him. */
    private static boolean lunges(Seat victim, Seat killer) {
        if (victim.body == null || killer.body == null || !victim.body.getMainHandItem().is(dev.halo3mc.combat.HaloWeapons.weaponItem("energy_sword"))) {
            return false;
        }
        var way = killer.body.position().subtract(victim.body.position());
        double far = way.length();
        return far < 5.5 && far > 0.01 && victim.body.getKnownMovement().dot(way.scale(1.0 / far)) > 0.3;
    }

    /** He has thrown somebody out of his own machine. */
    static void jacked(Match match, Seat who, Seat victim, String machine) {
        String how = machine.equals("banshee") || machine.equals("hornet") ? "skyjack" : "hijack";
        match.feat(who, victim, how);
        if (victim != null) {
            MatchNet.tell(match, victim, how, who, victim);
        }
    }

    private static void streak(Seat killer, String sort, int most, String before, String after, List<String> all) {
        if (!sort.isEmpty()) {
            int n = killer.streaks.merge(sort, 1, Integer::sum);
            if (n % 5 == 0 && n <= most) {
                all.add(before + n + after);
            }
        }
    }

    /** Everybody on the other side dead at once, and all of it one man's work. */
    private static void wipe(Match match, Seat killer) {
        int foes = 0;
        for (Seat s : match.seats) {
            if (!s.here || s.friend(killer)) {
                continue;
            }
            foes++;
            if (s.alive() || s.killer != killer || match.now() - s.diedOn > 20L * 12) {
                return;
            }
        }
        if (foes >= 4 && killer.quick >= foes) {
            match.feat(killer, null, "extermination");
        }
    }

    /** What the whole match was good for. */
    static void last(Match match) {
        for (Seat s : match.seats) {
            if (s.deaths == 0 && s.kills >= 15 && match.rules.kind.equals("slayer")) {
                match.feat(s, null, "perfection");
            }
        }
        if (match.teams > 0 && match.rules.kind.equals("slayer")) {
            int[] p = match.points.clone();
            java.util.Arrays.sort(p);
            if (p.length > 1 && p[p.length - 1] - p[p.length - 2] >= 20) {
                int won = match.best();
                match.seats.stream().filter(s -> s.team == won).forEach(s -> match.feat(s, null, "steaktacular"));
            }
        }
    }
}
