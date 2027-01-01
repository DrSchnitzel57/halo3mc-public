package dev.halo3mc.match;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.halo3mc.arena.Roads;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Firefight: everybody together against one wave after another, with so many lives between them. */
final class Siege extends Mode {
    static final int WAVES = 5;
    static final int SETS = 3;
    private static final int BETWEEN = 160;
    /** Nobody hides at the end of the map for ever. */
    private static final int PATIENCE = 20 * 60 * 4;

    private final Set<UUID> foes = new LinkedHashSet<>();
    private final List<String> coming = new ArrayList<>();
    private Vec3 door;
    int set = 1;
    int wave;
    int lives;
    private long next;
    private long since;
    private boolean lost;
    private boolean won;

    Siege(Match match) {
        super(match);
    }

    /** The games of this kind; Halo 3 has none of its own, so they are written here. */
    static List<Variant> variants() {
        String[][] all = {{"covenant", "Firefight", "Everybody together against the Covenant. Three sets of five waves."},
                {"brutes", "Brute Assault", "Packs of Brutes, and their Chieftain at the end of every set."},
                {"flood", "Outbreak", "The Flood does not stop. Three sets of five waves."},
                {"all", "Last Stand", "Something else every wave."}};
        List<Variant> out = new ArrayList<>();
        for (String[] v : all) {
            JsonObject o = JsonParser.parseString("{\"miscellaneous_options\":{\"number_of_rounds\":1,\"round_time_limit\":0},"
                    + "\"respawn_options\":{\"respawn_time\":5,\"suicide_penalty\":5,\"betrayal_penalty\":10},"
                    + "\"map_override_options\":{\"flags\":[\"grenades on map\"],\"player_traits_name\":\"default\",\"red_powerup_traits_name\":\"powerup_overshield\","
                    + "\"blue_powerup_traits_name\":\"powerup_camo\",\"yellow_powerup_traits_name\":\"powerup_custom\",\"red_powerup_duration\":5,"
                    + "\"blue_powerup_duration\":30,\"yellow_powerup_duration\":10},\"score_to_win\":0}").getAsJsonObject();
            o.addProperty("theme", v[0]);
            o.addProperty("title", v[1]);
            o.addProperty("about", v[2]);
            out.add(new Variant("firefight", out.size(), o));
        }
        return out;
    }

    /** Lives for so many people. */
    static int lives(int people) {
        return 7 + 2 * Math.max(0, people - 1);
    }

    /** Who comes, by the theme, how far it has got and how many there are to receive them. */
    static List<String> wave(String theme, int set, int wave, int people) {
        List<String> all = new ArrayList<>();
        int more = (set - 1) * 2 + Math.max(0, people - 2) / 2;
        switch (theme.equals("all") ? new String[] {"covenant", "brutes", "flood"}[(set + wave) % 3] : theme) {
            case "brutes" -> {
                add(all, "grunt", 3 + more);
                add(all, wave >= 3 ? "brute_major" : "brute", 2 + wave / 2 + more / 2);
                if (wave >= 2) {
                    add(all, "brute_jumppack", 1 + more / 2);
                }
                add(all, wave == WAVES ? "brute_chieftain" : "brute_captain", 1);
            }
            case "flood" -> {
                add(all, "flood_combat_human", 3 + wave / 2 + more);
                add(all, "flood_combat_elite", wave / 2 + more / 2);
                add(all, "flood_infection", 3 + wave);
                add(all, "flood_carrier", wave / 2);
                add(all, wave == WAVES ? "flood_pure_tank" : "flood_pure_stalker", wave >= 3 ? 1 + more / 3 : 0);
            }
            default -> {
                add(all, "grunt", 3 + wave / 2 + more);
                add(all, set > 1 ? "grunt_major" : "grunt", more / 2);
                add(all, "jackal", 1 + (wave + more) / 2);
                add(all, wave >= 4 ? "elite_major" : "elite", 1 + (wave + more) / 3);
                add(all, "jackal_sniper", wave == 3 ? 1 + more / 3 : 0);
                add(all, "hunter", wave == WAVES ? 2 : 0);
            }
        }
        return all;
    }

    private static void add(List<String> list, String id, int n) {
        for (int i = 0; i < n; i++) {
            list.add(id);
        }
    }

    static int worth(String faction) {
        return faction.startsWith("hunter") || faction.equals("brute_chieftain") || faction.equals("flood_pure_tank") ? 15
                : faction.startsWith("elite") || faction.startsWith("brute") || faction.startsWith("flood_pure") ? 5
                : faction.startsWith("jackal") || faction.startsWith("flood_combat") ? 2 : 1;
    }

    @Override
    void begin() {
        long people = match.seats.stream().filter(s -> s.here).count();
        lives = lives((int) people);
        set = 1;
        wave = 0;
        next = match.now() + BETWEEN;
        match.seats.forEach(s -> s.pack = 0);
    }

    @Override
    void back(Seat seat) {
        seat.pack = 0;
    }

