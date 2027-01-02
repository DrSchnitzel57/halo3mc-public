package dev.halo3mc.match;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Somebody's place in a match, whoever is behind it, with all he has done in it. */
public final class Seat {
    /** A blow he took that has not been the end of him. */
    record Harm(Seat by, float points, long at) {
    }

    public final UUID id;
    public String name;
    public final boolean bot;
    /** His colour on his own, one of {@link MatchFile#teams}. */
    public final int own;
    /** Less than 0 where everybody plays for himself. */
    public int team = -1;
    /** Whether somebody is there; a player who has left keeps his place. */
    public boolean here = true;
    /** Null while he is out. */
    public LivingEntity body;
    /** Whether he is in the game although nobody sees him: somewhere far off on wide land. */
    public boolean away;
    /** The colour of his squad, or less than 0 for his own. */
    int crew = -1;
    /** When he comes back; 0 while he is alive. */
    public long back;
    /** What the mode has made of him: carrier, zombie ... */
    public Traits traits = Traits.SAME;
    /** Something the mode knows about him: a zombie, the one who begins as one. */
    public boolean zombie;
    public boolean alpha;
    /** Whether he is the one it is all about: the juggernaut, or his team's VIP. */
    public boolean crowned;
    /** Whom he stands with although nobody has teams: people or zombies, or all against the juggernaut. Less than 0 for nobody. */
    int pack = -1;

    public int score;
    /** All rounds before this one. */
    public int before;
    public int kills;
    public int deaths;
    public int assists;
    public int betrayals;
    public int suicides;
    public int best;
    public int headshots;
    /** Rounds left to live in, less than 0 for as many as it takes. */
    public int lives = -1;
    public final Map<String, Integer> medals = new LinkedHashMap<>();

    // What medals and spawning remember of him.
    int spree;
    int quick;
    long lastKill = -1000;
    /** How many of each sort in a row without dying. */
    final Map<String, Integer> streaks = new LinkedHashMap<>();
    final List<Harm> harms = new ArrayList<>();
    Seat killer;
    Vec3 diedAt;
    long diedOn = -100000;
    /** Where he came back last, and when. */
    Spawns.Place place;
    /** Whether the map stands before his eyes by now. */
    boolean sees;
    /** Where he had ground under his feet last. */
    Vec3 stood;
    long cameOn = -100000;
    /** The body he left where he died; less than 0 for none. */
    int corpse = -1;
    /** Seconds he has to wait longer the next time, for what he did to a friend. */
    float owes;
    /** Ticks he has been out of the field. */
    int strays;
    /** Powers he has picked up, by name, with when they end. */
    final Map<String, Long> powers = new LinkedHashMap<>();

    public Seat(UUID id, String name, boolean bot, int own) {
        this.id = id;
        this.name = name;
        this.bot = bot;
        this.own = own;
    }

    public boolean alive() {
        return body != null && body.isAlive() && !body.isRemoved();
    }

    /** Which of the colours of teams he wears. */
    public int colour() {
        return zombie ? 10 : team >= 0 ? team : crew >= 0 ? crew : own;
    }

    public boolean friend(Seat other) {
        return other == this || other != null && (team >= 0 && team == other.team || pack >= 0 && pack == other.pack);
    }

    int total() {
        return before + score;
    }

    void forget() {
        spree = 0;
        quick = 0;
        lastKill = -1000;
        streaks.clear();
        harms.clear();
        powers.clear();
    }
}