    @Override
    void tick() {
        long now = match.now();
        if (next > 0 && now >= next) {
            next = 0;
            since = now;
            wave++;
            coming.addAll(wave(match.rules.text("theme"), set, wave, (int) match.seats.stream().filter(s -> s.here).count()));
            door = door();
            MatchNet.happens(match, "wave", null, null);
        }
        if (!coming.isEmpty() && now % 12 == 0 && foes.size() < 22) {
            come(coming.removeFirst());
        }
        if (now % 20 == 0) {
            foes.removeIf(id -> !(match.level.getEntity(id) instanceof HaloMobEntity m) || !m.isAlive());
            boolean hurry = now - since > PATIENCE / 3;
            for (UUID id : foes) {
                HaloMobEntity m = (HaloMobEntity) match.level.getEntity(id);
                if (m.getTarget() == null || hurry) {
                    LivingEntity near = nearest(m);
                    if (near != null) {
                        // They come for him, but where he is they have to see for themselves, until the last of them are taking too long.
                        if (hurry) {
                            m.brain().tell(near, near.position());
                        } else if (m.brain().heard() == null) {
                            m.brain().hear(near.position());
                        }
                        m.order(near.position());
                    }
                }
                if (now - since > PATIENCE) {
                    m.discard();
                }
            }
        }
        if (next == 0 && coming.isEmpty() && foes.isEmpty()) {
            cleared();
        }
        if (lives <= 0 && match.seats.stream().noneMatch(Seat::alive)) {
            lost = true;
        }
    }

    private void cleared() {
        if (wave >= WAVES) {
            if (set >= SETS) {
                won = true;
                MatchNet.happens(match, "siege won", null, null);
                return;
            }
            set++;
            wave = 0;
            lives += 2;
            MatchNet.happens(match, "set over", null, null);
            // Whoever ran out of lives before comes back with the new ones.
            for (Seat s : match.seats) {
                if (s.here && s.back == Long.MAX_VALUE) {
                    s.back = match.now() + 20;
                }
            }
        }
        next = match.now() + BETWEEN;
    }

    private LivingEntity nearest(Entity to) {
        LivingEntity best = null;
        double far = Double.MAX_VALUE;
        for (Seat s : match.seats) {
            if (s.alive() && s.body.distanceToSqr(to) < far) {
                far = s.body.distanceToSqr(to);
                best = s.body;
            }
        }
        return best;
    }

    /** Where they come in: out of sight, not at the other end of the world. */
    private Vec3 door() {
        Vec3 best = null;
        double most = -1.0e9;
        for (Spawns.Place p : match.spawns.all()) {
            double near = 1.0e9;
            boolean seen = false;
            for (Seat s : match.seats) {
                if (s.alive()) {
                    near = Math.min(near, s.body.position().distanceTo(p.at()));
                    seen |= dev.halo3mc.arms.Paths.clear(match.level, s.body.getEyePosition(), p.at().add(0.0, 1.4, 0.0));
                }
            }
            double w = -Math.abs(near - 36.0) - (seen ? 30.0 : 0.0) - (near < 16.0 ? 60.0 : 0.0) + match.random.nextDouble() * 18.0;
            if (w > most) {
                most = w;
                best = p.at();
            }
        }
        return best;
    }

    private void come(String faction) {
        if (door == null) {
            return;
        }
        Vec3 at = door;
        Roads roads = Roads.of(match.level);
        if (roads != null) {
            for (int i = 0; i < 8; i++) {
                int n = roads.near(door.add((match.random.nextDouble() - 0.5) * 7.0, 0.0, (match.random.nextDouble() - 0.5) * 7.0), 1.5);
                if (n >= 0) {
                    at = roads.at(n);
                    break;
                }
            }
        }
        HaloMobEntity m = HaloWeapons.spawnFaction(match.level, faction, at);
        if (m != null) {
            foes.add(m.getUUID());
            LivingEntity near = nearest(m);
            if (near != null) {
                m.order(near.position());
            }
        }
    }

    @Override
    boolean foe(LivingEntity who) {
        return foes.contains(who.getUUID());
    }

    @Override
    void slain(HaloMobEntity who, Seat killer, DamageSource source) {
        if (!foes.remove(who.getUUID()) || killer == null) {
            return;
        }
        killer.kills++;
        match.points(killer, worth(who.faction().id()));
        Feats.reward(match, killer, null, Feats.how(who, source), false);
    }

    @Override
    void died(Seat victim, Seat killer, Feats.How how) {
        lives = Math.max(0, lives - 1);
        if (lives == 0) {
            victim.lives = 0;
        }
    }

    @Override
    boolean done() {
        return lost || won;
    }

    @Override
    void end() {
        for (UUID id : foes) {
            Entity e = match.level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        }
        foes.clear();
        coming.clear();
    }

    @Override
    String note() {
        return "Set " + set + "   Wave " + Math.max(1, wave) + "/" + WAVES + "   Lives " + lives;
    }

    @Override
    void marks(Seat viewer, List<Mark> out) {
        if (foes.size() <= 4 && coming.isEmpty()) {
            for (UUID id : foes) {
                Entity e = match.level.getEntity(id);
                if (e != null) {
                    out.add(new Mark("kill", e.position().add(0.0, e.getBbHeight() * 0.5, 0.0), -1, null, -1.0f, ""));
                }
            }
        }
    }

    @Override
    void tasks(Seat bot, List<Task> out) {
        // Bots stay with whoever is no bot, a little apart from each other.
        Seat lead = match.seats.stream().filter(s -> !s.bot && s.alive()).findFirst().orElse(null);
        if (lead != null) {
            int n = match.seats.indexOf(bot);
            Vec3 at = lead.body.position().add(Math.cos(n * 2.1) * 4.5, 0.0, Math.sin(n * 2.1) * 4.5);
            out.add(new Task("follow", at, at.distanceTo(bot.body.position()) > 18.0 ? 6.0f : 3.0f, 2.5f, false));
        }
        for (UUID id : foes) {
            Entity e = match.level.getEntity(id);
            if (e != null) {
                out.add(new Task("wave", e.position(), 2.5f, 6.0f, false));
                break;
            }
        }
    }
}
